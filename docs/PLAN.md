# Lumière — architecture & rebuild plan

Lumière is a personal tracker for movies, TV and anime with a social layer
(friends, direct messages with title recommendations) and public, read-only
share links. This document is the plan the monorepo was rebuilt against.

## 1. Audit of what existed

| Area | Before | Problems |
|---|---|---|
| Repos | `lumiere-frontend` and `lumiere-backend`, separate | Compose file in the frontend reached into `../lumiere-backend`; two CIs, two READMEs, no single way to run the stack |
| Backend | Python 3.11, FastAPI, SQLAlchemy async, Alembic | Not Go; ~4.1k lines |
| Redis | **Not used** | Rate limits (`slowapi`) and the TMDB response cache were per-process memory: wrong as soon as there is more than one worker or replica, and lost on every restart |
| Admin | **None** | No roles, no way to suspend an account, moderate a share link, or see usage |
| Background work | FastAPI `BackgroundTasks` | Unbounded; enrichment failures invisible |
| Repo hygiene | 15 real user avatars committed under `uploads/` | User data in git |
| Frontend | Next.js 16 / React 19 / Tailwind 4, server actions proxy to the API with httpOnly cookies | Solid; kept. Needed an admin area and a role-aware nav |

The backend already had a lot of careful behaviour worth keeping exactly:
refresh-token families with compare-and-swap rotation, `auth_version` session
revocation, constant-time login, hashed single-use reset tokens, catalogue vs
manual watchlist identity, magic-byte upload validation, 404-not-403 on social
lookups, notes never leaking through share links. The Go port reproduces all of
it and keeps the HTTP contract byte-compatible so the frontend did not need a
rewrite.

## 2. Target structure

```
lumiere/
├── apps/web/                 Next.js frontend (user app + /admin)
├── services/api/             Go API
│   ├── cmd/api/              main: serve, migrate, promote-admin
│   ├── internal/config/      env parsing + production guards
│   ├── internal/db/          pgx pool, embedded SQL migrations
│   ├── internal/cache/       Redis: JSON cache, counters, fixed-window limiter (fails open)
│   ├── internal/auth/        JWT issue/verify, bcrypt
│   ├── internal/media/       TMDB/TVMaze/Jikan clients, MediaCache
│   ├── internal/models/      row types, scanners, public projections
│   ├── internal/validate/    handle, slug, password, email rules
│   ├── internal/httpx/       JSON/error helpers (FastAPI-compatible shape)
│   ├── internal/handlers/    routing, middleware, one file per resource incl. admin
│   └── internal/mail/        SMTP reset mail
├── docs/                     this plan
├── docker-compose.yml        Postgres, Redis, API, web
└── Makefile                  one entry point: make up / test
```

### Backend stack (Go)

* **Router**: `chi` — small, net/http native, good middleware story.
* **DB**: `pgx/v5` pool, hand-written SQL. The schema is small and the queries
  matter (partial unique indexes, `ON CONFLICT`, compare-and-swap updates), so
  an ORM would hide exactly the parts that need to be visible.
* **Migrations**: embedded `.sql` files run at boot under a Postgres advisory
  lock and recorded in `schema_migrations`. The first migration is written
  with `IF NOT EXISTS` so it adopts an existing Alembic-managed database
  in place — no data migration needed when switching from the Python API.
* **Auth**: `golang-jwt/v5` HS256, `x/crypto/bcrypt`. Same claims
  (`sub`, `type`, `family`, `auth_version`), so existing sessions survive the
  cutover.
* **Redis**: `go-redis/v9`.

### What Redis does

| Use | Key pattern | TTL | If Redis is down |
|---|---|---|---|
| Rate limiting (per route, per client IP) | `rl:{route}:{ip}:{window}` | window | fails **open**, logged |
| TMDB list/search cache (shared across replicas) | `tmdb:{kind}:{params}` | 5 min search, 30 min lists | falls through to TMDB |
| Media details cache | `tmdb:details:{type}:{id}` | 6 h | falls through |
| Admin dashboard stats | `admin:stats` | 30 s | computed live |
| Unread badge count | `unread:{userId}` | 60 s, deleted on send/read | DB count |

Postgres stays the source of truth for everything; Redis only holds data that
can be recomputed. `/health/ready` reports Redis separately and only fails on
the database, because the API keeps working without Redis.

## 3. Admin panel

### Data model additions (migration `0002_admin`)

* `User.role` — `'user' | 'admin'`, default `'user'`.
* `User.disabledAt` — non-null means suspended: login refused, existing tokens
  rejected, public share links stop resolving.
* `User.lastLoginAt`.
* `AdminAuditLog(id, actorId, action, targetType, targetId, details jsonb, createdAt)`
  — every admin write is recorded in the same transaction as the change.

### Bootstrapping admins

`ADMIN_EMAILS=a@x.com,b@y.com` promotes those accounts at startup (and on
registration). There is also `api promote-admin <email>` for one-off use.
No UI can create the first admin, by design.

### API (`/api/v1/admin/*`, admin role required, otherwise 404)

| Method | Path | Purpose |
|---|---|---|
| GET | `/admin/stats` | totals, 7/30-day signups, items by type/status, 30-day signup series, Redis status |
| GET | `/admin/users?q=&role=&status=&limit=&offset=` | search by email/name/handle |
| GET | `/admin/users/{id}` | profile + counts (items, friends, messages, links) |
| PATCH | `/admin/users/{id}` | `{role?, disabled?}` |
| POST | `/admin/users/{id}/revoke-sessions` | rotates `auth_version` |
| DELETE | `/admin/users/{id}` | hard delete (cascades) |
| GET | `/admin/share-links?q=` | moderation list with owner |
| DELETE | `/admin/share-links/{id}` | revoke someone's link |
| GET | `/admin/media-cache?q=` | inspect the shared metadata cache |
| DELETE | `/admin/media-cache/{id}` | force a refetch |
| POST | `/admin/cache/flush` | drop Redis catalogue caches |
| GET | `/admin/audit-log` | who did what |
| GET | `/admin/system` | version, uptime, DB/Redis health, pool stats |

Guards: an admin cannot demote, suspend or delete themself, and the last
remaining admin cannot be demoted. Non-admins get 404 so the surface is not
discoverable.

### Admin UI (`apps/web/app/admin`)

* Server-rendered, gated twice: middleware (session cookie present) and the
  admin layout (`/auth/me` must return `role: "admin"`, otherwise 404).
* Pages: **Overview** (stat tiles + signup chart), **Users** (search, filter,
  suspend/restore, promote/demote, revoke sessions, delete with typed
  confirmation), **User detail**, **Share links**, **Media cache**,
  **Audit log**, **System**.
* All mutations are server actions; the browser never holds a token.
* An "Admin" entry appears in the profile menu only for admins.

## 4. Other improvements

* **Rate limits now apply per visitor.** Next's server actions call the API
  from the Next server, so every user shared one IP bucket (five bad sign-ins
  by anyone would block login for everyone). The web app now forwards the
  visitor IP, the API trusts it only from `TRUSTED_PROXY_CIDRS`, and login is
  additionally limited per account (20 / 15 min).
* Single `docker-compose.yml` (Postgres, Redis, API, web) with healthchecks.
* Avatars removed from git and ignored; uploads live in a volume.
* Bounded enrichment worker pool instead of unbounded background tasks.
* Graceful shutdown, request IDs, structured logs (`slog`), security headers.
* Go unit tests + integration tests against real Postgres/Redis.
* One CI workflow for the Go API and the web app.

## 5. Execution order

1. Merge repos with history (`git read-tree` subtree merge). ✅
2. Go API at parity with the Python API (same routes, same JSON). ✅
3. Redis: rate limiting, catalogue caches, stats cache, unread cache. ✅
4. Admin schema, API, audit log. ✅
5. Admin UI + role-aware nav. ✅
6. Compose, CI, docs; remove the Python service. ✅
7. Verify end to end in Docker. ✅
