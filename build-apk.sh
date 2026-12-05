#!/usr/bin/env sh
set -eu
command -v java >/dev/null 2>&1 || { echo "Java/JDK not found. Install JDK 17+ and set JAVA_HOME."; exit 1; }
cd "$(dirname "$0")"
./gradlew :app:assembleRelease
echo "APK: app/build/outputs/apk/release/com.serifpersia.droidtablet.apk"
