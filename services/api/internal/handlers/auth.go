package handlers

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"log/slog"
	"net/http"
	"strings"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"github.com/themetamorphosis/lumiere/services/api/internal/auth"
	"github.com/themetamorphosis/lumiere/services/api/internal/db"
	"github.com/themetamorphosis/lumiere/services/api/internal/httpx"
	"github.com/themetamorphosis/lumiere/services/api/internal/mail"
	"github.com/themetamorphosis/lumiere/services/api/internal/models"
	"github.com/themetamorphosis/lumiere/services/api/internal/validate"
)

const (
	resetLifetime = 30 * time.Minute
	resetCooldown = time.Minute
	suspendedMsg  = "This account has been suspended."
)

func currentUser(r *http.Request) *models.User {
	u, _ := r.Context().Value(ctxUser).(*models.User)
	return u
}

func bearer(r *http.Request) string {
	if h := r.Header.Get("Authorization"); len(h) > 7 && strings.EqualFold(h[:7], "bearer ") {
		return strings.TrimSpace(h[7:])
	}
	if c, err := r.Cookie("auth_token"); err == nil {
		return c.Value
	}
	return ""
}

func unauthorized(w http.ResponseWriter) {
	w.Header().Set("WWW-Authenticate", "Bearer")
	httpx.Error(w, http.StatusUnauthorized, "Could not validate credentials")
}

func (s *Server) userByEmail(ctx context.Context, email string) (*models.User, error) {
	return models.ScanUser(s.DB.QueryRow(ctx, `SELECT `+models.UserColumns+` FROM "User" WHERE email=$1`, email))
}

func (s *Server) userByID(ctx context.Context, id string) (*models.User, error) {
	return models.ScanUser(s.DB.QueryRow(ctx, `SELECT `+models.UserColumns+` FROM "User" WHERE id=$1`, id))
}

// resolve validates an access token and loads its user. ok=false means 401;
// a suspended account is reported separately so callers can return 403.
func (s *Server) resolve(r *http.Request) (u *models.User, suspended bool) {
	token := bearer(r)
	if token == "" {
		return nil, false
	}
	claims, err := s.Tokens.Parse(token)
	if err != nil || claims.Type != auth.TypeAccess || claims.Subject == "" {
		return nil, false
	}
	u, err = s.userByEmail(r.Context(), claims.Subject)
	if err != nil || !sameVersion(claims.AuthVersion, u.AuthVersion) {
		return nil, false
	}
	if u.IsDisabled() {
		return nil, true
	}
	return u, false
}

func sameVersion(a, b *string) bool {
	if a == nil || b == nil {
		return a == nil && b == nil
	}
	return *a == *b
}

func (s *Server) authed(h http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		u, suspended := s.resolve(r)
		if suspended {
			httpx.Error(w, http.StatusForbidden, suspendedMsg)
			return
		}
		if u == nil {
			unauthorized(w)
			return
		}
		h(w, r.WithContext(context.WithValue(r.Context(), ctxUser, u)))
	}
}

// requireAdmin answers 404 to everyone else so the admin surface is not
// discoverable by probing.
func (s *Server) requireAdmin(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		u, _ := s.resolve(r)
		if u == nil || !u.IsAdmin() {
			httpx.Error(w, http.StatusNotFound, "Not Found")
			return
		}
		next.ServeHTTP(w, r.WithContext(context.WithValue(r.Context(), ctxUser, u)))
	})
}

// findEmailAccounts returns the exact match first plus at most one legacy
// case-variant, so ambiguous identities can be detected.
func (s *Server) findEmailAccounts(ctx context.Context, email string) ([]*models.User, error) {
	rows, err := s.DB.Query(ctx, `SELECT `+models.UserColumns+` FROM "User"
		WHERE lower(email) = lower($1) ORDER BY (email = $1) DESC LIMIT 2`, email)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []*models.User
	for rows.Next() {
		u, err := models.ScanUser(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, u)
	}
	return out, rows.Err()
}

func (s *Server) roleFor(email string) string {
	if s.Cfg.AdminEmails[strings.ToLower(email)] {
		return models.RoleAdmin
	}
	return models.RoleUser
}

// POST /auth/register[?create_session=true]
func (s *Server) register(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Email    *string `json:"email"`
		Password *string `json:"password"`
		Name     *string `json:"name"`
		Image    *string `json:"image"`
		Handle   *string `json:"handle"`
	}
	if !httpx.Decode(w, r, &in) {
		return
	}
	v := &httpx.Validation{}
	var email string
	if in.Email == nil {
		v.Add("email", "Field required")
	} else if e, err := validate.Email(*in.Email); err != nil {
		v.Add("email", err.Error())
	} else {
		email = strings.ToLower(e)
	}
	if in.Password == nil {
		v.Add("password", "Field required")
	} else if err := validate.Password(*in.Password); err != nil {
		v.Add("password", err.Error())
	}
	if in.Name != nil {
		if n := len([]rune(*in.Name)); n < 1 || n > 50 {
			v.Add("name", "Name must be between 1 and 50 characters")
		}
	}
	if !v.OK() {
		v.Write(w)
		return
	}
	const duplicate = "An account with this email already exists."
	if existing, err := s.findEmailAccounts(r.Context(), email); err != nil {
		s.internal(w, r, err)
		return
	} else if len(existing) > 0 {
		httpx.Error(w, 400, duplicate)
		return
	}
	hash, err := auth.HashPassword(*in.Password)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	createSession := r.URL.Query().Get("create_session") == "true"
	var family, version *string
	if createSession {
		f, av := uuid.NewString(), uuid.NewString()
		family, version = &f, &av
	}
	// A registration that opens a session counts as a sign-in.
	u, err := models.ScanUser(s.DB.QueryRow(r.Context(), `INSERT INTO "User"
		(id, email, password, name, image, role, token_family, auth_version, "lastLoginAt")
		VALUES ($1,$2,$3,$4,$5,$6,$7,$8, CASE WHEN $9::bool THEN now() END) RETURNING `+models.UserColumns,
		uuid.NewString(), email, hash, in.Name, in.Image, s.roleFor(email), family, version, createSession))
	if db.IsUniqueViolation(err) {
		httpx.Error(w, 400, duplicate)
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if !createSession {
		httpx.JSON(w, 200, u)
		return
	}
	pair, err := s.Tokens.Pair(u.Email, *family, version)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	w.Header().Set("Cache-Control", "no-store")
	httpx.JSON(w, 200, map[string]any{"user": u, "session": pair})
}

// POST /auth/login — OAuth2 password form (username, password).
func (s *Server) login(w http.ResponseWriter, r *http.Request) {
	r.Body = http.MaxBytesReader(w, r.Body, 64<<10)
	if err := r.ParseForm(); err != nil {
		httpx.Invalid(w, "body", "Invalid form body")
		return
	}
	username, password := r.PostForm.Get("username"), r.PostForm.Get("password")
	v := &httpx.Validation{}
	if !r.PostForm.Has("username") {
		v.Add("username", "Field required")
	}
	if !r.PostForm.Has("password") {
		v.Add("password", "Field required")
	}
	if !v.OK() {
		v.Write(w)
		return
	}

	// Per-account limit on top of the per-IP one: rotating source addresses
	// must not allow unlimited guesses against a single account.
	if !s.Cfg.DisableRateLimiting {
		if ok, retry := s.Cache.Allow(r.Context(), "login:account:"+strings.ToLower(strings.TrimSpace(username)), 20, 15*time.Minute); !ok {
			s.tooMany(w, retry)
			return
		}
	}

	var user *models.User
	if email, err := validate.Email(username); err == nil {
		accounts, err := s.findEmailAccounts(r.Context(), email)
		if err != nil {
			s.internal(w, r, err)
			return
		}
		if len(accounts) == 1 || (len(accounts) > 1 && accounts[0].Email == email) {
			user = accounts[0]
		}
	}
	// Always one comparison, so both paths cost the same.
	stored := auth.DummyHash
	if user != nil && user.Password != nil {
		stored = *user.Password
	}
	ok := auth.CheckPassword(password, stored)
	if user == nil || user.Password == nil || !ok {
		httpx.Error(w, 400, "Incorrect email or password")
		return
	}
	if user.IsDisabled() {
		httpx.Error(w, http.StatusForbidden, suspendedMsg)
		return
	}
	// Compare-and-swap on the hash we verified: if the password changed while
	// we checked it, the old credential can't mint a session.
	version, family := uuid.NewString(), uuid.NewString()
	tag, err := s.DB.Exec(r.Context(), `UPDATE "User" SET token_family=$1, auth_version=$2, "lastLoginAt"=now()
		WHERE id=$3 AND password=$4 AND "disabledAt" IS NULL`, family, version, user.ID, stored)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if tag.RowsAffected() == 0 {
		httpx.Error(w, 400, "Incorrect email or password")
		return
	}
	pair, err := s.Tokens.Pair(user.Email, family, &version)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, pair)
}

func (s *Server) refreshClaims(w http.ResponseWriter, token string) (*auth.Claims, bool) {
	c, err := s.Tokens.Parse(token)
	if err != nil {
		httpx.Error(w, 401, "Invalid or expired refresh token")
		return nil, false
	}
	if c.Type != auth.TypeRefresh || c.Subject == "" || c.Family == "" {
		httpx.Error(w, 401, "Invalid refresh token")
		return nil, false
	}
	return c, true
}

// POST /auth/refresh {refresh_token}
func (s *Server) refresh(w http.ResponseWriter, r *http.Request) {
	var body map[string]any
	if !httpx.Decode(w, r, &body) {
		return
	}
	token, _ := body["refresh_token"].(string)
	if token == "" {
		httpx.Error(w, 400, "refresh_token is required")
		return
	}
	c, ok := s.refreshClaims(w, token)
	if !ok {
		return
	}
	family := uuid.NewString()
	// Compare-and-swap so a concurrent request can't rotate the same
	// credential twice; a stale credential can't revoke its successor.
	tag, err := s.DB.Exec(r.Context(), `UPDATE "User" SET token_family=$1
		WHERE email=$2 AND token_family=$3 AND auth_version IS NOT DISTINCT FROM $4 AND "disabledAt" IS NULL`,
		family, c.Subject, c.Family, c.AuthVersion)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if tag.RowsAffected() == 0 {
		httpx.Error(w, 401, "Refresh token has been revoked")
		return
	}
	pair, err := s.Tokens.Pair(c.Subject, family, c.AuthVersion)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, pair)
}

// POST /auth/logout — revokes even when the access token has expired.
func (s *Server) logout(w http.ResponseWriter, r *http.Request) {
	u, _ := s.resolve(r)
	newVersion := uuid.NewString()
	if u != nil {
		_, err := s.DB.Exec(r.Context(), `UPDATE "User" SET token_family=NULL, auth_version=$1
			WHERE id=$2 AND auth_version IS NOT DISTINCT FROM $3`, newVersion, u.ID, u.AuthVersion)
		if err != nil {
			s.internal(w, r, err)
			return
		}
		httpx.JSON(w, 200, map[string]bool{"ok": true})
		return
	}
	var body struct {
		RefreshToken *string `json:"refresh_token"`
	}
	raw := http.MaxBytesReader(w, r.Body, 64<<10)
	r.Body = raw
	if err := decodeOptional(r, &body); err != nil || body.RefreshToken == nil {
		unauthorized(w)
		return
	}
	c, ok := s.refreshClaims(w, *body.RefreshToken)
	if !ok {
		return
	}
	var err error
	if c.AuthVersion == nil {
		_, err = s.DB.Exec(r.Context(), `UPDATE "User" SET token_family=NULL, auth_version=$1
			WHERE email=$2 AND auth_version IS NULL AND token_family=$3`, newVersion, c.Subject, c.Family)
	} else {
		_, err = s.DB.Exec(r.Context(), `UPDATE "User" SET token_family=NULL, auth_version=$1
			WHERE email=$2 AND auth_version=$3`, newVersion, c.Subject, *c.AuthVersion)
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, map[string]bool{"ok": true})
}

func randomToken() string {
	b := make([]byte, 32)
	_, _ = rand.Read(b)
	return base64.RawURLEncoding.EncodeToString(b) // 43 chars, like token_urlsafe(32)
}

func digest(token string) string {
	sum := sha256.Sum256([]byte(token))
	return hex.EncodeToString(sum[:])
}

// POST /auth/password-reset/request {email} — always 202 for unknown emails.
func (s *Server) requestPasswordReset(w http.ResponseWriter, r *http.Request) {
	if !mail.Enabled(s.Cfg) && s.SendMail == nil {
		httpx.Error(w, 503, "Password recovery is temporarily unavailable")
		return
	}
	var in struct {
		Email *string `json:"email"`
	}
	if !httpx.Decode(w, r, &in) {
		return
	}
	if in.Email == nil {
		httpx.Invalid(w, "email", "Field required")
		return
	}
	email, err := validate.Email(*in.Email)
	if err != nil {
		httpx.Invalid(w, "email", err.Error())
		return
	}
	accepted := map[string]bool{"ok": true}
	accounts, err := s.findEmailAccounts(r.Context(), email)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if len(accounts) != 1 {
		httpx.JSON(w, 202, accepted)
		return
	}
	token := randomToken()
	now := time.Now().UTC()
	var recipient string
	err = s.DB.QueryRow(r.Context(), `UPDATE "User" SET reset_token_digest=$1, reset_token_expires_at=$2
		WHERE id=$3 AND password IS NOT NULL AND "disabledAt" IS NULL
		  AND (reset_token_expires_at IS NULL OR reset_token_expires_at <= $4)
		RETURNING email`,
		digest(token), now.Add(resetLifetime), accounts[0].ID, now.Add(resetLifetime-resetCooldown)).Scan(&recipient)
	if err != nil && !db.IsNoRows(err) {
		s.internal(w, r, err)
		return
	}
	if recipient != "" {
		send := s.SendMail
		if send == nil {
			send = func(to, tok string) error { return mail.SendReset(s.Cfg, to, tok) }
		}
		s.Enqueue(func(context.Context) {
			if err := send(recipient, token); err != nil {
				slog.Error("password reset email delivery failed", "err", err)
			}
		})
	}
	httpx.JSON(w, 202, accepted)
}

// POST /auth/password-reset/confirm {token, password}
func (s *Server) confirmPasswordReset(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Token    *string `json:"token"`
		Password *string `json:"password"`
	}
	if !httpx.Decode(w, r, &in) {
		return
	}
	if in.Token == nil || in.Password == nil {
		v := &httpx.Validation{}
		if in.Token == nil {
			v.Add("token", "Field required")
		}
		if in.Password == nil {
			v.Add("password", "Field required")
		}
		v.Write(w)
		return
	}
	const invalidLink = "This reset link is invalid or expired. Request a new link."
	if len(*in.Token) != 43 {
		httpx.Error(w, 400, invalidLink)
		return
	}
	if len([]rune(*in.Password)) < 8 {
		httpx.Error(w, 422, "Password must be at least 8 characters.")
		return
	}
	if err := validate.Password(*in.Password); err != nil {
		httpx.Error(w, 422, err.Error())
		return
	}
	d := digest(*in.Token)
	hash, err := auth.HashPassword(*in.Password)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	// One conditional UPDATE: only a single consumer can use the token.
	tag, err := s.DB.Exec(r.Context(), `UPDATE "User" SET password=$1, auth_version=$2, token_family=NULL,
		reset_token_digest=NULL, reset_token_expires_at=NULL, "updatedAt"=now()
		WHERE reset_token_digest=$3 AND reset_token_expires_at > now()`, hash, uuid.NewString(), d)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if tag.RowsAffected() == 0 {
		httpx.Error(w, 400, invalidLink)
		return
	}
	httpx.JSON(w, 200, map[string]bool{"ok": true})
}

func (s *Server) me(w http.ResponseWriter, r *http.Request) {
	httpx.JSON(w, 200, currentUser(r))
}

// PATCH /auth/me {name?, image?, handle?, password?, current_password?}
func (s *Server) updateMe(w http.ResponseWriter, r *http.Request) {
	var p httpx.Patch
	if !httpx.Decode(w, r, &p) {
		return
	}
	u := currentUser(r)
	v := &httpx.Validation{}
	sets := []string{}
	args := []any{}
	add := func(col string, val any) {
		args = append(args, val)
		sets = append(sets, col+"=$"+itoa(len(args)))
	}

	var name, image, handle, password, currentPassword *string
	for field, dst := range map[string]**string{"name": &name, "image": &image, "handle": &handle,
		"password": &password, "current_password": &currentPassword} {
		if _, err := p.Get(field, dst); err != nil {
			v.Add(field, "Input should be a valid string")
		}
	}
	if p.Has("name") {
		if name != nil {
			if n := len([]rune(*name)); n < 1 || n > 50 {
				v.Add("name", "Name must be between 1 and 50 characters")
			}
		}
		add("name", name)
	}
	if p.Has("image") {
		add("image", image)
	}
	if p.Has("handle") {
		if handle != nil {
			h, err := validate.Handle(*handle)
			if err != nil {
				v.Add("handle", err.Error())
			} else {
				handle = &h
			}
		}
		add("handle", handle)
	}
	changingPassword := p.Has("password") && password != nil
	if changingPassword {
		if err := validate.Password(*password); err != nil {
			v.Add("password", err.Error())
		}
	}
	if !v.OK() {
		v.Write(w)
		return
	}

	err := pgx.BeginFunc(r.Context(), s.DB, func(tx pgx.Tx) error {
		if changingPassword {
			var stored *string
			var version *string
			err := tx.QueryRow(r.Context(), `SELECT password, auth_version FROM "User" WHERE id=$1 FOR UPDATE`, u.ID).Scan(&stored, &version)
			if err != nil || !sameVersion(version, u.AuthVersion) {
				return errStatus{401, "Session expired"}
			}
			if currentPassword == nil || *currentPassword == "" {
				return errStatus{400, "current_password is required to change your password"}
			}
			if stored == nil || !auth.CheckPassword(*currentPassword, *stored) {
				return errStatus{400, "Current password is incorrect"}
			}
			hash, err := auth.HashPassword(*password)
			if err != nil {
				return err
			}
			add("password", hash)
			// Every session issued before the change dies with it.
			add("auth_version", uuid.NewString())
			sets = append(sets, "token_family=NULL", "reset_token_digest=NULL", "reset_token_expires_at=NULL")
		}
		if len(sets) == 0 {
			return nil
		}
		sets = append(sets, `"updatedAt"=now()`)
		args = append(args, u.ID)
		_, err := tx.Exec(r.Context(), `UPDATE "User" SET `+strings.Join(sets, ", ")+` WHERE id=$`+itoa(len(args)), args...)
		return err
	})
	if db.IsUniqueViolation(err) {
		httpx.Error(w, 409, "That handle is already taken")
		return
	}
	if es, ok := err.(errStatus); ok {
		httpx.Error(w, es.code, es.msg)
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	fresh, err := s.userByID(r.Context(), u.ID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, fresh)
}
