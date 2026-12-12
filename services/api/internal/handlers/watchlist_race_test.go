package handlers_test

import (
	"context"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

// holdRow locks the item's row the way a concurrent writer would: it sets a field in a transaction
// that stays open, so another request that reads the row first and writes it afterwards is left
// holding a stale copy. release commits, once the other request is waiting on the lock.
func (e *env) holdRow(id, set string) (release func()) {
	e.t.Helper()
	ctx := context.Background()
	tx, err := e.pool.Begin(ctx)
	if err != nil {
		e.t.Fatal(err)
	}
	if _, err := tx.Exec(ctx, `UPDATE "WatchlistItem" SET `+set+` WHERE id=$1`, id); err != nil {
		e.t.Fatal(err)
	}
	return func() {
		e.t.Helper()
		deadline := time.Now().Add(5 * time.Second)
		for {
			var waiting int
			if err := e.pool.QueryRow(ctx, `SELECT count(*) FROM pg_stat_activity WHERE wait_event_type='Lock'`).Scan(&waiting); err != nil {
				e.t.Fatal(err)
			}
			if waiting > 0 {
				break
			}
			if time.Now().After(deadline) {
				e.t.Fatal("the request never waited on the row")
			}
			time.Sleep(10 * time.Millisecond)
		}
		if err := tx.Commit(ctx); err != nil {
			e.t.Fatal(err)
		}
	}
}

func (e *env) item(token, id string) map[string]any {
	e.t.Helper()
	list := e.expect(e.do("GET", "/api/v1/watchlist?limit=0", token, nil), 200)
	for _, it := range list.Body["items"].([]any) {
		if m := it.(map[string]any); m["id"] == id {
			return m
		}
	}
	e.t.Fatalf("item %s not found: %s", id, list.Raw)
	return nil
}

// Two updates that each change one field must both land, even when they overlap: the second
// must not write back the first's old values for the fields it never touched.
func TestWatchlistPatchKeepsAConcurrentChange(t *testing.T) {
	e := setup(t)
	s := e.register("a@example.com", "password1")
	created := e.expect(e.do("POST", "/api/v1/watchlist", s.access, map[string]any{
		"title": "Heat", "mediaType": "movie", "status": "watched", "year": 1995, "notes": "first"}), 200)
	id := created.Body["id"].(string)

	release := e.holdRow(id, `notes='from another request'`)
	done := make(chan resp, 1)
	go func() {
		done <- e.do("PATCH", "/api/v1/watchlist/"+id, s.access, map[string]any{"description": "A heist."})
	}()
	release()
	if r := <-done; r.Code != 200 {
		t.Fatalf("patch: %d %s", r.Code, r.Raw)
	}
	got := e.item(s.access, id)
	if got["notes"] != "from another request" || got["description"] != "A heist." {
		t.Fatalf("an update was lost: notes=%v description=%v", got["notes"], got["description"])
	}
}

// Filling in missing catalogue details must not overwrite what the person typed meanwhile.
func TestEnrichmentKeepsAConcurrentEdit(t *testing.T) {
	e := setup(t)
	gate := make(chan struct{})
	tmdb := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		<-gate
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"poster_path":"/p.jpg","overview":"From the catalogue.","runtime":170,"genres":[{"name":"Crime"}]}`))
	}))
	t.Cleanup(tmdb.Close)
	e.media.APIKey, e.media.TMDBBase = "k", tmdb.URL
	s := e.register("a@example.com", "password1")
	created := e.expect(e.do("POST", "/api/v1/watchlist", s.access, map[string]any{
		"title": "Heat", "mediaType": "movie", "status": "watched", "year": 1995, "tmdbId": 949}), 200)
	id := created.Body["id"].(string)

	// The person writes a description while the catalogue is still being asked.
	release := e.holdRow(id, `description='mine'`)
	close(gate)
	release()

	deadline := time.Now().Add(5 * time.Second)
	for e.item(s.access, id)["coverUrl"] == nil {
		if time.Now().After(deadline) {
			t.Fatal("the title was never enriched")
		}
		time.Sleep(20 * time.Millisecond)
	}
	if got := e.item(s.access, id)["description"]; got != "mine" {
		t.Fatalf("enrichment overwrote the description: %v", got)
	}
}
