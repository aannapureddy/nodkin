#!/bin/sh
# Fails if the built app asks for internet access. Usage: check-offline.sh app.apk
set -eu
tool=$(ls "${ANDROID_HOME:-$HOME/Library/Android/sdk}"/build-tools/*/aapt2 | sort -V | tail -1)
permissions=$("$tool" dump permissions "$1")
echo "$permissions"
if echo "$permissions" | grep -q 'android.permission.INTERNET'; then
    echo "The app must work offline, but it asks for internet access." >&2
    exit 1
fi
echo "The app has no internet access."
