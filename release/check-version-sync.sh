#!/usr/bin/env sh
set -eu

# Verifies that release/minimum-supported-version-code.txt is valid and synchronized
# with app/build.gradle.kts versionCode so GitHubUpdate.kt triggers in-app force updates reliably.
#
# Usage:
#   sh release/check-version-sync.sh            # Warns if minimum-supported-version-code lags behind versionCode
#   sh release/check-version-sync.sh --strict   # Fails unless minimum-supported-version-code == versionCode

STRICT=0
if [ "${1:-}" = "--strict" ]; then
  STRICT=1
fi

VER_CODE=$(sed -n 's/^[[:space:]]*versionCode = \([0-9][0-9]*\)$/\1/p' app/build.gradle.kts | head -n 1)
VER_NAME=$(sed -n 's/^[[:space:]]*versionName = "\([0-9.]*\)"$/\1/p' app/build.gradle.kts | head -n 1)
MIN_CODE=$(tr -d '[:space:]' < release/minimum-supported-version-code.txt)

case "$VER_CODE" in
  ''|*[!0-9]*|0*)
    echo "ERROR: Invalid or missing versionCode in app/build.gradle.kts (got '$VER_CODE')" >&2
    exit 1
    ;;
esac

case "$MIN_CODE" in
  ''|*[!0-9]*|0*)
    echo "ERROR: Invalid release/minimum-supported-version-code.txt (got '$MIN_CODE')" >&2
    exit 1
    ;;
esac

if [ "$MIN_CODE" -gt "$VER_CODE" ]; then
  echo "ERROR: release/minimum-supported-version-code.txt ($MIN_CODE) cannot be greater than app/build.gradle.kts versionCode ($VER_CODE)." >&2
  exit 1
fi

if [ "$MIN_CODE" -lt "$VER_CODE" ]; then
  MSG="release/minimum-supported-version-code.txt ($MIN_CODE) lags behind app/build.gradle.kts versionCode ($VER_CODE for v$VER_NAME). Update it to $VER_CODE if previous versions must force-update."
  if [ "$STRICT" -eq 1 ]; then
    echo "::error::$MSG" >&2
    exit 1
  else
    echo "::warning::$MSG"
  fi
else
  echo "OK: minimum-supported-version-code ($MIN_CODE) matches app/build.gradle.kts versionCode ($VER_CODE, v$VER_NAME)."
fi
