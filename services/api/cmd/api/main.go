// Command api runs the Lumière HTTP API.
//
//	api                      serve (migrates first)
//	api migrate              apply migrations and exit
//	api promote-admin EMAIL  grant the admin role
//	api healthcheck          exit 0 if /health/live answers (for Docker)
package main

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"strings"
	"syscall"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/themetamorphosis/lumiere/services/api/internal/cache"
	"github.com/themetamorphosis/lumiere/services/api/internal/config"
	"github.com/themetamorphosis/lumiere/services/api/internal/db"
	"github.com/themetamorphosis/lumiere/services/api/internal/handlers"
	"github.com/themetamorphosis/lumiere/services/api/internal/media"
)

func main() {
	slog.SetDefault(slog.New(slog.NewJSONHandler(os.Stdout, &slog.HandlerOptions{Level: slog.LevelInfo})))
	cmd, args := "serve", []string(nil)
	if len(os.Args) > 1 {
		cmd, args = os.Args[1], os.Args[2:]
	}
	if cmd == "healthcheck" {
		os.Exit(healthcheck())
	}
	if err := run(cmd, args); err != nil {
		slog.Error("fatal", "err", err)
		os.Exit(1)
	}
}

func healthcheck() int {
	port := "8000"
	if a := os.Getenv("ADDR"); a != "" {
		if i := strings.LastIndex(a, ":"); i >= 0 && i < len(a)-1 {
			port = a[i+1:]
		}
	}
	c := http.Client{Timeout: 4 * time.Second}
	resp, err := c.Get("http://127.0.0.1:" + port + "/health/live")
	if err != nil || resp.StatusCode != 200 {
		return 1
	}
	return 0
}

func run(cmd string, args []string) error {
	cfg, err := config.Load()
	if err != nil {
		return err
	}
	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()

	pool, err := db.Connect(ctx, cfg.DatabaseURL)
	if err != nil {
		return err
	}
	defer pool.Close()
	if err := db.Migrate(ctx, pool); err != nil {
		return err
	}

	switch cmd {
	case "migrate":
		return nil
	case "promote-admin":
		if len(args) != 1 {
			return errors.New("usage: api promote-admin EMAIL")
		}
		return promote(ctx, pool, []string{args[0]}, true)
	case "serve":
	default:
		return fmt.Errorf("unknown command %q", cmd)
	}

	db.Repair(ctx, pool)
	if len(cfg.AdminEmails) > 0 {
		emails := make([]string, 0, len(cfg.AdminEmails))
		for e := range cfg.AdminEmails {
			emails = append(emails, e)
		}
		if err := promote(ctx, pool, emails, false); err != nil {
			return err
		}
	}

	rc, err := cache.New(cfg.RedisURL)
	if err != nil {
		return err
	}
	defer rc.Close()
	pctx, cancel := context.WithTimeout(ctx, 3*time.Second)
	if err := rc.Ping(pctx); err != nil {
		slog.Warn("redis unreachable at startup; caching and rate limits degrade until it returns", "err", err)
	}
	cancel()
	if !cfg.CatalogueConfigured() {
		slog.Warn("TMDB_API_KEY not set: search and discovery will answer 503")
	}

	srv := handlers.New(cfg, pool, rc, media.New(pool, rc, cfg.TMDBAPIKey))
	workCtx, stopWork := context.WithCancel(context.Background())
	srv.StartWorkers(workCtx)

	httpServer := &http.Server{
		Addr:              cfg.Addr,
		Handler:           srv.Router(),
		ReadHeaderTimeout: 10 * time.Second,
		ReadTimeout:       60 * time.Second,
		WriteTimeout:      60 * time.Second,
		IdleTimeout:       120 * time.Second,
	}
	errc := make(chan error, 1)
	go func() {
		slog.Info("listening", "addr", cfg.Addr, "env", cfg.Environment, "version", handlers.Version)
		errc <- httpServer.ListenAndServe()
	}()
	select {
	case err := <-errc:
		stopWork()
		return err
	case <-ctx.Done():
	}
	slog.Info("shutting down")
	sctx, scancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer scancel()
	err = httpServer.Shutdown(sctx)
	srv.StopWorkers()
	stopWork()
	return err
}

// promote grants admin to existing accounts. With strict, a missing account
// is an error (CLI); at boot it is only logged, since the account may not
// have registered yet. Registration never grants the role, because it does
// not prove who owns the address; the next boot (or the CLI) promotes it.
func promote(ctx context.Context, pool *pgxpool.Pool, emails []string, strict bool) error {
	for _, e := range emails {
		tag, err := pool.Exec(ctx, `UPDATE "User" SET role='admin' WHERE lower(email)=lower($1) AND role<>'admin'`, strings.TrimSpace(e))
		if err != nil {
			return err
		}
		var exists bool
		_ = pool.QueryRow(ctx, `SELECT EXISTS (SELECT 1 FROM "User" WHERE lower(email)=lower($1))`, e).Scan(&exists)
		switch {
		case !exists && strict:
			return fmt.Errorf("no account with email %s", e)
		case !exists:
			slog.Info("admin email has no account yet; it is promoted at the first boot after it registers", "email", e)
		case tag.RowsAffected() > 0:
			slog.Info("promoted to admin", "email", e)
		}
	}
	return nil
}
