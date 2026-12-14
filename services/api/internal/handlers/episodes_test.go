package handlers_test

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
	"time"

	"github.com/themetamorphosis/lumiere/services/api/internal/config"
	"github.com/themetamorphosis/lumiere/services/api/internal/media"
)

// catalogue is a stand-in for TMDB, TVMaze and Jikan: it answers by path.
func catalogue(t *testing.T, e *env, routes map[string]string) {
	t.Helper()
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		key := r.URL.Path
		if a := r.URL.Query().Get("append_to_response"); a != "" {
			key += "?append"
		}
		if p := r.URL.Query().Get("page"); p != "" {
			key += "?page=" + p
		}
		body, ok := routes[key]
		if !ok {
			w.WriteHeader(404)
			return
		}
		if body == "500" || body == "401" {
			code, _ := strconv.Atoi(body)
			w.WriteHeader(code)
			return
		}
		fmt.Fprint(w, body)
	}))
	t.Cleanup(srv.Close)
	e.media.TMDBBase, e.media.TVMazeBase, e.media.JikanBase = srv.URL, srv.URL, srv.URL
}

func withKey(c *config.Config) { c.TMDBAPIKey = "k" }

// Two seasons and a special; the last episode has not aired.
var dark = map[string]string{
	"/tv/70523": `{"in_production":false,"seasons":[{"season_number":0},{"season_number":1},{"season_number":2}]}`,
	"/tv/70523?append": `{
		"season/0":{"episodes":[{"episode_number":1,"name":"Extras","air_date":"2017-01-01","runtime":5}]},
		"season/1":{"episodes":[{"episode_number":1,"name":"Secrets","air_date":"2017-12-01","runtime":51},
			{"episode_number":2,"air_date":"2017-12-02","runtime":0}]},
		"season/2":{"episodes":[{"episode_number":1,"air_date":"2019-06-21"},{"episode_number":2,"air_date":"2999-01-01"}]}}`,
}

func (e *env) show(t *testing.T, token string, body map[string]any) string {
	t.Helper()
	in := map[string]any{"title": "Dark", "mediaType": "tv", "status": "wishlist"}
	for k, v := range body {
		in[k] = v
	}
	return e.expect(e.do("POST", "/api/v1/watchlist", token, in), 200).Body["id"].(string)
}

// ticks reads an answer's [season, number, plays] rows, without their times.
func ticks(t *testing.T, raw []byte) string {
	t.Helper()
	var body struct {
		Episodes [][]int64 `json:"episodes"`
		Watched  [][]int64 `json:"watched"`
	}
	_ = json.Unmarshal(raw, &body)
	rows := body.Watched
	if rows == nil {
		rows = body.Episodes
	}
	out := []string{}
	for _, r := range rows {
		out = append(out, fmt.Sprintf("%d.%dx%d", r[0], r[1], r[2]))
	}
	return strings.Join(out, " ")
}

func TestTickingFollowsTheStatusRule(t *testing.T) {
	e := setup(t, withKey)
	e.media.APIKey = "k"
	catalogue(t, e, dark)
	s := e.register("a@example.com", "password1")
	id := e.show(t, s.access, map[string]any{"tmdbId": 70523, "running": true})
	base := "/api/v1/watchlist/" + id + "/episodes"

	r := e.expect(e.do("GET", base, s.access, nil), 200)
	if n := len(r.Body["episodes"].([]any)); n != 5 {
		t.Fatalf("episodes: %d %s", n, r.Raw)
	}
	// The catalogue says it has ended.
	if r.Body["running"] != false || r.Body["item"].(map[string]any)["running"] != false {
		t.Fatalf("running: %s", r.Raw)
	}

	r = e.expect(e.do("PUT", base+"/1/1", s.access, nil), 200)
	if r.Body["status"] != "pending" || ticks(t, r.Raw) != "1.1x1" {
		t.Fatalf("first tick: %s", r.Raw)
	}
	r = e.expect(e.do("PUT", base+"/1/1", s.access, nil), 200)
	if ticks(t, r.Raw) != "1.1x2" {
		t.Fatalf("rewatch: %s", r.Raw)
	}
	e.expect(e.do("PUT", base+"/2/2", s.access, nil), 409)

	r = e.expect(e.do("POST", base+"/mark", s.access, map[string]any{"upTo": map[string]int{"season": 2, "number": 1}}), 200)
	// Specials are not part of it, and every aired episode of an ended show finishes it.
	if r.Body["status"] != "watched" || ticks(t, r.Raw) != "1.1x2 1.2x1 2.1x1" {
		t.Fatalf("up to: %s", r.Raw)
	}
	r = e.expect(e.do("DELETE", base+"/1/2", s.access, nil), 200)
	if r.Body["status"] != "pending" || ticks(t, r.Raw) != "1.1x2 2.1x1" {
		t.Fatalf("untick: %s", r.Raw)
	}
	r = e.expect(e.do("POST", base+"/mark", s.access, map[string]any{"season": 1, "watched": false}), 200)
	if ticks(t, r.Raw) != "2.1x1" {
		t.Fatalf("unmark season: %s", r.Raw)
	}
	r = e.expect(e.do("POST", base+"/mark", s.access, map[string]any{"season": 0}), 200)
	if ticks(t, r.Raw) != "0.1x1 2.1x1" {
		t.Fatalf("specials: %s", r.Raw)
	}
	r = e.expect(e.do("POST", base+"/mark", s.access, map[string]any{"episodes": [][]int{{1, 1}, {0, 1}}}), 200)
	if ticks(t, r.Raw) != "0.1x1 1.1x1 2.1x1" {
		t.Fatalf("named: %s", r.Raw)
	}
	// All or nothing: one unaired episode refuses the lot.
	e.expect(e.do("POST", base+"/mark", s.access, map[string]any{"episodes": [][]int{{1, 2}, {2, 2}}}), 409)
	r = e.expect(e.do("GET", base, s.access, nil), 200)
	if ticks(t, r.Raw) != "0.1x1 1.1x1 2.1x1" {
		t.Fatalf("after refusal: %s", r.Raw)
	}
	// The list carries the ticks to the phone.
	r = e.expect(e.do("GET", "/api/v1/watchlist", s.access, nil), 200)
	first, _ := json.Marshal(r.Body["items"].([]any)[0])
	if ticks(t, first) != "0.1x1 1.1x1 2.1x1" {
		t.Fatalf("list: %s", r.Raw)
	}
}

func TestEpisodeRequestsAreChecked(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	other := e.register("b@example.com", "password1")
	id := e.show(t, s.access, map[string]any{"seasons": []int{2}})
	base := "/api/v1/watchlist/" + id + "/episodes"
	// A stranger's title is a 404, on every route.
	e.expect(e.do("GET", base, other.access, nil), 404)
	e.expect(e.do("PUT", base+"/1/1", other.access, nil), 404)
	e.expect(e.do("DELETE", base+"/1/1", other.access, nil), 404)
	e.expect(e.do("POST", base+"/mark", other.access, map[string]any{"season": 1}), 404)
	e.expect(e.do("GET", base, "", nil), 401)
	// With no TMDB key there are no seasons to serve.
	e.expect(e.do("GET", "/api/v1/media/tv/1/seasons/1", "", nil), 503)

	e.expect(e.do("PUT", base+"/x/1", s.access, nil), 422)
	e.expect(e.do("DELETE", base+"/1/-1", s.access, nil), 422)
	e.expect(e.do("PUT", base+"/1/999999", s.access, nil), 422)
	e.expect(e.do("POST", base+"/mark", s.access, map[string]any{}), 422)
	e.expect(e.do("POST", base+"/mark", s.access, map[string]any{"episodes": [][]int{{1}}}), 422)
	e.expect(e.do("POST", base+"/mark", s.access, map[string]any{"season": 1, "upTo": map[string]int{"season": 1, "number": 1}}), 422)
	e.expect(e.do("POST", base+"/mark", s.access, "nonsense"), 422)

	// A show typed by hand needs no catalogue.
	r := e.expect(e.do("POST", base+"/mark", s.access, map[string]any{"season": 1}), 200)
	if r.Body["status"] != "watched" || ticks(t, r.Raw) != "1.1x1 1.2x1" {
		t.Fatalf("typed: %s", r.Raw)
	}
	// Unticking what is not ticked changes nothing.
	before := r.Body["updatedAt"]
	r = e.expect(e.do("DELETE", base+"/3/1", s.access, nil), 200)
	if r.Body["updatedAt"] != before {
		t.Fatalf("unchanged: %s", r.Raw)
	}
}

func TestEpisodesWithoutAList(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	id := e.show(t, s.access, nil)
	base := "/api/v1/watchlist/" + id + "/episodes"
	r := e.expect(e.do("GET", base, s.access, nil), 200)
	if len(r.Body["episodes"].([]any)) != 0 {
		t.Fatalf("no list: %s", r.Raw)
	}
	// One tick can still be recorded, and so can a named set.
	r = e.expect(e.do("PUT", base+"/1/1", s.access, nil), 200)
	if r.Body["status"] != "pending" {
		t.Fatalf("tick: %s", r.Raw)
	}
	e.expect(e.do("POST", base+"/mark", s.access, map[string]any{"episodes": [][]int{{1, 2}}}), 200)
	// But "a season" means nothing without one.
	e.expect(e.do("POST", base+"/mark", s.access, map[string]any{"season": 1}), 503)
}

func TestShowsFromTvmazeAndMyAnimeList(t *testing.T) {
	e := setup(t)
	catalogue(t, e, map[string]string{
		"/shows/7": `{"status":"Running","_embedded":{"episodes":[{"season":1,"number":1,"name":"One","airdate":"2020-01-01","runtime":30},
			{"season":1,"number":null},{"season":1,"number":2,"airdate":""}]}}`,
		"/anime/5":                 `{"data":{"airing":false,"episodes":3,"duration":"23 min per ep"}}`,
		"/anime/5/episodes?page=1": `{"data":[{"mal_id":1,"title":"Start","aired":"2023-09-29T00:00:00+00:00"}],"pagination":{"has_next_page":true}}`,
		"/anime/5/episodes?page=2": `{"data":[{"mal_id":2}],"pagination":{"has_next_page":false}}`,
		"/anime/6":                 `{"data":{}}`,
		"/anime/6/episodes?page=1": "500",
		"/shows/8":                 "500",
	})
	s := e.register("a@example.com", "password1")
	read := func(body map[string]any) resp {
		id := e.show(t, s.access, body)
		return e.expect(e.do("GET", "/api/v1/watchlist/"+id+"/episodes", s.access, nil), 200)
	}
	r := read(map[string]any{"tvmazeId": 7})
	if len(r.Body["episodes"].([]any)) != 2 || r.Body["running"] != true {
		t.Fatalf("tvmaze: %s", r.Raw)
	}
	r = read(map[string]any{"title": "Frieren", "mediaType": "anime", "malId": 5})
	list := r.Body["episodes"].([]any)
	last := list[2].(map[string]any)
	if len(list) != 3 || last["number"] != float64(3) || last["runtime"] != float64(23) {
		t.Fatalf("jikan: %s", r.Raw)
	}
	for _, body := range []map[string]any{
		{"title": "Broken", "mediaType": "anime", "malId": 6},
		{"title": "Gone", "mediaType": "anime", "malId": 404},
		{"title": "Down", "tvmazeId": 8},
		{"title": "No key", "tmdbId": 1},
	} {
		if r := read(body); len(r.Body["episodes"].([]any)) != 0 {
			t.Fatalf("%v: %s", body, r.Raw)
		}
	}
}

func TestFilmsKeepTheDaysTheyWereWatched(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	id := e.show(t, s.access, map[string]any{"title": "Heat", "mediaType": "movie"})
	url := "/api/v1/watchlist/" + id
	r := e.expect(e.do("PATCH", url, s.access, map[string]any{"status": "watched"}), 200)
	if len(r.Body["watchedAt"].([]any)) != 1 {
		t.Fatalf("dated: %s", r.Raw)
	}
	r = e.expect(e.do("PATCH", url, s.access, map[string]any{"status": "watched", "watchedAt": []int64{5, 9}}), 200)
	if len(r.Body["watchedAt"].([]any)) != 2 {
		t.Fatalf("set: %s", r.Raw)
	}
	r = e.expect(e.do("PATCH", url, s.access, map[string]any{"watchedAt": []int64{}, "status": "pending"}), 200)
	if len(r.Body["watchedAt"].([]any)) != 0 {
		t.Fatalf("cleared: %s", r.Raw)
	}
	e.expect(e.do("PATCH", url, s.access, map[string]any{"watchedAt": []int64{-1}}), 422)
	e.expect(e.do("PATCH", url, s.access, map[string]any{"watchedAt": "x"}), 422)
	e.expect(e.do("PATCH", url, s.access, map[string]any{"seasons": []int{-1}}), 422)
	e.expect(e.do("PATCH", url, s.access, map[string]any{"seasons": "x"}), 422)
	e.expect(e.do("PATCH", url, s.access, map[string]any{"tvmazeId": "x"}), 422)
	r = e.expect(e.do("PATCH", url, s.access, map[string]any{"seasons": []int{3}, "tvmazeId": 4, "malId": 5}), 200)
	if r.Body["tvmazeId"] != float64(4) || r.Body["malId"] != float64(5) {
		t.Fatalf("ids: %s", r.Raw)
	}
	r = e.expect(e.do("PATCH", url, s.access, map[string]any{"seasons": nil}), 200)
	if len(r.Body["seasons"].([]any)) != 0 {
		t.Fatalf("seasons: %s", r.Raw)
	}
}

func TestAMovedLibraryBringsItsTicks(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	r := e.expect(e.do("POST", "/api/v1/watchlist/batch", s.access, []map[string]any{
		{"title": "Dark", "mediaType": "tv", "status": "pending", "episodes": [][]int{{1, 1, 2, 77}}, "tvmazeId": 3},
		{"title": "Heat", "mediaType": "movie", "status": "watched", "watchedAt": []int{5}},
	}), 200)
	if r.Body["imported"] != float64(2) {
		t.Fatalf("batch: %s", r.Raw)
	}
	r = e.expect(e.do("GET", "/api/v1/watchlist", s.access, nil), 200)
	all := string(r.Raw)
	if !strings.Contains(all, `"episodes":[[1,1,2,77]]`) || !strings.Contains(all, `"watchedAt":[5]`) || !strings.Contains(all, `"tvmazeId":3`) {
		t.Fatalf("list: %s", all)
	}
	for _, bad := range []any{[][]int{{1, 1, 0, 5}}, [][]int{{1, 1}}, [][]int{{-1, 1, 1, 5}}} {
		e.expect(e.do("POST", "/api/v1/watchlist", s.access, map[string]any{"title": "X", "mediaType": "tv", "status": "pending", "episodes": bad}), 422)
	}
	for _, bad := range []map[string]any{{"seasons": []int{9999999}}, {"watchedAt": []int{-1}}, {"tvmazeId": -1}, {"malId": 0}} {
		bad["title"], bad["mediaType"], bad["status"] = "Y", "tv", "pending"
		e.expect(e.do("POST", "/api/v1/watchlist", s.access, bad), 422)
	}
}

func TestShareLinksShowProgressButNotNotes(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	id := e.show(t, s.access, map[string]any{"seasons": []int{3}, "notes": "secret"})
	e.expect(e.do("POST", "/api/v1/watchlist/"+id+"/episodes/mark", s.access, map[string]any{"episodes": [][]int{{0, 1}, {1, 1}, {1, 2}}}), 200)
	e.show(t, s.access, map[string]any{"title": "Untouched"})
	e.expect(e.do("POST", "/api/v1/share", s.access, map[string]any{"slug": "mine"}), 201)
	r := e.expect(e.do("GET", "/api/v1/public/watchlist/mine", "", nil), 200)
	all := string(r.Raw)
	if strings.Contains(all, "secret") || !strings.Contains(all, `"episodesWatched":2`) ||
		!strings.Contains(all, `"lastEpisode":{"season":1,"number":2}`) || !strings.Contains(all, `"lastEpisode":null`) {
		t.Fatalf("public: %s", all)
	}
}

func TestTheSeasonEndpointServesOneSeason(t *testing.T) {
	e := setup(t, withKey)
	e.media.APIKey = "k"
	catalogue(t, e, dark)
	r := e.expect(e.do("GET", "/api/v1/media/tv/70523/seasons/1?type=tv", "", nil), 200)
	if len(r.Body["episodes"].([]any)) != 2 || len(r.Body["seasons"].([]any)) != 3 || r.Body["running"] != false {
		t.Fatalf("season: %s", r.Raw)
	}
	r = e.expect(e.do("GET", "/api/v1/media/tv/70523/seasons/9", "", nil), 200)
	if len(r.Body["episodes"].([]any)) != 0 {
		t.Fatalf("empty season: %s", r.Raw)
	}
	e.expect(e.do("GET", "/api/v1/media/tv/x/seasons/1", "", nil), 422)
	e.expect(e.do("GET", "/api/v1/media/tv/1/seasons/x", "", nil), 422)
	e.expect(e.do("GET", "/api/v1/media/tv/1/seasons/1?type=book", "", nil), 422)
	e.expect(e.do("GET", "/api/v1/media/tv/404/seasons/1", "", nil), 404)
	// Cached: it answers though TMDB is gone.
	catalogue(t, e, map[string]string{"/tv/5": "500", "/tv/6": `{"seasons":[{"season_number":1}]}`, "/tv/6?append": "500"})
	e.expect(e.do("GET", "/api/v1/media/tv/70523/seasons/2", "", nil), 200)
	e.expect(e.do("GET", "/api/v1/media/tv/5/seasons/1", "", nil), 503)
	e.expect(e.do("GET", "/api/v1/media/tv/6/seasons/1", "", nil), 503)
	e.media.APIKey = ""
	e.expect(e.do("GET", "/api/v1/media/tv/70523/seasons/1", "", nil), 404)
}

func TestEpisodeQueriesFailLoudly(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	id := e.show(t, s.access, map[string]any{"seasons": []int{3}})
	e.expect(e.do("POST", "/api/v1/share", s.access, map[string]any{"slug": "mine"}), 201)
	if _, err := e.pool.Exec(context.Background(), `DROP TABLE "WatchedEpisode"`); err != nil {
		t.Fatal(err)
	}
	base := "/api/v1/watchlist/" + id
	e.expect(e.do("GET", "/api/v1/watchlist", s.access, nil), 500)
	e.expect(e.do("GET", base+"/episodes", s.access, nil), 500)
	e.expect(e.do("PUT", base+"/episodes/1/1", s.access, nil), 500)
	e.expect(e.do("DELETE", base+"/episodes/1/1", s.access, nil), 500)
	e.expect(e.do("PATCH", base, s.access, map[string]any{"title": "New"}), 500)
	e.expect(e.do("POST", "/api/v1/watchlist", s.access, map[string]any{"title": "Z", "mediaType": "tv", "status": "pending", "episodes": [][]int{{1, 1, 1, 1}}}), 500)
	e.expect(e.do("POST", "/api/v1/watchlist/batch", s.access, []map[string]any{
		{"title": "W", "mediaType": "tv", "status": "pending", "episodes": [][]int{{1, 1, 1, 1}}}}), 500)
	e.expect(e.do("GET", "/api/v1/public/watchlist/mine", "", nil), 500)
}

func (e *env) exec(t *testing.T, sql string, args ...any) {
	t.Helper()
	if _, err := e.pool.Exec(context.Background(), sql, args...); err != nil {
		t.Fatal(err)
	}
}

// whileLocked sends a request while another change holds the title's row, then lets that change land.
func (e *env) whileLocked(t *testing.T, sql, id string, send func() resp) resp {
	t.Helper()
	ctx := context.Background()
	tx, err := e.pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := tx.Exec(ctx, sql, id); err != nil {
		t.Fatal(err)
	}
	done := make(chan resp)
	go func() { done <- send() }()
	time.Sleep(300 * time.Millisecond)
	if err := tx.Commit(ctx); err != nil {
		t.Fatal(err)
	}
	return <-done
}

func TestATitleThatChangesUnderATick(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	id := e.show(t, s.access, map[string]any{"seasons": []int{3}})
	tick := func() resp { return e.do("PUT", "/api/v1/watchlist/"+id+"/episodes/1/1", s.access, nil) }
	// A title that cannot be read back is an error, not a tick.
	e.expect(e.whileLocked(t, `UPDATE "WatchlistItem" SET genres='{NULL}' WHERE id=$1`, id, tick), 500)
	e.expect(tick(), 500)
	e.expect(e.do("GET", "/api/v1/watchlist/"+id+"/episodes", s.access, nil), 500)
	e.exec(t, `UPDATE "WatchlistItem" SET genres='{}' WHERE id=$1`, id)
	// Deleted meanwhile.
	e.expect(e.whileLocked(t, `DELETE FROM "WatchlistItem" WHERE id=$1`, id, tick), 404)
}

func TestTicksThatCannotBeReadOrSaved(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	// A catalogue's word on "running" that cannot be saved is an error.
	catalogue(t, e, map[string]string{"/shows/7": `{"status":"Running","_embedded":{"episodes":[]}}`})
	id := e.show(t, s.access, map[string]any{"tvmazeId": 7})
	e.exec(t, `CREATE FUNCTION refuse() RETURNS trigger AS $$ BEGIN RAISE EXCEPTION 'no'; END $$ LANGUAGE plpgsql`)
	e.exec(t, `CREATE TRIGGER refuse BEFORE UPDATE OF running ON "WatchlistItem" FOR EACH ROW EXECUTE FUNCTION refuse()`)
	e.expect(e.do("GET", "/api/v1/watchlist/"+id+"/episodes", s.access, nil), 500)
	e.exec(t, `DROP TRIGGER refuse ON "WatchlistItem"`)
	// Ticks that cannot be read back undo the whole change.
	e.expect(e.do("PUT", "/api/v1/watchlist/"+id+"/episodes/1/1", s.access, nil), 200)
	e.exec(t, `ALTER TABLE "WatchedEpisode" ALTER COLUMN plays DROP NOT NULL`)
	e.exec(t, `UPDATE "WatchedEpisode" SET plays = NULL`)
	e.expect(e.do("DELETE", "/api/v1/watchlist/"+id+"/episodes/1/2", s.access, nil), 500)
}

func TestACatalogueThatRefusesOrIsSlow(t *testing.T) {
	e := setup(t, withKey)
	e.media.APIKey = "k"
	catalogue(t, e, map[string]string{
		"/tv/9":                    "401",
		"/anime/5":                 `{"data":{}}`,
		"/anime/5/episodes?page=1": `{"data":[],"pagination":{"has_next_page":true}}`,
	})
	e.expect(e.do("GET", "/api/v1/media/tv/9/seasons/1", "", nil), 503)
	// Jikan's pages are spaced out, and a caller who has gone is not waited for.
	ctx, cancel := context.WithTimeout(context.Background(), 150*time.Millisecond)
	defer cancel()
	mal := int64(5)
	if _, err := e.media.Episodes(ctx, media.ShowRef{MediaType: "anime", MalID: &mal}); err == nil {
		t.Fatal("expected the context's error")
	}
}
