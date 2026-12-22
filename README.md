# Ballistic – Tennis-Tracking mit dem Handy

Ziel: eine Android-App (Galaxy S23), die mit der Handykamera Schlaggeschwindigkeit,
In/Out, Platzierung und Schlagart misst, automatisch mitzählt (inkl. 1./2. Aufschlag),
ATP-ähnliche Statistik führt und den letzten Ballwechsel auf Knopfdruck als
Highlight speichert.

**Stand (22.12.2026):** Der rechnerische Kern ist fertig und getestet. Die Kamera-Frage
ist entschieden: **1080p mit 120 fps, −2 EV, aufnehmen und nach dem Match auswerten**.
Die Auswertung echter (Fremd-)Videos läuft in einem Befehl: Platz-Kalibrierung, Ballerkennung mit
WASB, Schläge, Aufsprünge mit IN/OUT/ZU KNAPP/UNKLAR (`python/tools/prototyp/`).

→ **Entwicklungsplan:** [docs/PLAN.md](docs/PLAN.md)
→ **Übergabe für einen neuen Chat:** [docs/UEBERGABE.md](docs/UEBERGABE.md)
→ Prüfung des ursprünglichen Plans mit Zahlen: [docs/MACHBARKEIT.md](docs/MACHBARKEIT.md)
→ Anleitung für Testaufnahmen: [docs/AUFNAHME.md](docs/AUFNAHME.md)

## Was es schon gibt

| Baustein | Ort | Status |
|---|---|---|
| Platzgeometrie, In/Out, Aufschlagfelder, Zonen | `python/ballistic/court.py` | ✅ getestet |
| Kamera-Modell, Kalibrierung aus 4+ Linienkreuzungen, 3D-Rückprojektion | `python/ballistic/camera.py`, `io.py` | ✅ getestet |
| Ballflug mit Luftwiderstand + Spin, Speed-Schätzung | `python/ballistic/physics.py` | ✅ getestet |
| Aufsprung/Schlag-Erkennung aus 2D-Ballspur (3D-Fit, Aufsprung als Anker) | `python/ballistic/trajectory.py` | ✅ synthetisch getestet |
| Ballwechsel → Fehlaufschlag / Punkt / Ass / Aus | `python/ballistic/rally.py` | ✅ synthetisch getestet |
| Zählung (Tiebreak, Match-Tiebreak, No-Ad, Seitenwechsel, Undo) | `python/ballistic/scoring.py` | ✅ getestet |
| ATP-Statistik (1st Serve %, Breakbälle, Rally-Längen, Tempo …) | `python/ballistic/stats.py` | ✅ getestet |
| Kamera-Test-App für das S23 (misst echte fps, Belichtung, Hitze) | `android/app/` | ✅ am S23 gemessen |
| Aufnahme 120 fps mit Ton in nummerierten Teilen | `android/app/` | 🔧 auf dem S23 kurz geprüft, Dauertest offen |
| Rechenkern in Kotlin (gleiche Ergebnisse wie Python) | `android/kern/` | ✅ getestet |
| Videos am Handy auswerten und in Zeitlupe ansehen | `android/app/` (`VideoActivity`) | 🔧 auf dem S23 noch nicht getestet |
| Kalibrierung aus Platzlinien inkl. Objektiv, Ballspur, geprüfte Schläge | `autocalib.py`, `lens.py`, `linking.py`, `shots.py` | ✅ getestet, an 3 echten Videos geprüft |
| Video → Schlagliste (WASB als ONNX + klassische Erkennung) | `python/tools/prototyp/` | 🔧 Prototyp |

Die Python-Module haben bewusst nur `numpy` als Abhängigkeit. Neues entsteht zuerst dort; der Kotlin-Kern
wird gegen Vergleichswerte daraus getestet (`python/tools/kern_referenz.py`, `./gradlew :kern:test`).

## Schnellstart (PC)

```bash
cd python
pip install numpy pytest opencv-python
python -m pytest -q                       # 48 Tests
python tools/demo_synthetic.py            # komplette Kette auf simulierten Ballwechseln
python tools/setup_check.py --compare     # Wie genau ist welche Kamera-Aufstellung?
python tools/setup_check.py --height 3 --behind 7 --png karte.png
```

Mit eigenem Video (sobald eine Ballspur als CSV vorliegt, z. B. `spur.csv` aus `prototyp/pipeline.py`):

```bash
python tools/calibrate.py --video match.mp4 --frame 100 --out calib.json   # Linien anklicken
python tools/analyze.py --calib calib.json --track ball.csv --fps 60 --video match.mp4 --out kontrolle.mp4
```

## Kamera-Test-App aufs S23

1. Auf GitHub unter **Actions → „Android-App“** den letzten Lauf öffnen,
   unten das Artefakt `ballistic-kamera-test-apk` herunterladen (ZIP mit `app-debug.apk`).
2. APK aufs Handy kopieren und installieren („Installation aus unbekannten Quellen“
   für den Dateimanager einmalig erlauben).
3. Draußen bei Tageslicht, Handy auf Stativ: **„Alle Tests nacheinander“**.
4. **„Bericht teilen“** und den Text zurückgeben – daraus folgt die
   Architektur-Entscheidung (siehe unten).

Alternativ: Ordner `android/` in Android Studio öffnen und direkt aufs Handy spielen.

## Vorhandene Videos am Handy auswerten

1. Einmalig **„Ballmodell laden (ZIP)“** und `ballistic-modell-2.zip` auswählen (die alte `ballistic-ki-test.zip` passt nicht mehr).
2. **„▶ Video auswerten“**, Video wählen. Die vier Kreise mit ihrer Mitte auf die Linienkreuzungen ziehen, **„Linien anpassen“**.
   Die App sagt, wenn die Linien nicht zum Platz passen.
3. Bei SwingVision-Exporten den Haken **„SwingVision-Einblendung“** setzen, dann **„Auswerten“**.
4. Im Player: Tempo 0,05× bis 2×, Bild für Bild, Sprung zum nächsten Aufsprung, Platzkarte und In/Out.
   **„Anzeige“** blendet Ballspur, Platzkarte und Platzlinien ein und aus.
5. **„Export“** speichert das Video mit allem, was gerade eingeblendet ist, samt Ton in der Galerie (Ordner „Ballistic“).

## Was der Kamera-Test entscheidet

| Ergebnis | Folge |
|---|---|
| B läuft stabil mit ~60 fps und meldet 1/1000 s | Live-Analyse bei 60 fps + gleichzeitige Aufnahme → Wunsch-Architektur |
| A ok, B bricht ein | Analyse und Aufnahme trennen (z. B. nur aufnehmen, zwischen den Punkten auswerten) |
| C liefert 120 fps | Option „aufnehmen mit 120 fps, analysieren zwischen den Punkten“ – genauer bei Aufschlägen |
| nur 30 fps | Speed-Messung nur über den Bahn-Fit (geht, aber ungenauer); 60 fps über Samsung-Kamera-App aufnehmen und importieren |

## Fahrplan

Auswertung nach dem Match statt live. Phasen, Ziele und Begründung: **[docs/PLAN.md](docs/PLAN.md)**.

0. Messen: KI-Test, Aufnahme mit Ton, Dauertest über ein ganzes Match
1. Aufnahme-App mit Matchabfrage und Ausrichthilfe
2. Player mit Zeitlupe und Einzelbild, Punkte von Hand
3. Automatischer Schnitt auf die Ballwechsel
4. Schläge, Tempo und In/Out auf dem Handy
5. Spielstand und Spieler
6. Statistik, Karten (Aufschlag-Platzierung), Filter
7. Vorhand/Rückhand, Highlights, Doppel
