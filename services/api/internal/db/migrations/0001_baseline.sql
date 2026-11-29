-- Baseline schema, equal to the Python service's Alembic head.
--
-- Written entirely with IF NOT EXISTS so it is a no-op on a database that the
-- Python API already created: switching to the Go service needs no data
-- migration. On an empty database it creates everything.

CREATE TABLE IF NOT EXISTS "User" (
    id                       VARCHAR PRIMARY KEY,
    name                     VARCHAR,
    email                    VARCHAR NOT NULL,
    "emailVerified"          TIMESTAMPTZ,
    image                    VARCHAR,
    password                 VARCHAR,
    "createdAt"              TIMESTAMPTZ DEFAULT now(),
    "updatedAt"              TIMESTAMPTZ DEFAULT now()
);
ALTER TABLE "User" ADD COLUMN IF NOT EXISTS handle VARCHAR;
ALTER TABLE "User" ADD COLUMN IF NOT EXISTS token_family VARCHAR;
ALTER TABLE "User" ADD COLUMN IF NOT EXISTS auth_version VARCHAR;
ALTER TABLE "User" ADD COLUMN IF NOT EXISTS reset_token_digest VARCHAR(64);
ALTER TABLE "User" ADD COLUMN IF NOT EXISTS reset_token_expires_at TIMESTAMPTZ;

CREATE UNIQUE INDEX IF NOT EXISTS "ix_User_email" ON "User" (email);
CREATE UNIQUE INDEX IF NOT EXISTS "ix_User_handle" ON "User" (handle);
CREATE INDEX IF NOT EXISTS "ix_User_token_family" ON "User" (token_family);
CREATE UNIQUE INDEX IF NOT EXISTS "ix_User_reset_token_digest" ON "User" (reset_token_digest);
CREATE INDEX IF NOT EXISTS ix_user_email_lower ON "User" (lower(email));

CREATE TABLE IF NOT EXISTS "WatchlistItem" (
    id            VARCHAR PRIMARY KEY,
    "userId"      VARCHAR NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    title         VARCHAR NOT NULL,
    "mediaType"   VARCHAR NOT NULL,
    status        VARCHAR NOT NULL,
    favorite      BOOLEAN DEFAULT false,
    genres        VARCHAR[] DEFAULT '{}',
    notes         VARCHAR,
    description   VARCHAR,
    year          INTEGER,
    "endYear"     INTEGER,
    running       BOOLEAN DEFAULT false,
    "coverUrl"    VARCHAR,
    runtime       INTEGER,
    "createdAt"   TIMESTAMPTZ DEFAULT now(),
    "updatedAt"   TIMESTAMPTZ DEFAULT now()
);
ALTER TABLE "WatchlistItem" ADD COLUMN IF NOT EXISTS "tmdbId" BIGINT;
ALTER TABLE "WatchlistItem" DROP CONSTRAINT IF EXISTS watchlistitem_userid_title_mediatype_key;

CREATE INDEX IF NOT EXISTS "ix_WatchlistItem_userId" ON "WatchlistItem" ("userId");
CREATE UNIQUE INDEX IF NOT EXISTS ix_watchlistitem_catalogue_identity
    ON "WatchlistItem" ("userId", "mediaType", "tmdbId");
CREATE UNIQUE INDEX IF NOT EXISTS ix_watchlistitem_manual_identity
    ON "WatchlistItem" ("userId", "mediaType", title, year) NULLS NOT DISTINCT
    WHERE "tmdbId" IS NULL;
CREATE INDEX IF NOT EXISTS ix_watchlistitem_status ON "WatchlistItem" (status);
CREATE INDEX IF NOT EXISTS ix_watchlistitem_mediatype ON "WatchlistItem" ("mediaType");
CREATE INDEX IF NOT EXISTS ix_watchlistitem_userid_updatedat
    ON "WatchlistItem" ("userId", "updatedAt" DESC);

CREATE TABLE IF NOT EXISTS "Friendship" (
    id              VARCHAR PRIMARY KEY,
    "requesterId"   VARCHAR NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    "addresseeId"   VARCHAR NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    status          VARCHAR NOT NULL,
    "createdAt"     TIMESTAMPTZ DEFAULT now(),
    "updatedAt"     TIMESTAMPTZ DEFAULT now(),
    CONSTRAINT friendship_requester_addressee_key UNIQUE ("requesterId", "addresseeId")
);
CREATE INDEX IF NOT EXISTS "ix_Friendship_requesterId" ON "Friendship" ("requesterId");
CREATE INDEX IF NOT EXISTS "ix_Friendship_addresseeId" ON "Friendship" ("addresseeId");
CREATE INDEX IF NOT EXISTS ix_friendship_addressee_status ON "Friendship" ("addresseeId", status);
CREATE INDEX IF NOT EXISTS ix_friendship_requester_status ON "Friendship" ("requesterId", status);

CREATE TABLE IF NOT EXISTS "Message" (
    id                VARCHAR PRIMARY KEY,
    "senderId"        VARCHAR NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    "recipientId"     VARCHAR NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    body              VARCHAR,
    "itemTitle"       VARCHAR,
    "itemMediaType"   VARCHAR,
    "itemYear"        INTEGER,
    "itemCoverUrl"    VARCHAR,
    "readAt"          TIMESTAMPTZ,
    "createdAt"       TIMESTAMPTZ DEFAULT now(),
    "updatedAt"       TIMESTAMPTZ DEFAULT now()
);
CREATE INDEX IF NOT EXISTS "ix_Message_senderId" ON "Message" ("senderId");
CREATE INDEX IF NOT EXISTS "ix_Message_recipientId" ON "Message" ("recipientId");
CREATE INDEX IF NOT EXISTS ix_message_sender_recipient_created ON "Message" ("senderId", "recipientId", "createdAt");
CREATE INDEX IF NOT EXISTS ix_message_recipient_sender_created ON "Message" ("recipientId", "senderId", "createdAt");
CREATE INDEX IF NOT EXISTS ix_message_recipient_readat ON "Message" ("recipientId", "readAt");

CREATE TABLE IF NOT EXISTS "ShareLink" (
    id                VARCHAR PRIMARY KEY,
    "userId"          VARCHAR NOT NULL REFERENCES "User"(id) ON DELETE CASCADE,
    slug              VARCHAR NOT NULL,
    label             VARCHAR,
    statuses          VARCHAR[] DEFAULT '{}',
    "mediaTypes"      VARCHAR[] DEFAULT '{}',
    "favoritesOnly"   BOOLEAN DEFAULT false,
    "createdAt"       TIMESTAMPTZ DEFAULT now(),
    "updatedAt"       TIMESTAMPTZ DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS "ix_ShareLink_slug" ON "ShareLink" (slug);
CREATE INDEX IF NOT EXISTS "ix_ShareLink_userId" ON "ShareLink" ("userId");

CREATE TABLE IF NOT EXISTS "MediaCache" (
    id            VARCHAR PRIMARY KEY,
    title         VARCHAR NOT NULL,
    "mediaType"   VARCHAR NOT NULL,
    year          INTEGER,
    "coverUrl"    VARCHAR,
    genres        VARCHAR[] DEFAULT '{}',
    description   VARCHAR,
    runtime       INTEGER,
    "tmdbId"      INTEGER,
    "createdAt"   TIMESTAMPTZ DEFAULT now(),
    "updatedAt"   TIMESTAMPTZ DEFAULT now(),
    CONSTRAINT mediacache_title_type_year_key UNIQUE (title, "mediaType", year)
);
