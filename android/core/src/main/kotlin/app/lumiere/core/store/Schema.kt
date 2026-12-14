package app.lumiere.core.store

/**
 * The database, one list of statements per version: step i takes it from
 * version i to i + 1. A step that has shipped is never edited; add another.
 *
 * `title_key` (the title in lower case) gives a typed title its identity, as the
 * server does; `title_sort` and `search_text` also drop accents. They are
 * columns because SQLite's own lower() only knows ASCII.
 */
internal val MIGRATIONS: List<List<String>> =
    listOf(
        listOf(
            """
            CREATE TABLE item (
              id TEXT PRIMARY KEY,
              title TEXT NOT NULL,
              title_key TEXT NOT NULL,
              title_sort TEXT NOT NULL,
              search_text TEXT NOT NULL,
              media_type TEXT NOT NULL CHECK (media_type IN ('movie','tv','anime')),
              status TEXT NOT NULL CHECK (status IN ('watched','pending','wishlist')),
              favorite INTEGER NOT NULL DEFAULT 0,
              genres TEXT NOT NULL DEFAULT '[]',
              notes TEXT,
              description TEXT,
              year INTEGER,
              end_year INTEGER,
              running INTEGER NOT NULL DEFAULT 0,
              tmdb_id INTEGER,
              runtime INTEGER,
              cover_url TEXT,
              poster_file TEXT,
              backdrop_file TEXT,
              needs_enrich INTEGER NOT NULL DEFAULT 0,
              remote_id TEXT,
              created_at INTEGER NOT NULL,
              updated_at INTEGER NOT NULL
            )
            """,
            // The same identity rules as the server (0001_baseline.sql).
            "CREATE UNIQUE INDEX item_catalogue ON item (media_type, tmdb_id) WHERE tmdb_id IS NOT NULL",
            "CREATE UNIQUE INDEX item_manual ON item (media_type, title_key, ifnull(year, -1)) WHERE tmdb_id IS NULL",
            "CREATE INDEX item_updated ON item (updated_at DESC)",
            "CREATE INDEX item_shelf ON item (media_type, status, updated_at DESC)",
            // No foreign key: a deleted title's history stays, so an undo brings it all back.
            "CREATE TABLE activity (id INTEGER PRIMARY KEY, item_id TEXT NOT NULL, kind TEXT NOT NULL, at INTEGER NOT NULL)",
            "CREATE INDEX activity_at ON activity (at DESC)",
        ),
        listOf(
            // What the catalogues answered, so Discover and a title's page open offline.
            "CREATE TABLE catalogue_cache (key TEXT PRIMARY KEY, json TEXT NOT NULL, fetched_at INTEGER NOT NULL)",
            // How often fetching a title's details has failed; after a few it is left alone.
            "ALTER TABLE item ADD COLUMN enrich_tries INTEGER NOT NULL DEFAULT 0",
        ),
        listOf(
            // The catalogue's episodes: a cache, so a show's page opens offline.
            """
            CREATE TABLE episode (
              item_id TEXT NOT NULL, season INTEGER NOT NULL, number INTEGER NOT NULL,
              name TEXT, air_date TEXT, runtime INTEGER,
              PRIMARY KEY (item_id, season, number)
            )
            """,
            // What the person watched. By season and number, not a catalogue's id, so it survives a
            // change of source. No foreign key: a deleted title keeps its ticks for an undo.
            """
            CREATE TABLE episode_watch (
              item_id TEXT NOT NULL, season INTEGER NOT NULL, number INTEGER NOT NULL,
              plays INTEGER NOT NULL DEFAULT 1, last_at INTEGER NOT NULL,
              PRIMARY KEY (item_id, season, number)
            )
            """,
            // Which show to ask TVMaze or Jikan for.
            "ALTER TABLE item ADD COLUMN tvmaze_id INTEGER",
            "ALTER TABLE item ADD COLUMN mal_id INTEGER",
            // Episodes per season, for a show typed by hand.
            "ALTER TABLE item ADD COLUMN seasons TEXT NOT NULL DEFAULT '[]'",
            // When a film was watched, each time.
            "ALTER TABLE item ADD COLUMN watches TEXT NOT NULL DEFAULT '[]'",
        ),
    )
