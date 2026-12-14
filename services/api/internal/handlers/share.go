package handlers

import (
	"net/http"
	"strings"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"

	"github.com/themetamorphosis/lumiere/services/api/internal/db"
	"github.com/themetamorphosis/lumiere/services/api/internal/httpx"
	"github.com/themetamorphosis/lumiere/services/api/internal/models"
	"github.com/themetamorphosis/lumiere/services/api/internal/validate"
)

// Each link is an anonymous read path into a library; keep the surface bounded.
const maxShareLinks = 20

// GET /share
func (s *Server) listShareLinks(w http.ResponseWriter, r *http.Request) {
	rows, err := s.DB.Query(r.Context(), `SELECT `+models.ShareLinkColumns+` FROM "ShareLink"
		WHERE "userId"=$1 ORDER BY "createdAt" DESC`, currentUser(r).ID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	defer rows.Close()
	links := []*models.ShareLink{}
	for rows.Next() {
		l, err := models.ScanShareLink(rows)
		if err != nil {
			s.internal(w, r, err)
			return
		}
		links = append(links, l)
	}
	httpx.JSON(w, 200, map[string]any{"links": links})
}

// shareFields validates the shared fields of a create/update body. For a
// create, absent filters default to "no filter".
func shareFields(p httpx.Patch, v *httpx.Validation, l *models.ShareLink, requireSlug bool) {
	if p.Has("slug") || requireSlug {
		var slug *string
		if _, err := p.Get("slug", &slug); err != nil || (slug == nil && requireSlug) {
			v.Add("slug", "Field required")
		} else if slug != nil {
			if s, err := validate.Slug(*slug); err != nil {
				v.Add("slug", err.Error())
			} else {
				l.Slug = s
			}
		}
	}
	if p.Has("label") {
		var label *string
		if _, err := p.Get("label", &label); err != nil {
			v.Add("label", "Input should be a valid string")
		} else if label != nil && len([]rune(*label)) > 80 {
			v.Add("label", "String should have at most 80 characters")
		} else {
			l.Label = label
		}
	}
	list := func(field string, allowed map[string]bool, dst *[]string) {
		if !p.Has(field) || p.IsNull(field) {
			return
		}
		var xs []string
		if _, err := p.Get(field, &xs); err != nil || !validate.AllIn(xs, allowed) {
			v.Add(field, "Input contains an unknown value")
			return
		}
		*dst = validate.Dedupe(xs)
	}
	list("statuses", validate.Statuses, &l.Statuses)
	list("mediaTypes", validate.MediaTypes, &l.MediaTypes)
	if p.Has("favoritesOnly") && !p.IsNull("favoritesOnly") {
		var b bool
		if _, err := p.Get("favoritesOnly", &b); err != nil {
			v.Add("favoritesOnly", "Input should be a valid boolean")
		} else {
			l.FavoritesOnly = b
		}
	}
}

// POST /share
func (s *Server) createShareLink(w http.ResponseWriter, r *http.Request) {
	var p httpx.Patch
	if !httpx.Decode(w, r, &p) {
		return
	}
	u := currentUser(r)
	l := &models.ShareLink{ID: uuid.NewString(), UserID: u.ID, Statuses: []string{}, MediaTypes: []string{}}
	v := &httpx.Validation{}
	shareFields(p, v, l, true)
	if !v.OK() {
		v.Write(w)
		return
	}
	var count int
	if err := s.DB.QueryRow(r.Context(), `SELECT count(*) FROM "ShareLink" WHERE "userId"=$1`, u.ID).Scan(&count); err != nil {
		s.internal(w, r, err)
		return
	}
	if count >= maxShareLinks {
		httpx.Error(w, 400, "You can have at most "+itoa(maxShareLinks)+" share links. Revoke one first.")
		return
	}
	created, err := models.ScanShareLink(s.DB.QueryRow(r.Context(), `INSERT INTO "ShareLink"
		(id, "userId", slug, label, statuses, "mediaTypes", "favoritesOnly") VALUES ($1,$2,$3,$4,$5,$6,$7)
		RETURNING `+models.ShareLinkColumns, l.ID, l.UserID, l.Slug, l.Label, l.Statuses, l.MediaTypes, l.FavoritesOnly))
	if db.IsUniqueViolation(err) {
		// Slugs are global; the unique index is the arbiter.
		httpx.Error(w, 409, "That handle is already taken")
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 201, created)
}

func (s *Server) ownedLink(r *http.Request) (*models.ShareLink, error) {
	return models.ScanShareLink(s.DB.QueryRow(r.Context(), `SELECT `+models.ShareLinkColumns+`
		FROM "ShareLink" WHERE id=$1 AND "userId"=$2`, chi.URLParam(r, "id"), currentUser(r).ID))
}

// PATCH /share/{id} — a rename must not clear filters.
func (s *Server) updateShareLink(w http.ResponseWriter, r *http.Request) {
	var p httpx.Patch
	if !httpx.Decode(w, r, &p) {
		return
	}
	l, err := s.ownedLink(r)
	if db.IsNoRows(err) {
		// 404 rather than 403: confirming the id exists would leak it.
		httpx.Error(w, 404, "Share link not found")
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	v := &httpx.Validation{}
	shareFields(p, v, l, false)
	if !v.OK() {
		v.Write(w)
		return
	}
	updated, err := models.ScanShareLink(s.DB.QueryRow(r.Context(), `UPDATE "ShareLink" SET slug=$2, label=$3,
		statuses=$4, "mediaTypes"=$5, "favoritesOnly"=$6, "updatedAt"=now() WHERE id=$1 RETURNING `+models.ShareLinkColumns,
		l.ID, l.Slug, l.Label, l.Statuses, l.MediaTypes, l.FavoritesOnly))
	if db.IsUniqueViolation(err) {
		httpx.Error(w, 409, "That handle is already taken")
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, updated)
}

// DELETE /share/{id} — deleting is the only revocation mechanism.
func (s *Server) deleteShareLink(w http.ResponseWriter, r *http.Request) {
	tag, err := s.DB.Exec(r.Context(), `DELETE FROM "ShareLink" WHERE id=$1 AND "userId"=$2`,
		chi.URLParam(r, "id"), currentUser(r).ID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if tag.RowsAffected() == 0 {
		httpx.Error(w, 404, "Share link not found")
		return
	}
	httpx.JSON(w, 200, map[string]bool{"ok": true})
}

// GET /public/watchlist/{slug} — anonymous. Built from PublicWatchlistItem,
// which has no notes or userId.
func (s *Server) publicWatchlist(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	limit := queryInt(r, v, "limit", 100, 1, 200)
	offset := queryInt(r, v, "offset", 0, 0, -1)
	if !v.OK() {
		v.Write(w)
		return
	}
	var ownerName, ownerImage *string
	l := &models.ShareLink{}
	err := s.DB.QueryRow(r.Context(), `SELECT l.id, l."userId", l.slug, l.label, COALESCE(l.statuses,'{}'),
		COALESCE(l."mediaTypes",'{}'), COALESCE(l."favoritesOnly",false), l."createdAt", l."updatedAt", u.name, u.image
		FROM "ShareLink" l JOIN "User" u ON u.id = l."userId"
		WHERE l.slug=$1 AND u."disabledAt" IS NULL`, validate.NormalizeSlug(chi.URLParam(r, "slug"))).
		Scan(&l.ID, &l.UserID, &l.Slug, &l.Label, &l.Statuses, &l.MediaTypes, &l.FavoritesOnly, &l.CreatedAt, &l.UpdatedAt, &ownerName, &ownerImage)
	if db.IsNoRows(err) {
		// Revoked and never-existed are the same answer on purpose.
		httpx.Error(w, 404, "This share link is not available")
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	where := []string{`"userId"=$1`}
	args := []any{l.UserID}
	// An empty filter means "everything on this dimension", never IN ().
	if len(l.Statuses) > 0 {
		args = append(args, l.Statuses)
		where = append(where, `status = ANY($`+itoa(len(args))+`)`)
	}
	if len(l.MediaTypes) > 0 {
		args = append(args, l.MediaTypes)
		where = append(where, `"mediaType" = ANY($`+itoa(len(args))+`)`)
	}
	if l.FavoritesOnly {
		where = append(where, `favorite IS TRUE`)
	}
	cond := strings.Join(where, " AND ")
	var total int
	if err := s.DB.QueryRow(r.Context(), `SELECT count(*) FROM "WatchlistItem" WHERE `+cond, args...).Scan(&total); err != nil {
		s.internal(w, r, err)
		return
	}
	args = append(args, offset, limit)
	rows, err := s.DB.Query(r.Context(), `SELECT `+models.WatchlistColumns+` FROM "WatchlistItem" WHERE `+cond+
		` ORDER BY "updatedAt" DESC, id OFFSET $`+itoa(len(args)-1)+` LIMIT $`+itoa(len(args)), args...)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	defer rows.Close()
	items := []models.PublicWatchlistItem{}
	found := []*models.WatchlistItem{}
	for rows.Next() {
		it, err := models.ScanWatchlistItem(rows)
		if err != nil {
			s.internal(w, r, err)
			return
		}
		found = append(found, it)
	}
	ticks, err := ticksWhere(r.Context(), s.DB, `i."userId" = $1`, l.UserID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	for _, it := range found {
		if watched := ticks[it.ID]; watched != nil {
			it.Episodes = watched
		}
		items = append(items, it.Public())
	}
	w.Header().Set("Cache-Control", "private, max-age=30")
	httpx.JSON(w, 200, map[string]any{
		"slug": l.Slug, "label": l.Label,
		"owner":   map[string]any{"name": ownerName, "image": ownerImage},
		"filters": map[string]any{"statuses": l.Statuses, "mediaTypes": l.MediaTypes, "favoritesOnly": l.FavoritesOnly},
		"items":   items, "total": total, "limit": limit, "offset": offset, "has_more": offset+limit < total,
	})
}
