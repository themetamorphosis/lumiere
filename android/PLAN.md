# Lumière for Android: build plan

A native Android app for Lumière with every feature of the web app, plus a
**Local mode**: the whole app runs on the phone with no account and no
server, everything stored on the device. It goes online only to fetch a new
title's details and posters, or to save or restore a backup file.

It uses the same stack, the same testing rules and the same liquid-glass
approach as the Kachim staff app (`~/ticket/android`). Its colours, type and
brand are Lumière's own (see "Design system").

## Status

**Phases 13 (Telegram backup) and 14 (Episodes) are built and merged**
(2026-12-14). Not yet walked on a real phone.

**Phase 11 (Smooth and calm) is built and meets its frame target in most
passes** (2026-12-14). Done: signed release and `make android-jank`, neutral
palette, solid pages and cards, glass only on what floats, poster memory
cache, list content types, stable core models, startup profile, a shelf grid
three posters across, one cross-fade for navigation, and the places kept built
under a title's page. `make verify` passes.

On the S23, late frames / p90 (two runs of the release build with the user's
own library; the baseline is the debug build with the old look):

| Pass | Baseline | Now |
|---|---|---|
| Scroll Library | 2.0% / 10 ms | 1.5-1.7% / 8-9 ms |
| Open and close a title | 47.5% / 93 ms | 2.8-4.2% / 8-11 ms |
| Switch tabs | 5.8% / 11 ms | 1.9-3.2% / 8-9 ms |

Open: p90 is a little over the 8 ms target in some passes, Kachim is not
measured, and an accent colour is not chosen.

**Phase 0 is done** (2026-12-11). **Phases 1 to 5 are done** (2026-12-11),
except their walks on a real phone, Phase 3's check against the real TMDB, and
Phase 4's backup through Google Drive from one phone to another. **Phases 6, 7
and 8 are built and tested** (2026-12-12) and merged on `android/plan`
(Phase 7 and Phase 8 were built side by side from Phase 6; `android/phase-6`
is an ancestor of `android/plan`). `make verify` passes on the merged code,
which has not yet been run on an emulator or a phone. Still open: Phase 6's
checks against `make up` and its App Link verification, Phase 7's and Phase 8's
walks on devices (two real phones for Social).
**Phases 9 and 10 are built and tested** (2026-12-12) and merged on `android/plan` (built side by side from Phase 8; `android/phase-6` to `android/phase-10` are all ancestors of `android/plan`). Phase 9 (Assistant): the Go endpoint, the web route on it, and the app's Assistant under More; not yet done: a real provider key (tests fake the provider). Phase 10 (Admin): Overview, Users with actions, Share links, Media cache, Audit log and System, for admin accounts only. Still open for both: the checks against `make up` and the walks on devices. Phases run in order. A phase starts only when the one before it
has passed its gate (see "The gate, every step").

Phase 0 results: `make verify` passes; the coverage gates were seen to fail with
a test removed (`:core` lines and branches, `:app` lines); the debug APK and a
test-signed minified release APK run on an Android 16 emulator, and the app
comes back after process death. **Not done: the walk on a real phone.**

Phase 1 results: ktlint, Android Lint, the Kover gates (`:core` 100% lines and
branches, `:app` 100% lines), the minified release build and no-pragmas pass;
screenshots of the welcome (light, dark, animations off), Home, More, the
tablet rail and the building blocks were reviewed and their faults fixed. On
the Android 16 emulator: the welcome, choosing this phone, the pill bar,
switching to Light live, the place coming back with "Don't keep activities"
on, and a cold start keeping the mode. **Not done: the walk on a real phone,
and a frame-time check of the glass and stage on a low-end device** (risk
table). Two bugs found by tests and fixed with them: More kept showing the
old theme after a change (Navigation 3 keeps a page's content), and a theme
chosen just before a rotation could be lost (written in the composition's
scope). Sign in on the welcome says accounts come later (Phase 6).

Choices made while building it:

- App ID `com.lumiere.app` (open question 1's default), code namespace
  `app.lumiere`. Change the ID before the first release if you want your own.
- `make no-pragmas` allows the five `eslint-disable` lines the web app already
  had, listed in `scripts/pragma-baseline.txt`. Any new one fails.
- `libs.versions.toml` holds only what is used so far. Each phase adds its
  libraries, at the ticket app's versions (D1).
- `make android-apk API=…` passes the address to Gradle; the app reads it from
  Phase 6 on.

Phase 2 results: `make verify` passes (`:core` 100% lines and branches, `:app`
100% lines); screenshots of the Library (grid and list), the Wishlist, the empty
and offline shelves and the item sheet were reviewed. On the Android 16
emulator, from a fresh install in airplane mode: 50 titles added through the
screens; one edited, one searched for, one deleted and brought back with Undo;
the shelf kept through a rotation; a half-typed title back with "Don't keep
activities" on; a half-edited one back after the process was killed; a cold
start showing everything; and the offline banner leaving when the network came
back. A test-signed minified release build saves, searches and reopens its
database. **Not done: the walk on a real phone.** The offline matrix's
"restoring" and "signed in" cases, and the walk in Account mode, wait for
Phases 4 and 6. One bug found in the screenshots and fixed with a test: on a
narrow card a long title ran into the film mark.

Choices made while building it:

- The `item` table has three columns the plan did not (`title_key`,
  `title_sort`, `search_text`), because SQLite's `lower()` only knows ASCII.
  Search ignores case and accents.
- `details_cache` and `list_cache` do not exist yet. Phase 3 adds them as
  migration 2.
- A title saved without a cover, genres, runtime or description is marked
  `needs_enrich` whether or not the phone is online, since nothing can fetch
  them before Phase 3.
- Editing keeps a title's type and catalogue ID, as the server does.

Phase 3 results: `make verify` passes (`:core` 100% lines and branches, `:app`
100% lines); screenshots of Discover (light, dark, no key), a catalogue title and
search while adding were reviewed. On the Android 16 emulator, with no TMDB key:
a show added in airplane mode got its poster and genre on its own once the
network returned, and kept them through an offline cold start; searching TV
while adding (TVMaze) saved the chosen show with its poster; Discover said what
it needs; Discover's type and a half-typed title came back with "Don't keep
activities" on. A test-signed minified release build searches and saves too.
**Not done: the walk on a real phone; anything against the real TMDB, since there
is no key (browsing, cast, trailer and Discover offline from its cache are
covered by tests only); a live anime search, since Jikan did not answer from the
development machine; the TMDB logo in About (only the wording is there).** One
bug found on the emulator and fixed with a test: while one catalogue was not
answering, no other title was filled in either.

Choices made while building it:

- One `catalogue_cache` table (migration 2) instead of `details_cache` and
  `list_cache`: lists and details are both a key, some JSON and a time. Entries
  older than 30 days are dropped.
- Migration 2 also adds `item.enrich_tries`: a title is given up on after five
  failures.
- Without a TMDB key or a server, TV is searched on TVMaze and anime on Jikan.
  Films, and browsing in Discover, need one of the two.
- The key comes from More, or from `TMDB_API_KEY` (environment or the root
  `.env`) when the app is built. A built-in key can be read out of the APK.
- Choosing a search result while adding saves it at once.
- A service that times out is reported as "You're offline", even when only that
  service is down.

**Redesign** (2026-12-11): the first look was replaced by the one in section
3.2, with a new Home and a page for each title. The projector-beam stage,
`BeamMood`, Geist, the amber accent and the pill bar that Phase 1 describes are
gone. Not shown yet, because nothing fetches them before Phase 3: real posters
and cast.

Phase 4 results: `make verify` passes (`:core` 100% lines and branches, `:app`
100% lines, the new web files fully covered); screenshots of Your data, the
restore preview and the import sheet were reviewed, light and dark. On the
Android 16 emulator, with a test-signed minified release build, mostly in
airplane mode: a backup with posters was restored; the app's own backup,
restored after its data was wiped, brought back every title and poster;
choosing a folder wrote the first automatic backup at once; a CSV file was
previewed and imported, with one row skipped and one already there; an open
import came back after the process was killed, and a restore preview and its
choice with "Don't keep activities" on; Replace asked first, then replaced. The
web importer read the JSON file the emulator exported. **Not done: the walk on a
real phone; saving to Google Drive on one phone and restoring on another; a
daily or weekly run waited for in real time (tests cover the schedule); the
web's Export button in a real browser (tests only).**

Choices made while building it:

- The backup is under More → Your data, with import beside it.
- Merge is the default, and the newer `updatedAt` wins. The file's settings are
  applied only on Replace, and its server address only if the phone has none.
- A backup holds titles, settings and posters, not the activity history.
  Replace starts the history again.
- Automatic backups are full ones named `lumiere-auto-<date>-<time>.lumiere`.
  The newest five are kept and no other file in the folder is touched. Choosing
  a folder turns on Daily.
- The web reads the phone's `.json` export, not the `.lumiere` zip. A web export
  holds cover addresses rather than pictures, so the phone fetches the posters
  once it is online.
- The web's **Export library** waits until the whole library has loaded, so a
  file never holds only part of it.

Phase 5 results (built beside Phase 4, on `android/phase-5`): `make verify`
passes (`:core` 100% lines and branches, `:app` 100% lines); screenshots of the
whole of Home (light, dark, 500 titles) and the shared stats card were reviewed.
On an Android 16 emulator: two titles added, the sections filled, Share my stats
opened the share sheet with the picture, the Watched tile opened its shelf, and
Home came back at the same place with "Don't keep activities" on. **Not done:
the walk on a real phone; Account mode and offline on a device.** Found on the
way, older than this phase and not fixed: the debug key is made afresh inside
each build container, so a new debug APK cannot be installed over an old one.

Choices made while building it:

- The spotlight is the card Home already had; the dashboard sits below it.
- Genres and hours count watched titles only, as on the web.
- A number that spans several shelves opens the one holding most of it.
- Share my stats makes the picture on the phone. Uploading it waits for Phase 6.

Phase 6 results (on `android/phase-6`, from the merge of Phases 3, 4 and 5):
`make verify` passes (`:core` 100% lines and branches, `:app` 100% lines).
Every API call is tested against MockWebServer (success, field errors, 401 →
one refresh → retry, a refresh shared by concurrent calls, a refused refresh
signing out, 403 suspended, 429 with Retry-After, offline); the token vault's
round trip under Robolectric; Local → Account in chunks of 100 with duplicates
counted, and Account → Local; the screens (sign in, create account, forgot
password, the reset link through the activity, moving the phone's titles,
profile and photo, signing out, a session the server ended, refusals while
offline) against a fake Lumière server. Screenshots of the sign-in sheet, the
profile, the reset sheet and More with an account were reviewed, light and
dark. **Not done: the backend check with curl against `make up` (bearer flow,
refresh, revoking sessions from the admin panel); signing in with an existing
web account on a device; the App Link's domain verification (it needs
`assetlinks.json` on the web host); any walk on an emulator or a real phone.**
One test made steadier on the way: the item sheet tests pressed Add while the
shelf was still sliding in, and the touch was sometimes dropped.

Choices made while building it:

- The account's library is cached in its own SQLite file
  (`account-lumiere.db`) with its own posters (`files/account-posters`), so the
  phone's Local library is never touched by an account. Signing out deletes
  the copy.
- In Account mode writes need the network: offline, the library still opens
  and a change says "You're offline…" instead of being queued.
- Your data (backup, restore, import) is the phone library's, so it is hidden
  in Account mode. Use on this phone instead (More) copies the account's
  library to the phone (merging, newer wins), then signs out.
- One server address serves both signing in and the catalogue; the sign-in
  form fills it from More or the build's `API_BASE_URL`. Debug builds default
  to `http://10.0.2.2:8000/api/v1` and allow cleartext only to `10.0.2.2` and
  `localhost`.
- The reset App Link's host comes from `make android-apk WEB=…` (default
  `lumiere.example.com`, a placeholder: Lint refuses `localhost`). The link's
  token is read from `#token=` (what the server emails) or `?token=`.
- The tokens and the cached profile are sealed with AES-GCM under an Android
  Keystore key, in a DataStore file of their own. Passwords are typed into
  `SecureTextField`s and never saved with the screen's state.

Phase 8 results (on `android/phase-8`, from `android/phase-6`; Phase 7 was built
in parallel and is merged beside it on `android/plan`): `make verify` passes (`:core` 100% lines
and branches, `:app` 100% lines). Every social call is tested against
MockWebServer (the overview, search with each relationship, requests, accepting,
declining, removing, conversations, paged threads, sending with and without a
title, marking read, the unread count); a stranger's thread is a 404 and shown
as the server words it; message ordering (stable by time, then id; a message
seen twice is replaced, not doubled) and read marking; the poller under a fake
clock (every 15 s, stops when cancelled, pauses after 30 min without a touch,
wakes on the next). The screens (Friends, Requests, Chats, Find people, the
chat, the title picker, the badge on the bar and rail, a title kept with one
tap) run against a fake Lumière server with friends and chats. Screenshots of
Social and a chat were reviewed, light and dark. **Not done: two real phones
befriending, chatting and sending a title (gate 4.3's device walk); the offline
matrix and process-death walks on a device.**

Choices made while building it:

- Social is a place in the bar with an account (Phase 1's rule). A chat opens
  as a sheet over Social, kept by the friend's id through a turned screen,
  with its draft and the title waiting to be sent.
- Checking: one poller for the badge (`Social.poll`, run by the shell while the
  app is `STARTED` and signed in) and one per open chat (`Social.follow`). Any
  touch resets the 30 minute idle count. The gap is `AppGraph(pollEvery=…)`.
- The title picker searches the account's whole library (every kind and status)
  and sends title, kind, year and picture address. A friend's *Add to wishlist*
  is one tap, and says so if you already have it.
- Sending a title or text needs the network (as every Account write does).
- An unread check still on its way when the person signs out could read as the
  server ending the session. The graph now only lets an account still in use be
  ended, and ignores the event while leaving on purpose (found by the Phase 6
  sign-out tests once polling ran).
- Shared files touched, kept small: `AppGraph` (a `social` value, `pollEvery`,
  the guard above), `Shell` (the poller, a touch listener, the Social page and
  the badge), `TabItem` (an optional badge count), `Pages.kt` (the placeholder
  page is gone). `LumiereApi` is untouched: the calls are extension functions in
  `core/api/Social.kt`.

---

## 1. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **Kotlin + Jetpack Compose + Material 3 Expressive**, with the ticket app's versions (`libs.versions.toml`): AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00, Navigation 3, DataStore, OkHttp 5 + kotlinx.serialization, Kyant `backdrop` 2.0.2 for glass. | The same stack as the ticket app, so the patterns, gates and toolchain image carry over unchanged. |
| D2 | **Two modules**: `:core` (pure Kotlin/JVM: models, rules, SQL store, API and TMDB clients, backup, import) and `:app` (Compose UI, Android glue). Dependencies are wired by hand in `AppGraph`, with no Hilt or KSP. | Same as the ticket app. Logic with branches lives in `:core`, where it is fast to test to 100% lines and branches. |
| D3 | **Two modes, chosen on first launch.** *Local*: on-device SQLite is the source of truth, with no account. *Account*: signs in to a Lumière server, which is the source of truth, with a local read cache so the library still opens offline. You can switch either way later, and your data moves with you. | This is the "run it from the phone" feature you asked for. Social, share links, AI and admin need a server by nature, so in Local mode they are hidden, not broken. |
| D4 | **Local storage is SQLite through `androidx.sqlite` (bundled driver) with hand-written SQL.** There is no Room. | Room needs KSP code generation, and the ticket rules allow no coverage exclusions beyond `BuildConfig`, `R` and `ComposableSingletons`. The bundled driver also runs on the plain JVM, so `:core` tests hit a **real SQLite database**. This is the ticket rule "real database, never mocks" applied to the phone. Hand-written SQL also matches the Go API's choice. |
| D5 | **Metadata sources, in order:** (1) the TMDB key from the gitignored `.env`, baked into the build at build time and overridable in Settings; (2) a Lumière server's public `/api/v1/media/*` endpoints, which need no account; (3) Jikan for anime and TVMaze for TV runtimes, which need no key. **Offline add** saves the title by hand and puts it in a "fetch details later" queue. | A new title needs the internet once. After that, details and posters stay on the phone. |
| D6 | **Posters are downloaded into app storage** when an item is added or enriched. The UI always reads the local file, not the URL. | The library, dashboard and details look complete in airplane mode. |
| D7 | **Backup is one file**, written and read through Android's file picker (Storage Access Framework). It is `lumiere-backup-YYYY-MM-DD.lumiere`: a zip of `library.json`, `settings.json` and optionally `posters/`. Plain `.json` export and import is also offered. Google Drive, Dropbox, OneDrive, a USB stick or the Downloads folder all work through the same picker. There is no Google sign-in and no Drive API. An optional auto-backup writes to a folder you pick once (persisted URI permission + WorkManager). | "A simple backup file stored in Google or anywhere", with no extra accounts or keys. |
| D8 | **The backup format is shared with the web.** `library.json` items use exactly the web importer's fields (`lib/libraryImport.ts`). The web gets a small change so its importer also accepts the backup's `{ "format": "lumiere-backup", "items": [...] }` wrapper, and an **Export library** button. The phone accepts the web's plain array too. | A library moves freely between phone and web, in both modes. |
| D9 | **Auth uses the API's existing bearer JWTs, with no backend change.** It calls `POST /auth/login` (form `username`, `password`) and gets back `{access_token, refresh_token, token_type}`; `POST /auth/refresh {refresh_token}` rotates them; `Authorization: Bearer` is sent on every call. Both tokens are sealed with AES-GCM under an Android Keystore key, as `TokenVault` does in the ticket app. App data is excluded from Android backup. | The Go API already supports this. The web uses cookies only because it proxies through Next.js. |
| D10 | **The AI assistant moves into the Go API** as `POST /api/v1/ai/chat` (streamed, the same three tools), test-first against real Postgres and Redis. The Next.js route then calls it, so there is one implementation. It is available in Account mode only. | Today it lives in a Next.js route behind the web's session cookie, which a phone cannot reach. |
| D11 | **Testing rules are the ticket app's** (section 4): test first; `:core` 100% lines and branches; `:app` 100% lines (Kover); a no-pragmas script; pinned Docker toolchains; Robolectric + MockWebServer; light/dark screenshots; small Conventional Commits; no push until `make verify` passes. | So no bug is left behind when a step is done. |
| D12 | **Scope of the coverage gate:** it applies to `android/` and to **new Go and web code this plan adds**: each touched Go package and each new web file must be fully covered by its own tests. Raising the existing Lumière Go and web code to 100% is **not** part of this plan. It would be its own project. | It keeps the plan about the app. You can widen it later. |

**Open questions for you** (my default comes first):

1. **App ID**: `com.lumiere.app`, or a domain you own?
2. **TMDB key in the APK**: bake it in for personal use (the key is then readable by anyone holding the APK), or make each user paste their own key in Settings?
3. **Distribution**: a signed APK on GitHub Releases with an in-app update check, or the Play Store later?
4. **Widen the coverage gate** (D12) to all of Lumière's Go and web code now, or later as a separate job?

---

## 2. Feature inventory: web → app

Every web feature has a home in the app. **L** = works in Local mode, **A** = Account mode.

| Web (route / component) | App screen | L | A |
|---|---|---|---|
| `/login`, `/register`, `/forgot-password`, `/reset-password` | Welcome → *Use on this phone* or *Sign in / Create account / Forgot password*; the reset link opens the app (App Link) | – | ✓ |
| `/dashboard` (`SpotlightHero`, `DashboardStats`, `ActivityHeatmap`, `GenreChart`, `MediaDistribution`, `FavoritesDeck`, `ContinueWatchingRow`, `ActivityFeed`, `QuickAddModal`) | **Home**: spotlight hero, bento stats, heatmap, genre bars, type split, favourites deck, continue watching, recent activity, quick add | ✓ | ✓ |
| `/library/{movies,tv,anime}` (watched / pending) | **Library**: a type segmented row, a status pill (Watched / Watching), search, sort (recently updated, title, year, runtime), grid or list, favourite filter | ✓ | ✓ |
| `/wishlist/{movies,tv,anime}` | **Wishlist**: the same list component with status `wishlist`; swipe or button to *Start watching* | ✓ | ✓ |
| `EditorModal` (title, year, end year / running, status, genres, cover, notes, favourite) | **Item sheet**: details on top (poster, backdrop, overview, cast, trailer), then edit fields; delete with Undo | ✓ | ✓ |
| `/discovery` (trending, popular, top rated, explorer: genre, decade, sort) | **Discover**: carousels plus an explorer with filter chips; details sheet with *Add to …* | online | ✓ |
| `TmdbSearchInput` | Search bar in Discover and Quick add; results come from D5's sources | online | ✓ |
| `ImportModal` (CSV / JSON / TXT, per-row outcome) | **Import** under Settings → Data: the same parser rules, a per-row preview, then import | ✓ | ✓ |
| *(new)* | **Backup & restore**: export `.lumiere` / `.json`, restore with a Merge or Replace preview, auto-backup folder | ✓ | ✓ |
| `/profile` (name, handle, avatar) | **Profile** sheet; avatar from the photo picker, uploaded to `/upload` | – | ✓ |
| `ShareLinksPanel` / `ShareLinkForm` | **Share links**: create, edit filters (statuses, types, favourites only), delete, share through Android's share sheet | – | ✓ |
| `/share/[slug]` public view | Opens in the app from a link (App Link); it works with no account and in Local mode | ✓ (online) | ✓ |
| `/social` (friends, requests, search by handle, chat, title attachments, unread) | **Social**: Friends · Requests · Chats; chat with title cards; unread badge on the bar | – | ✓ |
| `/ai` (`AiChatModal`) | **Assistant**: streamed chat that can search and add titles | – | ✓ |
| `/admin/*` (overview, users, share links, media cache, audit log, system) | **Admin** (admin role only, under More) | – | ✓ |
| Dashboard share images (`POST /snapshots`) | **Share my stats**: renders the stats card to an image and shares it; in Account mode it also uploads, as the web does | ✓ | ✓ |
| Theme (light / dark) | Appearance: System / Light / Dark | ✓ | ✓ |

---

## 3. Design system

### 3.1 Research: where to look, and what to take

| Source | What it is good for | What we take from it |
|---|---|---|
| [Mobbin](https://mobbin.com/explore/mobile/screens/glassmorphism) | The largest library of real, shipped iOS and Android screens and flows, with a glassmorphism gallery | Real flows for onboarding, library grids, detail sheets, search, settings and backup screens. Use it to check that a flow is a proven pattern, not a concept. |
| [Refero](https://refero.design) | A fast search of real product screens across many categories | Empty states, settings and data import/export screens, and error and offline states. |
| [Dribbble](https://dribbble.com) / [Behance](https://behance.net) | Concept shots, motion and colour | Colour moods, poster-wall compositions, micro-interactions. These are concepts only: never copy a layout that has not shipped. |
| Screenlane, Pttrns, Collect UI | Smaller pattern libraries | Quick checks on components such as chips, segmented controls and sheets. |
| [Material 3 Expressive](https://m3.material.io) | The rules behind every component we use | Shapes, the spring motion scheme, flexible top bars, `LoadingIndicator`, button groups. |
| Apple's Liquid Glass guidance | How real glass should behave | Glass only for floating controls over content, never for body text panels; legibility first. |
| Apps worth studying: Letterboxd, Trakt, Binge, Molived, Showcase | Movie, TV and anime trackers | **Letterboxd**: posters lead, and its dark palette. **Binge**: a liquid-glass tracker. **Molived**: fluid motion and haptics. **Trakt's 2025 redesign**: reviews complain about clutter and a persistent "Now Playing" strip, so keep each screen focused on one job. |

**Rules that come out of this research:**

1. Posters are the colour. The chrome stays quiet so artwork carries each screen.
2. Glass is for what floats over scenery or artwork: the tab bar, buttons, menus, segmented controls and panes. Text on it must stay readable with the blur off.
3. One job per screen and one main action, as in the ticket app.
4. Offline is a normal state, not an error. Show a calm banner and keep working.
5. Never show a blank screen. Use skeleton posters while loading and an icon + line + action when empty.

### 3.2 Lumière's own look

- **Palette: quiet and neutral** (since Phase 11). A `#0F0F0E` page (`#F0EFEB` light), solid cards a step lighter with no outlines, and no accent colour: posters bring the colour. The default is **dark**.
- **Type: Manrope** (SIL OFL), as in the ticket app. Headings pair a light lead-in with a bold name.
- **Shapes**: large and round. Posters use 26 dp corners, the Home card 40 dp, and controls are capsules.
- **Liquid Glass**, only on what floats (Phase 11), after Apple's: blur, a bent edge, a bright hairline and a soft shadow (Kyant `backdrop`). Refraction needs Android 13, blur Android 12; on older phones only the tint shows, so every tint must be readable by itself.
- **Home**: one title at a time, large, on a solid card with one action; swipe for the next.
- **A title's page**: its artwork full width fading into the page, then name, facts, status and notes.
- **Tab bar** (phones): Home · Library · Discover · Social (Account mode) or Wishlist (Local mode), each with icon and name, a drop of glass sliding under the chosen one. More opens from Home. Tablets get a rail.
- **Welcome**: a cinema marquee photograph filling the screen, with the name and the two choices on a pane of glass.
- **Icons**: Material Symbols Rounded vector drawables (`ic_<name>`, `ic_<name>_fill` for selected), mapped in `ui/shell/Icons.kt`.
- **Building blocks**: see `android/AGENTS.md`. Charts (Phase 4) are drawn on Compose `Canvas` with the numbers written beside them, with no chart library, as in the ticket app.
- **TMDB attribution**: the About screen shows TMDB's logo and the notice "This product uses the TMDB API but is not endorsed or certified by TMDB", which TMDB's terms require.

Never hard-code a colour in a screen. The design gets its own `android/AGENTS.md` section, in the same way as the ticket app.

---

## 4. The gate, every step

This is how the ticket app's working rules apply here. It is the most important part of the plan.

### 4.1 Rules

1. **Test first.** Write a failing test, make it pass, then refactor.
2. **Coverage, with no escape hatches**: `:core` must reach 100% lines **and** branches; `:app` 100% lines (Kover). The only exclusions are `BuildConfig`, `R`, `R$*` and `*.ComposableSingletons$*`, and `scripts/check-no-ignore-pragmas.sh` checks that list.
3. **No suppressions**: the script rejects `@Suppress`, `@SuppressLint`, `//noinspection`, `ktlint-disable`, `tools:ignore`, `@ExcludeFromCoverage` and `@Generated` in `android/`, plus `istanbul/v8/c8 ignore`, `eslint-disable`, `@ts-ignore`, `@ts-nocheck` and `//nolint` in new web and Go code. Kotlin warnings are errors.
4. **Real databases**: `:core`'s SQL store is tested against real SQLite (the bundled driver on the JVM); new Go endpoints are tested against real Postgres 17 and Redis 8, as `make test-api` already does. No database mocks.
5. **Network through MockWebServer**: the API, TMDB, Jikan and TVMaze clients are tested against recorded JSON fixtures. Tests never touch the internet.
6. **Pinned containers**: every `make android-*` runs inside `infra/android/Dockerfile` (a copy of the ticket app's: Temurin 21 by digest, pinned cmdline-tools, platform 37.2, build-tools 37.0.0), so a local run matches CI.
7. **Small local commits**: one Conventional Commit per test → code → refactor slice, for example `feat(android): …`, `test(core): …`. Push only after `make verify` passes, and only when you ask.
8. **No secrets in git**: the TMDB key, signing key and passwords live only in the gitignored `.env` and in CI secrets.

### 4.2 The loop for each step

```
1. Write the failing test(s) for the step       → make android-test   (red)
2. Write the least code that passes              → make android-test   (green)
3. Refactor; keep the gates green                → make android-lint android-test
4. Commit (Conventional Commit, no push)
```

### 4.3 End of every phase

A phase is done only when **all** of these pass:

1. `make verify`: no-pragmas, plus the Go API tests, web typecheck, lint and tests, plus `verify-android` (ktlint + Android Lint, Kover gates, minified release build).
2. **Screenshots**: Robolectric writes each new screen in light and dark to `android/app/build/screens/`. Review them; they show where the design drifts.
3. **On a device**: install the debug APK on an emulator and on a real phone, then walk the phase's checklist in **both modes**.
4. **Offline matrix** (from Phase 2 on): airplane mode at cold start, while adding, while restoring, and while signed in. Nothing crashes; the offline banner shows; queued work resumes when the connection returns.
5. **Process death**: "Don't keep activities" is on, and every screen comes back with its state.
6. **Docs**: update the Status section at the top of this plan, and `android/AGENTS.md`.
7. **Every bug found** becomes a failing regression test first, then the fix.

The next phase does not start until the current one passes all seven.

---

## 5. Architecture

```
android/
├── core/                       pure Kotlin/JVM, 100% lines + branches
│   └── src/main/kotlin/app/lumiere/core/
│       ├── model/              Item, MediaType, Status, PublicUser, ShareLink, … (field-exact to the API)
│       ├── rules/              identity (catalogue vs manual), validation (handle, password, notes ≤ 1000, …)
│       ├── store/              Db (androidx.sqlite), migrations, ItemStore, PosterStore, SettingsStore, EnrichQueue
│       ├── library/            Library interface, LocalLibrary (SQLite), RemoteLibrary (API + cache), ModeSwitch
│       ├── api/                LumiereApi (OkHttp), ApiResult (Ok / Failure / Offline), TokenRefresher
│       ├── media/              MetadataSource: TmdbSource, ServerSource, JikanSource, TvMazeSource, the chain from D5
│       ├── backup/             BackupWriter, BackupReader, RestorePlan (merge / replace), format versions
│       ├── importer/           CSV / JSON / TXT parser (a port of lib/libraryImport.ts and its test cases)
│       ├── dash/               stats, heatmap buckets, genre counts, continue-watching rules
│       ├── social/ share/ ai/ admin/   view state and rules for those screens
│       └── auth/               SignInModel
└── app/                        Android, 100% lines
    └── src/main/kotlin/app/lumiere/
        ├── AppGraph.kt         hand-wired dependencies
        ├── data/               TokenVault (Keystore), Prefs (DataStore), SafFiles, AutoBackupWorker, Connectivity
        └── ui/                 theme/, common/ (Glass, Art, pieces), shell/ (TabBar, pages), home/, library/,
                                discover/, item/, data/ (import, backup), account/, share/, social/, ai/, admin/
```

**The one seam**: screens talk to the `Library` interface, never to SQLite or HTTP directly.

- `LocalLibrary` reads and writes SQLite. When a write needs metadata, it adds the item to `EnrichQueue`, which drains whenever a connection is available.
- `RemoteLibrary` calls the API and writes every response into the same SQLite tables as a **read cache**. Offline, it reads the cache and refuses writes with a clear "You're offline" message. There is no offline write queue against the server in v1: it avoids sync conflicts. (A later version could add one.)
- `ModeSwitch` moves data between modes. **Local → Account**: uploads in chunks of 100 through `POST /watchlist/batch` (the server's limit), then shows "imported / duplicate / unconfirmed" counts. **Account → Local**: copies the cache, with posters, into the local store.

**Local schema** (`PRAGMA user_version` migrations, idempotent, tested from every old version up to the newest; `core/store/Schema.kt` is the real thing):

```sql
CREATE TABLE item (
  id TEXT PRIMARY KEY,            -- uuid
  title TEXT NOT NULL, media_type TEXT NOT NULL CHECK (media_type IN ('movie','tv','anime')),
  title_key TEXT NOT NULL,        -- lower case: a typed title's identity
  title_sort TEXT NOT NULL, search_text TEXT NOT NULL,  -- lower case, no accents
  status TEXT NOT NULL CHECK (status IN ('watched','pending','wishlist')),
  favorite INTEGER NOT NULL DEFAULT 0, genres TEXT NOT NULL DEFAULT '[]', notes TEXT, description TEXT,
  year INTEGER, end_year INTEGER, running INTEGER NOT NULL DEFAULT 0, tmdb_id INTEGER, runtime INTEGER,
  cover_url TEXT, poster_file TEXT, backdrop_file TEXT,
  needs_enrich INTEGER NOT NULL DEFAULT 0, remote_id TEXT,
  created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
);
-- The same identity rules as the server (0001_baseline.sql):
CREATE UNIQUE INDEX item_catalogue ON item (media_type, tmdb_id) WHERE tmdb_id IS NOT NULL;
CREATE UNIQUE INDEX item_manual ON item (media_type, title_key, ifnull(year, -1)) WHERE tmdb_id IS NULL;
CREATE INDEX item_updated ON item (updated_at DESC);
CREATE INDEX item_shelf ON item (media_type, status, updated_at DESC);
-- Phase 3:
CREATE TABLE catalogue_cache (key TEXT PRIMARY KEY, json TEXT NOT NULL, fetched_at INTEGER NOT NULL); -- lists and details, for offline browsing
ALTER TABLE item ADD COLUMN enrich_tries INTEGER NOT NULL DEFAULT 0;
-- Phase 2:
CREATE TABLE activity (id INTEGER PRIMARY KEY, item_id TEXT NOT NULL, kind TEXT NOT NULL, at INTEGER NOT NULL); -- feeds the heatmap and activity feed
```

**Backup `library.json`** (version 1; the reader also accepts the web's plain array):

```json
{
  "format": "lumiere-backup", "version": 1, "exportedAt": "2026-12-11T10:00:00Z", "app": "android 0.1.0",
  "items": [
    { "title": "Dune: Part Two", "mediaType": "movie", "status": "watched", "favorite": true,
      "year": 2024, "tmdbId": 693134, "genres": ["Science Fiction"], "notes": "IMAX",
      "runtime": 166, "coverUrl": "https://image.tmdb.org/…", "poster": "posters/movie-693134.jpg",
      "createdAt": 1733900000000, "updatedAt": 1733900000000 }
  ]
}
```

**Restore** always shows a plan first: *N new, M already there (kept / overwritten), K invalid rows (listed)*. You then choose **Merge** (the default; the newer `updatedAt` wins) or **Replace** (behind a confirmation). It is one SQL transaction, so a failed restore changes nothing.

---

## 6. Phases

Each phase is a vertical slice that ends with an APK you can install and use.

### Phase 0: Toolchain and gates

- `android/` skeleton: Gradle wrapper with a pinned `distributionSha256Sum`, `gradle/libs.versions.toml` (D1), `:core` and `:app`, Kover and ktlint plugins, `@OptIn`s set once per module.
- `infra/android/Dockerfile`, copied from the ticket app.
- Makefile targets, after the ticket app's: `android-image`, `android-lint`, `android-test`, `android-build`, `android-apk [API=…]`, `verify-android`, `no-pragmas`, and a `verify` that runs `no-pragmas test-api test-web verify-android`.
- `scripts/check-no-ignore-pragmas.sh`, adapted from the ticket app (paths: `android`, `services/api`, `apps/web`; exclusion list fixed to `app.lumiere.BuildConfig`, `app.lumiere.R`, `app.lumiere.R$*` and `*.ComposableSingletons$*`).
- An `android` job in `.github/workflows/ci.yml` that runs `make verify-android` and `make no-pragmas`.
- Docs: `android/AGENTS.md`, a row in the README's table, and a root `AGENTS.md` / `CLAUDE.md` with the rules from section 4.

**Tests first**: one `:core` test and one Robolectric test on an empty `MainActivity`, to prove the gates fail when coverage drops (try it once by deleting a test, then restore it).
**Done when**: `make verify` is green, and the empty app installs on an emulator.

### Phase 1: Design system, shell and mode choice

- Theme (`Colors.kt`, `Type.kt` with Geist, `Shapes`), `MaterialTheme.lumiere`, Appearance setting (DataStore).
- `Glass.kt` ported; the `Stage` with the projector beam and `BeamMood` (in `:core`); `rememberReducedMotion()`.
- Shell: Navigation 3 back stack, `PillBar` on phones, rail on tablets, `LocalBarSpace`, predictive back, cross-fades.
- First launch: Welcome stage → **Use on this phone** (Local) or **Sign in** (a placeholder until Phase 6). The choice is saved, and Settings can change it later.
- Building blocks: `PosterCard`, `EmptyState`, `OfflineBanner`, `PrimaryButton`, `PillChip`, `StatusChip`.

**Tests first**: `BeamMood` for every input (`:core`); theme switching persists across recreation; the pill bar selects each place (`navTab(name)` helper); reduced motion stops the stage (`StageMoving` semantics key); light/dark screenshots of the stage and the empty shell.
**Done when**: gate 4.3 passes; the stage and shell look right on a phone in light and dark, and with animations off.

### Phase 2: Local library (fully offline)

- `:core` store: `Db`, migrations, `ItemStore` (create, update, toggle favourite, delete with undo window, list by type and status, search, sort), identity rules shared with the server, validation (title 1–500, notes ≤ 1000, description ≤ 2000, year as an integer).
- `LocalLibrary` and the `activity` log.
- Screens: **Library** (type segments, Watched / Watching, search, sort, grid or list, favourites filter), **Wishlist**, **Item sheet** (edit every field from `EditorModal`), **Quick add (manual)**: title, type, year, status. With no network, the item is saved and marked `needs_enrich`.

**Tests first**: SQL against real SQLite: each identity rule (a duplicate catalogue item is refused; manual items with the same title and a different year are allowed; `NULL` years count as equal, matching the server's `NULLS NOT DISTINCT`), migrations from every old version, sort and search, undo delete; UI: add, edit, favourite, delete with undo, empty states, rotation and process death.
**Done when**: gate 4.3 passes; in airplane mode from a fresh install you can add, edit and browse 50 items.

### Phase 3: Metadata, posters and Discover

- `:core/media`: a port of `services/api/internal/media` (search, trending, popular, top rated, discover with genre / decade / sort, details with cast, directors and trailer; Jikan for anime; TVMaze and TMDB runtime rules, `AnimeRuntime`, `TotalTVRuntime`), the D5 source chain, and `list_cache` / `details_cache` with the same TTLs as the server (5 min search, 30 min lists, 6 h details).
- `PosterStore`: downloads poster and backdrop files, size-capped, with a checksum against truncated files and a clean-up of orphans.
- `EnrichQueue`: drains when the connection returns (Connectivity callback plus a WorkManager one-off job with a network constraint), and fills in poster, genres, runtime and description only where they are missing (the server's `metadataMissing` rule).
- Screens: **Discover** (carousels plus explorer filters), the details part of the **Item sheet**, **search** in Quick add, an image fallback (a title card) when no poster exists. TMDB attribution goes in About.

**Tests first**: every client against MockWebServer fixtures (success, empty, 401 bad key, 429, 5xx, a malformed body, a timeout → `Offline`); the source chain falls through in order; the runtime formulas use the Go tests' own cases; the enrich queue retries and stops; posters are written and survive a restart; Discover shows cached lists offline with "last updated …".
**Done when**: gate 4.3 passes; an item added offline gets its poster on its own once Wi-Fi returns; Discover opens offline with cached rows.

### Phase 4: Backup, restore and import

- `:core/backup`: the writer (zip with or without posters, or `.json`), the reader (v1 wrapper or the web's plain array), `RestorePlan`, and a format version check (a newer file version is refused with a clear message).
- `:core/importer`: a port of `lib/libraryImport.ts`, with **its test cases ported one for one** (CSV quoting, BOM, `watching` → `pending`, "Title (2019–present)" parsing, row errors).
- `:app`: Storage Access Framework pickers (`CreateDocument`, `OpenDocument`), a progress view, the restore preview, **auto-backup** (pick a folder once, then daily or weekly through WorkManager; keeps the last N files; shows "Last backup: …").
- **Web (test-first, Vitest)**: the importer accepts the `lumiere-backup` wrapper; add an **Export library** button that writes the same `library.json`.

**Tests first**: a round trip (write → read → identical items); merge versus replace; a corrupt zip, a wrong format, or a newer version changes nothing; restore is all-or-nothing (a failure mid-way rolls back); the importer parity suite; Robolectric with a fake document provider; the web tests at 100% for the new code.
**Done when**: gate 4.3 passes, plus: back up to Google Drive on phone A, restore on phone B in airplane mode, and every item and poster is there. A web export restores on the phone, and a phone backup imports on the web.

### Phase 5: Home dashboard

- `:core/dash`: totals (items, hours watched from runtime), status and type split, top genres, a 365-day activity heatmap from `activity`, favourites, continue watching (`pending` sorted by most recent activity), the recent activity feed, spotlight selection.
- `:app`: `SpotlightHero` (glass over the backdrop), `StatBento`, `Heatmap`, `GenreBars`, `TypeSplit`, `FavoritesDeck`, `ContinueWatchingRow`, `ActivityFeed`, **Share my stats** (renders the stats card to a PNG and shares it through the share sheet).

**Tests first**: every stat, including the edge cases (an empty library, items with no runtime, leap years in the heatmap, ties in genres); UI: tiles open the filtered Library; screenshots.
**Done when**: gate 4.3 passes; Home is useful and good-looking with 0, 1 and 500 items.

### Phase 6: Account mode (sign in, profile, moving between modes)

- `:core/api`: `LumiereApi` for auth (`register?create_session=true`, `login` form, `refresh`, `logout`, password reset request and confirm, `me` / `PATCH me`), watchlist (list, create, batch, update, toggle favourite, delete), and upload. `TokenRefresher` refreshes once on a 401, then signs out. Error shapes follow the API's FastAPI-compatible `{"detail": …}` and field errors.
- `RemoteLibrary` with the read cache; `ModeSwitch` both ways, with progress and result counts.
- `:app`: `TokenVault` (Keystore AES-GCM), sign in / create account / forgot password from the welcome, an App Link for `/reset-password?token=…`, the **Profile** sheet (name, handle, avatar), the server URL setting (debug builds default to `http://10.0.2.2:8000/api/v1`; release builds to your server).
- Suspended accounts (403) show the server's message and sign out.

**Tests first**: each API call against MockWebServer (success, validation errors, 401 → refresh → retry once, refresh rotation, a concurrent refresh happens only once, 403 suspended, 429 with Retry-After, offline); the vault round trip under Robolectric; Local → Account with 250 items (3 chunks), with duplicates counted; offline in Account mode reads the cache and refuses writes politely.
**Backend check** (no code change expected): curl the local stack, `make up`: the bearer flow, then refresh, then revoke sessions from the admin panel; the app signs out on its next call.
**Done when**: gate 4.3 passes against `make up`; your existing web account signs in on the phone and shows the same library.

### Phase 7: Share links

**Built** (2026-12-12, on `android/phase-7`, based on `android/phase-6`, so without Phase 5's Home): `make verify` passes. Share links sit under More with an account (`Place.Share`). The list viewer reads without a session. The web serves `/.well-known/assetlinks.json` from `ANDROID_CERT_SHA256`, which you must set to the release certificate's SHA-256 before App Links verify. Not yet done: the second-phone walk and the offline matrix on a device. The editor shows the filter in words, not a live count of matching titles.

- `:core/share` plus API calls (list, create, update, delete, the public watchlist by slug).
- `:app`: the **Share links** screen (filters by status, type and favourites only; copy and share), the public list viewer, and App Links for `https://<your host>/share/{slug}` (needs `assetlinks.json` served by the web app).

**Tests first**: filter rules (empty means no filter, as on the web); a public view never shows notes; a suspended owner's link shows "not found".
**Done when**: gate 4.3 passes; a shared link opens in the app on a second phone that has no account.

### Phase 8: Social

- `:core/social`: the friends overview, user search (relationship states), requests (send, accept, decline, remove), conversations, messages with title attachments, unread counts.
- `:app`: **Social** (Friends · Requests · Chats), chat with a title picker that draws from your library, an unread badge on the bar. It checks every 15 s only while the app is in front, and pauses after 30 min idle, the ticket app's notification rule.

**Tests first**: each relationship state and allowed action; a 404 for a stranger (never 403, matching the server); message ordering and read marking; polling stops in the background (a fake clock).
**Done when**: gate 4.3 passes; two phones can befriend, chat and send a title, which the other can add with one tap.

### Phase 9: AI assistant (backend first)

- **Go, test-first, real Postgres and Redis**: `POST /api/v1/ai/chat` (authed, rate limited per user, input caps as in the current route: 20 messages, 4000 characters, 8 tool turns), streaming Server-Sent Events, tools `searchMedia`, `getUserLibrary`, `addToLibrary`; the provider is configured by `AI_API_URL` / `AI_MODEL` / `AI_API_KEY` on the API. The provider is faked in tests with an `httptest` server.
- **Web**: `app/api/chat/route.ts` calls the new endpoint (one implementation), with its tests updated.
- **App**: the **Assistant** screen (streamed text, tool cards, *Add* buttons).

**Tests first**: Go: the caps, tool dispatch, the tool-turn limit, provider errors, streaming, the rate limit; app: stream parsing, a stream cut mid-way shows Retry.
**Done when**: gate 4.3 passes; the same question on the web and on the phone gets the same tools.

### Phase 10: Admin

- Admin role only (the server's 404 for others hides the whole section): Overview (stats + signup chart), Users (search, filters, suspend / restore, promote / demote, revoke sessions, delete with a typed confirmation), User detail, Share links, Media cache (delete, flush), Audit log, System.

**Tests first**: guards (you cannot act on yourself, the last admin cannot be demoted; the server's messages are shown); each action through a confirmation; a non-admin never sees the entry.
**Done when**: gate 4.3 passes; every admin web page has an app equivalent.

### Phase 11: Smooth and calm (performance and a quieter look)

Asked for on 2026-12-13, after the first use on a Galaxy S23: the app feels
laggy next to the Kachim app, and the cool slate with coloured light pools and
glass everywhere reads as harsh. This phase runs before Release. It adds no
features.

**Why it is slow** (from reading the code, still to be confirmed with numbers):

1. **The phone runs a debug build.** Only `make android-build` exists here, and
   it gives an *unsigned* release APK, which cannot be installed. So the APK on
   the phone is `app-debug.apk`: no R8 and debuggable, and Compose is much
   slower in that build. The Kachim APK on the phone is a signed release.
2. **Glass is everywhere, and each pane is a full refraction pass.** Kachim
   puts glass on the floating tab bar alone. Lumière has 13 glass surfaces:
   every `Panel`, `GlassButton`, the search fields, the offline banner and the
   title-page chips, each with blur, a lens, chromatic aberration, a shadow and
   a hairline. Each one redraws whenever anything behind it moves.
3. **Each page is recorded twice.** Every page sits in a `Scene` (`Art.kt`)
   whose backdrop layer is drawn under radial colour pools. The shell then
   records the whole page again for the tab bar. Scrolling redraws both layers
   and every glass pane on them. On Home the Scene's hue changes with each
   pager page, so the whole background redraws mid-swipe.
4. **Posters are decoded again and again.** `Pictures.kt` has no memory cache.
   Every poster that scrolls back into view is read from disk and decoded again,
   at up to 1080 px wide, though a grid poster is shown at about 350 px.
5. **Painted artwork is drawn from scratch each frame.** `PosterArt`'s `dusk`
   builds its gradients inside `Canvas` on every draw, not once in
   `drawWithCache`.
6. **Lists have few stable keys.** Only 7 `items(...)` calls give a `key`, and
   none gives a `contentType`, so lazy lists reuse rows less well than they could.

**Why it looks harsh:** a blue-cast slate page (`#1A2025`) with two
saturated radial pools behind every screen, translucent panes with bright
hairline edges and colour fringing, and no solid surfaces for the eye to rest
on. Kachim's calm comes from the opposite: a neutral page, **solid cards one
step lighter with no outlines**, one charcoal hero card, glass only on what
floats, and colour used once.

**Work, in this order** (one slice per step, each test-first):

1. **Measure first.** Add the release signing from the gitignored keystore, as
   Kachim's `make android-release` does: `make android-release` writes a signed
   `lumiere-<version>.apk` here. Add `make android-jank`: it installs a build,
   runs a scripted pass (scroll the Library grid, swipe Home, switch tabs, open
   and close a title) with `adb shell input`, and prints
   `dumpsys gfxinfo app.lumiere` (janky frames %, p50/p90/p99 frame time).
   Record the debug build, the release build and Kachim's release on the S23
   as the baseline in this plan.
2. **New palette, neutral and quiet** (`Colors.kt`). Kachim's structure in
   Lumière's own colours: a neutral page with no blue cast (dark about
   `#0F0F0E`, light about `#F0EFEB`), cards one step lighter (`surfaceContainerLowest`),
   softer muted text, **no hairlines**, and a dark hero card for the one thing a
   screen leads with. Posters stay the colour. Whether to add one quiet accent
   (as Kachim has lime) is the user's call: show three swatches on the phone
   first. Without an answer there is no accent. Update section 3.2 to match. Tests: every text and
   background pair is 4.5:1 or better in both schemes.
3. **Remove the Scene.** Pages draw on the plain `surface`; the radial pools,
   `LocalScene` and the per-title hue go. A title's page keeps its artwork,
   which fades into a solid page. Only the shell's backdrop remains, for the bar.
4. **Glass budget: what floats.** Glass stays on the tab bar, the floating
   back and action buttons over artwork, and Welcome's pane. `Panel`,
   `OfflineBanner`, the search fields and the title-page chips become solid
   cards. Chromatic aberration is off except on the bar. A test lists every
   `liquidGlass` use, so a new one has to be added to that list on purpose.
5. **Posters.** A memory cache of decoded posters (an `LruCache` sized at a
   share of the app's memory), keyed by name and the size shown. Decode at
   the size shown, not 1080 px. `PosterArt` builds its brushes once in
   `drawWithCache`. Tests: a second request does not read the file again, and
   a grid poster comes back at most twice its shown width.
6. **Lists.** A stable `key` and a `contentType` on every lazy list and grid;
   item models marked `@Immutable`. Turn on Compose compiler stability reports,
   and fix every unstable parameter on a list row.
7. **Baseline profile.** Ship a profile for start-up and the Library scroll
   (`androidx.profileinstaller` and a profile generated through the pinned
   toolchain), so the first minutes after install are smooth too.
8. **Measure again** with step 1's script, and write the numbers here.

**Done when**: gate 4.3 passes; on the S23, the release build has under 5%
janky frames and a p90 frame time under 8 ms (120 Hz) in every scripted pass,
no worse than Kachim's; side-by-side screenshots of Home, Library, a title and
Settings (dark and light) are attached to the phase and approved by the user.

### Phase 12: Release

- Signing key generated once by you; its only copies are in GitHub secrets and your offline backup. Never regenerate it: installed apps cannot update across keys.
- Versioning `MAJOR.MINOR.PATCH` (`android/VERSION` plus app commits since it changed, as in the ticket app's `scripts/android-version.sh`).
- A GitHub Actions workflow that builds the signed APK on a version tag, publishes it as a GitHub Release with `latest.json` (`versionCode`, `versionName`, `sha256`, `url`); an in-app update check (release builds only, when the app comes to the front; only accepts an APK from your release URL with a matching SHA-256; installs through `PackageInstaller`).
- Privacy screen: what Local mode stores (only the phone and your backup files) and what Account mode sends.

**Done when**: a signed APK installs from the release page, and a newer build offers itself and installs.

Built so far: `make android-keygen` (run once by the owner) and `.github/workflows/release.yml`,
which signs the APK for a `v*` tag and attaches it with `latest.json`. The in-app update check is in
(`core/update`). Still to do: the privacy screen, and the walk on a phone.

### Phase 13: Telegram backup

Asked for on 2026-12-14: keep the library in a Telegram chat as well, and
update it there on its own whenever a title is added or changed.

**Built** (2026-12-14): `:core/telegram`, the passphrase lock, background sending, More → Your data → Telegram and Restore from Telegram. Screenshots reviewed, light and dark. Not yet done: a walk on a real phone with a real bot. The readable list says how far each show is ("S2 · E5").

**How it works.** Telegram's Bot API, with a bot the person owns. There is no
Lumière server in the middle and no Telegram login inside the app:

1. In Telegram, the person makes a bot with @BotFather (two minutes; the app
   shows the steps) and copies its token.
2. Under More → Your data → **Telegram**, they paste the token. The app checks
   it (`getMe`) and asks them to open the bot and press **Start**. It then reads
   `getUpdates` to find that chat, and says "Connected to @their_bot".
3. The app sends one message to the chat, a document `lumiere-library.lumiere`
   (the same file as a backup without posters, see D7), and pins it. Its caption
   reads "Lumière · 312 titles · updated 14 Dec, 21:40".
4. **On every change** (add, edit, status, favourite, delete, restore, import,
   and episodes once Phase 14 lands), the app replaces that pinned file in
   place with `editMessageMedia`. The chat does not fill up: the pinned message
   is always the whole library, as it is now.
5. **Snapshots**: once a week (Off, Daily or Weekly; Weekly by default) the
   app sends a new dated file, `lumiere-2026-12-14.lumiere`, instead of editing.
   An edit cannot be undone, so the snapshots are the history to go back to.
6. **A readable list**, on by default: a second pinned message,
   `lumiere-list.txt`, edited the same way. It holds every title grouped by
   type and status, with year, favourite mark and notes (and "S2 · E5 of 10"
   once Phase 14 lands), so the list can be read in Telegram on any device.
7. **Post each change**, off by default: a short message per add or status
   change ("Added *Dune: Part Two* (2024) · Movie · Watched").

**When it runs.** Every write moves `Library.changes`. A `TelegramSync`
watcher in `AppGraph` turns that into a WorkManager unique job
(`ExistingWorkPolicy.REPLACE`, a 20 s delay so a burst of edits sends once,
a network constraint, exponential back-off). Offline changes are sent when
the network returns, also after the app is closed. More → Telegram shows
"Last sent: …", or the last error and **Send now**.

**Restoring from Telegram.** On a new phone: Welcome → Use on this phone →
Restore → **From Telegram**, paste the same token, then `getChat` gives the
pinned message, `getFile` downloads it, and Phase 4's restore preview (Merge
or Replace) takes over. Older snapshots are listed from the chat to pick from.
The Bot API downloads files only up to 20 MB, so Telegram files never carry
posters (a 1,000-title library without posters is well under 1 MB); posters
come back from the catalogue, as with a web export.

**Safeguards.**

- A sync that would shrink the pinned library by more than half, or empty it,
  is held, and the app asks first. A wiped phone never overwrites the good copy.
- The pinned message was deleted or unpinned: send a new one and pin it.
  The token was revoked (401) or the bot blocked (403): stop, show it under
  More, and do not retry until the person fixes it.
- 429 from Telegram: wait for its `retry_after`.

**Privacy and secrets.**

- The bot token is a password to the chat. It is sealed in `TokenVault`
  (Keystore AES-GCM), never written to a backup file, a log or git.
- Bot chats are not end-to-end encrypted: Telegram can read what is sent.
  Optional **Lock with a passphrase** encrypts the `.lumiere` file (AES-GCM, key
  from PBKDF2-SHA256, salt and iterations in the file's header). A locked
  backup cannot be read as a list, so with it on the readable list is off.
  The privacy screen (Phase 12) says what goes to Telegram.

**Modes.** Local mode sends the phone's library. Account mode sends the
account's copy on the phone, so a change made on the web reaches Telegram the
next time the phone reads the account. Sending from the server, so web edits
go at once, is a later step (see the end of this phase).

**Work, in this order** (each slice test-first):

1. `:core/telegram`: `TelegramApi` (OkHttp: `getMe`, `getUpdates`, `getChat`,
   `sendDocument`, `editMessageMedia`, `pinChatMessage`, `sendMessage`,
   `getFile` and the download), its errors as `ApiResult` (401, 403, 400
   "message to edit not found", 429 with `retry_after`, offline). The base
   address is a parameter, so tests point it at MockWebServer.
2. `:core/telegram`: `TelegramLink` (connect: the token check, finding the chat,
   the first pin), `TelegramSync` (what to send: edit or snapshot, the shrink
   guard, recovering a lost pin), `ReadableList` (the text file; split by type
   when it nears Telegram's 50 MB document limit, which in practice is never),
   and the change message's wording.
3. `:core/backup`: the optional passphrase lock (`LockedBackup`), read and
   written by `Backups`, with a wrong passphrase refused cleanly.
4. `:app`: settings in `Prefs` (chat id, message ids, last sent, snapshot
   rhythm, readable list, post each change), the token in `TokenVault`,
   `TelegramWorker`, the watcher in `AppGraph`.
5. `:app`: More → Your data → Telegram (connect with the steps, status,
   Send now, Disconnect), and Restore → From Telegram, both `FullScreen`.
6. Docs: a Telegram section in `android/AGENTS.md`; the README says how to
   make the bot.

**Tests first**: every call against MockWebServer, with Telegram's real
answer shapes as fixtures; a burst of ten edits sends once; offline then
online sends once; the shrink guard holds an empty library; a lost pin makes
a new one; a revoked token stops retrying; the weekly snapshot falls on the
right day across a time-zone change; send → restore round trip gives the
same library; a locked file with a wrong passphrase changes nothing; the
token never appears in a backup, a log line or saved state. Screenshots of
the Telegram screen and the restore choice, light and dark.

**Done when**: gate 4.3 passes, plus on a real phone: connect a bot; add a
title and see the pinned file and list change within a minute; add three in
airplane mode and see them arrive once online; wipe the app, restore from
Telegram, and get every title back.

**Later, if wanted (Account mode from the server):** a Go migration for a
per-user Telegram link (token encrypted with a server key), a worker that
sends after each watchlist write, and the same screen on the web. Then the
phone stops sending in Account mode. Not part of this phase.

### Phase 14: Episodes

Asked for on 2026-12-14: count TV and anime episode by episode, not only the
whole series.

**Built** (2026-12-14): the app, the Go API and the web. Screenshots of the Episodes list, progress on a card and Continue watching reviewed, light and dark. Not done: a walk on a real phone; TMDB with a real key; the web's Continue watching (its row is still sample data and is not shown anywhere).

**What it looks like.**

- A show's page gets **Episodes**: seasons as a row of capsules, and under
  the chosen one its episodes (number, name, air date, length) with a tick
  each. Long-press a tick to **Mark up to here**; the season's menu has
  **Mark season watched** and **Unmark season**. Episodes not yet aired are
  shown dimmed and cannot be ticked. Specials (season 0) sit last and never
  count toward progress.
- Progress everywhere a show appears: "S2 · E5" and a thin bar on Library
  cards, "12 of 24 episodes" on the page, "Up to date" when every aired
  episode is watched and the show is still running.
- **Continue watching** on Home shows the next episode ("Next: S2 E6, *The
  Shore*") with a **+1** button that ticks it without opening the page. The
  same **+1** is in a card's long-press menu in the Library.
- Ticking an episode again counts a rewatch (the tick shows "×2").
- A title with no catalogue match (typed by hand) gets **Set episodes**:
  type how many seasons and episodes each has, then tick the same way.
- Movies keep one "watched" mark, plus a **times watched** count and the
  dates, so a rewatch counts too (open question 5).

**Status follows the ticks** (`core/progress/StatusRule`), and is never
moved behind the person's back in a way they did not do:

| What happens | Status becomes |
|---|---|
| First episode ticked on a Wishlist title | Watching |
| Every aired episode ticked, the show has ended | Watched |
| Every aired episode ticked, still running | stays Watching, "Up to date" |
| A new episode airs on an "Up to date" show | stays Watching, it shows in Continue watching |
| An episode unticked on a Watched title | Watching |
| The whole title set to Watched by hand | asks: "Mark all 48 aired episodes too?" |

**Data** (`:core`, migration 3, tested from every old version):

```sql
-- The catalogue's episodes, a cache like catalogue_cache: refreshed when a
-- running show's page opens and the copy is a day old, kept offline.
CREATE TABLE episode (
  item_id TEXT NOT NULL, season INTEGER NOT NULL, number INTEGER NOT NULL,
  name TEXT, air_date TEXT, runtime INTEGER,
  PRIMARY KEY (item_id, season, number)
);
-- What the person watched: user data, backed up. Keyed by season and number,
-- not a catalogue's episode id, so it survives a change of source and works
-- for titles typed by hand.
CREATE TABLE episode_watch (
  item_id TEXT NOT NULL, season INTEGER NOT NULL, number INTEGER NOT NULL,
  plays INTEGER NOT NULL DEFAULT 1, last_at INTEGER NOT NULL,
  PRIMARY KEY (item_id, season, number)
);
ALTER TABLE item ADD COLUMN tvmaze_id INTEGER;  -- which show to ask TVMaze for
ALTER TABLE item ADD COLUMN mal_id INTEGER;     -- which anime to ask Jikan for
ALTER TABLE item ADD COLUMN plays INTEGER NOT NULL DEFAULT 0;  -- a movie's times watched
```

Every tick writes `episode_watch`, bumps the item's `updated_at` (so merge
and sync see it) and adds an `activity` row of kind `episode`, so the
heatmap counts episodes watched on the day they were watched. A deleted
title keeps its ticks for Undo, as its history does now.

**Where the episodes come from** (D5's chain, first answer wins):

- **TMDB** (with a key): `/tv/{id}` for the seasons, `/tv/{id}/season/{n}`
  for each season's episodes, fetched as the season is opened.
- **A Lumière server**: a new `GET /api/v1/media/tv/{id}/seasons/{n}`, which
  is TMDB's answer cached in Redis for 6 h, as details are.
- **TVMaze** (no key): `/shows/{id}/episodes`, every season in one call.
- **Jikan** for anime: `/anime/{mal_id}/episodes` (100 a page) and the
  episode count; one season per MyAnimeList entry, which is how MAL counts.
- Choosing a search result now saves `tvmaze_id` or `mal_id` too. Titles
  saved before this phase find theirs once, by the same title-and-year match
  `EnrichQueue` uses, and then keep it.

**Counts that change**

- **Hours watched** counts the runtime of each watched episode (times its
  plays), and a movie's runtime times its plays. A show half watched now
  counts its half; today it counts nothing until Watched.
- Home's stats gain **Episodes watched**; the shared stats card shows it.

**Backup, web and server**

- **Backup version 2** (`BACKUP_VERSION` in `core/backup/Format.kt` and
  `apps/web/lib/libraryExport.ts`, the contract fixtures updated on both
  sides): each item may carry `"episodes": [[season, number, plays, lastAt], …]`
  and `"plays"`. Version 1 files still restore. A title's ticks travel with
  it: on Merge, the newer `updatedAt` brings its whole set. Telegram (Phase
  13) sends the same file, so it carries episodes with no extra work.
- **Go API, test-first against real Postgres and Redis**: migration
  `0003_episodes` (`WatchedEpisode`: item, season, number, plays, last
  watched; `WatchlistItem.plays`, `tvmazeId`, `malId`), and
  `GET /watchlist/{id}/episodes`, `PUT` and `DELETE /watchlist/{id}/episodes/{season}/{number}`,
  `POST /watchlist/{id}/episodes/mark` (`{"upTo": {"season": 2, "number": 5}}`
  or `{"season": 2}`, one transaction), with the status rule above applied on
  the server, and the media endpoint above. Share links show progress, never
  notes.
- **Web**: the same Episodes list in the title editor, progress on cards,
  and the next episode in Continue watching, each new file covered by its
  own tests.
- **App in Account mode**: `RemoteLibrary` writes ticks to the server first,
  then mirrors them, as every Account write does.

**Work, in this order** (each slice test-first; the Go and web slices can be
built beside the app's, as Phases 7 and 8 were):

1. `:core`: migration 3, `EpisodeStore`, `Progress` (next episode, aired
   count, up to date) and `StatusRule`, on the `Library` seam.
2. `:core/media`: the episode lists from TMDB, TVMaze and Jikan, the new ids
   on search results, and the one-time id lookup for old titles.
3. `:core/backup`: version 2 written and read; version 1 still read.
4. `:core/dash`: hours from episodes and plays; Episodes watched.
5. `:app`: the Episodes part of a title's page, Set episodes for typed
   titles, progress on cards, **+1** on Home and in the Library.
6. Go: `0003_episodes`, the endpoints, the media endpoint; then the web.
7. `:app` Account mode through `RemoteLibrary`.

**Tests first**: each row of the status table; marking up to an episode
across a season boundary; specials never counted; unaired episodes refused;
a rewatch counts plays and hours; a new season appearing on a cached show; a
show whose source renumbers (ticks kept by season and number); migration 3
from versions 1 and 2; v1 and v2 backups round trip, and merge keeps the
newer set; the web and phone contract fixtures with episodes; Go: every
endpoint, a stranger's item is a 404, `mark` is all or nothing; a 300-episode
anime scrolls with keys and content types. Screenshots of the Episodes list,
progress on cards and Continue watching with +1, light and dark.

**Done when**: gate 4.3 passes, plus on a real phone: tick a whole season of
a running show offline and see Continue watching move to the next episode;
the same ticks show on the web in Account mode; a backup and a Telegram
restore bring every tick back.

**Open questions for these phases** (my default first):

5. **Movies**: does "episode by episode for movies" mean counting rewatches
   (the default above), or something else, such as films in a collection
   (*The Lord of the Rings* 1 to 3) ticked one by one?
6. **Telegram lock**: passphrase lock off by default (the readable list is
   then possible), or on?
7. **Order**: Phase 13 and Phase 14 touch different files apart from
   `AppGraph` and More, so they can be built side by side from `android/plan`,
   as Phases 7 and 8 were; or one after the other, Telegram first.

---

## 7. Risks and how the plan handles them

| Risk | Handling |
|---|---|
| Glass costs too much on low-end phones | The library falls back to tint-only below Android 12. Glass stays on a few floating controls, never on list rows. A frame-time check on a low-end device is part of the Phase 1 device walk. |
| Hand-written SQL bugs | Every statement runs in `:core` tests against real SQLite, with migrations tested from every old version. |
| Backups that silently miss data | Round-trip tests, a format version, an all-or-nothing restore, and a preview before restore. The poster checksum catches truncated files. |
| A TMDB key exposed in the APK | Open question 2. The key can always be overridden in Settings, and it is never in git. |
| Account-mode cache drifting from the server | The cache is overwritten from every server response; there are no offline writes in v1. |
| A big library (thousands of items) | Lazy grids with keys, paged SQL, posters decoded at display size. A 5,000-item fixture is part of the Phase 2 and Phase 5 tests. |
| A wiped or broken library overwrites the Telegram copy | The shrink guard asks before sending a library less than half the size; weekly snapshots are never edited. |
| The bot token leaks | It lives only in `TokenVault`; tests check it is in no backup, log or saved state. Revoking it in @BotFather cuts access at once. |
| Telegram is blocked or slow where the person is | Sync waits and retries in the background; the file backups of Phase 4 still work. |
| Episode lists differ between TMDB, TVMaze and MAL | Ticks are kept by season and number, not a catalogue's id; one source per show, remembered once found. |
