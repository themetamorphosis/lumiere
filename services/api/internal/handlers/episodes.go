package handlers

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"slices"
	"strconv"
	"time"

	"github.com/go-chi/chi/v5"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgconn"

	"github.com/themetamorphosis/lumiere/services/api/internal/db"
	"github.com/themetamorphosis/lumiere/services/api/internal/httpx"
	"github.com/themetamorphosis/lumiere/services/api/internal/media"
	"github.com/themetamorphosis/lumiere/services/api/internal/models"
)

const (
	maxSeason   = 100000
	maxEpisode  = 100000
	maxSeasons  = 100
	maxPerList  = 20000
	maxWatches  = 1000
	notAired    = "That episode hasn't aired yet."
	noEpisodes  = "The list of episodes is unavailable. Try again later."
	itemMissing = "Watchlist item not found"
)

type queryer interface {
	Query(context.Context, string, ...any) (pgx.Rows, error)
}

type execer interface {
	Exec(context.Context, string, ...any) (pgconn.CommandTag, error)
}

type ref struct{ season, number int }

// validWatched checks a film's dates, a typed show's season sizes and a set of ticks.
func validWatched(v *httpx.Validation, prefix string, watchedAt []int64, seasons []int, episodes []models.Tick) {
	if len(watchedAt) > maxWatches || slices.ContainsFunc(watchedAt, func(at int64) bool { return at < 0 }) {
		v.Add(prefix+"watchedAt", "Input should be a list of times")
	}
	if len(seasons) > maxSeasons || slices.ContainsFunc(seasons, func(n int) bool { return n < 0 || n > 5000 }) {
		v.Add(prefix+"seasons", "Input should be a list of episode counts")
	}
	if len(episodes) > maxPerList || slices.ContainsFunc(episodes, func(t models.Tick) bool {
		return len(t) != 4 || !inRange(t[0], maxSeason) || !inRange(t[1], maxEpisode) || !inRange(t[2], maxWatches) || t[2] < 1 || t[3] < 0
	}) {
		v.Add(prefix+"episodes", "Input should be rows of season, number, plays and time")
	}
}

func inRange(n int64, max int) bool { return n >= 0 && n <= int64(max) }

func saveTicks(ctx context.Context, x execer, itemID string, ticks []models.Tick) error {
	for _, t := range ticks {
		if _, err := x.Exec(ctx, `INSERT INTO "WatchedEpisode" ("itemId", season, number, plays, "lastAt")
			VALUES ($1,$2,$3,$4,$5) ON CONFLICT DO NOTHING`, itemID, t[0], t[1], t[2], t[3]); err != nil {
			return err
		}
	}
	return nil
}

// ticksWhere reads ticks by item id, for one item or for everything a user has.
func ticksWhere(ctx context.Context, q queryer, where string, arg any) (map[string][]models.Tick, error) {
	rows, err := q.Query(ctx, `SELECT w."itemId", w.season, w.number, w.plays, w."lastAt" FROM "WatchedEpisode" w
		JOIN "WatchlistItem" i ON i.id = w."itemId" WHERE `+where+` ORDER BY w.season, w.number`, arg)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := map[string][]models.Tick{}
	for rows.Next() {
		var id string
		var season, number, plays, at int64
		if err := rows.Scan(&id, &season, &number, &plays, &at); err != nil {
			return nil, err
		}
		out[id] = append(out[id], models.Tick{season, number, plays, at})
	}
	return out, rows.Err()
}

func withTicks(ctx context.Context, q queryer, it *models.WatchlistItem) error {
	found, err := ticksWhere(ctx, q, `i.id = $1`, it.ID)
	if err != nil {
		return err
	}
	it.Episodes = found[it.ID]
	if it.Episodes == nil {
		it.Episodes = []models.Tick{}
	}
	return nil
}

// showOf is the episodes of a title: the ones typed for it, else a catalogue's.
func (s *Server) showOf(ctx context.Context, it *models.WatchlistItem) (*media.Show, error) {
	if len(it.Seasons) > 0 {
		show := &media.Show{Running: it.Running, Seasons: []int{}, Episodes: []media.Episode{}}
		for i, count := range it.Seasons {
			show.Seasons = append(show.Seasons, i+1)
			for n := 1; n <= count; n++ {
				show.Episodes = append(show.Episodes, media.Episode{Season: i + 1, Number: n})
			}
		}
		return show, nil
	}
	return s.Media.Episodes(ctx, media.ShowRef{MediaType: it.MediaType, TmdbID: it.TmdbID, TvmazeID: it.TvmazeID, MalID: it.MalID})
}

// aired is the episodes that can be ticked on a day. An undated one counts
// unless the show may still be making it: running, with dates, and nothing
// after it aired. The phone applies the same rule.
func aired(list []media.Episode, running bool, today string) []ref {
	dated, latest := false, ref{-1, -1}
	for _, e := range list {
		if e.AirDate != nil {
			dated = true
			if *e.AirDate <= today && before(latest, ref{e.Season, e.Number}) {
				latest = ref{e.Season, e.Number}
			}
		}
	}
	out := []ref{}
	for _, e := range list {
		r := ref{e.Season, e.Number}
		if e.AirDate != nil && *e.AirDate <= today || e.AirDate == nil && (!running || !dated || before(r, latest)) {
			out = append(out, r)
		}
	}
	return out
}

func before(a, b ref) bool { return a.season < b.season || a.season == b.season && a.number < b.number }

// statusAfter is where a show stands after a tick or an untick (the phone's StatusRule).
func statusAfter(status string, ticked, complete, running bool) string {
	switch {
	case !ticked:
		if status == "watched" {
			return "pending"
		}
	case complete && !running:
		return "watched"
	case status == "wishlist":
		return "pending"
	}
	return status
}

func (s *Server) ownedItem(r *http.Request) (*models.WatchlistItem, error) {
	return models.ScanWatchlistItem(s.DB.QueryRow(r.Context(), `SELECT `+models.WatchlistColumns+`
		FROM "WatchlistItem" WHERE id=$1 AND "userId"=$2`, chi.URLParam(r, "id"), currentUser(r).ID))
}

// GET /watchlist/{id}/episodes
func (s *Server) listEpisodes(w http.ResponseWriter, r *http.Request) {
	it, err := s.ownedItem(r)
	if db.IsNoRows(err) {
		httpx.Error(w, 404, itemMissing)
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	show, err := s.showOf(r.Context(), it)
	if err != nil {
		// Without a list the ticks are still worth showing.
		if !errors.Is(err, media.ErrNotFound) {
			slog.Warn("episode list failed", "item", it.ID, "err", err)
		}
		show = &media.Show{Running: it.Running, Seasons: []int{}, Episodes: []media.Episode{}}
	} else if show.Running != it.Running {
		// What a catalogue knows of a show is not an edit, so updatedAt stays.
		it.Running = show.Running
		if _, err := s.DB.Exec(r.Context(), `UPDATE "WatchlistItem" SET running=$2 WHERE id=$1`, it.ID, it.Running); err != nil {
			s.internal(w, r, err)
			return
		}
	}
	if err := withTicks(r.Context(), s.DB, it); err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, map[string]any{"episodes": show.Episodes, "watched": it.Episodes, "running": show.Running, "item": it})
}

// change is what one request does to a title's ticks.
type change struct {
	watched bool
	// again counts a rewatch of an episode already ticked.
	again bool
	// pick chooses the episodes, given those that have aired.
	pick func(aired []ref) []ref
	// listed says the choice is made from the list, so there has to be one.
	listed bool
}

func (s *Server) changeTicks(w http.ResponseWriter, r *http.Request, c change) {
	ctx := r.Context()
	it, err := s.ownedItem(r)
	if db.IsNoRows(err) {
		httpx.Error(w, 404, itemMissing)
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	// The catalogue is asked before the row is locked.
	show, err := s.showOf(ctx, it)
	if err != nil {
		if c.listed {
			httpx.Error(w, 503, noEpisodes)
			return
		}
		show = &media.Show{Running: it.Running}
	}
	now := time.Now()
	today := now.Format(time.DateOnly)
	can := aired(show.Episodes, show.Running, today)
	known := map[ref]bool{}
	for _, e := range show.Episodes {
		known[ref{e.Season, e.Number}] = true
	}
	picked := c.pick(can)
	if c.watched && slices.ContainsFunc(picked, func(p ref) bool { return known[p] && !slices.Contains(can, p) }) {
		httpx.Error(w, 409, notAired)
		return
	}

	err = pgx.BeginFunc(ctx, s.DB, func(tx pgx.Tx) error {
		locked, err := s.lockedItem(r, tx)
		if err != nil {
			return err
		}
		it = locked
		changed := false
		for _, p := range picked {
			var tag pgconn.CommandTag
			switch {
			case !c.watched:
				tag, err = tx.Exec(ctx, `DELETE FROM "WatchedEpisode" WHERE "itemId"=$1 AND season=$2 AND number=$3`, it.ID, p.season, p.number)
			case c.again:
				tag, err = tx.Exec(ctx, `INSERT INTO "WatchedEpisode" AS w ("itemId", season, number, plays, "lastAt") VALUES ($1,$2,$3,1,$4)
					ON CONFLICT ("itemId", season, number) DO UPDATE SET plays = w.plays + 1, "lastAt" = $4`, it.ID, p.season, p.number, now.UnixMilli())
			default:
				tag, err = tx.Exec(ctx, `INSERT INTO "WatchedEpisode" ("itemId", season, number, plays, "lastAt") VALUES ($1,$2,$3,1,$4)
					ON CONFLICT DO NOTHING`, it.ID, p.season, p.number, now.UnixMilli())
			}
			if err != nil {
				return err
			}
			changed = changed || tag.RowsAffected() > 0
		}
		if err := withTicks(ctx, tx, it); err != nil {
			return err
		}
		if !changed {
			return nil
		}
		ticked := map[ref]bool{}
		for _, t := range it.Episodes {
			ticked[ref{int(t[0]), int(t[1])}] = true
		}
		regular, complete := 0, true
		for _, a := range can {
			if a.season > 0 {
				regular++
				complete = complete && ticked[a]
			}
		}
		it.Running = show.Running
		it.Status = statusAfter(it.Status, c.watched, regular > 0 && complete, it.Running)
		return tx.QueryRow(ctx, `UPDATE "WatchlistItem" SET status=$2, running=$3, "updatedAt"=now() WHERE id=$1 RETURNING "updatedAt"`,
			it.ID, it.Status, it.Running).Scan(&it.UpdatedAt)
	})
	if db.IsNoRows(err) {
		httpx.Error(w, 404, itemMissing)
		return
	}
	if err != nil {
		s.internal(w, r, err)
		return
	}
	httpx.JSON(w, 200, it)
}

func pathEpisode(w http.ResponseWriter, r *http.Request) (ref, bool) {
	v := &httpx.Validation{}
	number := func(name string, max int) int {
		n, err := strconv.Atoi(chi.URLParam(r, name))
		if err != nil || n < 0 || n > max {
			v.Add(name, "Input should be a whole number")
		}
		return n
	}
	found := ref{number("season", maxSeason), number("number", maxEpisode)}
	if !v.OK() {
		v.Write(w)
		return ref{}, false
	}
	return found, true
}

func (s *Server) oneEpisode(watched bool) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		found, ok := pathEpisode(w, r)
		if !ok {
			return
		}
		s.changeTicks(w, r, change{watched: watched, again: watched, pick: func([]ref) []ref { return []ref{found} }})
	}
}

// POST /watchlist/{id}/episodes/mark — {"upTo":{…}}, {"season":n} or {"episodes":[[s,n],…]},
// with "watched": false to take ticks back. One transaction.
func (s *Server) markEpisodes(w http.ResponseWriter, r *http.Request) {
	var in struct {
		UpTo *struct {
			Season int `json:"season"`
			Number int `json:"number"`
		} `json:"upTo"`
		Season   *int    `json:"season"`
		Episodes [][]int `json:"episodes"`
		Watched  *bool   `json:"watched"`
	}
	if !httpx.Decode(w, r, &in) {
		return
	}
	v := &httpx.Validation{}
	given := 0
	for _, set := range []bool{in.UpTo != nil, in.Season != nil, in.Episodes != nil} {
		if set {
			given++
		}
	}
	if given != 1 {
		v.Add("episodes", "Give one of upTo, season or episodes")
	}
	if len(in.Episodes) > maxPerList || slices.ContainsFunc(in.Episodes, func(e []int) bool {
		return len(e) != 2 || !inRange(int64(e[0]), maxSeason) || !inRange(int64(e[1]), maxEpisode)
	}) {
		v.Add("episodes", "Input should be rows of season and number")
	}
	if !v.OK() {
		v.Write(w)
		return
	}
	c := change{watched: in.Watched == nil || *in.Watched, listed: in.Episodes == nil}
	c.pick = func(can []ref) []ref {
		out := []ref{}
		for _, e := range in.Episodes {
			out = append(out, ref{e[0], e[1]})
		}
		for _, a := range can {
			switch {
			// Up to a special means the specials up to it, and nothing else.
			case in.UpTo != nil && !before(ref{in.UpTo.Season, in.UpTo.Number}, a) && (a.season > 0) == (in.UpTo.Season > 0):
				out = append(out, a)
			case in.Season != nil && a.season == *in.Season:
				out = append(out, a)
			}
		}
		return out
	}
	s.changeTicks(w, r, c)
}

// GET /media/tv/{id}/seasons/{n}?type=
func (s *Server) season(w http.ResponseWriter, r *http.Request) {
	v := &httpx.Validation{}
	id, err := strconv.ParseInt(chi.URLParam(r, "id"), 10, 64)
	if err != nil {
		v.AddQuery("id", "Input should be a valid integer")
	}
	n, err := strconv.Atoi(chi.URLParam(r, "n"))
	if err != nil {
		v.AddQuery("n", "Input should be a valid integer")
	}
	t := mediaTypeParam(r, v)
	if !v.OK() {
		v.Write(w)
		return
	}
	if !s.requireCatalogue(w) {
		return
	}
	show, err := s.Media.Episodes(r.Context(), media.ShowRef{MediaType: t, TmdbID: &id})
	switch {
	case errors.Is(err, media.ErrNotFound):
		httpx.Error(w, 404, "Media not found on TMDB")
	case err != nil:
		s.catalogueError(w, "season", err)
	default:
		episodes := []media.Episode{}
		for _, e := range show.Episodes {
			if e.Season == n {
				episodes = append(episodes, e)
			}
		}
		httpx.JSON(w, 200, map[string]any{"season": n, "seasons": show.Seasons, "running": show.Running, "episodes": episodes})
	}
}
