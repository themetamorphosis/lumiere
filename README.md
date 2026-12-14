<p align="center">
  <img src="docs/projector.svg" width="100%" alt="Lumière — a personal tracker for movies, TV and anime">
</p>

<p align="center">
  <a href="https://github.com/themetamorphosis/lumiere/actions/workflows/ci.yml"><img src="https://github.com/themetamorphosis/lumiere/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI status"></a>
  <a href="https://github.com/themetamorphosis/lumiere/releases/latest"><img src="https://img.shields.io/github/v/release/themetamorphosis/lumiere" alt="Latest release"></a>
</p>

<p align="center">
  <strong>“What was that movie you told me to watch?”</strong><br>
  Save the recommendation, keep track of what you’re watching, and send a favorite back.
</p>

<p align="center">
  <a href="#your-library">Your library</a> &nbsp; / &nbsp;
  <a href="#quick-start"><strong>Quick start</strong></a> &nbsp; / &nbsp;
  <a href="#android">Android</a> &nbsp; / &nbsp;
  <a href="#behind-the-scenes">Behind the scenes</a> &nbsp; / &nbsp;
  <a href="#development">Development</a>
</p>

## Your library

Lumière keeps your movies, TV shows and anime together. Add friends by handle to trade recommendations in direct messages, or send a read-only link to a list when it’s someone else’s turn to pick.

| | List | What goes here |
| :---: | :--- | :--- |
| 🎟️ | **Wishlist** | The film your friend swears you’ll love. Save it before it disappears up the chat. |
| 🍿 | **Pending** | The show you’re halfway through and the anime you’re watching as it airs. |
| 🎬 | **Watched** | Everything you’ve finished, including that movie you remember only by its poster. |
| ⭐ | **Favorites** | The ones you’d happily watch again with someone seeing them for the first time. |

## Quick start

From the repository root, use **Docker with Compose** and **Make**. For a fresh checkout, copy the example configuration and generate a secret with OpenSSL.

```bash
cp .env.example .env
openssl rand -base64 48
```

Paste the generated value into `SECRET_KEY` in `.env`. Add a [TMDB API key](https://www.themoviedb.org/settings/api) as `TMDB_API_KEY` to enable title search, discovery and posters. Keep `.env` private.

```bash
make up
```

Open **[Lumière on localhost](http://localhost:3000)** and register. Try searching for a film a friend recommended and saving it to **Wishlist**. The API listens on port `8000`.

<details>
<summary><strong>Admin access</strong></summary>

After registering, promote your account from the repository root.

```bash
make promote-admin EMAIL=you@example.com
```

Alternatively, set `ADMIN_EMAILS` to a comma-separated list in `.env` and run `make up` to apply the configuration. If you register a listed account after the API starts, restart it with `docker compose restart api` to apply the promotion. Registration alone never grants admin access.

Open the [admin panel](http://localhost:3000/admin) or use the admin entry in your profile menu.

</details>

<details>
<summary><strong>Optional services, logs and shutdown</strong></summary>

See [`.env.example`](.env.example) for the complete configuration.

| Feature | Settings |
| --- | --- |
| Password recovery | Set `SMTP_HOST` and the mail server credentials, port, sender and TLS settings |
| Assistant | Configure `AI_API_KEY`, `AI_API_URL` and `AI_MODEL` for your provider |
| Android App Links | Set `ANDROID_CERT_SHA256` to the signing certificate fingerprint |

Use `make logs` to follow API and web logs. Run `make down` to stop the stack and keep the data volumes.

</details>

## Android

A native **Kotlin and Jetpack Compose** app. Choose **Local mode** to keep your library on your phone without an account or server, or connect to your Lumière instance.

- A quiet dark or light design where the posters are the colour
- A three-across poster grid or a list; hold a Movies, TV or Anime tab to filter it
- Backups in one file, and import from CSV, JSON or a plain list of titles
- With an account: friends, chats, share links, the assistant and admin

Local mode still uses the network for online features such as fetching title details and posters.

Download `lumiere-<version>.apk` from the [latest release](https://github.com/themetamorphosis/lumiere/releases/latest) if one is attached, or build it yourself. Judge speed on a release build, never a debug one.

```bash
make android-release
```

It writes a signed `lumiere-<version>.apk` to the repository root. Without your own key (`ANDROID_KEYSTORE`, see the [Makefile](Makefile)) it signs with a throwaway test key, which is fine for your own phone. The version is [`android/VERSION`](android/VERSION) plus the number of app commits since it changed.

<details>
<summary><strong>Publishing releases</strong></summary>

Once, on your own computer, run `make android-keygen`. It makes the signing key in `~/lumiere-release-key` and stores it in the repository's GitHub secrets. Back that folder up offline: without it and the secrets, installed apps can never be updated.

After that, pushing a tag that matches the app's version (`sh scripts/android-version.sh`) builds the signed APK and attaches it, with `latest.json`, to the release. For a tag that already exists, run the **Release** workflow from the Actions tab.

```bash
git tag v1.0.1 && git push origin v1.0.1
```

</details>

For a debug build, run `make android-apk`; it lands at `android/app/build/outputs/apk/debug/app-debug.apk`. To target a hosted instance, replace the example addresses below with your API URL and web host.

```bash
make android-apk API=https://api.example.com/api/v1 WEB=example.com
```

[Android source](android/) · [Build plan and device checks](android/PLAN.md)

### Backup to Telegram

The app can keep your library in a Telegram chat and update it after every change.

1. In Telegram, open **@BotFather**, send `/newbot` and follow it. Copy the token.
2. In the app, open **More → Your data → Telegram backup** and paste the token.
3. Open your new bot and press **Start**.

The bot's chat then holds the pinned backup file and a readable list. To bring a library back, use **Restore from Telegram** with the same token. Telegram can read bot chats, so turn on **Lock with a passphrase** if that matters to you.

## Behind the scenes

| Component | Stack | Where to look |
| --- | --- | --- |
| Web and admin | Next.js 16, React 19, Tailwind CSS 4 | [`apps/web`](apps/web/) |
| API | Go, chi, pgx, go-redis | [`services/api`](services/api/) |
| Android | Kotlin, Jetpack Compose | [`android`](android/) |
| Database and cache | PostgreSQL 17, Redis 8 | [`docker-compose.yml`](docker-compose.yml) |

[Architecture and design decisions](docs/PLAN.md) · [Build commands](Makefile)

## Development

Run these from the repository root. The Makefile uses pinned toolchain containers.

```bash
make test-api    # Go vet and tests with disposable Postgres and Redis
make test-web    # TypeScript, lint and unit tests
make test        # Both API and web checks
make verify      # Full pre-push checks, including Android lint, coverage and release build
```

<details>
<summary><strong>Run the API and web app outside Docker</strong></summary>

The default Compose stack keeps PostgreSQL and Redis on its internal network. To use those containers from the host, publish their ports locally with a Compose override and start them with `docker compose up -d postgres redis`. You can also use your own instances.

**API** — In one terminal, copy the example file on first setup.

```bash
cd services/api
cp .env.example .env
```

Set `SECRET_KEY`, `DATABASE_URL` and `REDIS_URL` in that file, then run `go run ./cmd/api` from the same directory.

**Web** — Open another terminal at the repository root.

```bash
cd apps/web
cp .env.example .env.local
npm ci
npm run dev
```

</details>

<details>
<summary><strong>Moving from the Python backend</strong></summary>

The original `lumiere-frontend` and `lumiere-backend` repositories were merged here with their history. Find the former FastAPI service with `git log -- legacy/api-python`.

The Go API keeps the same routes and JSON format. Back up the existing database, point `DATABASE_URL` at it and keep the same JWT secret to preserve sessions. SQLAlchemy URLs beginning with `postgresql+asyncpg://` are accepted.

On startup the API runs [idempotent migrations](services/api/internal/db/migrations/) matching the last Alembic revision, then adds the admin columns and audit table. Existing bcrypt passwords continue to work.

</details>

<p align="center"><a href="#your-library">↑ Back to your library</a></p>
