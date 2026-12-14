package media

import (
	"context"
	"fmt"
	"math"
	"net/http"
	"slices"
	"strings"
	"time"
)

// A show's list of episodes, kept in Redis as long as details are.
const episodesTTL = 6 * time.Hour

// MyAnimeList pages hold a hundred; this is more than the longest show.
const jikanPages = 20

// Episode is one episode as a catalogue lists it. Season 0 holds the specials.
type Episode struct {
	Season  int     `json:"season"`
	Number  int     `json:"number"`
	Name    *string `json:"name"`
	AirDate *string `json:"airDate"`
	Runtime *int    `json:"runtime"`
}

// Show is a show's episodes, its season numbers, and whether more are coming.
type Show struct {
	Seasons  []int     `json:"seasons"`
	Running  bool      `json:"running"`
	Episodes []Episode `json:"episodes"`
}

// ShowRef is the ids a show goes by.
type ShowRef struct {
	MediaType string
	TmdbID    *int64
	TvmazeID  *int64
	MalID     *int64
}

// Episodes reads a show's list from whichever catalogue knows it: TMDB with a
// key, else TVMaze or MyAnimeList by their own ids. ErrNotFound means none does.
func (s *Service) Episodes(ctx context.Context, ref ShowRef) (*Show, error) {
	switch {
	case ref.TmdbID != nil && s.APIKey != "":
		return s.cachedShow(ctx, "tmdb", *ref.TmdbID, s.tmdbShow)
	case ref.TvmazeID != nil && ref.MediaType == "tv":
		return s.cachedShow(ctx, "tvmaze", *ref.TvmazeID, s.tvmazeShow)
	case ref.MalID != nil && ref.MediaType == "anime":
		return s.cachedShow(ctx, "mal", *ref.MalID, s.malShow)
	}
	return nil, ErrNotFound
}

func (s *Service) cachedShow(ctx context.Context, source string, id int64, fetch func(context.Context, int64) (*Show, error)) (*Show, error) {
	key := fmt.Sprintf("episodes:%s:%d", source, id)
	var cached Show
	if s.Cache.GetJSON(ctx, key, &cached) {
		return &cached, nil
	}
	show, err := fetch(ctx, id)
	if err != nil {
		return nil, err
	}
	s.Cache.SetJSON(ctx, key, show, episodesTTL)
	return show, nil
}

// read asks a catalogue for JSON and names what went wrong.
func (s *Service) read(ctx context.Context, rawURL string, dst any) error {
	status, err := s.getJSON(ctx, rawURL, dst)
	switch {
	case status == http.StatusNotFound:
		return ErrNotFound
	case status == http.StatusUnauthorized || status == http.StatusForbidden:
		return ErrCredentials
	case err != nil || status != http.StatusOK:
		return fmt.Errorf("%w: status %d err %v", ErrUpstream, status, err)
	}
	return nil
}

func text(v string) *string {
	if v == "" {
		return nil
	}
	return &v
}

func minutes(v int) *int {
	if v <= 0 {
		return nil
	}
	return &v
}

func (s *Service) tmdbShow(ctx context.Context, id int64) (*Show, error) {
	var about struct {
		InProduction bool `json:"in_production"`
		Seasons      []struct {
			Number int `json:"season_number"`
		}
	}
	path := fmt.Sprintf("/tv/%d", id)
	if err := s.read(ctx, s.tmdbURL(path, nil), &about); err != nil {
		return nil, err
	}
	show := &Show{Running: about.InProduction, Seasons: []int{}, Episodes: []Episode{}}
	for _, season := range about.Seasons {
		show.Seasons = append(show.Seasons, season.Number)
	}
	// TMDB appends at most twenty seasons to one answer.
	for chunk := range slices.Chunk(show.Seasons, 20) {
		names := make([]string, len(chunk))
		for i, n := range chunk {
			names[i] = fmt.Sprintf("season/%d", n)
		}
		var body map[string]any
		url := s.tmdbURL(path, map[string][]string{"append_to_response": {strings.Join(names, ",")}})
		if err := s.read(ctx, url, &body); err != nil {
			return nil, err
		}
		for i, n := range chunk {
			season, _ := body[names[i]].(map[string]any)
			list, _ := season["episodes"].([]any)
			for _, raw := range list {
				e, _ := raw.(map[string]any)
				number, _ := e["episode_number"].(float64)
				name, _ := e["name"].(string)
				aired, _ := e["air_date"].(string)
				runtime, _ := e["runtime"].(float64)
				show.Episodes = append(show.Episodes, Episode{n, int(number), text(name), text(aired), minutes(int(runtime))})
			}
		}
	}
	return show, nil
}

func (s *Service) tvmazeShow(ctx context.Context, id int64) (*Show, error) {
	var body struct {
		Status   string
		Embedded struct {
			Episodes []struct {
				Season, Runtime int
				Number          *int
				Name, Airdate   string
			}
		} `json:"_embedded"`
	}
	if err := s.read(ctx, fmt.Sprintf("%s/shows/%d?embed=episodes", s.TVMazeBase, id), &body); err != nil {
		return nil, err
	}
	show := &Show{Running: body.Status != "Ended", Seasons: []int{}, Episodes: []Episode{}}
	for _, e := range body.Embedded.Episodes {
		if e.Number == nil {
			continue
		}
		show.Episodes = append(show.Episodes, Episode{e.Season, *e.Number, text(e.Name), text(e.Airdate), minutes(e.Runtime)})
		if !slices.Contains(show.Seasons, e.Season) {
			show.Seasons = append(show.Seasons, e.Season)
		}
	}
	return show, nil
}

// MyAnimeList has one season to an entry, and often knows how many episodes
// there are before it has named them all.
func (s *Service) malShow(ctx context.Context, id int64) (*Show, error) {
	var about struct {
		Data struct {
			Airing   bool
			Episodes int
			Duration string
		}
	}
	if err := s.read(ctx, fmt.Sprintf("%s/anime/%d", s.JikanBase, id), &about); err != nil {
		return nil, err
	}
	one := 1
	each := minutes(int(math.Round(float64(AnimeRuntime(about.Data.Duration, &one)))))
	listed := map[int]Episode{}
	total := about.Data.Episodes
	for page := 1; page <= jikanPages; page++ {
		var body struct {
			Data []struct {
				Number int `json:"mal_id"`
				Title  string
				Aired  string
			}
			Pagination struct {
				HasNext bool `json:"has_next_page"`
			}
		}
		if err := s.read(ctx, fmt.Sprintf("%s/anime/%d/episodes?page=%d", s.JikanBase, id, page), &body); err != nil {
			return nil, err
		}
		for _, e := range body.Data {
			aired, _, _ := strings.Cut(e.Aired, "T")
			listed[e.Number] = Episode{1, e.Number, text(e.Title), text(aired), each}
			total = max(total, e.Number)
		}
		if !body.Pagination.HasNext {
			break
		}
		// Jikan answers three requests a second.
		select {
		case <-ctx.Done():
			return nil, ctx.Err()
		case <-time.After(400 * time.Millisecond):
		}
	}
	show := &Show{Running: about.Data.Airing, Seasons: []int{1}, Episodes: []Episode{}}
	for n := 1; n <= total; n++ {
		e, ok := listed[n]
		if !ok {
			e = Episode{Season: 1, Number: n, Runtime: each}
		}
		show.Episodes = append(show.Episodes, e)
	}
	return show, nil
}
