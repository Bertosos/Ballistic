#!/usr/bin/env bash
# Rechenkern der App am PC: messlauf.sh <ziel.json> <messdaten.txt oder .zip> [spieler.csv] [--gesehen=haltung.txt] [--blind]; siehe Messlauf.kt.
# Vorher einmal, und nach jeder Änderung am Kern: messlauf.sh --baue (braucht das Android-SDK, weil Gradle auch die App einliest)
set -eu
android=$(cd "$(dirname "$0")/../../../android" && pwd)
if [ "$1" = --baue ]; then cd "$android" && exec gradle -q :kern:testClasses; fi
stdlib=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches" -name 'kotlin-stdlib-2.*.jar' ! -name '*sources*' | sort -V | tail -1)
k=$android/kern/build/classes/kotlin
exec java -Xmx3g -cp "$k/main:$k/test:$stdlib" app.ballistic.kern.Messlauf "$@"
