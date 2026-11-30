#!/usr/bin/env bash
# Build the CountRoster Android app.
#
#   scripts/build-android.sh [gradle tasks…]      (default: assembleDebug)
#
# Two steps:
#
#   1. the licence check, and the third-party notices the app shows under
#      Data → About (scripts/licenses.mjs notices-android, into the app's
#      generated assets);
#   2. Gradle, with the calendar version passed in (scripts/version.mjs).
#
# Needs Node, a JDK 17+ and the Android SDK (ANDROID_HOME). Not Go: the app
# no longer carries a server — "Connect to a server" shows a server's own web
# client, and "Run on this phone" is native Kotlin (apps/android/core).
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"

tasks=("$@")
[ ${#tasks[@]} -gt 0 ] || tasks=(assembleDebug)

version="$(node scripts/version.mjs)"
patch="$(node scripts/version.mjs --patch)"
echo "==> CountRoster $version for Android"

# The licence check gates the build, and its notices ship in the app.
node scripts/licenses.mjs notices-android apps/android/app/build/generated/notices/third-party-notices.txt

echo "==> gradle ${tasks[*]}"
cd apps/android
./gradlew --no-daemon \
  -Pcountroster.versionName="${version#v}" \
  -Pcountroster.versionCode="$patch" \
  "${tasks[@]}"

find app/build/outputs -name '*.apk' -newer "$root/scripts/build-android.sh" -print 2>/dev/null | sed 's/^/==> built apps\/android\//' || true
