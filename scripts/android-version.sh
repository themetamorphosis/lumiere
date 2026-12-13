#!/bin/sh
# The app's version, printed as "<versionName> <versionCode>".
#
# android/VERSION holds MAJOR.MINOR, raised by hand for a notable release. The
# patch number counts the commits that changed the app since that file did, so
# a release without app changes keeps the version.
set -eu
cd "$(dirname "$0")/.."

test "$(git rev-parse --is-shallow-repository)" = false || { echo "android-version: needs the full git history" >&2; exit 1; }
version=$(cat android/VERSION)
echo "$version" | grep -Eq '^[1-9][0-9]{0,2}\.(0|[1-9][0-9]?)$' ||
	{ echo "android-version: android/VERSION must be MAJOR.MINOR (minor up to 99)" >&2; exit 1; }
major=${version%.*}
minor=${version#*.}

since=$(git log -1 --format=%H -- android/VERSION)
test -n "$since" || { echo "android-version: commit android/VERSION first" >&2; exit 1; }
patch=$(git rev-list --count --no-merges "$since..HEAD" -- android/app android/core android/gradle \
	android/build.gradle.kts android/settings.gradle.kts android/gradle.properties)
test "$patch" -lt 10000 || { echo "android-version: raise android/VERSION" >&2; exit 1; }

echo "$major.$minor.$patch $((major * 1000000 + minor * 10000 + patch))"
