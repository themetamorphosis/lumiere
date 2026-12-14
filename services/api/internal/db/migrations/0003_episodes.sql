-- Episodes: what was watched, by season and number so it survives a change of
-- catalogue; the ids a show goes by elsewhere; and the days a film was watched.

ALTER TABLE "WatchlistItem" ADD COLUMN IF NOT EXISTS "tvmazeId" BIGINT;
ALTER TABLE "WatchlistItem" ADD COLUMN IF NOT EXISTS "malId" BIGINT;
-- Episodes per season, for a show typed by hand.
ALTER TABLE "WatchlistItem" ADD COLUMN IF NOT EXISTS seasons INTEGER[] NOT NULL DEFAULT '{}';
-- When a film was watched, in epoch milliseconds.
ALTER TABLE "WatchlistItem" ADD COLUMN IF NOT EXISTS "watchedAt" BIGINT[] NOT NULL DEFAULT '{}';

CREATE TABLE IF NOT EXISTS "WatchedEpisode" (
    "itemId"  VARCHAR NOT NULL REFERENCES "WatchlistItem"(id) ON DELETE CASCADE,
    season    INTEGER NOT NULL,
    number    INTEGER NOT NULL,
    plays     INTEGER NOT NULL DEFAULT 1,
    "lastAt"  BIGINT NOT NULL,
    PRIMARY KEY ("itemId", season, number)
);
