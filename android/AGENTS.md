# Lumière for Android (`android/`)

Native Android app for Lumière (Kotlin, Jetpack Compose, Material 3). The build plan, phase by phase, is [`PLAN.md`](PLAN.md); read it before changing anything here. The working rules are in the root [`AGENTS.md`](../AGENTS.md).

## Modules

| Module | What it holds today | Tests |
|---|---|---|
| `:core` (pure Kotlin/JVM, `app.lumiere.core`) | `model/MediaType` (the server's wire names) | JUnit, **100% lines and branches** |
| `:app` (Android, `app.lumiere`) | `MainActivity` and `LumiereRoot`, which shows the app name in stock light or dark colours | Robolectric + Compose UI tests, **100% lines** |

Logic with branches belongs in `:core` as plain classes; `:app` draws it and holds the Android glue.

## Rules

- **App ID** `com.lumiere.app` (`.debug` suffix on debug builds); code namespace `app.lumiere`. minSdk 26, targetSdk 37.
- **Coverage**: only `BuildConfig`, `R` and `ComposableSingletons` are excluded, and `:core` excludes nothing. `scripts/check-no-ignore-pragmas.sh` checks both.
- **No suppressions**: no `@Suppress`, `@SuppressLint`, `//noinspection`, `ktlint-disable` or `tools:ignore`. Kotlin and Lint warnings are errors. `@OptIn`s are set once per module in Gradle.
- **Versions** are pinned in `gradle/libs.versions.toml`; add a library there in the phase that first uses it. The wrapper checks Gradle's SHA-256.
- **Android backup is off**: the library leaves the phone only in a backup file the person makes.
- **Screenshots**: `ScreenshotTest` writes each screen, light and dark, to `app/build/screens/`. Add every new screen and look at the files.

## Commands (from the repo root, all in the pinned `infra/android/Dockerfile` image)

```bash
make android-lint    # ktlint + Android Lint
make android-test    # unit + Robolectric UI tests, Kover 100% gates
make android-build   # unsigned, minified release APK
make android-apk     # debug APK: android/app/build/outputs/apk/debug/app-debug.apk
make verify          # everything: no-pragmas, API tests, web checks, Android
```

Gradle and its downloads are cached in `.cache/` at the repo root.
