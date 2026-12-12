#!/bin/sh
# The coverage gate allows no escape hatches: no coverage-ignore comments, no
# inline lint disables, no Go build tags that hide files from tests, and no
# Kotlin or Android Lint suppressions. The Android app's only coverage
# exclusions are the classes the build generates, listed once in
# android/app/build.gradle.kts.
#
# The gate covers android/ and new Go and web code (android/PLAN.md, D12). The
# few disables the web app already had are listed in scripts/pragma-baseline.txt
# as "file:line text". That list only ever shrinks; nothing under android/ may
# be on it.
set -eu
cd "$(dirname "$0")/.."
export LC_ALL=C

baseline=scripts/pragma-baseline.txt
pattern='(v8|c8|istanbul) ignore|eslint-disable|@ts-(ignore|nocheck)|//nolint|//go:build ignore|// \+build ignore'
pattern="$pattern"'|@Suppress|@SuppressLint|//[[:space:]]*noinspection|ktlint-disable|tools:ignore|@ExcludeFromCoverage|@Generated'

found="$(mktemp)"
known="$(mktemp)"
trap 'rm -f "$found" "$known"' EXIT

# Drop the line number, so editing elsewhere in a file does not move an entry.
{ grep -rnE "$pattern" android services/api apps/web \
  --include='*.go' --include='*.js' --include='*.jsx' --include='*.mjs' --include='*.ts' --include='*.tsx' \
  --include='*.kt' --include='*.kts' --include='*.xml' \
  --exclude-dir=node_modules --exclude-dir=vendor --exclude-dir=.next --exclude-dir=out --exclude-dir=coverage \
  --exclude-dir=build --exclude-dir=.gradle || [ $? -eq 1 ]; } |
  sed -E 's/^([^:]+):[0-9]+:[[:space:]]*/\1:/' | sort > "$found"
{ grep -vE '^(#|$)' "$baseline" || [ $? -eq 1 ]; } | sort > "$known"

if grep -q '^android/' "$known"; then
  echo "$baseline: nothing under android/ may be excused."
  exit 1
fi

new="$(comm -23 "$found" "$known")"
if [ -n "$new" ]; then
  echo "Ignore pragmas are not allowed:"
  echo "$new"
  exit 1
fi

gone="$(comm -13 "$found" "$known")"
if [ -n "$gone" ]; then
  echo "$baseline lists pragmas that no longer exist; delete these lines:"
  echo "$gone"
  exit 1
fi

# Kover may leave out only build-generated classes: BuildConfig, R and Compose's singletons.
excludes="$(sed -n '/excludes {/,/^            }/p' android/app/build.gradle.kts | grep -oE '"[^"]+"' | sort | tr '\n' ' ')"
allowed='"*.ComposableSingletons$*" "app.lumiere.BuildConfig" "app.lumiere.R" "app.lumiere.R$*" '
if [ "$excludes" != "$allowed" ]; then
  echo "android/app/build.gradle.kts: Kover may exclude only generated classes; found: $excludes"
  exit 1
fi
if grep -q 'excludes' android/core/build.gradle.kts; then
  echo "android/core/build.gradle.kts: core has no coverage exclusions."
  exit 1
fi
echo "No ignore pragmas."
