#!/bin/sh
# Run once, by the owner (`make android-keygen`): makes the release signing key
# and puts it in the repository's GitHub secrets.
#
# The key is never regenerated: an installed app cannot update to one signed by
# another key. Running this again uploads the same key again.
set -eu
cd "$(dirname "$0")/.."
: "${ANDROID_IMAGE:?run this through make android-keygen}"
dir=${LUMIERE_KEY_DIR:-$HOME/lumiere-release-key}
key=$dir/release.p12
password=$dir/password

gh auth status >/dev/null 2>&1 || { echo "android-keygen: sign in first with: gh auth login" >&2; exit 1; }
secrets=$(gh secret list)

if [ ! -f "$key" ]; then
	if echo "$secrets" | grep -q '^ANDROID_KEYSTORE_B64'; then
		echo "android-keygen: GitHub already has a key. Restore your backup to $dir instead of making a new one." >&2
		exit 1
	fi
	mkdir -p "$dir"
	chmod 700 "$dir"
	[ -f "$password" ] || (umask 077 && head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n' >"$password")
	KEY_PASSWORD=$(cat "$password") docker run --rm -u "$(id -u):$(id -g)" -e HOME=/tmp -e KEY_PASSWORD -v "$dir:/key" "$ANDROID_IMAGE" \
		keytool -genkeypair -keystore /key/release.p12 -storetype PKCS12 -storepass:env KEY_PASSWORD \
		-alias lumiere -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=Lumiere"
	chmod 600 "$key"
fi
test -f "$password" || { echo "android-keygen: $password is missing. Restore it from your backup." >&2; exit 1; }

# Values go to gh on stdin, so they are never printed or listed as arguments.
base64 -w0 "$key" | gh secret set ANDROID_KEYSTORE_B64
gh secret set ANDROID_KEYSTORE_PASSWORD <"$password"

echo
echo "Done. Now back up the folder $dir somewhere offline (a USB stick or a password manager)."
echo "Without it and these secrets, installed apps can never be updated."
echo "Certificate fingerprint (ANDROID_CERT_SHA256 for app links):"
KEY_PASSWORD=$(cat "$password") docker run --rm -u "$(id -u):$(id -g)" -e HOME=/tmp -e KEY_PASSWORD -v "$dir:/key:ro" "$ANDROID_IMAGE" \
	keytool -list -v -keystore /key/release.p12 -storepass:env KEY_PASSWORD -alias lumiere | grep 'SHA256:'
