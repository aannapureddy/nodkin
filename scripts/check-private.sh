#!/bin/sh
# Fails if git is tracking anything that must stay private.
set -eu
cd "$(git rev-parse --show-toplevel)"
found=$(git ls-files | grep -E '(^|/)private-fixtures/|\.csv$|\.jks$|\.keystore$|\.p12$|(^|/)(signing|local)\.properties$|nodkin-backup.*\.json$' \
    | grep -vx 'core/src/test/resources/invented-huckleberry.csv' || true)
if [ -n "$found" ]; then
    echo "These files must not be committed:" >&2
    echo "$found" >&2
    exit 1
fi
echo "No private files are tracked."
