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
#   ROOTMGR_KEYSTORE    ROOTMGR_KEYSTORE_PASSWORD
# The alias defaults to `release` and the key password to the store
# password, which is what this script sets. ROOTMGR_KEY_ALIAS and
# ROOTMGR_KEY_PASSWORD only need setting for a keystore made some other way.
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
# The password never appears in process arguments: keytool reads it from a
# 0600 temp file (-storepass:file / -keypass:file), removed on exit.
umask 077
PASS_FILE="$(mktemp)"
trap 'rm -f "$PASS_FILE"' EXIT
printf '%s' "$STORE_PASS" >"$PASS_FILE"
unset STORE_PASS STORE_PASS_CONFIRM

keytool -genkeypair \
	-alias "$ALIAS" \
	-keyalg RSA \
	-keysize 4096 \
	-validity 10950 \
	-keystore "$OUT" \
	-storetype PKCS12 \
	-storepass:file "$PASS_FILE" \
	-keypass:file "$PASS_FILE" \
	-dname "CN=Root Manager, OU=Release, O=Root Manager, L=, ST=, C=US"

# The base64 form is written to a private file, never to the terminal.
B64_OUT="$OUT.base64"
base64 -w0 "$OUT" >"$B64_OUT" 2>/dev/null || base64 "$OUT" | tr -d '\n' >"$B64_OUT"
chmod 600 "$OUT" "$B64_OUT"

echo
echo "Keystore written to $OUT (mode 600)"
echo "Base64 for the secret store written to $B64_OUT (mode 600)"
echo
echo "Add these as GitHub repository secrets, loading the first from the file"
echo "(for example: gh secret set ROOTMGR_KEYSTORE < $B64_OUT):"
echo
echo "  ROOTMGR_KEYSTORE          = contents of $B64_OUT"
echo "  ROOTMGR_KEYSTORE_PASSWORD = the password you just entered"
echo
echo "That is all CI needs. The alias ($ALIAS) and the key password default"
echo "to match what this script just created."
echo
echo "Delete $B64_OUT once the secret is stored. Keep $OUT and $B64_OUT out of"
echo "git: .gitignore excludes *.jks; *.jks.base64 is excluded too."
