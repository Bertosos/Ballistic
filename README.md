# Ballistic – Tennis-Tracking mit dem Handy

Ziel: eine Android-App (Galaxy S23), die mit der Handykamera Schlaggeschwindigkeit,
In/Out, Platzierung und Schlagart misst, automatisch mitzählt (inkl. 1./2. Aufschlag),
ATP-ähnliche Statistik führt und den letzten Ballwechsel auf Knopfdruck als
Highlight speichert.

**Stand (19.12.2026):** Der rechnerische Kern ist fertig und getestet. Die Kamera-Frage
ist entschieden: **1080p mit 120 fps, −2 EV, aufnehmen und zwischen den Punkten auswerten**.
Erste Tests mit echten (Fremd-)Videos laufen: automatische Platz-Kalibrierung, Ballerkennung
mit TrackNet + klassischer Erkennung, Aufsprünge mit In/Out (`python/tools/prototyp/`).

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
| Kamera-Test-App für das S23 (misst echte fps, Belichtung, Hitze) | `android/` | ✅ am S23 gemessen |
| Ballerkennung auf echten Videos (TrackNet als ONNX, Fusion, Entzerrung) | `python/tools/prototyp/` | 🔧 Prototyp |

Die Python-Module haben bewusst nur `numpy` als Abhängigkeit, damit sie später
1:1 nach Kotlin portiert werden können – die Tests sind dann die Spezifikation.

## Schnellstart (PC)

```bash
cd python
pip install numpy pytest opencv-python
python -m pytest -q                       # 32 Tests
python tools/demo_synthetic.py            # komplette Kette auf simulierten Ballwechseln
python tools/setup_check.py --compare     # Wie genau ist welche Kamera-Aufstellung?
python tools/setup_check.py --height 3 --behind 7 --png karte.png
```

Mit eigenem Video (sobald eine Ballspur als CSV vorliegt, z. B. aus TrackNet):

```bash
python tools/calibrate.py --video match.mp4 --frame 100 --out calib.json   # Linien anklicken
python tools/analyze.py --calib calib.json --track ball.csv --fps 60 --video match.mp4 --out kontrolle.mp4
```

Videoauswertung mit Grafikkarte (Windows, Projektordner):

```powershell
py -3.12 -m venv .venv
.venv\Scripts\python -m pip install numpy scipy matplotlib pytest opencv-python-headless onnx onnxruntime-directml
```

TrackNet (`python/tools/prototyp/tracknet_infer.py`) nimmt die Grafikkarte dann automatisch –
Details und Messwerte im [Prototyp-README](python/tools/prototyp/README.md).

## Kamera-Test-App aufs S23

1. Auf GitHub unter **Actions → „Android Kamera-Test-App“** den letzten Lauf öffnen,
   unten das Artefakt `ballistic-kamera-test-apk` herunterladen (ZIP mit `app-debug.apk`).
2. APK aufs Handy kopieren und installieren („Installation aus unbekannten Quellen“
   für den Dateimanager einmalig erlauben).
3. Draußen bei Tageslicht, Handy auf Stativ: **„Alle Tests nacheinander“**, danach
   optional **„Dauertest 30 min“**.
4. **„Bericht teilen“** und den Text zurückgeben – daraus folgt die
   Architektur-Entscheidung (siehe unten).

Alternativ: Ordner `android/` in Android Studio öffnen und direkt aufs Handy spielen.

## Was der Kamera-Test entscheidet

| Ergebnis | Folge |
|---|---|
| B läuft stabil mit ~60 fps und meldet 1/1000 s | Live-Analyse bei 60 fps + gleichzeitige Aufnahme → Wunsch-Architektur |
| A ok, B bricht ein | Analyse und Aufnahme trennen (z. B. nur aufnehmen, zwischen den Punkten auswerten) |
| C liefert 120 fps | Option „aufnehmen mit 120 fps, analysieren zwischen den Punkten“ – genauer bei Aufschlägen |
| nur 30 fps | Speed-Messung nur über den Bahn-Fit (geht, aber ungenauer); 60 fps über Samsung-Kamera-App aufnehmen und importieren |

## Fahrplan

1. **Jetzt (du):** Kamera-Test laufen lassen; 3–5 Testvideos aufnehmen ([Anleitung](docs/AUFNAHME.md)).
2. **Balldetektor:** TrackNetV3 auf deinen Videos ausprobieren, Fehlerbilder sammeln,
   ggf. mit eigenen markierten Frames nachtrainieren. Ausgabe = `ball.csv` → `analyze.py`.
3. **App-Grundgerüst (unabhängig von KI, sofort nützlich):** Zählung per Tipp /
   Bluetooth-Fernauslöser, Statistik-Anzeige, Ringpuffer-Aufnahme und „Highlight
   speichern“. Die Zähl- und Statistiklogik wird dafür aus Python portiert.
4. **Analyse in der App:** Balldetektor auf dem Handy, Auswertung zwischen den
   Punkten, Vorschläge in der Zählung bestätigen/korrigieren.
5. **Später:** Spieler-Pose (Vorhand/Rückhand), Volleys/Netzbälle, Heatmaps, NPU-Optimierung.
