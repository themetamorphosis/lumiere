package handlers_test

// Integration tests against real Postgres and Redis. They run when
// TEST_DATABASE_URL is set (make test-api / CI provide it) and are skipped
// otherwise. Each test gets a freshly reset schema.

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"mime/multipart"
	"net/http"
	"net/http/httptest"
	"net/textproto"
	"net/url"
	"os"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/themetamorphosis/lumiere/services/api/internal/cache"
	"github.com/themetamorphosis/lumiere/services/api/internal/config"
	"github.com/themetamorphosis/lumiere/services/api/internal/db"
	"github.com/themetamorphosis/lumiere/services/api/internal/handlers"
	"github.com/themetamorphosis/lumiere/services/api/internal/media"
)

type env struct {
	t     *testing.T
	ts    *httptest.Server
	pool  *pgxpool.Pool
	srv   *handlers.Server
	media *media.Service

	// The server mails from a goroutine of its own, so the outbox is locked.
	mu   sync.Mutex
	mail []string
}

// outbox is what has been mailed so far, as "address|token".
func (e *env) outbox() []string {
	e.mu.Lock()
	defer e.mu.Unlock()
	return append([]string(nil), e.mail...)
}

func setup(t *testing.T, mutate ...func(*config.Config)) *env {
	t.Helper()
	dbURL := os.Getenv("TEST_DATABASE_URL")
	if dbURL == "" {
		t.Skip("TEST_DATABASE_URL not set")
	}
	redisURL := os.Getenv("TEST_REDIS_URL")
	if redisURL == "" {
		redisURL = "redis://localhost:6379/15"
	}
	ctx := context.Background()
	pool, err := db.Connect(ctx, dbURL)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := pool.Exec(ctx, `DROP SCHEMA public CASCADE; CREATE SCHEMA public;`); err != nil {
		t.Fatal(err)
	}
	if err := db.Migrate(ctx, pool); err != nil {
		t.Fatal(err)
	}
	rc, err := cache.New(redisURL)
	if err != nil {
		t.Fatal(err)
	}
	rc.DeletePrefix(ctx, "")
	cfg := &config.Config{
		Environment: "test", APIPrefix: "/api/v1", FrontendURL: "http://localhost:3000",
		Origins: []string{"http://localhost:3000"}, SecretKey: strings.Repeat("k", 40),
		AccessTokenTTL: time.Hour, RefreshTokenTTL: 24 * time.Hour, UploadDir: t.TempDir(),
		AdminEmails: map[string]bool{"root@example.com": true}, EnrichmentWorkers: 1, MaxEnrichmentQueue: 16,
		DisableRateLimiting: true,
	}
	for _, m := range mutate {
		m(cfg)
	}
	ms := media.New(pool, rc, "")
	ms.TMDBBase, ms.TVMazeBase, ms.JikanBase = "http://127.0.0.1:1", "http://127.0.0.1:1", "http://127.0.0.1:1"
	srv := handlers.New(cfg, pool, rc, ms)
	e := &env{t: t, pool: pool, srv: srv, media: ms}
	srv.SendMail = func(to, token string) error {
		e.mu.Lock()
		defer e.mu.Unlock()
		e.mail = append(e.mail, to+"|"+token)
		return nil
	}
	wctx, cancel := context.WithCancel(ctx)
	srv.StartWorkers(wctx)
	e.ts = httptest.NewServer(srv.Router())
	t.Cleanup(func() {
		e.ts.Close()
		srv.StopWorkers()
		cancel()
		rc.Close()
		pool.Close()
	})
	return e
}

type resp struct {
	Code int
	Body map[string]any
	Raw  []byte
	Hdr  http.Header
}

func (e *env) do(method, path, token string, body any) resp {
	e.t.Helper()
	var rdr io.Reader
	ct := ""
	switch b := body.(type) {
	case nil:
	case url.Values:
		rdr, ct = strings.NewReader(b.Encode()), "application/x-www-form-urlencoded"
	default:
		raw, _ := json.Marshal(b)
		rdr, ct = bytes.NewReader(raw), "application/json"
	}
	req, _ := http.NewRequest(method, e.ts.URL+path, rdr)
	if ct != "" {
		req.Header.Set("Content-Type", ct)
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		e.t.Fatal(err)
	}
	defer res.Body.Close()
	raw, _ := io.ReadAll(res.Body)
	out := resp{Code: res.StatusCode, Raw: raw, Hdr: res.Header}
	_ = json.Unmarshal(raw, &out.Body)
	return out
}

func (e *env) expect(r resp, code int) resp {
	e.t.Helper()
	if r.Code != code {
		e.t.Fatalf("want %d, got %d: %s", code, r.Code, r.Raw)
	}
	return r
}

type session struct{ access, refresh, id string }

func (e *env) register(email, password string) session {
	e.t.Helper()
	r := e.expect(e.do("POST", "/api/v1/auth/register?create_session=true", "", map[string]any{
		"email": email, "password": password, "name": "Test"}), 200)
	s := r.Body["session"].(map[string]any)
	u := r.Body["user"].(map[string]any)
	return session{access: s["access_token"].(string), refresh: s["refresh_token"].(string), id: u["id"].(string)}
}

func (e *env) login(email, password string) resp {
	return e.do("POST", "/api/v1/auth/login", "", url.Values{"username": {email}, "password": {password}})
}

func TestAuthLifecycle(t *testing.T) {
	e := setup(t)
	s := e.register("Alice@Example.com", "password1")
	me := e.expect(e.do("GET", "/api/v1/auth/me", s.access, nil), 200)
	if me.Body["email"] != "alice@example.com" || me.Body["role"] != "user" {
		t.Fatalf("unexpected me: %s", me.Raw)
	}
	if _, leaked := me.Body["password"]; leaked {
		t.Fatal("password hash leaked")
	}
	e.expect(e.do("POST", "/api/v1/auth/register", "", map[string]any{"email": "alice@example.com", "password": "password1"}), 400)
	e.expect(e.do("POST", "/api/v1/auth/register", "", map[string]any{"email": "bob@example.com", "password": "short"}), 422)
	e.expect(e.do("POST", "/api/v1/auth/register", "", map[string]any{"email": "bob@example.com", "password": "onlyletters"}), 422)
	e.expect(e.login("alice@example.com", "wrong-pass1"), 400)
	e.expect(e.login("nobody@example.com", "password1"), 400)

	l := e.expect(e.login("alice@example.com", "password1"), 200)
	access, refresh := l.Body["access_token"].(string), l.Body["refresh_token"].(string)
	// Logging in rotated auth_version, so the registration session is dead.
	e.expect(e.do("GET", "/api/v1/auth/me", s.access, nil), 401)

	// A refresh token is not an access token.
	e.expect(e.do("GET", "/api/v1/auth/me", refresh, nil), 401)

	r1 := e.expect(e.do("POST", "/api/v1/auth/refresh", "", map[string]any{"refresh_token": refresh}), 200)
	// Reusing the old refresh token fails: the family rotated.
	e.expect(e.do("POST", "/api/v1/auth/refresh", "", map[string]any{"refresh_token": refresh}), 401)
	e.expect(e.do("GET", "/api/v1/auth/me", access, nil), 200)

	e.expect(e.do("POST", "/api/v1/auth/logout", r1.Body["access_token"].(string), nil), 200)
	e.expect(e.do("GET", "/api/v1/auth/me", r1.Body["access_token"].(string), nil), 401)
	e.expect(e.do("POST", "/api/v1/auth/refresh", "", map[string]any{"refresh_token": r1.Body["refresh_token"]}), 401)
}

func TestProfileUpdateAndPasswordChange(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	b := e.register("b@example.com", "password1")
	r := e.expect(e.do("PATCH", "/api/v1/auth/me", s.access, map[string]any{"handle": "@Noor_1", "name": "Noor"}), 200)
	if r.Body["handle"] != "noor_1" {
		t.Fatalf("handle not normalized: %s", r.Raw)
	}
	e.expect(e.do("PATCH", "/api/v1/auth/me", b.access, map[string]any{"handle": "noor_1"}), 409)
	e.expect(e.do("PATCH", "/api/v1/auth/me", b.access, map[string]any{"handle": "admin"}), 422)
	e.expect(e.do("PATCH", "/api/v1/auth/me", s.access, map[string]any{"password": "newpass12"}), 400)
	e.expect(e.do("PATCH", "/api/v1/auth/me", s.access, map[string]any{"password": "newpass12", "current_password": "nope"}), 400)
	e.expect(e.do("PATCH", "/api/v1/auth/me", s.access, map[string]any{"password": "newpass12", "current_password": "password1"}), 200)
	e.expect(e.do("GET", "/api/v1/auth/me", s.access, nil), 401)
	e.expect(e.login("a@example.com", "newpass12"), 200)
}

func TestPasswordReset(t *testing.T) {
	e := setup(t)
	e.register("a@example.com", "password1")
	e.expect(e.do("POST", "/api/v1/auth/password-reset/request", "", map[string]any{"email": "ghost@example.com"}), 202)
	e.expect(e.do("POST", "/api/v1/auth/password-reset/request", "", map[string]any{"email": "a@example.com"}), 202)
	deadline := time.Now().Add(3 * time.Second)
	for len(e.outbox()) == 0 && time.Now().Before(deadline) {
		time.Sleep(20 * time.Millisecond)
	}
	mail := e.outbox()
	if len(mail) != 1 {
		t.Fatalf("expected one email, got %v", mail)
	}
	token := strings.SplitN(mail[0], "|", 2)[1]
	e.expect(e.do("POST", "/api/v1/auth/password-reset/confirm", "", map[string]any{"token": token, "password": "brandnew1"}), 200)
	e.expect(e.do("POST", "/api/v1/auth/password-reset/confirm", "", map[string]any{"token": token, "password": "brandnew2"}), 400)
	e.expect(e.login("a@example.com", "brandnew1"), 200)
}

func TestWatchlist(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	other := e.register("b@example.com", "password1")
	item := map[string]any{"title": "Arrival", "mediaType": "movie", "status": "watched", "year": 2016, "coverUrl": "x", "genres": []string{"Drama"}, "runtime": 116, "description": "d"}
	c := e.expect(e.do("POST", "/api/v1/watchlist", s.access, item), 200)
	id := c.Body["id"].(string)
	if c.Body["tmdbId"] != nil || c.Body["favorite"] != false {
		t.Fatalf("bad defaults: %s", c.Raw)
	}
	e.expect(e.do("POST", "/api/v1/watchlist", s.access, item), 400)
	e.expect(e.do("POST", "/api/v1/watchlist", s.access, map[string]any{"title": "", "mediaType": "movie", "status": "watched"}), 422)
	e.expect(e.do("POST", "/api/v1/watchlist", s.access, map[string]any{"title": "X", "mediaType": "book", "status": "watched"}), 422)

	tm := e.expect(e.do("POST", "/api/v1/watchlist/", s.access, map[string]any{"title": "Dune", "mediaType": "movie", "status": "wishlist", "tmdbId": 438631}), 200)
	e.expect(e.do("POST", "/api/v1/watchlist", s.access, map[string]any{"title": "Dune (renamed)", "mediaType": "movie", "status": "wishlist", "tmdbId": 438631}), 400)

	page := e.expect(e.do("GET", "/api/v1/watchlist?limit=1", s.access, nil), 200)
	if page.Body["total"].(float64) != 2 || page.Body["has_more"] != true || len(page.Body["items"].([]any)) != 1 {
		t.Fatalf("bad page: %s", page.Raw)
	}
	e.expect(e.do("GET", "/api/v1/watchlist?limit=501", s.access, nil), 422)

	upd := e.expect(e.do("PATCH", "/api/v1/watchlist/"+id, s.access, map[string]any{"notes": "great", "status": "pending"}), 200)
	if upd.Body["notes"] != "great" || upd.Body["status"] != "pending" || upd.Body["title"] != "Arrival" {
		t.Fatalf("bad update: %s", upd.Raw)
	}
	e.expect(e.do("PATCH", "/api/v1/watchlist/"+id, s.access, map[string]any{"title": nil}), 422)
	e.expect(e.do("PATCH", "/api/v1/watchlist/"+id, other.access, map[string]any{"notes": "x"}), 404)
	fav := e.expect(e.do("PATCH", "/api/v1/watchlist/"+id+"/toggle-favorite", s.access, nil), 200)
	if fav.Body["favorite"] != true {
		t.Fatal("favorite not toggled")
	}
	e.expect(e.do("DELETE", "/api/v1/watchlist/"+tm.Body["id"].(string), other.access, nil), 404)
	e.expect(e.do("DELETE", "/api/v1/watchlist/"+tm.Body["id"].(string), s.access, nil), 200)

	batch := []map[string]any{
		{"title": "arrival", "mediaType": "movie", "status": "watched", "year": 2016},
		{"title": "Heat", "mediaType": "movie", "status": "watched", "coverUrl": "c"},
		{"title": "Heat", "mediaType": "movie", "status": "watched", "coverUrl": "c"},
		{"title": "Heat", "mediaType": "tv", "status": "watched", "coverUrl": "c"},
	}
	b := e.expect(e.do("POST", "/api/v1/watchlist/batch", s.access, batch), 200)
	res := b.Body["results"].([]any)
	want := []string{"duplicate", "imported", "duplicate", "imported"}
	for i := range want {
		if res[i] != want[i] {
			t.Fatalf("batch results %v, want %v", res, want)
		}
	}
	big := make([]map[string]any, 101)
	for i := range big {
		big[i] = map[string]any{"title": fmt.Sprint(i), "mediaType": "movie", "status": "watched"}
	}
	e.expect(e.do("POST", "/api/v1/watchlist/batch", s.access, big), 413)
}

func TestShareLinksArePublicWithoutNotes(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	e.expect(e.do("POST", "/api/v1/watchlist", s.access, map[string]any{"title": "A", "mediaType": "movie", "status": "watched", "notes": "secret", "favorite": true, "coverUrl": "c"}), 200)
	e.expect(e.do("POST", "/api/v1/watchlist", s.access, map[string]any{"title": "B", "mediaType": "tv", "status": "pending", "coverUrl": "c"}), 200)
	e.expect(e.do("POST", "/api/v1/share", s.access, map[string]any{"slug": "admin"}), 422)
	e.expect(e.do("POST", "/api/v1/share", s.access, map[string]any{"slug": "-bad"}), 422)
	l := e.expect(e.do("POST", "/api/v1/share", s.access, map[string]any{"slug": "Noor-Picks", "mediaTypes": []string{"movie", "movie"}}), 201)
	if l.Body["slug"] != "noor-picks" || len(l.Body["mediaTypes"].([]any)) != 1 {
		t.Fatalf("bad link: %s", l.Raw)
	}
	other := e.register("b@example.com", "password1")
	e.expect(e.do("POST", "/api/v1/share", other.access, map[string]any{"slug": "noor-picks"}), 409)

	p := e.expect(e.do("GET", "/api/v1/public/watchlist/NOOR-PICKS", "", nil), 200)
	if p.Body["total"].(float64) != 1 || strings.Contains(string(p.Raw), "secret") || strings.Contains(string(p.Raw), "userId") ||
		strings.Contains(string(p.Raw), "a@example.com") {
		t.Fatalf("public payload wrong or leaking: %s", p.Raw)
	}
	id := l.Body["id"].(string)
	e.expect(e.do("PATCH", "/api/v1/share/"+id, other.access, map[string]any{"label": "x"}), 404)
	up := e.expect(e.do("PATCH", "/api/v1/share/"+id, s.access, map[string]any{"label": "Mine"}), 200)
	if len(up.Body["mediaTypes"].([]any)) != 1 {
		t.Fatal("rename cleared filters")
	}
	e.expect(e.do("DELETE", "/api/v1/share/"+id, s.access, nil), 200)
	e.expect(e.do("GET", "/api/v1/public/watchlist/noor-picks", "", nil), 404)
}

func TestFriendsAndMessages(t *testing.T) {
	e := setup(t)
	a := e.register("a@example.com", "password1")
	b := e.register("b@example.com", "password1")
	c := e.register("c@example.com", "password1")
	e.expect(e.do("PATCH", "/api/v1/auth/me", a.access, map[string]any{"handle": "alice"}), 200)
	e.expect(e.do("PATCH", "/api/v1/auth/me", b.access, map[string]any{"handle": "bob"}), 200)

	sr := e.expect(e.do("GET", "/api/v1/friends/search?q=bo", a.access, nil), 200)
	if sr.Body["results"].([]any)[0].(map[string]any)["relationship"] != "none" {
		t.Fatalf("search: %s", sr.Raw)
	}
	e.expect(e.do("GET", "/api/v1/friends/search?q=%25", a.access, nil), 422)
	e.expect(e.do("POST", "/api/v1/friends/requests", a.access, map[string]any{"handle": "alice"}), 400)
	e.expect(e.do("POST", "/api/v1/friends/requests", a.access, map[string]any{"handle": "nobody"}), 404)
	req := e.expect(e.do("POST", "/api/v1/friends/requests", a.access, map[string]any{"handle": "@Bob"}), 201)
	e.expect(e.do("POST", "/api/v1/friends/requests", a.access, map[string]any{"handle": "bob"}), 409)

	// Pending is not friends: no messaging yet.
	e.expect(e.do("POST", "/api/v1/messages/"+b.id, a.access, map[string]any{"body": "hi"}), 404)
	rid := req.Body["id"].(string)
	e.expect(e.do("POST", "/api/v1/friends/requests/"+rid+"/accept", a.access, nil), 400)
	e.expect(e.do("POST", "/api/v1/friends/requests/"+rid+"/accept", c.access, nil), 404)
	e.expect(e.do("POST", "/api/v1/friends/requests/"+rid+"/accept", b.access, nil), 200)

	e.expect(e.do("POST", "/api/v1/messages/"+b.id, a.access, map[string]any{"body": "   "}), 422)
	m1 := e.expect(e.do("POST", "/api/v1/messages/"+b.id, a.access, map[string]any{"body": " hello "}), 201)
	if m1.Body["body"] != "hello" {
		t.Fatalf("body not trimmed: %s", m1.Raw)
	}
	e.expect(e.do("POST", "/api/v1/messages/"+b.id, a.access, map[string]any{"attachment": map[string]any{"title": "Heat", "mediaType": "movie", "year": 1995}}), 201)

	un := e.expect(e.do("GET", "/api/v1/messages/unread", b.access, nil), 200)
	if un.Body["unread"].(float64) != 2 {
		t.Fatalf("unread: %s", un.Raw)
	}
	conv := e.expect(e.do("GET", "/api/v1/messages", b.access, nil), 200)
	cs := conv.Body["conversations"].([]any)
	if len(cs) != 1 || cs[0].(map[string]any)["unread"].(float64) != 2 || cs[0].(map[string]any)["lastMessage"].(map[string]any)["attachment"] == nil {
		t.Fatalf("conversations: %s", conv.Raw)
	}
	page := e.expect(e.do("GET", "/api/v1/messages/"+a.id+"?limit=1", b.access, nil), 200)
	if page.Body["has_more"] != true {
		t.Fatalf("paging: %s", page.Raw)
	}
	since := e.expect(e.do("GET", "/api/v1/messages/"+a.id+"?since="+m1.Body["id"].(string), b.access, nil), 200)
	if len(since.Body["messages"].([]any)) != 1 {
		t.Fatalf("since: %s", since.Raw)
	}
	e.expect(e.do("GET", "/api/v1/messages/"+a.id, c.access, nil), 404)
	e.expect(e.do("POST", "/api/v1/messages/"+a.id+"/read", b.access, nil), 200)
	un = e.expect(e.do("GET", "/api/v1/messages/unread", b.access, nil), 200)
	if un.Body["unread"].(float64) != 0 {
		t.Fatalf("unread after read (cache not invalidated?): %s", un.Raw)
	}
	fr := e.expect(e.do("GET", "/api/v1/friends", a.access, nil), 200)
	if len(fr.Body["friends"].([]any)) != 1 {
		t.Fatalf("friends: %s", fr.Raw)
	}
	e.expect(e.do("DELETE", "/api/v1/friends/"+b.id, a.access, nil), 200)
	e.expect(e.do("GET", "/api/v1/messages/"+a.id, b.access, nil), 404)
}

// Registration proves nothing about who owns the address, so an address listed
// in ADMIN_EMAILS must not become an administrator by registering it. The
// operator grants the role to an existing account (boot or promote-admin).
func TestRegisterNeverGrantsAdmin(t *testing.T) {
	e := setup(t)
	root := e.register("root@example.com", "password1")
	me := e.expect(e.do("GET", "/api/v1/auth/me", root.access, nil), 200)
	if me.Body["role"] != "user" {
		t.Fatalf("registering an ADMIN_EMAILS address granted a role: %s", me.Raw)
	}
	e.expect(e.do("GET", "/api/v1/admin/stats", root.access, nil), 404)
}

func TestAdmin(t *testing.T) {
	e := setup(t)
	root := e.register("root@example.com", "password1")
	u := e.register("user@example.com", "password1")
	if _, err := e.pool.Exec(context.Background(), `UPDATE "User" SET role='admin' WHERE email='root@example.com'`); err != nil {
		t.Fatal(err)
	}
	me := e.expect(e.do("GET", "/api/v1/auth/me", root.access, nil), 200)
	if me.Body["role"] != "admin" {
		t.Fatalf("promotion not applied: %s", me.Raw)
	}
	// Non-admins can't even see that the admin API exists.
	e.expect(e.do("GET", "/api/v1/admin/stats", u.access, nil), 404)
	e.expect(e.do("GET", "/api/v1/admin/stats", "", nil), 404)

	st := e.expect(e.do("GET", "/api/v1/admin/stats", root.access, nil), 200)
	if st.Body["users"].(map[string]any)["total"].(float64) != 2 || len(st.Body["signups30d"].([]any)) != 30 {
		t.Fatalf("stats: %s", st.Raw)
	}
	e.expect(e.do("GET", "/api/v1/admin/system", root.access, nil), 200)
	list := e.expect(e.do("GET", "/api/v1/admin/users?q=user@", root.access, nil), 200)
	if list.Body["total"].(float64) != 1 {
		t.Fatalf("user search: %s", list.Raw)
	}
	e.expect(e.do("GET", "/api/v1/admin/users/"+u.id, root.access, nil), 200)

	// Guards.
	e.expect(e.do("PATCH", "/api/v1/admin/users/"+root.id, root.access, map[string]any{"role": "user"}), 400)
	e.expect(e.do("DELETE", "/api/v1/admin/users/"+root.id, root.access, map[string]any{"confirmEmail": "root@example.com"}), 400)

	// Suspend: live session dies, login refused, public links vanish.
	e.expect(e.do("POST", "/api/v1/share", u.access, map[string]any{"slug": "users-list"}), 201)
	e.expect(e.do("PATCH", "/api/v1/admin/users/"+u.id, root.access, map[string]any{"disabled": true}), 200)
	e.expect(e.do("GET", "/api/v1/auth/me", u.access, nil), 401)
	e.expect(e.login("user@example.com", "password1"), 403)
	e.expect(e.do("GET", "/api/v1/public/watchlist/users-list", "", nil), 404)
	e.expect(e.do("PATCH", "/api/v1/admin/users/"+u.id, root.access, map[string]any{"disabled": false}), 200)
	l := e.expect(e.login("user@example.com", "password1"), 200)

	// Promote, then the promoted admin can demote the original — but not
	// the last one standing.
	e.expect(e.do("PATCH", "/api/v1/admin/users/"+u.id, root.access, map[string]any{"role": "admin"}), 200)
	e.expect(e.do("PATCH", "/api/v1/admin/users/"+root.id, l.Body["access_token"].(string), map[string]any{"role": "user"}), 200)
	e.expect(e.do("GET", "/api/v1/admin/stats", root.access, nil), 404)

	links := e.expect(e.do("GET", "/api/v1/admin/share-links", l.Body["access_token"].(string), nil), 200)
	linkID := links.Body["links"].([]any)[0].(map[string]any)["id"].(string)
	e.expect(e.do("DELETE", "/api/v1/admin/share-links/"+linkID, l.Body["access_token"].(string), nil), 200)

	e.expect(e.do("DELETE", "/api/v1/admin/users/"+root.id, l.Body["access_token"].(string), map[string]any{"confirmEmail": "wrong@example.com"}), 400)
	e.expect(e.do("DELETE", "/api/v1/admin/users/"+root.id, l.Body["access_token"].(string), map[string]any{"confirmEmail": "ROOT@example.com"}), 200)

	log := e.expect(e.do("GET", "/api/v1/admin/audit-log", l.Body["access_token"].(string), nil), 200)
	if log.Body["total"].(float64) < 6 {
		t.Fatalf("audit log incomplete: %s", log.Raw)
	}
	e.expect(e.do("POST", "/api/v1/admin/cache/flush", l.Body["access_token"].(string), map[string]any{"scope": "catalogue"}), 200)
}

func TestRateLimitUsesRedis(t *testing.T) {
	e := setup(t, func(c *config.Config) { c.DisableRateLimiting = false })
	for i := 0; i < 5; i++ {
		e.expect(e.login("x@example.com", "password1"), 400)
	}
	// The limit counts per clock minute, and a slow run (-race) can cross into the next one,
	// which starts the count again. One crossing at most: blocked within another five.
	r := e.login("x@example.com", "password1")
	for i := 0; i < 5 && r.Code != 429; i++ {
		r = e.login("x@example.com", "password1")
	}
	e.expect(r, 429)
	if r.Hdr.Get("Retry-After") == "" {
		t.Fatal("missing Retry-After")
	}
}

func TestCatalogueWithoutKey(t *testing.T) {
	e := setup(t)
	r := e.expect(e.do("GET", "/api/v1/media/search?query=dune", "", nil), 503)
	if !strings.Contains(string(r.Raw), "tmdb_credentials_required") {
		t.Fatalf("unexpected: %s", r.Raw)
	}
	e.expect(e.do("GET", "/api/v1/media/search?query=dune&type=book", "", nil), 422)
	e.expect(e.do("GET", "/health/ready", "", nil), 200)
}

func TestUploadValidation(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	send := func(ct string, data []byte) resp {
		var buf bytes.Buffer
		mw := multipart.NewWriter(&buf)
		h := textproto.MIMEHeader{}
		h.Set("Content-Disposition", `form-data; name="file"; filename="evil.html"`)
		h.Set("Content-Type", ct)
		pw, _ := mw.CreatePart(h)
		pw.Write(data)
		mw.Close()
		req, _ := http.NewRequest("POST", e.ts.URL+"/api/v1/upload", &buf)
		req.Header.Set("Content-Type", mw.FormDataContentType())
		req.Header.Set("Authorization", "Bearer "+s.access)
		res, err := http.DefaultClient.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		defer res.Body.Close()
		raw, _ := io.ReadAll(res.Body)
		out := resp{Code: res.StatusCode, Raw: raw}
		json.Unmarshal(raw, &out.Body)
		return out
	}
	e.expect(send("text/html", []byte("<html>")), 400)
	e.expect(send("image/png", []byte("<html>")), 400)
	ok := e.expect(send("image/gif", append([]byte("GIF89a"), []byte("<script>")...)), 200)
	u := ok.Body["imageUrl"].(string)
	if !strings.HasSuffix(u, ".gif") {
		t.Fatalf("extension not derived from bytes: %s", u)
	}
	got, err := http.Get(e.ts.URL + u)
	if err != nil || got.StatusCode != 200 || got.Header.Get("Content-Type") != "image/gif" {
		t.Fatalf("serving upload: %v %v", err, got)
	}
}
