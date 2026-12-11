# Lumière for Android (`android/`)

Native Android app for Lumière (Kotlin, Jetpack Compose, Material 3). The build plan, phase by phase, is [`PLAN.md`](PLAN.md); read it before changing anything here. The working rules are in the root [`AGENTS.md`](../AGENTS.md).

## Modules

| Module | What it holds today | Tests |
|---|---|---|
| `:core` (pure Kotlin/JVM, `app.lumiere.core`) | `model/` (`MediaType`, `Status`: the server's wire names), `auth/BeamMood` (the stage's moods), `settings/` (`AppMode`, `ThemeMode`), `nav/Place` (the bar per mode), `art/titleHue` | JUnit, **100% lines and branches** |
| `:app` (Android, `app.lumiere`) | `AppGraph` (hand-wired), `data/Prefs` (DataStore), `ui/theme`, `ui/common` (glass, stage, building blocks), `ui/welcome` (mode choice), `ui/shell` (pill bar or rail, pages) | Robolectric + Compose UI tests, **100% lines** |

Logic with branches belongs in `:core` as plain classes; `:app` draws it and holds the Android glue.

## Rules

- **App ID** `com.lumiere.app` (`.debug` suffix on debug builds); code namespace `app.lumiere`. minSdk 26, targetSdk 37.
- **Coverage**: only `BuildConfig`, `R` and `ComposableSingletons` are excluded, and `:core` excludes nothing. `scripts/check-no-ignore-pragmas.sh` checks both.
- **No suppressions**: no `@Suppress`, `@SuppressLint`, `//noinspection`, `ktlint-disable` or `tools:ignore`. Kotlin and Lint warnings are errors. `@OptIn`s are set once per module in Gradle.
- **Versions** are pinned in `gradle/libs.versions.toml`; add a library there in the phase that first uses it. The wrapper checks Gradle's SHA-256.
- **Android backup is off**: the library leaves the phone only in a backup file the person makes.
- **Screenshots**: `ScreenshotTest` writes each screen, light and dark, to `app/build/screens/`. Add every new screen and look at the files.

## Design

Lumière's own look; the ticket app's patterns, not its colours.

- **Colours**: midnight `#0B0B0F` page and `#15151C` cards in the dark scheme (the default); warm paper `#F5F2EC` and white cards in the light. Amber `#F0A500` is the one accent: a fill under midnight text, or an icon. On the light page amber shows as `accentInk` (`#B87800`), and never as small text. Status dots: watched green, watching amber, wishlist violet, always beside the word. Never hard-code a colour in a screen: M3's roles, then `MaterialTheme.lumiere` (`page`, `hero`, `onHero`, `onHeroMuted`, `accent`, `onAccent`, `accentInk`, `watched`, `watching`, `wishlist`, `scrim`, `track`). The stage's artwork colours (`StageNight`, `PosterWall`) live in `ui/theme/Colors.kt`. `ThemeTest` checks every text pairing at 4.5:1.
- **Type**: Geist (variable, `res/font/geist.ttf`, OFL in `android/licenses/`), tabular figures in display and headline styles. `WordmarkStyle` for the name.
- **Shapes**: 12 / 20 / 28 / 36 dp; posters 16 dp (`PosterShape`); buttons, chips and tabs are pills.
- **Glass floats, content is solid**: `Modifier.liquidGlass` (Kyant `backdrop`) only on floating controls (the pill bar today). The shell records its pages (`layerBackdrop`) so the bar bends what scrolls under it. Below Android 12 only the tint shows, so every tint must read on its own.
- **The stage** (`ui/common/Stage.kt`): a projector beam over a drifting wall of blurred posters. Its mood comes from `BeamMood` in `:core`; `rememberReducedMotion()` holds it still. Tests read it through the `Beam` and `StageMoving` semantics keys.
- **Building blocks** (`ui/common/Pieces.kt`): `PosterCard` (title card when there is no poster), `StatusChip`, `PillChip`, `IconBadge`, `EmptyState` (never a blank screen), `OfflineBanner` (offline is calm, not an error), `PrimaryButton`, `SectionTitle`.
- **Icons**: Material Symbols Rounded vector drawables, `ic_<name>` and `ic_<name>_fill`, mapped in `ui/shell/Icons.kt`. Lint fails on an unused one.
- **Navigation**: `Shell` keeps a Navigation 3 back stack of `Place`s (saved by name). Choosing a place restarts from Home; places under More stack on it. A page's content is kept once built, so pass changing values in as readers (`theme: () -> ThemeMode`), not plain values.
- **Settings writes** run in `AppGraph.scope` (process-long, off the main thread), never in a composition's scope, so a choice made just before a rotation is still saved.

## Commands (from the repo root, all in the pinned `infra/android/Dockerfile` image)

```bash
make android-lint    # ktlint + Android Lint
make android-test    # unit + Robolectric UI tests, Kover 100% gates
make android-build   # unsigned, minified release APK
make android-apk     # debug APK: android/app/build/outputs/apk/debug/app-debug.apk
make verify          # everything: no-pragmas, API tests, web checks, Android
```

Gradle and its downloads are cached in `.cache/` at the repo root.
