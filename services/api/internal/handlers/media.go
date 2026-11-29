package handlers

import (
	"errors"
	"log/slog"
	"net/http"
	"regexp"
	"strconv"
	"strings"

	"github.com/themetamorphosis/lumiere/services/api/internal/httpx"
	"github.com/themetamorphosis/lumiere/services/api/internal/media"
)

// Allow-listed: this value is sent to TMDB, so free text would let a caller
// smuggle extra parameters.
var sortByRE = regexp.MustCompile(`^(popularity|vote_average|vote_count|revenue|primary_release_date|first_air_date|original_title|name)\.(asc|desc)$`)

func credentialsError(w http.ResponseWriter) {
	httpx.Error(w, 503, map[string]string{"code": "tmdb_credentials_required", "message": "A valid TMDB API key is required."})
}

func (s *Server) catalogueError(w http.ResponseWriter, op string, err error) {
	if errors.Is(err, media.ErrCredentials) {
		credentialsError(w)
		return
	}
	slog.Warn("catalogue request failed", "op", op, "err", err)
	httpx.Error(w, 503, "The title catalogue is temporarily unavailable")
}

func mediaTypeParam(r *http.Request, v *httpx.Validation) string {
	t := r.URL.Query().Get("type")
	if t == "" {
		return "movie"
	}
	if !oneOf(t, "movie", "tv", "anime") {
		v.AddQuery("type", "String should match pattern '^(movie|tv|anime)$'")
	}
	return t
}

func (s *Server) requireCatalogue(w http.ResponseWriter) bool {
	if !s.Cfg.CatalogueConfigured() {
		credentialsError(w)
		return false
	}
	return true
}

func results(w http.ResponseWriter, rs []media.SearchResult) {
	if rs == nil {
		rs = []media.SearchResult{}
	}
	httpx.JSON(w, 200, map[string]any{"results": rs})
}

// GET /media/poster?title=&type=&year= — cache-first.
func (s *Server) poster(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	title := r.URL.Query().Get("title")
	if title == "" {
		v.AddQuery("title", "Field required")
	}
	t := r.URL.Query().Get("type")
	if t == "" {
		t = "movie"
	}
	year := queryOptInt(r, v, "year")
	if !v.OK() {
		v.Write(w)
		return
	}
	if c := s.Media.GetCached(r.Context(), title, t, year); c != nil && c.CoverURL != nil && *c.CoverURL != "" {
		httpx.JSON(w, 200, map[string]any{"ok": true, "coverUrl": c.CoverURL, "genres": c.Genres, "description": c.Description})
		return
	}
	md := s.Media.FetchAndCachePoster(r.Context(), title, t, year)
	if md.Genres == nil {
		md.Genres = []string{}
	}
	httpx.JSON(w, 200, map[string]any{"ok": true, "coverUrl": md.CoverURL, "genres": md.Genres, "description": md.Description})
}

// GET /media/runtime?title=&type=&year=
func (s *Server) runtimeLookup(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	title := r.URL.Query().Get("title")
	if title == "" {
		v.AddQuery("title", "Field required")
	}
	t := r.URL.Query().Get("type")
	if t == "" {
		t = "movie"
	}
	year := queryOptInt(r, v, "year")
	if !v.OK() {
		v.Write(w)
		return
	}
	if c := s.Media.GetCached(r.Context(), title, t, year); c != nil && c.Runtime != nil {
		httpx.JSON(w, 200, map[string]any{"runtime": c.Runtime})
		return
	}
	httpx.JSON(w, 200, map[string]any{"runtime": s.Media.FetchAndCacheRuntime(r.Context(), title, t, year)})
}

// GET /media/search?query=&type=
func (s *Server) search(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	q := r.URL.Query().Get("query")
	if n := len([]rune(q)); n < 1 || n > 200 {
		v.AddQuery("query", "String should have between 1 and 200 characters")
	}
	t := mediaTypeParam(r, v)
	if !v.OK() {
		v.Write(w)
		return
	}
	if !s.requireCatalogue(w) {
		return
	}
	rs, err := s.Media.Search(r.Context(), q, t)
	if err != nil {
		s.catalogueError(w, "search", err)
		return
	}
	results(w, rs)
}

func (s *Server) trending(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	t := mediaTypeParam(r, v)
	window := r.URL.Query().Get("time_window")
	if window == "" {
		window = "day"
	}
	if !oneOf(window, "day", "week") {
		v.AddQuery("time_window", "String should match pattern '^(day|week)$'")
	}
	if !v.OK() {
		v.Write(w)
		return
	}
	if !s.requireCatalogue(w) {
		return
	}
	rs, err := s.Media.Trending(r.Context(), t, window)
	if err != nil {
		s.catalogueError(w, "trending", err)
		return
	}
	results(w, rs)
}

func (s *Server) popular(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	t := mediaTypeParam(r, v)
	page := queryInt(r, v, "page", 1, 1, 500)
	if !v.OK() {
		v.Write(w)
		return
	}
	if !s.requireCatalogue(w) {
		return
	}
	rs, err := s.Media.Popular(r.Context(), t, page)
	if err != nil {
		s.catalogueError(w, "popular", err)
		return
	}
	results(w, rs)
}

func (s *Server) topRated(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	t := mediaTypeParam(r, v)
	page := queryInt(r, v, "page", 1, 1, 500)
	if !v.OK() {
		v.Write(w)
		return
	}
	if !s.requireCatalogue(w) {
		return
	}
	rs, err := s.Media.TopRated(r.Context(), t, page)
	if err != nil {
		s.catalogueError(w, "top-rated", err)
		return
	}
	results(w, rs)
}

func (s *Server) discover(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	p := media.DiscoverParams{MediaType: mediaTypeParam(r, v)}
	p.Genre = strings.TrimSpace(r.URL.Query().Get("genre"))
	p.Year = queryOptInt(r, v, "year")
	p.Decade = queryOptInt(r, v, "decade")
	p.Page = queryInt(r, v, "page", 1, 1, 500)
	p.SortBy = r.URL.Query().Get("sort_by")
	if p.SortBy == "" {
		p.SortBy = "popularity.desc"
	}
	if !sortByRE.MatchString(p.SortBy) {
		v.AddQuery("sort_by", "String should match the allowed sort options")
	}
	if !v.OK() {
		v.Write(w)
		return
	}
	if !s.requireCatalogue(w) {
		return
	}
	rs, err := s.Media.Discover(r.Context(), p)
	if err != nil {
		s.catalogueError(w, "discover", err)
		return
	}
	results(w, rs)
}

// GET /media/details?tmdb_id=&type=
func (s *Server) details(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	raw := r.URL.Query().Get("tmdb_id")
	id, err := strconv.ParseInt(raw, 10, 64)
	if raw == "" {
		v.AddQuery("tmdb_id", "Field required")
	} else if err != nil {
		v.AddQuery("tmdb_id", "Input should be a valid integer")
	}
	t := mediaTypeParam(r, v)
	if !v.OK() {
		v.Write(w)
		return
	}
	if !s.requireCatalogue(w) {
		return
	}
	d, err := s.Media.Details(r.Context(), id, t)
	switch {
	case errors.Is(err, media.ErrNotFound):
		httpx.Error(w, 404, "Media not found on TMDB")
	case errors.Is(err, media.ErrCredentials):
		credentialsError(w)
	case err != nil:
		slog.Error("details fetch failed", "tmdb_id", id, "err", err)
		httpx.Error(w, 502, "Failed to fetch media details from TMDB")
	default:
		httpx.JSON(w, 200, d)
	}
}
