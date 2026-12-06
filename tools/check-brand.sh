#!/usr/bin/env bash
# Fails if the brand name appears outside brand/ and the allowed docs.
set -euo pipefail
cd "$(dirname "$0")/.."
name="$(sed -n 's/^name=//p' brand/brand.properties)"
[ -n "$name" ] || { echo "brand/brand.properties has no name" >&2; exit 2; }
if grep -rIiwn --fixed-strings "$name" . \
	--exclude-dir=brand --exclude-dir=docs --exclude-dir=.git --exclude-dir=build \
	--exclude-dir=.gradle --exclude-dir=.kotlin --exclude-dir=fixtures-private \
	--exclude=README.md --exclude=PLAN.md --exclude=STATUS.md --exclude=AGENTS.md; then
	echo "brand name found outside brand/ (lines above)" >&2
	exit 1
fi
echo "brand check ok"
