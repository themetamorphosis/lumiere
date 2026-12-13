#!/bin/sh
# Builds a signed release APK inside the toolchain image (see `make android-release`).
set -eu
cd /repo/android

if [ -n "${ANDROID_KEYSTORE:-}" ]; then
	: "${LUMIERE_KEYSTORE_PASSWORD:?must be set}" "${LUMIERE_KEY_ALIAS:?must be set}" "${LUMIERE_KEY_PASSWORD:?must be set}"
	LUMIERE_KEYSTORE=/repo/$ANDROID_KEYSTORE
	suffix=
else
	dir=/repo/.cache/signing
	mkdir -p "$dir"
	chmod 700 "$dir"
	[ -f "$dir/password" ] || (umask 077 && head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n' >"$dir/password")
	LUMIERE_KEYSTORE_PASSWORD=$(cat "$dir/password")
	LUMIERE_KEY_ALIAS=local-test
	LUMIERE_KEY_PASSWORD=$LUMIERE_KEYSTORE_PASSWORD
	LUMIERE_KEYSTORE=$dir/local-test.p12
	[ -f "$LUMIERE_KEYSTORE" ] || keytool -genkeypair -keystore "$LUMIERE_KEYSTORE" -storetype PKCS12 \
		-storepass "$LUMIERE_KEYSTORE_PASSWORD" -keypass "$LUMIERE_KEY_PASSWORD" -alias "$LUMIERE_KEY_ALIAS" \
		-keyalg RSA -keysize 3072 -validity 3650 -dname "CN=Lumiere local test"
	suffix=-local-test
fi
export LUMIERE_KEYSTORE LUMIERE_KEYSTORE_PASSWORD LUMIERE_KEY_ALIAS LUMIERE_KEY_PASSWORD

out=app/build/outputs/apk/release
rm -f "$out"/*.apk
: "${LUMIERE_VERSION_NAME:?run this through make android-release}" "${LUMIERE_VERSION_CODE:?}"
./gradlew --no-daemon --console=plain :app:assembleRelease \
	-Plumiere.versionName="$LUMIERE_VERSION_NAME" -Plumiere.versionCode="$LUMIERE_VERSION_CODE"
"$ANDROID_HOME"/build-tools/37.0.0/apksigner verify "$out/app-release.apk"
cp "$out/app-release.apk" "/repo/lumiere-$LUMIERE_VERSION_NAME$suffix.apk"
echo "APK: lumiere-$LUMIERE_VERSION_NAME$suffix.apk"
