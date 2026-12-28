#!/usr/bin/env bash
# App und Gerätetest auf ein angeschlossenes Gerät (oder den Emulator) spielen und ausführen.
# Erwartet beide APKs im Ordner apk/. Bildschirmfotos stehen verkleinert als Base64 am Ende der Ausgabe (Zeilen mit FOTO).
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
# Der Test läuft auf dem Gerät für sich und schreibt dort in eine Datei. Hing er an der Verbindung, riss er zweimal mitten in einem Foto ab.
D=/data/local/tmp/ergebnis.txt
adb shell "rm -f $D; nohup sh -c 'am instrument -w app.ballistic.probe.test/app.ballistic.probe.Geraetetest; echo BEENDET' > $D 2>&1 < /dev/null &"
: > ergebnis.txt
n=0
for _ in $(seq 1 240); do # höchstens gut 20 Minuten
  sleep 5
  adb exec-out cat $D > neu.txt 2>/dev/null || continue
  mv neu.txt ergebnis.txt
  m=$(wc -l < ergebnis.txt)
  if [ "$m" -gt "$n" ]; then sed -n "$((n + 1)),${m}p" ergebnis.txt; n=$m; fi
  if grep -q "^BEENDET" ergebnis.txt; then break; fi
done
# Der private Ordner der App geht nicht: Sie ist nicht „debuggable“ gebaut, run-as lehnt ab
F=/sdcard/Android/data/app.ballistic.probe/files/fotos
rm -rf fotos
adb pull "$F" fotos > /dev/null || { adb root; adb wait-for-device; adb pull "$F" fotos > /dev/null; } || echo "Fotos nicht vollständig abgeholt"
echo "$(find fotos -name '*.jpg' | wc -l) Fotos"
for f in fotos/*.jpg; do
  if [ -f "$f" ]; then echo "FOTO $(basename "$f") $(base64 -w0 "$f")"; fi
done
if ! grep -q "ALLES OK" ergebnis.txt; then
  adb logcat -d -t 1500 '*:W' ActivityManager:I lmkd:I | grep -vE "frozen process|pcmWrite" | tail -200
  exit 1
fi
