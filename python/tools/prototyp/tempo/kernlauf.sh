#!/bin/bash
# kernlauf.sh <Messdaten.txt ...>: den Kotlin-Kern über Messdaten laufen lassen, Ergebnis je Datei in <Datei>.erg und <Datei>.spur.
# Vorher: (cd android && gradle :kern:compileKotlin)
cd "$(dirname "$0")/kernlauf" && [ -f cp.txt ] || gradle -q cp classes || exit 1
FAEDEN=${FAEDEN:-4} java -Xmx9g -cp "$(cat cp.txt)" PruefeKt "$@"
