#!/usr/bin/env bash
# Generate the release signing keystore for the app and print the
# four values CI needs as repository secrets.
#
# Run this ONCE. Android identifies an app by its signing key, so if this key is
# ever lost every installed copy has to be uninstalled before a new build will
# install over it — Obtainium will report "signature mismatch" and stop
# updating. Back up the .jks and its passwords somewhere durable.
#
#   ./tools/make-keystore.sh
#
# Then, in GitHub → Settings → Secrets and variables → Actions, add TWO secrets:
#   ANDROID_KEYSTORE_BASE64    ANDROID_KEYSTORE_PASSWORD
# The alias defaults to `release` and the key password to the store
# password, which is what this script sets. ANDROID_KEY_ALIAS and
# ANDROID_KEY_PASSWORD only need setting for a keystore made some other way.
set -euo pipefail

OUT="${1:-release.jks}"
ALIAS="${KEY_ALIAS:-release}"

if [ -e "$OUT" ]; then
	echo "Refusing to overwrite an existing keystore at $OUT" >&2
	echo "Delete it deliberately, or pass a different path." >&2
	exit 1
fi

read -r -s -p "Keystore password (min 6 chars): " STORE_PASS
echo
read -r -s -p "Confirm: " STORE_PASS_CONFIRM
echo
if [ "$STORE_PASS" != "$STORE_PASS_CONFIRM" ]; then
	echo "Passwords don't match." >&2
	exit 1
fi

# One password for both store and key keeps the CI secret set simple; keytool
# supports splitting them if you'd rather.
keytool -genkeypair \
	-alias "$ALIAS" \
	-keyalg RSA \
	-keysize 4096 \
	-validity 10950 \
	-keystore "$OUT" \
	-storetype PKCS12 \
	-storepass "$STORE_PASS" \
	-keypass "$STORE_PASS" \
	-dname "CN=Root Manager, OU=Release, O=Root Manager, L=, ST=, C=US"

echo
echo "Keystore written to $OUT"
echo
echo "Add these as GitHub repository secrets:"
echo
echo "  ANDROID_KEYSTORE_BASE64 ="
base64 -w0 "$OUT" 2>/dev/null || base64 "$OUT" | tr -d '\n'
echo
echo
echo "  ANDROID_KEYSTORE_PASSWORD = <the password you just entered>"
echo
echo "That is all CI needs. The alias ($ALIAS) and the key password default"
echo "to match what this script just created."
echo
echo "Keep $OUT out of git — .gitignore already excludes *.jks."
