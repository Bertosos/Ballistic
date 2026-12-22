#!/usr/bin/env bash
# App und Gerätetest auf ein angeschlossenes Gerät (oder den Emulator) spielen und ausführen.
# Erwartet beide APKs im Ordner apk/. Bildschirmfotos landen verkleinert als Base64 im Protokoll.
set -eu
adb install -r -g apk/app-debug.apk
adb install -r -g apk/app-debug-androidTest.apk
# Wie auf dem S23: Auflösung, Pixeldichte, drei Navigationstasten, Kameraloch, etwas größere Schrift
adb shell wm size 1080x2340
adb shell wm density 480
adb shell settings put system font_scale 1.15
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton || true
adb shell cmd overlay enable-exclusive --category com.android.internal.display.cutout.emulation.hole || true
sleep 5
adb logcat -c
adb shell settings put global hide_error_dialogs 1 # träge System-Apps des Emulators sollen nichts verdecken
adb shell am instrument -w app.ballistic.probe.test/app.ballistic.probe.Geraetetest | tee ergebnis.txt
for f in $(adb shell run-as app.ballistic.probe ls files | tr -d '\r' | grep '^foto_.*jpg$' || true); do
  echo "FOTO $f $(adb exec-out run-as app.ballistic.probe cat "files/$f" | base64 -w 0)"
done
if ! grep -q "ALLES OK" ergebnis.txt; then
  adb logcat -d -t 400 '*:W' | tail -200
  exit 1
fi
