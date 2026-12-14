// Package handlers implements the HTTP API. Routes and JSON shapes match the
// Python service the frontend was written against.
package handlers

import (
	"context"
	"fmt"
	"log/slog"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"runtime/debug"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/themetamorphosis/lumiere/services/api/internal/auth"
	"github.com/themetamorphosis/lumiere/services/api/internal/cache"
	"github.com/themetamorphosis/lumiere/services/api/internal/config"
	"github.com/themetamorphosis/lumiere/services/api/internal/httpx"
	"github.com/themetamorphosis/lumiere/services/api/internal/media"
)

var Version = "dev"

type Server struct {
	Cfg     *config.Config
	DB      *pgxpool.Pool
	Cache   *cache.Cache
	Tokens  *auth.Issuer
	Media   *media.Service
	Started time.Time

	jobs chan func(context.Context)
	wg   sync.WaitGroup
	// SendMail is swappable in tests.
	SendMail func(recipient, token string) error
}

func New(cfg *config.Config, pool *pgxpool.Pool, c *cache.Cache, m *media.Service) *Server {
	s := &Server{
		Cfg: cfg, DB: pool, Cache: c, Media: m, Started: time.Now(),
		Tokens: auth.NewIssuer(cfg.SecretKey, cfg.AccessTokenTTL, cfg.RefreshTokenTTL),
		jobs:   make(chan func(context.Context), cfg.MaxEnrichmentQueue),
	}
	return s
}

// StartWorkers runs the bounded background job pool (metadata enrichment,
// email). It replaces FastAPI's unbounded BackgroundTasks.
func (s *Server) StartWorkers(ctx context.Context) {
	for i := 0; i < max(1, s.Cfg.EnrichmentWorkers); i++ {
		s.wg.Add(1)
		go func() {
			defer s.wg.Done()
			for job := range s.jobs {
				func() {
					defer func() {
						if r := recover(); r != nil {
							slog.Error("background job panicked", "panic", r)
						}
					}()
					jctx, cancel := context.WithTimeout(ctx, 60*time.Second)
					defer cancel()
					job(jctx)
				}()
			}
		}()
	}
}

// StopWorkers drains queued jobs and waits for them to finish.
func (s *Server) StopWorkers() {
	close(s.jobs)
	s.wg.Wait()
}

// Enqueue schedules a job; when the queue is full the job is dropped and
// logged rather than blocking the request.
func (s *Server) Enqueue(job func(context.Context)) {
	select {
	case s.jobs <- job:
	default:
		slog.Warn("background queue full, dropping job")
	}
}

func (s *Server) Router() http.Handler {
	r := chi.NewRouter()
	r.Use(s.recoverer, requestID, s.logger, securityHeaders, s.cors)

	r.Get("/", func(w http.ResponseWriter, r *http.Request) {
		httpx.JSON(w, 200, map[string]string{"message": "Welcome to the Lumière API"})
	})
	r.Get("/health/live", s.healthLive)
	r.Get("/health/ready", s.healthReady)
	r.Get("/health", s.health)

	uploads := http.StripPrefix("/uploads/", noDirListing(http.FileServer(http.Dir(s.Cfg.UploadDir))))
	r.Handle("/uploads/*", uploads)

	r.Route(s.Cfg.APIPrefix, func(api chi.Router) {
		api.Route("/auth", func(a chi.Router) {
			a.Post("/register", s.limit("register", 3, time.Minute, s.register))
			a.Post("/login", s.limit("login", 5, time.Minute, s.login))
			a.Post("/refresh", s.limit("refresh", 10, time.Minute, s.refresh))
			a.Post("/logout", s.logout)
			a.Post("/password-reset/request", s.limit("reset-request", 30, time.Minute, s.requestPasswordReset))
			a.Post("/password-reset/confirm", s.limit("reset-confirm", 10, time.Minute, s.confirmPasswordReset))
			a.Get("/me", s.authed(s.me))
			a.Patch("/me", s.authed(s.updateMe))
		})
		api.Route("/media", func(m chi.Router) {
			m.Get("/poster", s.limit("media-lookup", 120, time.Minute, s.poster))
			m.Get("/runtime", s.limit("media-lookup", 120, time.Minute, s.runtimeLookup))
			m.Get("/search", s.limit("media-search", 120, time.Minute, s.search))
			m.Get("/trending", s.limit("media-list", 120, time.Minute, s.trending))
			m.Get("/popular", s.limit("media-list", 120, time.Minute, s.popular))
			m.Get("/top-rated", s.limit("media-list", 120, time.Minute, s.topRated))
			m.Get("/discover", s.limit("media-list", 120, time.Minute, s.discover))
			m.Get("/details", s.limit("media-list", 120, time.Minute, s.details))
			m.Get("/tv/{id}/seasons/{n}", s.limit("media-list", 120, time.Minute, s.season))
		})
		api.Post("/upload", s.authed(s.limitUser("upload", 20, time.Minute, s.uploadAvatar)))
		api.Post("/snapshots", s.authed(s.limitUser("upload", 20, time.Minute, s.uploadSnapshot)))
		api.Route("/watchlist", func(wl chi.Router) {
			wl.Get("/", s.authed(s.listWatchlist))
			wl.Post("/", s.authed(s.createWatchlistItem))
			wl.Post("/batch", s.authed(s.limitUser("batch", 30, time.Minute, s.batchImport)))
			wl.Patch("/{id}/toggle-favorite", s.authed(s.toggleFavorite))
			wl.Patch("/{id}", s.authed(s.updateWatchlistItem))
			wl.Delete("/{id}", s.authed(s.deleteWatchlistItem))
			wl.Get("/{id}/episodes", s.authed(s.listEpisodes))
			wl.Put("/{id}/episodes/{season}/{number}", s.authed(s.oneEpisode(true)))
			wl.Delete("/{id}/episodes/{season}/{number}", s.authed(s.oneEpisode(false)))
			wl.Post("/{id}/episodes/mark", s.authed(s.markEpisodes))
		})
		api.Route("/share", func(sh chi.Router) {
			sh.Get("/", s.authed(s.listShareLinks))
			sh.Post("/", s.authed(s.createShareLink))
			sh.Patch("/{id}", s.authed(s.updateShareLink))
			sh.Delete("/{id}", s.authed(s.deleteShareLink))
		})
		api.Route("/friends", func(f chi.Router) {
			f.Get("/", s.authed(s.getFriends))
			f.Get("/search", s.authed(s.limitUser("user-search", 30, time.Minute, s.searchUsers)))
			f.Post("/requests", s.authed(s.limitUser("friend-request", 20, time.Minute, s.sendFriendRequest)))
			f.Post("/requests/{id}/accept", s.authed(s.acceptFriendRequest))
			f.Delete("/requests/{id}", s.authed(s.declineFriendRequest))
			f.Delete("/{userId}", s.authed(s.removeFriend))
		})
		api.Route("/messages", func(m chi.Router) {
			m.Get("/unread", s.authed(s.unreadTotal))
			m.Get("/", s.authed(s.listConversations))
			m.Get("/{friendId}", s.authed(s.getConversation))
			m.Post("/{friendId}", s.authed(s.limitUser("send-message", 60, time.Minute, s.sendMessage)))
			m.Post("/{friendId}/read", s.authed(s.markRead))
		})
		api.Route("/ai", func(a chi.Router) {
			a.Get("/status", s.aiStatus)
			a.Post("/chat", s.authed(s.limitUser("ai-chat", 10, time.Minute, s.aiChat)))
		})
		api.Get("/public/watchlist/{slug}", s.limit("public", 30, time.Minute, s.publicWatchlist))

		api.Route("/admin", func(a chi.Router) {
			a.Use(s.requireAdmin)
			a.Get("/stats", s.adminStats)
			a.Get("/system", s.adminSystem)
			a.Get("/users", s.adminListUsers)
			a.Get("/users/{id}", s.adminGetUser)
			a.Patch("/users/{id}", s.adminUpdateUser)
			a.Post("/users/{id}/revoke-sessions", s.adminRevokeSessions)
			a.Delete("/users/{id}", s.adminDeleteUser)
			a.Get("/share-links", s.adminListShareLinks)
			a.Delete("/share-links/{id}", s.adminDeleteShareLink)
			a.Get("/media-cache", s.adminListMediaCache)
			a.Delete("/media-cache/{id}", s.adminDeleteMediaCache)
			a.Post("/cache/flush", s.adminFlushCache)
			a.Get("/audit-log", s.adminAuditLog)
		})
	})
	r.NotFound(func(w http.ResponseWriter, r *http.Request) { httpx.Error(w, 404, "Not Found") })
	r.MethodNotAllowed(func(w http.ResponseWriter, r *http.Request) { httpx.Error(w, 405, "Method Not Allowed") })
	// FastAPI accepted both "/watchlist" and "/watchlist/"; chi needs help.
	return stripTrailingSlash(r)
}

func stripTrailingSlash(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		p := r.URL.Path
		if len(p) > 1 && strings.HasSuffix(p, "/") && !strings.HasPrefix(p, "/uploads/") {
			r.URL.Path = strings.TrimRight(p, "/")
		}
		next.ServeHTTP(w, r)
	})
}

// ─── middleware ──────────────────────────────────────────────────────────

type ctxKey int

const (
	ctxRequestID ctxKey = iota
	ctxUser
)

func requestID(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		id := r.Header.Get("X-Request-ID")
		if id == "" || len(id) > 128 {
			id = uuid.NewString()
		}
		w.Header().Set("X-Request-ID", id)
		next.ServeHTTP(w, r.WithContext(context.WithValue(r.Context(), ctxRequestID, id)))
	})
}

type statusRecorder struct {
	http.ResponseWriter
	status int
}

func (s *statusRecorder) WriteHeader(code int) { s.status = code; s.ResponseWriter.WriteHeader(code) }

// Unwrap lets http.ResponseController reach the real writer, so streaming handlers can flush and
// set deadlines through this wrapper.
func (s *statusRecorder) Unwrap() http.ResponseWriter { return s.ResponseWriter }

func (s *Server) logger(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		start := time.Now()
		rec := &statusRecorder{ResponseWriter: w, status: 200}
		next.ServeHTTP(rec, r)
		d := time.Since(start)
		if r.URL.Path == "/health/live" {
			return
		}
		attrs := []any{"method", r.Method, "path", r.URL.Path, "status", rec.status,
			"ms", d.Milliseconds(), "request_id", r.Context().Value(ctxRequestID)}
		if d > time.Second {
			slog.Warn("slow request", attrs...)
		} else {
			slog.Info("request", attrs...)
		}
	})
}

func (s *Server) recoverer(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		defer func() {
			if rec := recover(); rec != nil {
				id, _ := r.Context().Value(ctxRequestID).(string)
				slog.Error("panic", "panic", rec, "request_id", id, "stack", string(debug.Stack()))
				httpx.JSON(w, 500, map[string]string{"detail": "Internal server error", "request_id": id})
			}
		}()
		next.ServeHTTP(w, r)
	})
}

func securityHeaders(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		h := w.Header()
		h.Set("X-Frame-Options", "DENY")
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("Referrer-Policy", "strict-origin-when-cross-origin")
		h.Set("Content-Security-Policy", "default-src 'none'; img-src 'self'; frame-ancestors 'none'")
		h.Set("Permissions-Policy", "camera=(), microphone=(), geolocation=()")
		h.Set("Cross-Origin-Resource-Policy", "cross-origin")
		next.ServeHTTP(w, r)
	})
}

func (s *Server) cors(next http.Handler) http.Handler {
	allowed := map[string]bool{}
	for _, o := range s.Cfg.Origins {
		allowed[o] = true
	}
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		origin := r.Header.Get("Origin")
		if origin != "" && allowed[origin] {
			h := w.Header()
			h.Set("Access-Control-Allow-Origin", origin)
			h.Set("Access-Control-Allow-Credentials", "true")
			h.Add("Vary", "Origin")
			if r.Method == http.MethodOptions && r.Header.Get("Access-Control-Request-Method") != "" {
				h.Set("Access-Control-Allow-Methods", "GET, POST, PATCH, PUT, DELETE, OPTIONS")
				h.Set("Access-Control-Allow-Headers", "Authorization, Content-Type, Accept, X-Request-ID")
				h.Set("Access-Control-Max-Age", "600")
				w.WriteHeader(http.StatusOK)
				return
			}
		}
		next.ServeHTTP(w, r)
	})
}

func noDirListing(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasSuffix(r.URL.Path, "/") || r.URL.Path == "" {
			httpx.Error(w, 404, "Not Found")
			return
		}
		w.Header().Set("Cache-Control", "public, max-age=86400")
		next.ServeHTTP(w, r)
	})
}

// ClientIP honours X-Forwarded-For only when the direct peer is a trusted
// proxy (the Next.js server, a load balancer).
func (s *Server) ClientIP(r *http.Request) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		host = r.RemoteAddr
	}
	peer := net.ParseIP(host)
	if peer == nil {
		return host
	}
	trusted := false
	for _, n := range s.Cfg.TrustedProxies {
		if n.Contains(peer) {
			trusted = true
			break
		}
	}
	if trusted {
		if fwd := r.Header.Get("X-Forwarded-For"); fwd != "" {
			first := strings.TrimSpace(strings.Split(fwd, ",")[0])
			if ip := net.ParseIP(first); ip != nil {
				return ip.String()
			}
		}
	}
	return peer.String()
}

func (s *Server) tooMany(w http.ResponseWriter, retry time.Duration) {
	secs := int(retry.Seconds() + 0.999)
	if secs < 1 {
		secs = 1
	}
	w.Header().Set("Retry-After", strconv.Itoa(secs))
	httpx.Error(w, http.StatusTooManyRequests, "Too many requests. Try again in a minute.")
}

// limit rate-limits by client IP.
func (s *Server) limit(name string, n int, per time.Duration, h http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !s.Cfg.DisableRateLimiting {
			if ok, retry := s.Cache.Allow(r.Context(), name+":ip:"+s.ClientIP(r), n, per); !ok {
				s.tooMany(w, retry)
				return
			}
		}
		h(w, r)
	}
}

// limitUser rate-limits by account; must be wrapped by authed.
func (s *Server) limitUser(name string, n int, per time.Duration, h http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !s.Cfg.DisableRateLimiting {
			if ok, retry := s.Cache.Allow(r.Context(), name+":user:"+currentUser(r).ID, n, per); !ok {
				s.tooMany(w, retry)
				return
			}
		}
		h(w, r)
	}
}

// ─── health ──────────────────────────────────────────────────────────────

func (s *Server) healthLive(w http.ResponseWriter, r *http.Request) {
	httpx.JSON(w, 200, map[string]string{"status": "alive"})
}

func (s *Server) checks(ctx context.Context) (dbOK, redisOK bool) {
	ctx, cancel := context.WithTimeout(ctx, 2*time.Second)
	defer cancel()
	dbOK = s.DB.Ping(ctx) == nil
	redisOK = s.Cache.Ping(ctx) == nil
	return
}

func okStr(ok bool, bad string) string {
	if ok {
		return "ok"
	}
	return bad
}

// healthReady fails only on the database: the API works without Redis.
func (s *Server) healthReady(w http.ResponseWriter, r *http.Request) {
	dbOK, redisOK := s.checks(r.Context())
	status, code := "ready", 200
	if !dbOK {
		status, code = "not_ready", 503
	}
	httpx.JSON(w, code, map[string]any{"status": status,
		"checks": map[string]string{"db": okStr(dbOK, "failed"), "redis": okStr(redisOK, "degraded")}})
}

func (s *Server) health(w http.ResponseWriter, r *http.Request) {
	dbOK, redisOK := s.checks(r.Context())
	checks := map[string]string{"db": okStr(dbOK, "failed"), "redis": okStr(redisOK, "degraded")}
	if r.URL.Query().Get("deep") == "true" {
		_, err := s.Media.Popular(r.Context(), "movie", 1)
		checks["tmdb"] = okStr(err == nil, "degraded")
	}
	status, code := "healthy", 200
	if !dbOK {
		status, code = "unhealthy", 503
	}
	httpx.JSON(w, code, map[string]any{"status": status, "checks": checks})
}

// ─── uploads root ────────────────────────────────────────────────────────

func (s *Server) uploadSubdir(name string) (string, error) {
	p := filepath.Join(s.Cfg.UploadDir, name)
	return p, os.MkdirAll(p, 0o755)
}

func publicURL(subdir, filename string) string {
	return fmt.Sprintf("/uploads/%s/%s", subdir, filename)
}
