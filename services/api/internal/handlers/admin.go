package handlers

import (
	"context"
	"encoding/json"
	"net/http"
	"os"
	"runtime"
	"strings"
	"time"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"github.com/themetamorphosis/lumiere/services/api/internal/db"
	"github.com/themetamorphosis/lumiere/services/api/internal/httpx"
	"github.com/themetamorphosis/lumiere/services/api/internal/media"
	"github.com/themetamorphosis/lumiere/services/api/internal/models"
	"github.com/themetamorphosis/lumiere/services/api/internal/validate"
)

const statsKey = "admin:stats"

// audit records an admin action inside the caller's transaction, so the log
// can never disagree with what actually happened.
func audit(ctx context.Context, tx pgx.Tx, actor *models.User, action, targetType, targetID string, details map[string]any) error {
	if details == nil {
		details = map[string]any{}
	}
	b, _ := json.Marshal(details)
	_, err := tx.Exec(ctx, `INSERT INTO "AdminAuditLog" (id, "actorId", "actorEmail", action, "targetType", "targetId", details)
		VALUES ($1,$2,$3,$4,$5,$6,$7)`, uuid.NewString(), actor.ID, actor.Email, action, targetType, targetID, b)
	return err
}

type countRow struct {
	Key   string `json:"key"`
	Count int    `json:"count"`
}

type dayRow struct {
	Day   string `json:"day"`
	Count int    `json:"count"`
}

type adminStats struct {
	Users struct {
		Total      int `json:"total"`
		Admins     int `json:"admins"`
		Suspended  int `json:"suspended"`
		New7d      int `json:"new7d"`
		New30d     int `json:"new30d"`
		Active7d   int `json:"active7d"`
		WithHandle int `json:"withHandle"`
	} `json:"users"`
	Items struct {
		Total       int        `json:"total"`
		ByMediaType []countRow `json:"byMediaType"`
		ByStatus    []countRow `json:"byStatus"`
		New7d       int        `json:"new7d"`
	} `json:"items"`
	Social struct {
		Friendships     int `json:"friendships"`
		PendingRequests int `json:"pendingRequests"`
		Messages        int `json:"messages"`
		Messages7d      int `json:"messages7d"`
	} `json:"social"`
	ShareLinks  int        `json:"shareLinks"`
	MediaCache  int        `json:"mediaCache"`
	Signups30d  []dayRow   `json:"signups30d"`
	Items30d    []dayRow   `json:"items30d"`
	TopGenres   []countRow `json:"topGenres"`
	GeneratedAt time.Time  `json:"generatedAt"`
}

func (s *Server) computeStats(ctx context.Context) (*adminStats, error) {
	st := &adminStats{GeneratedAt: time.Now().UTC()}
	err := s.DB.QueryRow(ctx, `SELECT
		count(*),
		count(*) FILTER (WHERE role='admin'),
		count(*) FILTER (WHERE "disabledAt" IS NOT NULL),
		count(*) FILTER (WHERE "createdAt" > now() - interval '7 days'),
		count(*) FILTER (WHERE "createdAt" > now() - interval '30 days'),
		count(*) FILTER (WHERE "lastLoginAt" > now() - interval '7 days'),
		count(*) FILTER (WHERE handle IS NOT NULL)
		FROM "User"`).Scan(&st.Users.Total, &st.Users.Admins, &st.Users.Suspended, &st.Users.New7d,
		&st.Users.New30d, &st.Users.Active7d, &st.Users.WithHandle)
	if err != nil {
		return nil, err
	}
	err = s.DB.QueryRow(ctx, `SELECT
		(SELECT count(*) FROM "WatchlistItem"),
		(SELECT count(*) FROM "WatchlistItem" WHERE "createdAt" > now() - interval '7 days'),
		(SELECT count(*) FROM "Friendship" WHERE status='accepted'),
		(SELECT count(*) FROM "Friendship" WHERE status='pending'),
		(SELECT count(*) FROM "Message"),
		(SELECT count(*) FROM "Message" WHERE "createdAt" > now() - interval '7 days'),
		(SELECT count(*) FROM "ShareLink"),
		(SELECT count(*) FROM "MediaCache")`).Scan(&st.Items.Total, &st.Items.New7d, &st.Social.Friendships,
		&st.Social.PendingRequests, &st.Social.Messages, &st.Social.Messages7d, &st.ShareLinks, &st.MediaCache)
	if err != nil {
		return nil, err
	}
	groups := func(q string) ([]countRow, error) {
		rows, err := s.DB.Query(ctx, q)
		if err != nil {
			return nil, err
		}
		defer rows.Close()
		out := []countRow{}
		for rows.Next() {
			var c countRow
			if err := rows.Scan(&c.Key, &c.Count); err != nil {
				return nil, err
			}
			out = append(out, c)
		}
		return out, rows.Err()
	}
	if st.Items.ByMediaType, err = groups(`SELECT "mediaType", count(*) FROM "WatchlistItem" GROUP BY 1 ORDER BY 2 DESC`); err != nil {
		return nil, err
	}
	if st.Items.ByStatus, err = groups(`SELECT status, count(*) FROM "WatchlistItem" GROUP BY 1 ORDER BY 2 DESC`); err != nil {
		return nil, err
	}
	if st.TopGenres, err = groups(`SELECT g, count(*) FROM "WatchlistItem", unnest(genres) g GROUP BY 1 ORDER BY 2 DESC LIMIT 10`); err != nil {
		return nil, err
	}
	series := func(table string) ([]dayRow, error) {
		rows, err := s.DB.Query(ctx, `SELECT to_char(d, 'YYYY-MM-DD'),
			(SELECT count(*) FROM "`+table+`" t WHERE t."createdAt" >= d AND t."createdAt" < d + interval '1 day')
			FROM generate_series(date_trunc('day', now()) - interval '29 days', date_trunc('day', now()), interval '1 day') d
			ORDER BY d`)
		if err != nil {
			return nil, err
		}
		defer rows.Close()
		out := []dayRow{}
		for rows.Next() {
			var d dayRow
			if err := rows.Scan(&d.Day, &d.Count); err != nil {
				return nil, err
			}
			out = append(out, d)
		}
		return out, rows.Err()
	}
	if st.Signups30d, err = series("User"); err != nil {
		return nil, err
	}
	if st.Items30d, err = series("WatchlistItem"); err != nil {
		return nil, err
	}
	return st, nil
}

// GET /admin/stats — cached 30s in Redis; ?fresh=true bypasses.
func (s *Server) adminStats(w http.ResponseWriter, r *http.Request) {
	var st adminStats
	if r.URL.Query().Get("fresh") != "true" && s.Cache.GetJSON(r.Context(), statsKey, &st) {
		httpx.JSON(w, 200, st)
		return
	}
	fresh, err := s.computeStats(r.Context())
	if err != nil {
		s.internal(w, r, err)
		return
	}
	s.Cache.SetJSON(r.Context(), statsKey, fresh, 30*time.Second)
	httpx.JSON(w, 200, fresh)
}

// GET /admin/system
func (s *Server) adminSystem(w http.ResponseWriter, r *http.Request) {
	dbOK, redisOK := s.checks(r.Context())
	ps := s.DB.Stat()
	var pgVersion, dbSize string
	_ = s.DB.QueryRow(r.Context(), `SELECT current_setting('server_version'), pg_size_pretty(pg_database_size(current_database()))`).Scan(&pgVersion, &dbSize)
	var migrations []string
	if rows, err := s.DB.Query(r.Context(), `SELECT version FROM schema_migrations ORDER BY version`); err == nil {
		for rows.Next() {
			var v string
			if rows.Scan(&v) == nil {
				migrations = append(migrations, v)
			}
		}
		rows.Close()
	}
	var ms runtime.MemStats
	runtime.ReadMemStats(&ms)
	httpx.JSON(w, 200, map[string]any{
		"version": Version, "environment": s.Cfg.Environment, "goVersion": runtime.Version(),
		"startedAt": s.Started.UTC(), "uptimeSeconds": int(time.Since(s.Started).Seconds()),
		"goroutines": runtime.NumGoroutine(), "memoryMB": ms.Alloc / (1 << 20),
		"queue":     map[string]int{"pending": len(s.jobs), "capacity": cap(s.jobs)},
		"catalogue": map[string]bool{"configured": s.Cfg.CatalogueConfigured()},
		"mail":      map[string]bool{"configured": s.Cfg.SMTPHost != "" && s.Cfg.SMTPFrom != ""},
		"database": map[string]any{"ok": dbOK, "version": pgVersion, "size": dbSize, "migrations": migrations,
			"pool": map[string]any{"total": ps.TotalConns(), "idle": ps.IdleConns(), "inUse": ps.AcquiredConns(), "max": ps.MaxConns()}},
		"redis": map[string]any{"ok": redisOK, "info": s.Cache.Info(r.Context())},
	})
}

type adminUser struct {
	models.User
	DisabledAt  *time.Time `json:"disabledAt"`
	LastLoginAt *time.Time `json:"lastLoginAt"`
	ItemCount   int        `json:"itemCount"`
}

const adminUserSelect = `SELECT ` + models.UserColumns + `,
	(SELECT count(*) FROM "WatchlistItem" w WHERE w."userId" = "User".id) FROM "User"`

func scanAdminUser(row pgx.Row) (*adminUser, error) {
	u := &adminUser{}
	err := row.Scan(&u.ID, &u.Email, &u.Name, &u.Image, &u.Handle, &u.Role, &u.EmailVerified,
		&u.CreatedAt, &u.UpdatedAt, &u.Password, &u.TokenFamily, &u.AuthVersion, &u.User.DisabledAt,
		&u.User.LastLoginAt, &u.ResetTokenExpiresAt, &u.ItemCount)
	if err != nil {
		return nil, err
	}
	u.DisabledAt, u.LastLoginAt = u.User.DisabledAt, u.User.LastLoginAt
	return u, nil
}

// GET /admin/users?q=&role=&status=active|suspended&sort=&limit=&offset=
func (s *Server) adminListUsers(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	limit := queryInt(r, v, "limit", 25, 1, 100)
	offset := queryInt(r, v, "offset", 0, 0, -1)
	role := r.URL.Query().Get("role")
	status := r.URL.Query().Get("status")
	sortBy := r.URL.Query().Get("sort")
	if role != "" && !oneOf(role, models.RoleUser, models.RoleAdmin) {
		v.AddQuery("role", "Input should be 'user' or 'admin'")
	}
	if status != "" && !oneOf(status, "active", "suspended") {
		v.AddQuery("status", "Input should be 'active' or 'suspended'")
	}
	orders := map[string]string{"": `"createdAt" DESC NULLS LAST`, "newest": `"createdAt" DESC NULLS LAST`,
		"oldest": `"createdAt" ASC NULLS LAST`, "email": `email ASC`, "lastLogin": `"lastLoginAt" DESC NULLS LAST`}
	order, ok := orders[sortBy]
	if !ok {
		v.AddQuery("sort", "Unknown sort")
	}
	if !v.OK() {
		v.Write(w)
		return
	}
	where, args := []string{"true"}, []any{}
	if q := strings.TrimSpace(r.URL.Query().Get("q")); q != "" {
		args = append(args, "%"+validate.EscapeLike(strings.ToLower(strings.TrimLeft(q, "@")))+"%")
		n := itoa(len(args))
		where = append(where, `(lower(email) LIKE $`+n+` ESCAPE '\' OR lower(COALESCE(name,'')) LIKE $`+n+` ESCAPE '\' OR COALESCE(handle,'') LIKE $`+n+` ESCAPE '\' OR id = $`+itoa(len(args)+1)+`)`)
		args = append(args, q)
	}
	if role != "" {
		args = append(args, role)
		where = append(where, `role=$`+itoa(len(args)))
	}
	switch status {
	case "active":
		where = append(where, `"disabledAt" IS NULL`)
	case "suspended":
		where = append(where, `"disabledAt" IS NOT NULL`)
	}
	cond := strings.Join(where, " AND ")
	var total int
	if err := s.DB.QueryRow(r.Context(), `SELECT count(*) FROM "User" WHERE `+cond, args...).Scan(&total); err != nil {
		s.internal(w, r, err)
		return
	}
	args = append(args, limit, offset)
	rows, err := s.DB.Query(r.Context(), adminUserSelect+` WHERE `+cond+` ORDER BY `+order+`, id LIMIT $`+itoa(len(args)-1)+` OFFSET $`+itoa(len(args)), args...)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	defer rows.Close()
	users := []*adminUser{}
	for rows.Next() {
		u, err := scanAdminUser(rows)
		if err != nil {
			s.internal(w, r, err)
			return
		}
		users = append(users, u)
	}
	httpx.JSON(w, 200, map[string]any{"users": users, "total": total, "limit": limit, "offset": offset, "has_more": offset+limit < total})
}

// GET /admin/users/{id}
func (s *Server) adminGetUser(w http.ResponseWriter, r *http.Request) {
	id := chi.URLParam(r, "id")
	u, err := scanAdminUser(s.DB.QueryRow(r.Context(), adminUserSelect+` WHERE id=$1`, id))
	if db.IsNoRows(err) {
		httpx.Error(w, 404, "User not found")
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	counts := map[string]int{}
	var items, favorites, friends, pending, sent, received, links int
	err = s.DB.QueryRow(r.Context(), `SELECT
		(SELECT count(*) FROM "WatchlistItem" WHERE "userId"=$1),
		(SELECT count(*) FROM "WatchlistItem" WHERE "userId"=$1 AND favorite),
		(SELECT count(*) FROM "Friendship" WHERE ("requesterId"=$1 OR "addresseeId"=$1) AND status='accepted'),
		(SELECT count(*) FROM "Friendship" WHERE ("requesterId"=$1 OR "addresseeId"=$1) AND status='pending'),
		(SELECT count(*) FROM "Message" WHERE "senderId"=$1),
		(SELECT count(*) FROM "Message" WHERE "recipientId"=$1),
		(SELECT count(*) FROM "ShareLink" WHERE "userId"=$1)`, id).
		Scan(&items, &favorites, &friends, &pending, &sent, &received, &links)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	counts["items"], counts["favorites"], counts["friends"], counts["pendingRequests"] = items, favorites, friends, pending
	counts["messagesSent"], counts["messagesReceived"], counts["shareLinks"] = sent, received, links

	byType := map[string]int{}
	if rows, err := s.DB.Query(r.Context(), `SELECT "mediaType", count(*) FROM "WatchlistItem" WHERE "userId"=$1 GROUP BY 1`, id); err == nil {
		for rows.Next() {
			var k string
			var n int
			if rows.Scan(&k, &n) == nil {
				byType[k] = n
			}
		}
		rows.Close()
	}
	linkRows, err := s.DB.Query(r.Context(), `SELECT `+models.ShareLinkColumns+` FROM "ShareLink" WHERE "userId"=$1 ORDER BY "createdAt" DESC`, id)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	shareLinks := []*models.ShareLink{}
	for linkRows.Next() {
		l, err := models.ScanShareLink(linkRows)
		if err == nil {
			shareLinks = append(shareLinks, l)
		}
	}
	linkRows.Close()
	recent := []*models.WatchlistItem{}
	if rows, err := s.DB.Query(r.Context(), `SELECT `+models.WatchlistColumns+` FROM "WatchlistItem" WHERE "userId"=$1 ORDER BY "updatedAt" DESC LIMIT 12`, id); err == nil {
		for rows.Next() {
			if it, err := models.ScanWatchlistItem(rows); err == nil {
				recent = append(recent, it)
			}
		}
		rows.Close()
	}
	httpx.JSON(w, 200, map[string]any{"user": u, "counts": counts, "itemsByMediaType": byType,
		"shareLinks": shareLinks, "recentItems": recent})
}

func (s *Server) loadTarget(w http.ResponseWriter, r *http.Request) (*models.User, bool) {
	target, err := s.userByID(r.Context(), chi.URLParam(r, "id"))
	if db.IsNoRows(err) {
		httpx.Error(w, 404, "User not found")
		return nil, false
	}
	if err != nil {
		s.internal(w, r, err)
		return nil, false
	}
	return target, true
}

// otherAdmins counts admins other than id, locking them so two admins can't
// demote each other simultaneously and leave none.
func otherAdmins(ctx context.Context, tx pgx.Tx, id string) (int, error) {
	rows, err := tx.Query(ctx, `SELECT id FROM "User" WHERE role='admin' AND "disabledAt" IS NULL AND id<>$1 FOR UPDATE`, id)
	if err != nil {
		return 0, err
	}
	defer rows.Close()
	n := 0
	for rows.Next() {
		n++
	}
	return n, rows.Err()
}

// PATCH /admin/users/{id} {role?, disabled?}
func (s *Server) adminUpdateUser(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Role     *string `json:"role"`
		Disabled *bool   `json:"disabled"`
	}
	if !httpx.Decode(w, r, &in) {
		return
	}
	if in.Role != nil && !oneOf(*in.Role, models.RoleUser, models.RoleAdmin) {
		httpx.Invalid(w, "role", "Input should be 'user' or 'admin'")
		return
	}
	if in.Role == nil && in.Disabled == nil {
		httpx.Invalid(w, "body", "Nothing to change")
		return
	}
	actor := currentUser(r)
	target, ok := s.loadTarget(w, r)
	if !ok {
		return
	}
	if target.ID == actor.ID {
		httpx.Error(w, 400, "You cannot change your own role or suspend yourself")
		return
	}
	err := pgx.BeginFunc(r.Context(), s.DB, func(tx pgx.Tx) error {
		losesAdmin := target.IsAdmin() && ((in.Role != nil && *in.Role != models.RoleAdmin) || (in.Disabled != nil && *in.Disabled))
		if losesAdmin {
			n, err := otherAdmins(r.Context(), tx, target.ID)
			if err != nil {
				return err
			}
			if n == 0 {
				return errStatus{400, "At least one active admin must remain"}
			}
		}
		if in.Role != nil && *in.Role != target.Role {
			if _, err := tx.Exec(r.Context(), `UPDATE "User" SET role=$2, "updatedAt"=now() WHERE id=$1`, target.ID, *in.Role); err != nil {
				return err
			}
			if err := audit(r.Context(), tx, actor, "user.role", "user", target.ID,
				map[string]any{"email": target.Email, "from": target.Role, "to": *in.Role}); err != nil {
				return err
			}
		}
		if in.Disabled != nil && *in.Disabled != target.IsDisabled() {
			if *in.Disabled {
				// Suspending also ends every live session immediately.
				_, err := tx.Exec(r.Context(), `UPDATE "User" SET "disabledAt"=now(), auth_version=$2, token_family=NULL,
					reset_token_digest=NULL, reset_token_expires_at=NULL, "updatedAt"=now() WHERE id=$1`, target.ID, uuid.NewString())
				if err != nil {
					return err
				}
			} else if _, err := tx.Exec(r.Context(), `UPDATE "User" SET "disabledAt"=NULL, "updatedAt"=now() WHERE id=$1`, target.ID); err != nil {
				return err
			}
			action := "user.restore"
			if *in.Disabled {
				action = "user.suspend"
			}
			if err := audit(r.Context(), tx, actor, action, "user", target.ID, map[string]any{"email": target.Email}); err != nil {
				return err
			}
		}
		return nil
	})
	if es, ok := err.(errStatus); ok {
		httpx.Error(w, es.code, es.msg)
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	s.Cache.Del(r.Context(), statsKey)
	u, err := scanAdminUser(s.DB.QueryRow(r.Context(), adminUserSelect+` WHERE id=$1`, target.ID))
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, u)
}

// POST /admin/users/{id}/revoke-sessions
func (s *Server) adminRevokeSessions(w http.ResponseWriter, r *http.Request) {
	actor := currentUser(r)
	target, ok := s.loadTarget(w, r)
	if !ok {
		return
	}
	err := pgx.BeginFunc(r.Context(), s.DB, func(tx pgx.Tx) error {
		if _, err := tx.Exec(r.Context(), `UPDATE "User" SET auth_version=$2, token_family=NULL WHERE id=$1`, target.ID, uuid.NewString()); err != nil {
			return err
		}
		return audit(r.Context(), tx, actor, "user.revoke_sessions", "user", target.ID, map[string]any{"email": target.Email})
	})
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, map[string]bool{"ok": true})
}

// DELETE /admin/users/{id} {confirmEmail} — cascades to everything they own.
func (s *Server) adminDeleteUser(w http.ResponseWriter, r *http.Request) {
	var in struct {
		ConfirmEmail string `json:"confirmEmail"`
	}
	if !httpx.Decode(w, r, &in) {
		return
	}
	actor := currentUser(r)
	target, ok := s.loadTarget(w, r)
	if !ok {
		return
	}
	if target.ID == actor.ID {
		httpx.Error(w, 400, "You cannot delete your own account from the admin panel")
		return
	}
	if !strings.EqualFold(strings.TrimSpace(in.ConfirmEmail), target.Email) {
		httpx.Error(w, 400, "Type the account's email address to confirm deletion")
		return
	}
	err := pgx.BeginFunc(r.Context(), s.DB, func(tx pgx.Tx) error {
		if target.IsAdmin() {
			n, err := otherAdmins(r.Context(), tx, target.ID)
			if err != nil {
				return err
			}
			if n == 0 {
				return errStatus{400, "At least one active admin must remain"}
			}
		}
		if err := audit(r.Context(), tx, actor, "user.delete", "user", target.ID,
			map[string]any{"email": target.Email, "handle": target.Handle}); err != nil {
			return err
		}
		_, err := tx.Exec(r.Context(), `DELETE FROM "User" WHERE id=$1`, target.ID)
		return err
	})
	if es, ok := err.(errStatus); ok {
		httpx.Error(w, es.code, es.msg)
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	s.Cache.Del(r.Context(), statsKey, unreadKey(target.ID))
	if p := s.localPathFor(target.Image, avatarsSubdir); p != "" {
		_ = os.Remove(p)
	}
	httpx.JSON(w, 200, map[string]bool{"ok": true})
}

// GET /admin/share-links?q=&limit=&offset=
func (s *Server) adminListShareLinks(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	limit := queryInt(r, v, "limit", 25, 1, 100)
	offset := queryInt(r, v, "offset", 0, 0, -1)
	if !v.OK() {
		v.Write(w)
		return
	}
	cond, args := "true", []any{}
	if q := strings.TrimSpace(r.URL.Query().Get("q")); q != "" {
		args = append(args, "%"+validate.EscapeLike(strings.ToLower(q))+"%")
		cond = `(l.slug LIKE $1 ESCAPE '\' OR lower(COALESCE(l.label,'')) LIKE $1 ESCAPE '\' OR lower(u.email) LIKE $1 ESCAPE '\')`
	}
	var total int
	if err := s.DB.QueryRow(r.Context(), `SELECT count(*) FROM "ShareLink" l JOIN "User" u ON u.id=l."userId" WHERE `+cond, args...).Scan(&total); err != nil {
		s.internal(w, r, err)
		return
	}
	args = append(args, limit, offset)
	rows, err := s.DB.Query(r.Context(), `SELECT l.id, l.slug, l.label, COALESCE(l.statuses,'{}'), COALESCE(l."mediaTypes",'{}'),
		COALESCE(l."favoritesOnly",false), l."createdAt", u.id, u.email, u.handle, u.name, u."disabledAt" IS NOT NULL
		FROM "ShareLink" l JOIN "User" u ON u.id=l."userId" WHERE `+cond+`
		ORDER BY l."createdAt" DESC, l.id LIMIT $`+itoa(len(args)-1)+` OFFSET $`+itoa(len(args)), args...)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	defer rows.Close()
	type owner struct {
		ID        string  `json:"id"`
		Email     string  `json:"email"`
		Handle    *string `json:"handle"`
		Name      *string `json:"name"`
		Suspended bool    `json:"suspended"`
	}
	type link struct {
		ID            string     `json:"id"`
		Slug          string     `json:"slug"`
		Label         *string    `json:"label"`
		Statuses      []string   `json:"statuses"`
		MediaTypes    []string   `json:"mediaTypes"`
		FavoritesOnly bool       `json:"favoritesOnly"`
		CreatedAt     *time.Time `json:"createdAt"`
		Owner         owner      `json:"owner"`
	}
	out := []link{}
	for rows.Next() {
		var l link
		if err := rows.Scan(&l.ID, &l.Slug, &l.Label, &l.Statuses, &l.MediaTypes, &l.FavoritesOnly, &l.CreatedAt,
			&l.Owner.ID, &l.Owner.Email, &l.Owner.Handle, &l.Owner.Name, &l.Owner.Suspended); err != nil {
			s.internal(w, r, err)
			return
		}
		out = append(out, l)
	}
	httpx.JSON(w, 200, map[string]any{"links": out, "total": total, "limit": limit, "offset": offset, "has_more": offset+limit < total})
}

// DELETE /admin/share-links/{id}
func (s *Server) adminDeleteShareLink(w http.ResponseWriter, r *http.Request) {
	actor := currentUser(r)
	id := chi.URLParam(r, "id")
	err := pgx.BeginFunc(r.Context(), s.DB, func(tx pgx.Tx) error {
		var slug, owner string
		err := tx.QueryRow(r.Context(), `DELETE FROM "ShareLink" WHERE id=$1 RETURNING slug, "userId"`, id).Scan(&slug, &owner)
		if db.IsNoRows(err) {
			return errStatus{404, "Share link not found"}
		}
		if err != nil {
			return err
		}
		return audit(r.Context(), tx, actor, "share_link.delete", "share_link", id, map[string]any{"slug": slug, "ownerId": owner})
	})
	if es, ok := err.(errStatus); ok {
		httpx.Error(w, es.code, es.msg)
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, map[string]bool{"ok": true})
}

// GET /admin/media-cache?q=&mediaType=&limit=&offset=
func (s *Server) adminListMediaCache(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	limit := queryInt(r, v, "limit", 25, 1, 100)
	offset := queryInt(r, v, "offset", 0, 0, -1)
	mt := r.URL.Query().Get("mediaType")
	if mt != "" && !validate.MediaTypes[mt] {
		v.AddQuery("mediaType", "Input should be 'movie', 'tv' or 'anime'")
	}
	if !v.OK() {
		v.Write(w)
		return
	}
	where, args := []string{"true"}, []any{}
	if q := strings.TrimSpace(r.URL.Query().Get("q")); q != "" {
		args = append(args, "%"+validate.EscapeLike(strings.ToLower(q))+"%")
		where = append(where, `lower(title) LIKE $`+itoa(len(args))+` ESCAPE '\'`)
	}
	if mt != "" {
		args = append(args, mt)
		where = append(where, `"mediaType"=$`+itoa(len(args)))
	}
	cond := strings.Join(where, " AND ")
	var total int
	if err := s.DB.QueryRow(r.Context(), `SELECT count(*) FROM "MediaCache" WHERE `+cond, args...).Scan(&total); err != nil {
		s.internal(w, r, err)
		return
	}
	args = append(args, limit, offset)
	rows, err := s.DB.Query(r.Context(), `SELECT `+models.MediaCacheColumns+` FROM "MediaCache" WHERE `+cond+
		` ORDER BY "updatedAt" DESC NULLS LAST, id LIMIT $`+itoa(len(args)-1)+` OFFSET $`+itoa(len(args)), args...)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	defer rows.Close()
	type entry struct {
		*models.MediaCache
		Fresh bool `json:"fresh"`
	}
	out := []entry{}
	for rows.Next() {
		m, err := models.ScanMediaCache(rows)
		if err != nil {
			s.internal(w, r, err)
			return
		}
		out = append(out, entry{m, media.FreshFor(m.UpdatedAt, m.MediaType)})
	}
	httpx.JSON(w, 200, map[string]any{"entries": out, "total": total, "limit": limit, "offset": offset, "has_more": offset+limit < total})
}

// DELETE /admin/media-cache/{id} — the next lookup refetches upstream.
func (s *Server) adminDeleteMediaCache(w http.ResponseWriter, r *http.Request) {
	actor := currentUser(r)
	id := chi.URLParam(r, "id")
	err := pgx.BeginFunc(r.Context(), s.DB, func(tx pgx.Tx) error {
		var title, mt string
		err := tx.QueryRow(r.Context(), `DELETE FROM "MediaCache" WHERE id=$1 RETURNING title, "mediaType"`, id).Scan(&title, &mt)
		if db.IsNoRows(err) {
			return errStatus{404, "Cache entry not found"}
		}
		if err != nil {
			return err
		}
		return audit(r.Context(), tx, actor, "media_cache.delete", "media_cache", id, map[string]any{"title": title, "mediaType": mt})
	})
	if es, ok := err.(errStatus); ok {
		httpx.Error(w, es.code, es.msg)
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, map[string]bool{"ok": true})
}

// POST /admin/cache/flush {scope: "catalogue"|"stats"|"all"}
func (s *Server) adminFlushCache(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Scope string `json:"scope"`
	}
	if !httpx.Decode(w, r, &in) {
		return
	}
	prefixes := map[string][]string{
		"catalogue": {"tmdb:"},
		"stats":     {"admin:"},
		"all":       {"tmdb:", "admin:", "unread:"},
	}[in.Scope]
	if prefixes == nil {
		httpx.Invalid(w, "scope", "Input should be 'catalogue', 'stats' or 'all'")
		return
	}
	deleted := 0
	for _, p := range prefixes {
		n, err := s.Cache.DeletePrefix(r.Context(), p)
		if err != nil {
			httpx.Error(w, 503, "Redis is unavailable")
			return
		}
		deleted += n
	}
	actor := currentUser(r)
	_ = pgx.BeginFunc(r.Context(), s.DB, func(tx pgx.Tx) error {
		return audit(r.Context(), tx, actor, "cache.flush", "cache", in.Scope, map[string]any{"deleted": deleted})
	})
	httpx.JSON(w, 200, map[string]any{"ok": true, "deleted": deleted})
}

// GET /admin/audit-log?limit=&offset=&targetId=&action=
func (s *Server) adminAuditLog(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	limit := queryInt(r, v, "limit", 50, 1, 200)
	offset := queryInt(r, v, "offset", 0, 0, -1)
	if !v.OK() {
		v.Write(w)
		return
	}
	where, args := []string{"true"}, []any{}
	if t := r.URL.Query().Get("targetId"); t != "" {
		args = append(args, t)
		where = append(where, `"targetId"=$`+itoa(len(args)))
	}
	if a := r.URL.Query().Get("action"); a != "" {
		args = append(args, a+"%")
		where = append(where, `action LIKE $`+itoa(len(args)))
	}
	cond := strings.Join(where, " AND ")
	var total int
	if err := s.DB.QueryRow(r.Context(), `SELECT count(*) FROM "AdminAuditLog" WHERE `+cond, args...).Scan(&total); err != nil {
		s.internal(w, r, err)
		return
	}
	args = append(args, limit, offset)
	rows, err := s.DB.Query(r.Context(), `SELECT id, "actorId", "actorEmail", action, "targetType", "targetId", details, "createdAt"
		FROM "AdminAuditLog" WHERE `+cond+` ORDER BY "createdAt" DESC, id LIMIT $`+itoa(len(args)-1)+` OFFSET $`+itoa(len(args)), args...)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	defer rows.Close()
	type entry struct {
		ID         string          `json:"id"`
		ActorID    *string         `json:"actorId"`
		ActorEmail string          `json:"actorEmail"`
		Action     string          `json:"action"`
		TargetType string          `json:"targetType"`
		TargetID   *string         `json:"targetId"`
		Details    json.RawMessage `json:"details"`
		CreatedAt  time.Time       `json:"createdAt"`
	}
	out := []entry{}
	for rows.Next() {
		var e entry
		if err := rows.Scan(&e.ID, &e.ActorID, &e.ActorEmail, &e.Action, &e.TargetType, &e.TargetID, &e.Details, &e.CreatedAt); err != nil {
			s.internal(w, r, err)
			return
		}
		out = append(out, e)
	}
	httpx.JSON(w, 200, map[string]any{"entries": out, "total": total, "limit": limit, "offset": offset, "has_more": offset+limit < total})
}
