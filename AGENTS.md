# Lumière: agent guide

A tracker for movies, TV and anime. `apps/web` is the Next.js app, `services/api` the Go API, `android/` the Android app (guide: `android/AGENTS.md`, plan: `android/PLAN.md`). See `README.md` to run it and `docs/PLAN.md` for the architecture.

## Working rules

These cover `android/` and any new Go or web code added for the Android plan.

1. **Test first.** Write a failing test, make it pass, then refactor.
2. **Coverage with no escape hatches.** Android: `:core` 100% lines and branches, `:app` 100% lines (Kover; only generated classes excluded). Each touched Go package and each new web file is fully covered by its own tests.
3. **No suppressions.** `make no-pragmas` rejects coverage-ignore and lint-disable comments. The web disables that existed before are listed in `scripts/pragma-baseline.txt`; that list only shrinks.
4. **Real databases.** SQLite in `:core` tests; Postgres 17 and Redis 8 for the API (`make test-api`). No database mocks. Network clients are tested against MockWebServer; tests never touch the internet.
5. **Pinned containers.** Run toolchains through the `Makefile`, so local runs match CI.
6. **Small local commits** (Conventional Commits), one per test → code → refactor slice. Push only after `make verify` passes, and only when asked.
7. **No secrets in git.** Keys and passwords live only in the gitignored `.env` and in CI secrets.
8. **Every bug** gets a failing regression test before its fix.
