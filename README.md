# Lumière

Track the movies, TV and anime you've watched, want to watch, and are
watching. Share read-only lists by link, add friends by handle, and send each
other recommendations.

| Path | What |
|---|---|
| `apps/web` | Next.js 16 / React 19 / Tailwind 4 app, including the `/admin` panel |
| `services/api` | Go API (chi, pgx, go-redis) |
| `android` | Android app (Kotlin, Compose), in progress: [plan](android/PLAN.md) |
| `docs/PLAN.md` | Architecture, Redis usage, admin design |
| `docker-compose.yml` | Postgres 17, Redis 8, API, web |

The two former repositories (`lumiere-frontend`, `lumiere-backend`) were merged
here with their full history. The original Python/FastAPI backend lives on in
git history (`git log -- legacy/api-python`); the Go API replaced it with the
same routes and JSON, and adopts its database in place.

## Run it

Requires Docker only.

```bash
cp .env.example .env
```

Set `SECRET_KEY` (`openssl rand -base64 48`), and optionally `TMDB_API_KEY`
and `ADMIN_EMAILS`. Then:

```bash
make up
```

Open http://localhost:3000. Register, then restart the api so an address
listed in `ADMIN_EMAILS` is promoted (registering alone never grants the role),
or promote an existing account directly:

```bash
make promote-admin EMAIL=you@example.com
```

The admin panel is at http://localhost:3000/admin (also in the profile menu
for admins).

## Develop

```bash
make test        # Go vet + integration tests, web typecheck/lint/unit tests
make test-api
make test-web
make verify      # all of the above plus the Android gates; run before pushing
make android-apk # debug APK of the Android app
```

Run the pieces outside Docker:

```bash
docker compose up -d postgres redis
cd services/api && cp .env.example .env && go run ./cmd/api
cd apps/web && cp .env.example .env.local && npm ci && npm run dev
```

For the API outside Docker, expose the Postgres and Redis ports or point
`DATABASE_URL` / `REDIS_URL` at your own instances.

## Moving from the Python backend

Point the Go API at the existing database. On start it runs
`services/api/internal/db/migrations`, which are idempotent and match the last
Alembic revision, then adds the admin columns and audit table. Existing
passwords (bcrypt) and sessions (same JWT claims and secret) keep working.
`DATABASE_URL` values in SQLAlchemy form (`postgresql+asyncpg://…`) are
accepted.
