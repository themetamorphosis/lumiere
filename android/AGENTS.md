# Lumière for Android (`android/`)

Native Android app for Lumière (Kotlin, Jetpack Compose, Material 3). The build plan, phase by phase, is [`PLAN.md`](PLAN.md); read it before changing anything here. The working rules are in the root [`AGENTS.md`](../AGENTS.md).

## Modules

| Module | What it holds today | Tests |
|---|---|---|
| `:core` (pure Kotlin/JVM, `app.lumiere.core`) | `model/` (`Item`; `MediaType` and `Status` with the server's wire names), `rules/` (validation, text folding), `store/` (SQLite: `Db`, migrations, items, activity), `library/` (the `Library` seam, `LocalLibrary`, shelf, editor and Home feed state), `media/` (the catalogue clients and the chain over them, its cache, `PosterStore`, `EnrichQueue`, Discover's filters), `backup/` (the backup file, its reader and writer, restoring, backups left in a folder), `importer/` (CSV, JSON and text lists), `api/` (`LumiereApi`, the watchlist calls), `auth/` (`AccountSession`, the account form's rules), `share/` (links, filters, handle rules, the share API calls), `admin/` (admin models, calls, rules, paged-list state), `settings/` (`AppMode`, `ThemeMode`), `nav/Place` (the bar per mode), `art/titleHue` | JUnit against real SQLite and MockWebServer, **100% lines and branches** |
| `:app` (Android, `app.lumiere`) | `AppGraph` (hand-wired), `data/` (`Prefs` on DataStore, `Connectivity`, `EnrichWorker`, `LibraryFiles` for picked files, `SafFolder`, `AutoBackupWorker`), `ui/theme`, `ui/common` (glass, artwork, building blocks), `ui/welcome` (mode choice), `ui/home`, `ui/shell` (tab bar or rail, pages, snackbar notices), `ui/library` (the Library and Wishlist shelves), `ui/item` (a title's page, the add and edit sheet with search), `ui/discover`, `ui/data` (Your data: back up, restore, import), `ui/account` (sign in, reset, profile, the account under More), `ui/share` (Share links, the public list), `data/TokenVault` | Robolectric + Compose UI tests, **100% lines** |

Logic with branches belongs in `:core` as plain classes; `:app` draws it and holds the Android glue.

## Data

- **Screens talk to `Library`**, never to SQLite or HTTP. Its `changes` counter moves on every write that changed something; read again when it does.
- **Migrations** (`core/store/Schema.kt`): a step that has shipped is never edited; add another, and test the upgrade from every old version.
- **Text identity and search** use the `title_key`, `title_sort` and `search_text` columns, filled in Kotlin, because SQLite's `lower()` only knows ASCII.
- **App tests use real SQLite too**: `app/build.gradle.kts` swaps the Android SQLite library for the JVM one in unit tests.

## Home

- The spotlight (`core/library/HomeFeed`) leads; everything below it comes from `Library.dashboard(now, zone)` in `core/dash` and is drawn by `ui/home/DashboardSections.kt` and `Charts.kt` (Compose `Canvas`, no chart library).
- Each count carries the `ShelfView` that shows it, so a tap opens the Library or Wishlist already set.
- Share my stats (`ui/home/ShareStats.kt`) draws a PNG into `cache/shared/`, the only folder the `FileProvider` lets other apps read.

## Catalogue

- **Screens ask `Catalogue`**, which answers from the cache while it is fresh, and from an old copy when the network fails.
- **Sources** (`SourceChain`, first answer wins): TMDB with a key, then a Lumière server, then Jikan (anime) and TVMaze (TV). A source returns `null` for what it cannot do.
- **Filling in** (`EnrichQueue`) only fills blanks and is not an edit. It runs while the app is open whenever the network, the library or these settings change; `EnrichWorker` finishes the job once there is a network again.
- **TMDB key**: typed under More, or `TMDB_API_KEY` in the environment or the root `.env` at build time.
- **Tests never go online**: Robolectric runs `TestApplication`, whose catalogue addresses lead nowhere; point `testGraph(web, …)` at a MockWebServer.

## Social

- `core/social` holds the rules; `core/api/Social.kt` the calls (extensions on `LumiereApi`). `Social` (on `AppGraph.social`) keeps the last overview, chats and unread count; `Chat` is one conversation (`open`, `check`, `older`, `send`).
- **A stranger is a 404** (never 403), as the server does it; the screens show the server's words.
- **Checking** (`Poller`): every 15 s only while the app is in front, paused after 30 minutes without a touch. The shell runs it while `STARTED` and signed in; tests set `pollEvery` short.
- **Tests** use `FakeSocial` (inside `FakeLumiere`): `befriend`, `asks`, `says`, `sentTo`, `stateOf`.

## Assistant

- **One implementation, on the server**: `POST /ai/chat` (`services/api/internal/handlers/ai.go`) holds the provider (`AI_API_URL` / `AI_MODEL` / `AI_API_KEY` on the API), the three tools, the caps (20 messages, 4000 characters, 8 tool turns) and the per-user rate limit. The web's `/api/chat` only proxies it and turns the events into plain text.
- **Events** are `data:` lines of JSON: `text`, `tool` (with its result), `error`, `done`. A stream with neither `error` nor `done` was cut, and shows Retry.
- **App**: `LumiereApi.stream` (same renewal as `call`, no whole-call timeout), `core/assistant` (`Assistant` keeps the conversation; `ToolCard`s; the server keeps no history, so each question resends the latest 20 turns). The screen is under More, Account mode only; `AppGraph.assistant` is cleared on sign-out.
- **Tests** use `FakeAssistant` (inside `FakeLumiere`): `answers`, `questions`, `refuse`, `enabled`.

## Admin

- **Only for an admin's account.** `Place.underMore(mode, admin)` lists Admin under More when signed in to an account whose `Account.admin` is true; the server answers 404 to anyone else, and every admin call turns that 404 into `NOT_ADMIN` (a demoted admin sees it on the next read).
- **Calls are extensions** on `LumiereApi` in `core/admin/AdminApi.kt` (`LumiereApi` itself is untouched). Rules (`actionsFor`: nobody acts on themselves, `deleteConfirmed`) are in `AdminRules.kt`; the last admin staying is the server's rule and its words are shown as it said them.
- **One page, six sections** (`ui/admin`): Overview, Users (a person's sheet holds the actions), Share links, Media cache (with flush by scope), Audit log, System. Lists are paged 25 at a time (`ListState`, `rememberListing`); every action is asked first, and deleting a person asks for their email typed in the sheet.
- **Tests** use `FakeAdmin` (inside `FakeLumiere`; set `lumiere.role = "admin"`): people, links, cache and audit log with the server's rules. Buttons far down a long page are pressed by their click action, since the floating bar can sit over them.

## Backup and import

- **The web reads and writes the same file.** Both test suites use `apps/web/__tests__/fixtures/web-export.json` and `phone-export.json` (here `WebContractTest`), so a changed field has to change on both sides. A new layout raises `BACKUP_VERSION` in `core/backup/Format.kt` and `apps/web/lib/libraryExport.ts`; older apps then refuse the file.
- **The importer is a port** of `apps/web/lib/libraryImport.ts`: change the two together, with the same test cases.
- **Restoring is one transaction**, and the preview is the same code rolled back (`Db.rehearsal`), so they cannot disagree.
- **Slow file work** goes through `AppGraph.work`, which shows its label and then says how it went.
- **File tests** use `FakeDocuments` (a real `DocumentsProvider`) and `FakePicker` (the system picker). A documents provider only answers the `query(uri, projection, null, null)` form.

## Episodes

- **Rules in `core/progress`**: what has aired, the next episode, up to date, and how a tick moves the status. The Go API applies the same rules (`handlers/episodes.go`), and the two are changed together.
- **Ticks are by season and number**, not a catalogue's episode id. A show's list is a cache (`ShowRefresher` keeps it fresh); the ticks are the person's data and go in the backup.
- **In `:app`**: `ui/item/Episodes.kt` (the title page's rows and Set episodes), `AskAll.kt`, `Rewatches.kt` (a film's watch dates), `ProgressLine` and **+1** on cards and Home.

## Telegram backup

- **Rules in `core/telegram`**: `TelegramApi` (the Bot API; its base address is a parameter), `TelegramLink` (connect), `TelegramSync` (edit the pinned file or send a dated copy, hold a library that shrank by more than half), `TelegramRestore`, `Words` (what is written in the chat). What was sent is remembered in `TelegramState`.
- **In `:app`**: `data/TelegramSettings`, `data/TelegramWorker` (one unique job, so a burst of changes sends once), `ui/data/TelegramSheet` and `TelegramRestoreSheet`.
- **The bot token** lives only sealed on the phone, never in a backup, a log or saved state. A locked backup has no readable list.
- **Tests** use `FakeTelegram`; point `testGraph(telegram = …)` at it.

## Account

- **One client**: `LumiereApi.call` adds the bearer token, renews it once on a 401 (one renewal shared by concurrent calls), and turns every answer into an `ApiResult`. A refused renewal or a 403 ends the session: `signedOut` fires and `AppGraph` returns to the welcome with the reason.
- **Account mode reads a copy**: `RemoteLibrary` writes to the server first, then mirrors the answer into its own `LocalLibrary` (`account-<db>`), which every screen reads. `AppGraph.library(mode)` picks the library; never use `graph.library` for something that should follow the mode.
- **Moving** is `ModeSwitch`: to the account in batches of 100, to the phone as a merge restore with the pictures.
- **Tokens** live only in `TokenVault` (Keystore AES-GCM). Tests pass `sessionKey = { TEST_KEY }`, since Robolectric has no Keystore.
- **App tests** sign in against `FakeLumiere`, a whole server in memory (`testGraph(server = …)`, then `signInTo`).

## Updates

- `core/update/Updater` reads `latest.json` from the newest GitHub release (written by `.github/workflows/release.yml`) each time the app comes to the front, accepts only an APK of those releases with a matching SHA-256, and `data/Install.kt` hands it to Android; `ui/shell/Update.kt` is the dialog, and the row under More that brings it back after Later.
- Release builds only (`AppGraph(checkUpdates)`); tests pass their own `releases` address and `Installer` to `testGraph`.
- An update reaches phones only when a version tag is released, and installs only over an app signed with the same key.

## Share links

- **Calls are extensions** on `LumiereApi` in `core/share/ShareApi.kt`, so the client itself is untouched. `publicList` is anonymous (`authed = false`): the session is never sent, and the viewer works with no account.
- **Filters**: an empty set means no filter, as on the web (`ShareFilter`). `PublicItem` has no notes field, so a public view cannot show them.
- **The link opens the app**: the manifest's `/share/` filter (host from `-Plumiere.webHost`) puts the handle in `graph.shareLink`; `LumiereApp` shows `PublicListSheet`. The address handed out is `https://<webHost>/share/<handle>` (`BuildConfig.WEB_HOST`).
- **assetlinks.json** is served by the web app from `ANDROID_CERT_SHA256` (the release signing certificate's SHA-256). Without it Android asks which app should open the link.
- **Tests** use `FakeShares` (inside `FakeLumiere`): links and the public lists they open, notes stripped like the server.

## Rules

- **App ID** `com.lumiere.app` (`.debug` suffix on debug builds); code namespace `app.lumiere`. minSdk 26, targetSdk 37.
- **Coverage**: only `BuildConfig`, `R` and `ComposableSingletons` are excluded, and `:core` excludes nothing. `scripts/check-no-ignore-pragmas.sh` checks both.
- **No suppressions**: no `@Suppress`, `@SuppressLint`, `//noinspection`, `ktlint-disable` or `tools:ignore`. Kotlin and Lint warnings are errors. `@OptIn`s are set once per module in Gradle.
- **Versions** are pinned in `gradle/libs.versions.toml`; add a library there in the phase that first uses it. The wrapper checks Gradle's SHA-256.
- **Android backup is off**: the library leaves the phone only in a backup file the person makes.
- **Screenshots**: `ScreenshotTest` writes each screen, light and dark, to `app/build/screens/`. Add every new screen and look at the files.

## Design

Quiet and neutral: solid cards, posters as the only colour, and glass only on what floats.

- **Colours**: a neutral page with no colour cast (`#0F0F0E` dark, the default; `#F0EFEB` light). Cards are solid, one step lighter (`surfaceContainerLowest`), with no outlines; Home's spotlight has no card, its poster and text sit straight on the page. No accent colour: the main action is a solid pill of the opposite tone. Never hard-code a colour in a screen: M3's roles, then `MaterialTheme.lumiere` (`glass` for soft fills; `glassLine` for glass edges; `onArt`, `artGlass` over artwork). `ThemeTest` checks neutrality and every text pairing at 4.5:1.
- **Type**: Manrope (variable, `res/font/manrope.ttf`, OFL in `android/licenses/`). Headings pair a light lead-in with a bold name ("Your **Library**"). `WordmarkStyle` for the name.
- **Shapes**: 12 / 18 / 22 / 26 / 40 dp; posters 26 dp (`PosterShape`); buttons, chips, segments and the tab bar are capsules.
- **Glass**: only the tab bar, the round buttons floating over artwork (`RoundButton(over = …)`), a shelf's filter menu and Welcome's pane. Everything else is a solid `Modifier.card()`. `GlassBudgetTest` lists every use, so a new one is added on purpose. A glass element must never be inside the layer it samples; the pages the bar samples paint their own background (`Shell`). Colour fringing is on the bar alone.
- **Artwork** (`ui/common/Pictures.kt`): `Artwork` shows a title's saved poster, and `PosterArt` (`Art.kt`) paints it its own dusk landscape when there is none. Pass `rememberPicture` / `rememberPreview` the width it is shown at; decoded pictures are kept in memory (`Pictures`).
- **Speed**: lazy lists take a `key` and `contentType`; `:core` models are declared stable (`app/compose-stability.conf`); `src/main/baseline-prof.txt` compiles the app's code at install.
- **Shelf filters** (`ui/library/FilterMenu.kt`): there are no chips. Holding Movies, TV or Anime opens Watched, Watching and Favourites (Favourites alone on the wishlist), and the same finger slides to one and lets go; letting go on the tab leaves the menu open to be tapped. For screen readers the tab has a long-press action, "Show filters". The chosen tab writes what is on under its name. What the gesture decides is in `core/library/HoldMenu.kt`. The page is recorded for the glass only while the menu is there.
- **Building blocks** (`ui/common/Pieces.kt`): `PosterCard`, `RoundButton`, `Segments` (one of a few), `PillChip` (a filter), `Panel`, `PageTitle`, `IconBadge`, `EmptyState` (never a blank screen), `OfflineBanner` (offline is calm, not an error), `PrimaryButton`, `SectionTitle`.
- **Icons**: Material Symbols Rounded vector drawables, `ic_<name>` and `ic_<name>_fill`, mapped in `ui/shell/Icons.kt`. Lint fails on an unused one.
- **Motion** (`ui/common/Motion.kt`): one 220 ms cross-fade for whatever comes, goes or is replaced. Use `Fading` or `Loaded` for content, `Loading` for anything waited on (no other spinners), `Arriving` for rows added to a list, Anything opened over the places (add, edit, profile, chat, restore and the rest) is a `FullScreen` (`ui/common/FullScreen.kt`), never a `ModalBottomSheet`; close it with `rememberLeaving().leave` so it fades out. A back swipe fades with the finger (`Modifier.fadingBack`). The web's side is `components/ui/FadeIn.tsx` (every `template.tsx`) and `components/ui/Loading.tsx`.
- **Navigation**: `Shell` keeps a Navigation 3 back stack of `Place`s (saved by name). The bar has four places; More opens from its button on Home. Choosing a place restarts from Home. A title's page covers the shell. A page's content is kept once built, so pass changing values in as readers (`theme: () -> ThemeMode`), not plain values.
- **Writes** (settings and library) run in `AppGraph.scope` (process-long, off the main thread), never in a composition's scope, so a choice made just before a rotation is still saved.
- **State that must survive process death** (shelf filters, the open title, the open sheet and what is typed in it) goes through `rememberSaveable` (with `ShelfViewSaver`, `EditingSaver`, `FormSaver`).

## Commands (from the repo root, all in the pinned `infra/android/Dockerfile` image)

```bash
make android-lint    # ktlint + Android Lint
make android-test    # unit + Robolectric UI tests, Kover 100% gates
make android-build   # unsigned, minified release APK
make android-apk     # debug APK: android/app/build/outputs/apk/debug/app-debug.apk
make android-release # signed release APK (judge speed on this, never on debug); version from android/VERSION
make android-jank    # late frames on a connected phone: PKG=…, PASSES=…, TABS=…
make verify          # everything: no-pragmas, API tests, web checks, Android
```

Gradle and its downloads are cached in `.cache/` at the repo root.

## On a device

Open the app from the launcher, or:

```bash
adb shell monkey -p com.lumiere.app.debug -c android.intent.category.LAUNCHER 1
```

A task first started with a bare `am start -n` gets a new activity on every later launch, which looks like lost state.
