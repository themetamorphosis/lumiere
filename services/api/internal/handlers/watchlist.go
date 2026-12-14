package handlers

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"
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

const (
	maxBatchSize = 100
	maxTmdbID    = 9007199254740991
)

type itemInput struct {
	Title       string   `json:"title"`
	MediaType   string   `json:"mediaType"`
	TmdbID      *int64   `json:"tmdbId"`
	Status      string   `json:"status"`
	Favorite    *bool    `json:"favorite"`
	Genres      []string `json:"genres"`
	Notes       *string  `json:"notes"`
	Description *string  `json:"description"`
	Year        *int     `json:"year"`
	EndYear     *int     `json:"endYear"`
	Running     *bool    `json:"running"`
	CoverURL    *string  `json:"coverUrl"`
	Runtime     *int     `json:"runtime"`
	TvmazeID    *int64   `json:"tvmazeId"`
	MalID       *int64   `json:"malId"`
	Seasons     []int    `json:"seasons"`
	WatchedAt   []int64  `json:"watchedAt"`
	// Ticks brought along by a library being moved, or a delete being undone.
	Episodes []models.Tick `json:"episodes"`
}

func (in *itemInput) validate(v *httpx.Validation, prefix string) {
	if n := len([]rune(in.Title)); n < 1 || n > 500 {
		v.Add(prefix+"title", "String should have between 1 and 500 characters")
	}
	if !validate.MediaTypes[in.MediaType] {
		v.Add(prefix+"mediaType", "Input should be 'movie', 'tv' or 'anime'")
	}
	if !validate.Statuses[in.Status] {
		v.Add(prefix+"status", "Input should be 'watched', 'pending' or 'wishlist'")
	}
	if in.TmdbID != nil && (*in.TmdbID <= 0 || *in.TmdbID > maxTmdbID) {
		v.Add(prefix+"tmdbId", "Input should be a positive catalogue id")
	}
	if in.Notes != nil && len([]rune(*in.Notes)) > 1000 {
		v.Add(prefix+"notes", "String should have at most 1000 characters")
	}
	if in.Description != nil && len([]rune(*in.Description)) > 2000 {
		v.Add(prefix+"description", "String should have at most 2000 characters")
	}
	if in.Genres == nil {
		in.Genres = []string{}
	}
	for field, id := range map[string]*int64{"tvmazeId": in.TvmazeID, "malId": in.MalID} {
		if id != nil && (*id <= 0 || *id > maxTmdbID) {
			v.Add(prefix+field, "Input should be a positive catalogue id")
		}
	}
	if in.Seasons == nil {
		in.Seasons = []int{}
	}
	if in.WatchedAt == nil {
		in.WatchedAt = []int64{}
	}
	validWatched(v, prefix, in.WatchedAt, in.Seasons, in.Episodes)
}

func metadataMissing(field string, it *models.WatchlistItem) bool {
	switch field {
	case "coverUrl":
		return it.CoverURL == nil || *it.CoverURL == ""
	case "genres":
		return len(it.Genres) == 0
	case "runtime":
		return it.Runtime == nil
	case "description":
		return it.Description == nil || *it.Description == ""
	}
	return false
}

var metadataFields = []string{"coverUrl", "genres", "runtime", "description"}

func anyMetadataMissing(it *models.WatchlistItem) bool {
	for _, f := range metadataFields {
		if metadataMissing(f, it) {
			return true
		}
	}
	return false
}

// fillFrom copies metadata into blank fields only.
func fillFrom(it *models.WatchlistItem, md media.Metadata) (changed bool) {
	if md.CoverURL != nil && metadataMissing("coverUrl", it) {
		it.CoverURL, changed = md.CoverURL, true
	}
	if len(md.Genres) > 0 && metadataMissing("genres", it) {
		it.Genres, changed = md.Genres, true
	}
	if md.Runtime != nil && metadataMissing("runtime", it) {
		it.Runtime, changed = md.Runtime, true
	}
	if md.Description != nil && *md.Description != "" && metadataMissing("description", it) {
		it.Description, changed = md.Description, true
	}
	return
}

func cachedMetadata(c *models.MediaCache) media.Metadata {
	if c == nil {
		return media.Metadata{}
	}
	return media.Metadata{CoverURL: c.CoverURL, Genres: c.Genres, Description: c.Description, Runtime: c.Runtime}
}

func (in *itemInput) toItem(userID string) *models.WatchlistItem {
	it := &models.WatchlistItem{
		ID: uuid.NewString(), UserID: userID, Title: in.Title, MediaType: in.MediaType, TmdbID: in.TmdbID,
		Status: in.Status, Genres: in.Genres, Notes: in.Notes, Description: in.Description,
		Year: in.Year, EndYear: in.EndYear, CoverURL: in.CoverURL, Runtime: in.Runtime,
		TvmazeID: in.TvmazeID, MalID: in.MalID, Seasons: in.Seasons, WatchedAt: in.WatchedAt,
	}
	if in.Favorite != nil {
		it.Favorite = *in.Favorite
	}
	if in.Running != nil {
		it.Running = *in.Running
	}
	return it
}

const insertItemSQL = `INSERT INTO "WatchlistItem" (id, "userId", title, "mediaType", "tmdbId", status, favorite,
	genres, notes, description, year, "endYear", running, "coverUrl", runtime, "tvmazeId", "malId", seasons, "watchedAt")
	VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$14,$15,$16,$17,$18,$19)`

func itemArgs(it *models.WatchlistItem) []any {
	return []any{it.ID, it.UserID, it.Title, it.MediaType, it.TmdbID, it.Status, it.Favorite, it.Genres,
		it.Notes, it.Description, it.Year, it.EndYear, it.Running, it.CoverURL, it.Runtime,
		it.TvmazeID, it.MalID, it.Seasons, it.WatchedAt}
}

// enrichLater fills missing metadata in the background, keeping it tied to
// the saved edition: a manual item renamed meanwhile is left alone.
func (s *Server) enrichLater(itemID, title, mediaType string, year *int, tmdbID *int64) {
	s.Enqueue(func(ctx context.Context) {
		var md media.Metadata
		if tmdbID != nil {
			var ok bool
			if md, ok = s.Media.CatalogueMetadata(ctx, *tmdbID, mediaType); !ok {
				return
			}
		} else {
			s.Media.Enrich(ctx, title, mediaType, year)
			md = cachedMetadata(s.Media.GetCached(ctx, title, mediaType, year))
		}
		// The row is read and written under one lock, so an edit made while the catalogue was
		// being asked is seen here rather than overwritten with the older values.
		enriched := false
		err := pgx.BeginFunc(ctx, s.DB, func(tx pgx.Tx) error {
			it, err := models.ScanWatchlistItem(tx.QueryRow(ctx, `SELECT `+models.WatchlistColumns+` FROM "WatchlistItem" WHERE id=$1 FOR UPDATE`, itemID))
			if err != nil {
				return err
			}
			if tmdbID == nil && (it.Title != title || !sameInt(it.Year, year)) {
				return nil
			}
			if !fillFrom(it, md) {
				return nil
			}
			enriched = true
			_, err = tx.Exec(ctx, `UPDATE "WatchlistItem" SET "coverUrl"=$2, genres=$3, runtime=$4, description=$5, "updatedAt"=now() WHERE id=$1`,
				it.ID, it.CoverURL, it.Genres, it.Runtime, it.Description)
			return err
		})
		if err != nil {
			if !db.IsNoRows(err) {
				slog.Warn("metadata enrichment failed", "item", itemID, "err", err)
			}
			return
		}
		if enriched {
			slog.Info("enriched watchlist item", "item", itemID)
		}
	})
}

func sameInt(a, b *int) bool {
	if a == nil || b == nil {
		return a == nil && b == nil
	}
	return *a == *b
}

// GET /watchlist?limit=100&offset=0 (limit=0 means all)
func (s *Server) listWatchlist(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	limit := queryInt(r, v, "limit", 100, 0, 500)
	offset := queryInt(r, v, "offset", 0, 0, -1)
	if !v.OK() {
		v.Write(w)
		return
	}
	u := currentUser(r)
	var total int
	if err := s.DB.QueryRow(r.Context(), `SELECT count(*) FROM "WatchlistItem" WHERE "userId"=$1`, u.ID).Scan(&total); err != nil {
		s.internal(w, r, err)
		return
	}
	q := `SELECT ` + models.WatchlistColumns + ` FROM "WatchlistItem" WHERE "userId"=$1
		ORDER BY "updatedAt" DESC, id OFFSET $2`
	args := []any{u.ID, offset}
	if limit > 0 {
		q += ` LIMIT $3`
		args = append(args, limit)
	}
	rows, err := s.DB.Query(r.Context(), q, args...)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	defer rows.Close()
	items := []*models.WatchlistItem{}
	for rows.Next() {
		it, err := models.ScanWatchlistItem(rows)
		if err != nil {
			s.internal(w, r, err)
			return
		}
		items = append(items, it)
	}
	ticks, err := ticksWhere(r.Context(), s.DB, `i."userId" = $1`, u.ID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	for _, it := range items {
		if found := ticks[it.ID]; found != nil {
			it.Episodes = found
		}
	}
	httpx.JSON(w, 200, map[string]any{"items": items, "total": total, "limit": limit, "offset": offset,
		"has_more": limit > 0 && offset+limit < total})
}

// POST /watchlist
func (s *Server) createWatchlistItem(w http.ResponseWriter, r *http.Request) {
	var in itemInput
	if !httpx.Decode(w, r, &in) {
		return
	}
	v := &httpx.Validation{}
	in.validate(v, "")
	if !v.OK() {
		v.Write(w)
		return
	}
	created, err := s.insertItem(r.Context(), currentUser(r).ID, &in)
	var es errStatus
	if errors.As(err, &es) {
		httpx.Error(w, es.code, es.msg)
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, created)
}

// insertItem stores a validated item for the user and queues enrichment. A
// duplicate comes back as an errStatus so callers can word it their own way.
func (s *Server) insertItem(ctx context.Context, userID string, in *itemInput) (*models.WatchlistItem, error) {
	it := in.toItem(userID)
	if in.TmdbID == nil {
		fillFrom(it, cachedMetadata(s.Media.GetCached(ctx, it.Title, it.MediaType, it.Year)))
	}
	created, err := models.ScanWatchlistItem(s.DB.QueryRow(ctx, insertItemSQL+` RETURNING `+models.WatchlistColumns, itemArgs(it)...))
	if db.IsUniqueViolation(err) {
		return nil, errStatus{400, "Item already exists in your watchlist"}
	}
	if err != nil {
		return nil, err
	}
	if err := saveTicks(ctx, s.DB, created.ID, in.Episodes); err != nil {
		return nil, err
	}
	if err := withTicks(ctx, s.DB, created); err != nil {
		return nil, err
	}
	if anyMetadataMissing(created) {
		s.enrichLater(created.ID, created.Title, created.MediaType, created.Year, created.TmdbID)
	}
	return created, nil
}

type identity struct {
	mediaType string
	tmdbID    int64
	title     string
	year      int
	hasYear   bool
	linked    bool
}

func identityOf(mediaType string, tmdbID *int64, title string, year *int) identity {
	if tmdbID != nil {
		return identity{mediaType: mediaType, tmdbID: *tmdbID, linked: true}
	}
	id := identity{mediaType: mediaType, title: strings.ToLower(title)}
	if year != nil {
		id.year, id.hasYear = *year, true
	}
	return id
}

// POST /watchlist/batch — returns "imported"/"duplicate" per submitted row.
func (s *Server) batchImport(w http.ResponseWriter, r *http.Request) {
	var raw []json.RawMessage
	if !httpx.Decode(w, r, &raw) {
		return
	}
	if len(raw) > maxBatchSize {
		httpx.Error(w, 413, "Batch size "+itoa(len(raw))+" exceeds maximum of "+itoa(maxBatchSize))
		return
	}
	items := make([]itemInput, len(raw))
	v := &httpx.Validation{}
	for i, rm := range raw {
		if err := json.Unmarshal(rm, &items[i]); err != nil {
			v.Add(itoa(i), "Invalid item")
			continue
		}
		items[i].validate(v, itoa(i)+".")
	}
	if !v.OK() {
		v.Write(w)
		return
	}
	u := currentUser(r)

	var linked []int64
	var manualTitles []string
	var cacheKeys []media.CacheKey
	for _, it := range items {
		if it.TmdbID != nil {
			linked = append(linked, *it.TmdbID)
		} else {
			manualTitles = append(manualTitles, strings.ToLower(it.Title))
			cacheKeys = append(cacheKeys, media.KeyOf(it.Title, it.MediaType, it.Year))
		}
	}
	rows, err := s.DB.Query(r.Context(), `SELECT lower(title), "mediaType", year, "tmdbId" FROM "WatchlistItem"
		WHERE "userId"=$1 AND ("tmdbId" = ANY($2) OR ("tmdbId" IS NULL AND lower(title) = ANY($3)))`,
		u.ID, linked, manualTitles)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	seen := map[identity]bool{}
	for rows.Next() {
		var title, mt string
		var year *int
		var tmdb *int64
		if err := rows.Scan(&title, &mt, &year, &tmdb); err != nil {
			rows.Close()
			s.internal(w, r, err)
			return
		}
		seen[identityOf(mt, tmdb, title, year)] = true
	}
	rows.Close()

	cache := s.Media.GetCachedBulk(r.Context(), cacheKeys)
	results := make([]string, len(items))
	pending := map[string]int{}
	var toInsert []*models.WatchlistItem
	for i := range items {
		results[i] = "duplicate"
		in := &items[i]
		key := identityOf(in.MediaType, in.TmdbID, in.Title, in.Year)
		if seen[key] {
			continue
		}
		seen[key] = true
		it := in.toItem(u.ID)
		if in.TmdbID == nil {
			fillFrom(it, cachedMetadata(cache[media.KeyOf(in.Title, in.MediaType, in.Year)]))
		}
		toInsert = append(toInsert, it)
		pending[it.ID] = i
	}

	inserted := 0
	if len(toInsert) > 0 {
		tx, err := s.DB.Begin(r.Context())
		if err != nil {
			s.internal(w, r, err)
			return
		}
		defer tx.Rollback(r.Context())
		for _, it := range toInsert {
			var id string
			err := tx.QueryRow(r.Context(), insertItemSQL+` ON CONFLICT DO NOTHING RETURNING id`, itemArgs(it)...).Scan(&id)
			if db.IsNoRows(err) {
				continue
			}
			if err != nil {
				s.internal(w, r, err)
				return
			}
			if err := saveTicks(r.Context(), tx, id, items[pending[id]].Episodes); err != nil {
				s.internal(w, r, err)
				return
			}
			results[pending[id]] = "imported"
			inserted++
		}
		if err := tx.Commit(r.Context()); err != nil {
			s.internal(w, r, err)
			return
		}
		for _, it := range toInsert {
			if results[pending[it.ID]] == "imported" && it.TmdbID == nil && (it.CoverURL == nil || *it.CoverURL == "") {
				s.enrichLater(it.ID, it.Title, it.MediaType, it.Year, nil)
			}
		}
	}
	httpx.JSON(w, 200, map[string]any{"success": true, "imported": inserted, "skipped": len(items) - inserted, "results": results})
}

// lockedItem reads the caller's item and holds its row until tx ends, so that an update built on
// what was read cannot be overwritten, or overwrite another, by a request that overlaps it.
func (s *Server) lockedItem(r *http.Request, tx pgx.Tx) (*models.WatchlistItem, error) {
	return models.ScanWatchlistItem(tx.QueryRow(r.Context(), `SELECT `+models.WatchlistColumns+`
		FROM "WatchlistItem" WHERE id=$1 AND "userId"=$2 FOR UPDATE`, chi.URLParam(r, "id"), currentUser(r).ID))
}

// PATCH /watchlist/{id}/toggle-favorite
func (s *Server) toggleFavorite(w http.ResponseWriter, r *http.Request) {
	var fav bool
	err := s.DB.QueryRow(r.Context(), `UPDATE "WatchlistItem" SET favorite = NOT COALESCE(favorite, false), "updatedAt"=now()
		WHERE id=$1 AND "userId"=$2 RETURNING favorite`, chi.URLParam(r, "id"), currentUser(r).ID).Scan(&fav)
	if db.IsNoRows(err) {
		httpx.Error(w, 404, "Watchlist item not found")
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, map[string]any{"id": chi.URLParam(r, "id"), "favorite": fav})
}

// PATCH /watchlist/{id} — only fields present in the body change.
func (s *Server) updateWatchlistItem(w http.ResponseWriter, r *http.Request) {
	var p httpx.Patch
	if !httpx.Decode(w, r, &p) {
		return
	}
	tx, err := s.DB.Begin(r.Context())
	if err != nil {
		s.internal(w, r, err)
		return
	}
	// Rolled back on every path that does not commit below.
	defer func() { _ = tx.Rollback(context.WithoutCancel(r.Context())) }()
	it, err := s.lockedItem(r, tx)
	if db.IsNoRows(err) {
		httpx.Error(w, 404, "Watchlist item not found")
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	v := &httpx.Validation{}
	str := func(field string, dst **string, max int) {
		if !p.Has(field) {
			return
		}
		var val *string
		if _, err := p.Get(field, &val); err != nil {
			v.Add(field, "Input should be a valid string")
			return
		}
		if val != nil && max > 0 && len([]rune(*val)) > max {
			v.Add(field, "String should have at most "+itoa(max)+" characters")
			return
		}
		*dst = val
	}
	integer := func(field string, dst **int) {
		if !p.Has(field) {
			return
		}
		var val *int
		if _, err := p.Get(field, &val); err != nil {
			v.Add(field, "Input should be a valid integer")
			return
		}
		*dst = val
	}
	boolean := func(field string, dst *bool) {
		if !p.Has(field) {
			return
		}
		var val *bool
		if _, err := p.Get(field, &val); err != nil || val == nil {
			v.Add(field, "Input should be a valid boolean")
			return
		}
		*dst = *val
	}
	if p.Has("title") {
		var t *string
		if _, err := p.Get("title", &t); err != nil || t == nil {
			v.Add("title", "Title is required")
		} else if n := len([]rune(*t)); n < 1 || n > 500 {
			v.Add("title", "String should have between 1 and 500 characters")
		} else {
			it.Title = *t
		}
	}
	wasWatched := it.Status == "watched"
	id := func(field string, dst **int64) {
		if !p.Has(field) {
			return
		}
		var val *int64
		if _, err := p.Get(field, &val); err != nil || val != nil && (*val <= 0 || *val > maxTmdbID) {
			v.Add(field, "Input should be a positive catalogue id")
			return
		}
		*dst = val
	}
	id("tvmazeId", &it.TvmazeID)
	id("malId", &it.MalID)
	if p.Has("seasons") {
		var seasons []int
		if _, err := p.Get("seasons", &seasons); err != nil {
			v.Add("seasons", "Input should be a list of episode counts")
		} else {
			it.Seasons = append([]int{}, seasons...)
		}
	}
	if p.Has("watchedAt") {
		var watched []int64
		if _, err := p.Get("watchedAt", &watched); err != nil {
			v.Add("watchedAt", "Input should be a list of times")
		} else {
			it.WatchedAt = append([]int64{}, watched...)
		}
	}
	if p.Has("status") {
		var st string
		if _, err := p.Get("status", &st); err != nil || !validate.Statuses[st] {
			v.Add("status", "Input should be 'watched', 'pending' or 'wishlist'")
		} else {
			it.Status = st
		}
	}
	if p.Has("genres") {
		var g []string
		if _, err := p.Get("genres", &g); err != nil {
			v.Add("genres", "Input should be a valid list")
		} else {
			it.Genres = g
			if it.Genres == nil {
				it.Genres = []string{}
			}
		}
	}
	boolean("favorite", &it.Favorite)
	boolean("running", &it.Running)
	str("notes", &it.Notes, 1000)
	str("description", &it.Description, 2000)
	str("coverUrl", &it.CoverURL, 0)
	integer("year", &it.Year)
	integer("endYear", &it.EndYear)
	integer("runtime", &it.Runtime)
	validWatched(v, "", it.WatchedAt, it.Seasons, nil)
	// A film just finished was watched today, unless the request says when.
	if it.MediaType == "movie" && it.Status == "watched" && !wasWatched && len(it.WatchedAt) == 0 && !p.Has("watchedAt") {
		it.WatchedAt = []int64{time.Now().UnixMilli()}
	}
	if !v.OK() {
		v.Write(w)
		return
	}
	updated, err := models.ScanWatchlistItem(tx.QueryRow(r.Context(), `UPDATE "WatchlistItem" SET
		title=$3, status=$4, favorite=$5, genres=$6, notes=$7, description=$8, year=$9, "endYear"=$10,
		running=$11, "coverUrl"=$12, runtime=$13, "tvmazeId"=$14, "malId"=$15, seasons=$16, "watchedAt"=$17, "updatedAt"=now()
		WHERE id=$1 AND "userId"=$2 RETURNING `+models.WatchlistColumns,
		it.ID, it.UserID, it.Title, it.Status, it.Favorite, it.Genres, it.Notes, it.Description, it.Year,
		it.EndYear, it.Running, it.CoverURL, it.Runtime, it.TvmazeID, it.MalID, it.Seasons, it.WatchedAt))
	if db.IsUniqueViolation(err) {
		httpx.Error(w, 400, "Item already exists in your watchlist")
		return
	}
	if db.IsNoRows(err) {
		httpx.Error(w, 404, "Watchlist item not found")
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if err := withTicks(r.Context(), tx, updated); err != nil {
		s.internal(w, r, err)
		return
	}
	if err := tx.Commit(r.Context()); err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, updated)
}

// DELETE /watchlist/{id}
func (s *Server) deleteWatchlistItem(w http.ResponseWriter, r *http.Request) {
	tag, err := s.DB.Exec(r.Context(), `DELETE FROM "WatchlistItem" WHERE id=$1 AND "userId"=$2`,
		chi.URLParam(r, "id"), currentUser(r).ID)
	if err != nil {
		s.internal(w, r, err)
		return
	}
	if tag.RowsAffected() == 0 {
		httpx.Error(w, 404, "Watchlist item not found")
		return
	}
	httpx.JSON(w, 200, map[string]bool{"ok": true})
}
