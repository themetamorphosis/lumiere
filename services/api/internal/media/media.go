// Package media talks to TMDB, TVMaze and Jikan, and owns the shared
// MediaCache table plus the Redis cache in front of TMDB list endpoints.
package media

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"math"
	"net/http"
	"net/url"
	"regexp"
	"strconv"
	"strings"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/themetamorphosis/lumiere/services/api/internal/cache"
	"github.com/themetamorphosis/lumiere/services/api/internal/db"
	"github.com/themetamorphosis/lumiere/services/api/internal/models"
)

const (
	tmdbBase = "https://api.themoviedb.org/3"
	// A released film's metadata is effectively immutable; posters do get
	// replaced upstream, so this is long rather than infinite.
	cacheTTLMovie = 30 * 24 * time.Hour
	// Series gain episodes while airing and runtime is a total.
	cacheTTLSeries = 7 * 24 * time.Hour
)

var TMDBGenres = map[int]string{
	28: "Action", 12: "Adventure", 16: "Animation", 35: "Comedy", 80: "Crime",
	99: "Documentary", 18: "Drama", 10751: "Family", 14: "Fantasy", 36: "History",
	27: "Horror", 10402: "Music", 9648: "Mystery", 10749: "Romance", 878: "Science Fiction",
	10770: "TV Movie", 53: "Thriller", 10752: "War", 37: "Western",
}

var TMDBTVGenres = map[int]string{
	10759: "Action & Adventure", 16: "Animation", 35: "Comedy", 80: "Crime",
	99: "Documentary", 18: "Drama", 10751: "Family", 10762: "Kids",
	9648: "Mystery", 10763: "News", 10764: "Reality", 10765: "Sci-Fi & Fantasy",
	10766: "Soap", 10767: "Talk", 10768: "War & Politics", 37: "Western",
}

// ErrCredentials means TMDB rejected or lacks an API key.
var ErrCredentials = errors.New("tmdb credentials required")

// ErrUpstream means a catalogue provider failed.
var ErrUpstream = errors.New("catalogue unavailable")

var ErrNotFound = errors.New("not found")

type Service struct {
	DB     *pgxpool.Pool
	Cache  *cache.Cache
	APIKey string
	HTTP   *http.Client
	// Overridable in tests.
	TMDBBase, TVMazeBase, JikanBase string
}

func New(pool *pgxpool.Pool, c *cache.Cache, apiKey string) *Service {
	return &Service{
		DB: pool, Cache: c, APIKey: apiKey,
		HTTP: &http.Client{Timeout: 10 * time.Second, Transport: &http.Transport{
			MaxIdleConnsPerHost: 5, MaxConnsPerHost: 10, IdleConnTimeout: 90 * time.Second,
		}},
		TMDBBase: tmdbBase, TVMazeBase: "https://api.tvmaze.com", JikanBase: "https://api.jikan.moe/v4",
	}
}

func (s *Service) getJSON(ctx context.Context, rawURL string, dst any) (int, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, rawURL, nil)
	if err != nil {
		return 0, err
	}
	req.Header.Set("Accept", "application/json")
	resp, err := s.HTTP.Do(req)
	if err != nil {
		return 0, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return resp.StatusCode, nil
	}
	return resp.StatusCode, json.NewDecoder(resp.Body).Decode(dst)
}

func (s *Service) tmdbURL(path string, q url.Values) string {
	if q == nil {
		q = url.Values{}
	}
	q.Set("api_key", s.APIKey)
	return s.TMDBBase + path + "?" + q.Encode()
}

// ─── Search / list results ───────────────────────────────────────────────

type SearchResult struct {
	TmdbID      int64    `json:"tmdbId"`
	Title       string   `json:"title"`
	Year        *int     `json:"year"`
	PosterURL   *string  `json:"posterUrl"`
	BackdropURL *string  `json:"backdropUrl"`
	Overview    *string  `json:"overview"`
	MediaType   string   `json:"mediaType"`
	Genres      []string `json:"genres"`
	VoteAverage *float64 `json:"voteAverage"`
}

type rawResult struct {
	ID           int64    `json:"id"`
	Title        string   `json:"title"`
	Name         string   `json:"name"`
	ReleaseDate  string   `json:"release_date"`
	FirstAirDate string   `json:"first_air_date"`
	PosterPath   *string  `json:"poster_path"`
	BackdropPath *string  `json:"backdrop_path"`
	Overview     *string  `json:"overview"`
	GenreIDs     []int    `json:"genre_ids"`
	VoteAverage  *float64 `json:"vote_average"`
}

func yearOf(date string) *int {
	if len(date) < 4 {
		return nil
	}
	y, err := strconv.Atoi(date[:4])
	if err != nil {
		return nil
	}
	return &y
}

func imageURL(size string, path *string) *string {
	if path == nil || *path == "" {
		return nil
	}
	u := "https://image.tmdb.org/t/p/" + size + *path
	return &u
}

func GenreMap(mediaType string) map[int]string {
	if mediaType == "tv" || mediaType == "anime" {
		return TMDBTVGenres
	}
	return TMDBGenres
}

func parseResults(raw []rawResult, mediaType, posterSize string) []SearchResult {
	genreMap := GenreMap(mediaType)
	tv := mediaType == "tv" || mediaType == "anime"
	out := make([]SearchResult, 0, len(raw))
	for _, r := range raw {
		title, date := r.Title, r.ReleaseDate
		if tv {
			title, date = r.Name, r.FirstAirDate
		}
		genres := []string{}
		for _, g := range r.GenreIDs {
			if name, ok := genreMap[g]; ok {
				genres = append(genres, name)
			}
		}
		out = append(out, SearchResult{
			TmdbID: r.ID, Title: title, Year: yearOf(date),
			PosterURL: imageURL(posterSize, r.PosterPath), BackdropURL: imageURL("w1280", r.BackdropPath),
			Overview: r.Overview, MediaType: mediaType, Genres: genres, VoteAverage: r.VoteAverage,
		})
	}
	return out
}

func (s *Service) fetchList(ctx context.Context, rawURL string) ([]rawResult, error) {
	var body struct {
		Results []rawResult `json:"results"`
	}
	status, err := s.getJSON(ctx, rawURL, &body)
	if status == http.StatusUnauthorized || status == http.StatusForbidden {
		return nil, ErrCredentials
	}
	if err != nil || status != http.StatusOK {
		return nil, fmt.Errorf("%w: status %d err %v", ErrUpstream, status, err)
	}
	return body.Results, nil
}

// cachedList wraps a TMDB list call in Redis.
func (s *Service) cachedList(ctx context.Context, key string, ttl time.Duration, fetch func() ([]SearchResult, error)) ([]SearchResult, error) {
	var cached []SearchResult
	if s.Cache.GetJSON(ctx, "tmdb:"+key, &cached) {
		return cached, nil
	}
	results, err := fetch()
	if err != nil {
		return nil, err
	}
	if len(results) > 0 {
		s.Cache.SetJSON(ctx, "tmdb:"+key, results, ttl)
	}
	return results, nil
}

func tmdbKind(mediaType string) string {
	if mediaType == "tv" || mediaType == "anime" {
		return "tv"
	}
	return "movie"
}

func (s *Service) Search(ctx context.Context, query, mediaType string) ([]SearchResult, error) {
	key := "search:" + mediaType + ":" + strings.ToLower(strings.TrimSpace(query))
	return s.cachedList(ctx, key, 5*time.Minute, func() ([]SearchResult, error) {
		raw, err := s.fetchList(ctx, s.tmdbURL("/search/"+tmdbKind(mediaType), url.Values{
			"query": {query}, "include_adult": {"false"}, "page": {"1"},
		}))
		if err != nil {
			return nil, err
		}
		if mediaType == "anime" {
			filtered := raw[:0]
			for _, r := range raw {
				for _, g := range r.GenreIDs {
					if g == 16 {
						filtered = append(filtered, r)
						break
					}
				}
			}
			raw = filtered
		}
		if len(raw) > 8 {
			raw = raw[:8]
		}
		return parseResults(raw, mediaType, "w185"), nil
	})
}

func animeDiscover(sort string, page int, extra url.Values) url.Values {
	q := url.Values{"with_genres": {"16"}, "sort_by": {sort}, "with_original_language": {"ja"}, "page": {strconv.Itoa(page)}}
	for k, v := range extra {
		q[k] = v
	}
	return q
}

func (s *Service) Trending(ctx context.Context, mediaType, window string) ([]SearchResult, error) {
	return s.cachedList(ctx, "trending:"+mediaType+":"+window, 30*time.Minute, func() ([]SearchResult, error) {
		var u string
		if mediaType == "anime" {
			u = s.tmdbURL("/discover/tv", animeDiscover("popularity.desc", 1, nil))
		} else {
			u = s.tmdbURL("/trending/"+tmdbKind(mediaType)+"/"+window, nil)
		}
		raw, err := s.fetchList(ctx, u)
		if err != nil {
			return nil, err
		}
		return parseResults(raw, mediaType, "w342"), nil
	})
}

func (s *Service) Popular(ctx context.Context, mediaType string, page int) ([]SearchResult, error) {
	return s.cachedList(ctx, fmt.Sprintf("popular:%s:%d", mediaType, page), 30*time.Minute, func() ([]SearchResult, error) {
		var u string
		if mediaType == "anime" {
			u = s.tmdbURL("/discover/tv", animeDiscover("popularity.desc", page, nil))
		} else {
			u = s.tmdbURL("/"+tmdbKind(mediaType)+"/popular", url.Values{"page": {strconv.Itoa(page)}})
		}
		raw, err := s.fetchList(ctx, u)
		if err != nil {
			return nil, err
		}
		return parseResults(raw, mediaType, "w342"), nil
	})
}

func (s *Service) TopRated(ctx context.Context, mediaType string, page int) ([]SearchResult, error) {
	return s.cachedList(ctx, fmt.Sprintf("top-rated:%s:%d", mediaType, page), 30*time.Minute, func() ([]SearchResult, error) {
		var u string
		if mediaType == "anime" {
			u = s.tmdbURL("/discover/tv", animeDiscover("vote_average.desc", page, url.Values{"vote_count.gte": {"100"}}))
		} else {
			u = s.tmdbURL("/"+tmdbKind(mediaType)+"/top_rated", url.Values{"page": {strconv.Itoa(page)}})
		}
		raw, err := s.fetchList(ctx, u)
		if err != nil {
			return nil, err
		}
		return parseResults(raw, mediaType, "w342"), nil
	})
}

type DiscoverParams struct {
	MediaType, Genre, SortBy string
	Year, Decade             *int
	Page                     int
}

func (s *Service) Discover(ctx context.Context, p DiscoverParams) ([]SearchResult, error) {
	key := fmt.Sprintf("discover:%s:%s:%s:%s:%s:%d", p.MediaType, p.Genre, intStr(p.Year), intStr(p.Decade), p.SortBy, p.Page)
	return s.cachedList(ctx, key, 30*time.Minute, func() ([]SearchResult, error) {
		kind := tmdbKind(p.MediaType)
		q := url.Values{"sort_by": {p.SortBy}, "include_adult": {"false"}, "page": {strconv.Itoa(p.Page)}}
		var genreIDs []string
		if p.Genre != "" {
			for id, name := range GenreMap(p.MediaType) {
				if strings.EqualFold(name, p.Genre) {
					genreIDs = append(genreIDs, strconv.Itoa(id))
				}
			}
		}
		if p.MediaType == "anime" {
			genreIDs = append(genreIDs, "16")
			q.Set("with_original_language", "ja")
		}
		if len(genreIDs) > 0 {
			// Comma means AND in TMDB, which is what "anime + genre" needs.
			q.Set("with_genres", strings.Join(genreIDs, ","))
		}
		prefix := "primary_release"
		yearKey := "primary_release_year"
		if kind == "tv" {
			prefix, yearKey = "first_air", "first_air_date_year"
		}
		if p.Year != nil {
			q.Set(yearKey, strconv.Itoa(*p.Year))
		} else if p.Decade != nil {
			q.Set(prefix+"_date.gte", fmt.Sprintf("%d-01-01", *p.Decade))
			q.Set(prefix+"_date.lte", fmt.Sprintf("%d-12-31", *p.Decade+9))
		}
		raw, err := s.fetchList(ctx, s.tmdbURL("/discover/"+kind, q))
		if err != nil {
			return nil, err
		}
		return parseResults(raw, p.MediaType, "w342"), nil
	})
}

func intStr(p *int) string {
	if p == nil {
		return "None"
	}
	return strconv.Itoa(*p)
}

// ─── Details ─────────────────────────────────────────────────────────────

type CastMember struct {
	Name       string  `json:"name"`
	Character  string  `json:"character"`
	ProfileURL *string `json:"profileUrl"`
}

type Details struct {
	TmdbID      int64        `json:"tmdbId"`
	Title       *string      `json:"title"`
	Year        *int         `json:"year"`
	Overview    *string      `json:"overview"`
	Genres      []string     `json:"genres"`
	VoteAverage *float64     `json:"voteAverage"`
	VoteCount   *int         `json:"voteCount"`
	PosterURL   *string      `json:"posterUrl"`
	BackdropURL *string      `json:"backdropUrl"`
	Runtime     *int         `json:"runtime"`
	Directors   []string     `json:"directors"`
	Writers     []string     `json:"writers"`
	Composers   []string     `json:"composers"`
	Cast        []CastMember `json:"cast"`
	TrailerKey  *string      `json:"trailerKey"`
}

func (s *Service) Details(ctx context.Context, tmdbID int64, mediaType string) (*Details, error) {
	key := fmt.Sprintf("tmdb:details:%s:%d", mediaType, tmdbID)
	var cached Details
	if s.Cache.GetJSON(ctx, key, &cached) {
		return &cached, nil
	}
	kind := tmdbKind(mediaType)
	base := fmt.Sprintf("/%s/%d", kind, tmdbID)

	var d struct {
		Title, Name    *string
		ReleaseDate    string   `json:"release_date"`
		FirstAirDate   string   `json:"first_air_date"`
		Overview       *string  `json:"overview"`
		VoteAverage    *float64 `json:"vote_average"`
		VoteCount      *int     `json:"vote_count"`
		PosterPath     *string  `json:"poster_path"`
		BackdropPath   *string  `json:"backdrop_path"`
		Runtime        *int     `json:"runtime"`
		EpisodeRunTime []int    `json:"episode_run_time"`
		Genres         []struct{ Name string }
	}
	status, err := s.getJSON(ctx, s.tmdbURL(base, nil), &d)
	if status == http.StatusNotFound {
		return nil, ErrNotFound
	}
	if status == http.StatusUnauthorized || status == http.StatusForbidden {
		return nil, ErrCredentials
	}
	if err != nil || status != http.StatusOK {
		return nil, fmt.Errorf("%w: details status %d err %v", ErrUpstream, status, err)
	}

	var credits struct {
		Cast []struct {
			Name, Character string
			ProfilePath     *string `json:"profile_path"`
		}
		Crew []struct{ Name, Job string }
	}
	if st, err := s.getJSON(ctx, s.tmdbURL(base+"/credits", nil), &credits); err != nil || st != http.StatusOK {
		credits.Cast, credits.Crew = nil, nil
	}
	var videos struct {
		Results []struct{ Site, Type, Key string }
	}
	if st, err := s.getJSON(ctx, s.tmdbURL(base+"/videos", nil), &videos); err != nil || st != http.StatusOK {
		videos.Results = nil
	}

	out := &Details{TmdbID: tmdbID, Overview: d.Overview, VoteAverage: d.VoteAverage, VoteCount: d.VoteCount,
		PosterURL: imageURL("w500", d.PosterPath), BackdropURL: imageURL("w1280", d.BackdropPath),
		Genres: []string{}, Directors: []string{}, Writers: []string{}, Composers: []string{}, Cast: []CastMember{}}
	if kind == "movie" {
		out.Title, out.Year = d.Title, yearOf(d.ReleaseDate)
	} else {
		out.Title, out.Year = d.Name, yearOf(d.FirstAirDate)
	}
	for _, g := range d.Genres {
		out.Genres = append(out.Genres, g.Name)
	}
	out.Runtime = d.Runtime
	if (out.Runtime == nil || *out.Runtime == 0) && kind == "tv" && len(d.EpisodeRunTime) > 0 {
		rt := d.EpisodeRunTime[0]
		out.Runtime = &rt
	}
	for _, c := range credits.Crew {
		switch c.Job {
		case "Director":
			out.Directors = append(out.Directors, c.Name)
		case "Writer", "Screenplay", "Teleplay", "Author":
			out.Writers = append(out.Writers, c.Name)
		case "Original Music Composer", "Music", "Composer":
			out.Composers = append(out.Composers, c.Name)
		}
	}
	for i, c := range credits.Cast {
		if i == 8 {
			break
		}
		out.Cast = append(out.Cast, CastMember{Name: c.Name, Character: c.Character, ProfileURL: imageURL("w185", c.ProfilePath)})
	}
	for _, v := range videos.Results {
		if v.Site == "YouTube" && v.Type == "Trailer" {
			k := v.Key
			out.TrailerKey = &k
			break
		}
	}
	if out.TrailerKey == nil {
		for _, v := range videos.Results {
			if v.Site == "YouTube" {
				k := v.Key
				out.TrailerKey = &k
				break
			}
		}
	}
	s.Cache.SetJSON(ctx, key, out, 6*time.Hour)
	return out, nil
}

// ─── MediaCache (Postgres) ───────────────────────────────────────────────

func FreshFor(updatedAt *time.Time, mediaType string) bool {
	if updatedAt == nil {
		return false
	}
	ttl := cacheTTLMovie
	if mediaType == "tv" || mediaType == "anime" {
		ttl = cacheTTLSeries
	}
	return time.Since(*updatedAt) < ttl
}

func (s *Service) cacheRow(ctx context.Context, title, mediaType string, year *int) (*models.MediaCache, error) {
	row := s.DB.QueryRow(ctx, `SELECT `+models.MediaCacheColumns+` FROM "MediaCache"
		WHERE title=$1 AND "mediaType"=$2 AND year IS NOT DISTINCT FROM $3 LIMIT 1`, title, mediaType, year)
	m, err := models.ScanMediaCache(row)
	if db.IsNoRows(err) {
		return nil, nil
	}
	return m, err
}

// GetCached returns a fresh cache entry or nil. An expired row reads as a miss
// but stays in place for Upsert to refresh.
func (s *Service) GetCached(ctx context.Context, title, mediaType string, year *int) *models.MediaCache {
	m, err := s.cacheRow(ctx, title, mediaType, year)
	if err != nil || m == nil || !FreshFor(m.UpdatedAt, mediaType) {
		return nil
	}
	return m
}

type CacheKey struct {
	Title, MediaType string
	Year             int
	HasYear          bool
}

func KeyOf(title, mediaType string, year *int) CacheKey {
	k := CacheKey{Title: title, MediaType: mediaType}
	if year != nil {
		k.Year, k.HasYear = *year, true
	}
	return k
}

// GetCachedBulk resolves many keys in one query (fresh entries only).
func (s *Service) GetCachedBulk(ctx context.Context, keys []CacheKey) map[CacheKey]*models.MediaCache {
	out := map[CacheKey]*models.MediaCache{}
	if len(keys) == 0 {
		return out
	}
	titles, types := []string{}, []string{}
	want := map[CacheKey]bool{}
	for _, k := range keys {
		titles = append(titles, k.Title)
		types = append(types, k.MediaType)
		want[k] = true
	}
	rows, err := s.DB.Query(ctx, `SELECT `+models.MediaCacheColumns+` FROM "MediaCache"
		WHERE title = ANY($1) AND "mediaType" = ANY($2)`, titles, types)
	if err != nil {
		return out
	}
	defer rows.Close()
	for rows.Next() {
		m, err := models.ScanMediaCache(rows)
		if err != nil {
			continue
		}
		k := KeyOf(m.Title, m.MediaType, m.Year)
		if want[k] && FreshFor(m.UpdatedAt, m.MediaType) {
			out[k] = m
		}
	}
	return out
}

type Metadata struct {
	CoverURL    *string
	Genres      []string
	Description *string
	Runtime     *int
	TmdbID      *int64
}

// Upsert fills blanks always and overwrites populated fields only once the
// entry has expired; it always renews updatedAt.
func (s *Service) Upsert(ctx context.Context, title, mediaType string, year *int, md Metadata) error {
	existing, err := s.cacheRow(ctx, title, mediaType, year)
	if err != nil {
		return err
	}
	if existing == nil {
		_, err := s.DB.Exec(ctx, `INSERT INTO "MediaCache" (id, title, "mediaType", year, "coverUrl", genres, description, runtime, "tmdbId")
			VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9) ON CONFLICT ON CONSTRAINT mediacache_title_type_year_key DO NOTHING`,
			uuid.NewString(), title, mediaType, year, md.CoverURL, nonNil(md.Genres), md.Description, md.Runtime, md.TmdbID)
		return err
	}
	expired := !FreshFor(existing.UpdatedAt, mediaType)
	if md.CoverURL != nil && (existing.CoverURL == nil || *existing.CoverURL == "" || expired) {
		existing.CoverURL = md.CoverURL
	}
	if len(md.Genres) > 0 && (len(existing.Genres) == 0 || expired) {
		existing.Genres = md.Genres
	}
	if md.Description != nil && (existing.Description == nil || *existing.Description == "" || expired) {
		existing.Description = md.Description
	}
	if md.Runtime != nil && (existing.Runtime == nil || expired) {
		existing.Runtime = md.Runtime
	}
	if md.TmdbID != nil && existing.TmdbID == nil {
		existing.TmdbID = md.TmdbID
	}
	_, err = s.DB.Exec(ctx, `UPDATE "MediaCache" SET "coverUrl"=$2, genres=$3, description=$4, runtime=$5, "tmdbId"=$6, "updatedAt"=now() WHERE id=$1`,
		existing.ID, existing.CoverURL, nonNil(existing.Genres), existing.Description, existing.Runtime, existing.TmdbID)
	return err
}

func nonNil(xs []string) []string {
	if xs == nil {
		return []string{}
	}
	return xs
}

func strPtr(s string) *string {
	if s == "" {
		return nil
	}
	return &s
}

var tagRE = regexp.MustCompile(`<[^<]+?>`)

// FetchPoster looks a title up by name on the provider for its media type.
func (s *Service) FetchPoster(ctx context.Context, title, mediaType string, year *int) (Metadata, error) {
	switch mediaType {
	case "tv":
		var data []struct {
			Show struct {
				Image   *struct{ Original, Medium string }
				Genres  []string
				Summary string
			}
		}
		st, err := s.getJSON(ctx, s.TVMazeBase+"/search/shows?q="+url.QueryEscape(title), &data)
		if st == 429 || st >= 500 || err != nil {
			return Metadata{}, fmt.Errorf("tvmaze %d: %v", st, err)
		}
		if st != 200 || len(data) == 0 {
			return Metadata{Genres: []string{}}, nil
		}
		show := data[0].Show
		md := Metadata{Genres: nonNil(show.Genres)}
		if show.Image != nil {
			if show.Image.Original != "" {
				md.CoverURL = strPtr(show.Image.Original)
			} else {
				md.CoverURL = strPtr(show.Image.Medium)
			}
		}
		md.Description = strPtr(tagRE.ReplaceAllString(show.Summary, ""))
		return md, nil
	case "anime":
		a, err := s.jikanFirst(ctx, title)
		if err != nil || a == nil {
			return Metadata{Genres: []string{}}, err
		}
		md := Metadata{Genres: []string{}, Description: a.Synopsis}
		for _, g := range a.Genres {
			md.Genres = append(md.Genres, g.Name)
		}
		if a.Images.JPG.LargeImageURL != "" {
			md.CoverURL = strPtr(a.Images.JPG.LargeImageURL)
		} else {
			md.CoverURL = strPtr(a.Images.JPG.ImageURL)
		}
		return md, nil
	default:
		if s.APIKey == "" {
			return Metadata{Genres: []string{}}, nil
		}
		q := url.Values{"query": {title}, "include_adult": {"false"}, "page": {"1"}}
		if year != nil {
			q.Set("year", strconv.Itoa(*year))
		}
		raw, err := s.fetchList(ctx, s.tmdbURL("/search/movie", q))
		if err != nil || len(raw) == 0 {
			return Metadata{Genres: []string{}}, nil
		}
		r := raw[0]
		md := Metadata{Genres: []string{}, CoverURL: imageURL("w780", r.PosterPath), Description: r.Overview, TmdbID: &r.ID}
		for _, g := range r.GenreIDs {
			if n, ok := TMDBGenres[g]; ok {
				md.Genres = append(md.Genres, n)
			}
		}
		return md, nil
	}
}

type jikanAnime struct {
	Synopsis *string
	Duration string
	Episodes *int
	Genres   []struct{ Name string }
	Images   struct {
		JPG struct {
			ImageURL      string `json:"image_url"`
			LargeImageURL string `json:"large_image_url"`
		} `json:"jpg"`
	}
}

func (s *Service) jikanFirst(ctx context.Context, title string) (*jikanAnime, error) {
	var body struct{ Data []jikanAnime }
	st, err := s.getJSON(ctx, s.JikanBase+"/anime?q="+url.QueryEscape(title)+"&limit=1", &body)
	if st == 429 || st >= 500 || err != nil {
		return nil, fmt.Errorf("jikan %d: %v", st, err)
	}
	if st != 200 || len(body.Data) == 0 {
		return nil, nil
	}
	return &body.Data[0], nil
}

var hrRE = regexp.MustCompile(`(\d+)\s*hr`)
var minRE = regexp.MustCompile(`(\d+)\s*min`)

// AnimeRuntime parses Jikan's "24 min per ep" / "1 hr 30 min" into a total.
func AnimeRuntime(duration string, episodes *int) int {
	eps := 1
	if episodes != nil && *episodes > 0 {
		eps = *episodes
	}
	perEp := 24
	if strings.Contains(duration, "hr") {
		perEp = 24
		if m := hrRE.FindStringSubmatch(duration); m != nil {
			h, _ := strconv.Atoi(m[1])
			perEp = h * 60
			if m2 := minRE.FindStringSubmatch(duration); m2 != nil {
				n, _ := strconv.Atoi(m2[1])
				perEp += n
			}
		}
	} else if m := minRE.FindStringSubmatch(duration); m != nil {
		perEp, _ = strconv.Atoi(m[1])
	}
	return perEp * eps
}

type tvInfo struct {
	EpisodeRunTime   []int `json:"episode_run_time"`
	LastEpisodeToAir *struct {
		Runtime *int `json:"runtime"`
	} `json:"last_episode_to_air"`
	NumberOfEpisodes *int `json:"number_of_episodes"`
}

func TotalTVRuntime(info tvInfo) int {
	var perEp float64 = 25
	if len(info.EpisodeRunTime) > 0 {
		sum := 0
		for _, r := range info.EpisodeRunTime {
			sum += r
		}
		perEp = float64(sum) / float64(len(info.EpisodeRunTime))
	} else if info.LastEpisodeToAir != nil && info.LastEpisodeToAir.Runtime != nil && *info.LastEpisodeToAir.Runtime > 0 {
		perEp = float64(*info.LastEpisodeToAir.Runtime)
	}
	eps := 1
	if info.NumberOfEpisodes != nil && *info.NumberOfEpisodes > 0 {
		eps = *info.NumberOfEpisodes
	}
	return int(math.RoundToEven(perEp * float64(eps)))
}

func (s *Service) searchFirstID(ctx context.Context, kind, title string, year *int) (int64, bool) {
	if s.APIKey == "" {
		return 0, false
	}
	q := url.Values{"query": {title}, "include_adult": {"false"}, "page": {"1"}}
	if year != nil {
		if kind == "movie" {
			q.Set("year", strconv.Itoa(*year))
		} else {
			q.Set("first_air_date_year", strconv.Itoa(*year))
		}
	}
	raw, err := s.fetchList(ctx, s.tmdbURL("/search/"+kind, q))
	if err != nil || len(raw) == 0 {
		return 0, false
	}
	return raw[0].ID, true
}

func (s *Service) FetchRuntime(ctx context.Context, title, mediaType string, year *int) (*int, error) {
	tvRuntime := func() *int {
		id, ok := s.searchFirstID(ctx, "tv", title, year)
		if !ok {
			return nil
		}
		var info tvInfo
		if st, err := s.getJSON(ctx, s.tmdbURL(fmt.Sprintf("/tv/%d", id), nil), &info); err != nil || st != 200 {
			return nil
		}
		v := TotalTVRuntime(info)
		return &v
	}
	switch mediaType {
	case "anime":
		a, err := s.jikanFirst(ctx, title)
		if err == nil && a != nil {
			v := AnimeRuntime(a.Duration, a.Episodes)
			return &v, nil
		}
		return tvRuntime(), nil
	case "tv":
		return tvRuntime(), nil
	default:
		id, ok := s.searchFirstID(ctx, "movie", title, year)
		if !ok {
			return nil, nil
		}
		var d struct{ Runtime *int }
		if st, err := s.getJSON(ctx, s.tmdbURL(fmt.Sprintf("/movie/%d", id), nil), &d); err != nil || st != 200 {
			return nil, nil
		}
		return d.Runtime, nil
	}
}

// FetchAndCachePoster never fails the caller; provider errors read as empty.
func (s *Service) FetchAndCachePoster(ctx context.Context, title, mediaType string, year *int) Metadata {
	md, err := s.FetchPoster(ctx, title, mediaType, year)
	if err != nil {
		slog.Warn("poster fetch failed", "title", title, "err", err)
		return Metadata{Genres: []string{}}
	}
	if err := s.Upsert(ctx, title, mediaType, year, md); err != nil {
		slog.Warn("media cache upsert failed", "err", err)
	}
	return md
}

func (s *Service) FetchAndCacheRuntime(ctx context.Context, title, mediaType string, year *int) *int {
	rt, err := s.FetchRuntime(ctx, title, mediaType, year)
	if err != nil {
		slog.Warn("runtime fetch failed", "title", title, "err", err)
		return nil
	}
	if rt != nil {
		if err := s.Upsert(ctx, title, mediaType, year, Metadata{Runtime: rt}); err != nil {
			slog.Warn("media cache upsert failed", "err", err)
		}
	}
	return rt
}

// Enrich makes sure the cache holds a poster and runtime for a title.
func (s *Service) Enrich(ctx context.Context, title, mediaType string, year *int) {
	cached := s.GetCached(ctx, title, mediaType, year)
	if cached == nil || cached.CoverURL == nil || *cached.CoverURL == "" {
		s.FetchAndCachePoster(ctx, title, mediaType, year)
	}
	if cached == nil || cached.Runtime == nil {
		s.FetchAndCacheRuntime(ctx, title, mediaType, year)
	}
}

// CatalogueMetadata reads metadata for a known TMDB id.
func (s *Service) CatalogueMetadata(ctx context.Context, tmdbID int64, mediaType string) (Metadata, bool) {
	if s.APIKey == "" {
		return Metadata{}, false
	}
	kind := tmdbKind(mediaType)
	var d struct {
		PosterPath *string `json:"poster_path"`
		Overview   *string `json:"overview"`
		Runtime    *int    `json:"runtime"`
		Genres     []struct{ Name string }
		tvInfo
	}
	st, err := s.getJSON(ctx, s.tmdbURL(fmt.Sprintf("/%s/%d", kind, tmdbID), nil), &d)
	if err != nil || st != 200 {
		return Metadata{}, false
	}
	md := Metadata{CoverURL: imageURL("w780", d.PosterPath), Description: d.Overview, Genres: []string{}}
	for _, g := range d.Genres {
		md.Genres = append(md.Genres, g.Name)
	}
	if kind == "movie" {
		md.Runtime = d.Runtime
	} else {
		v := TotalTVRuntime(d.tvInfo)
		md.Runtime = &v
	}
	return md, true
}
