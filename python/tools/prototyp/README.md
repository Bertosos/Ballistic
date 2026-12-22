# Prototyp: vom Video zur Schlagliste

Videos und Modellgewichte liegen **nicht** im Repo (Release-Entwurf „Testvideo-1“, nur für den Repo-Besitzer sichtbar).

## Ablauf
```bash
pip install numpy opencv-python-headless onnx onnxruntime
python load_legacy_pt.py wasb_tennis_best.pth.tar wasb.npz && python build_onnx_wasb.py wasb.npz wasb.onnx   # einmalig
python pipeline.py video.mp4 --out ordner --wasb wasb.onnx --points punkte.json --render
```
`punkte.json`: mindestens 5 grob (±10 px) angetippte Linienkreuzungen, optional eingeblendeter Spielstand:
`{"near_left_singles": [190, 853], …, "overlay": [0, 0, 600, 190]}` (Namen in `ballistic/court.py`).

| Schritt | Code | Ergebnis im Ordner |
|---|---|---|
| Schnitte, Hintergrund ohne Spieler | `pipeline.scan` | `scan.json`, `bg.png` |
| Kamera + Objektiv aus den Platzlinien | `ballistic/autocalib.py`, `lens.py` | `calib.json`, `lens.json` |
| Ballerkennung, ein Durchlauf | `detectors.py` (WASB + große, nahe Bälle klassisch) | `cands.json` |
| eine Ballspur aus allen Kandidaten | `ballistic/linking.py` | `spur.csv` |
| Schläge, Aufsprünge, IN/OUT/ZU KNAPP | `ballistic/trajectory.py`, `shots.py` | `schlaege.csv`, `bericht.txt` |
| Kontrollvideo mit Minikarte, Platzkarte | `render.py` | `kontrolle.mp4`, `karte.png` |

Vorhandene Zwischenergebnisse werden wiederverwendet (`--fresh` rechnet neu). Weitere Werkzeuge:
`compare_detectors.py` (zwei Erkenner vergleichen), `wasb_infer.py`/`tracknet_infer.py` (Erkenner einzeln),
`quantize_wasb.py` (INT8 fürs Handy), `handy_paket.py` (ZIP für den KI-Test der App), `../bench_fit.py` (3D-Fit gegen bekannte Wahrheit).

## Ergebnisse (22.12.2026)
Alle 26 gemeldeten Aufsprünge wurden Bild für Bild angesehen, **alle 26 sind echt**. Wie viele fehlen, ist nicht
gezählt. Die Tempowerte sind an echten Videos **nicht** überprüft (keine Radar-Referenz).

| Video | Kalibrierfehler | Aufsprünge (davon hinten) | früher | Schläge | früher |
|---|---|---|---|---|---|
| Hartplatz 1, 26 s | 0,6 px (früher 2–4) | 5 (2) | 4 | 3 | – |
| Rasen, 18 s | 1,0 px (früher 4,7) | 4 (1) | 2 | 2 | – |
| Hartplatz 2, 77 s | 0,6 px | 17 (6) | 11 | 16 | 8 |

Gleiche Auswertung, anderer Erkenner (Hartplatz 2 nur Bild 0–1800):

| Erkenner | Aufsprünge zusammen | hinten | Schläge |
|---|---|---|---|
| TrackNet + klassisch | 10 | 2 | 6 |
| WASB allein | 12 | 4 | 9 |
| **WASB + klassisch** | **14** | **5** | **10** |

### Sparvarianten von WASB
Anteil der Ballbilder, gemessen an der gemeinsamen Spur aller Erkenner (keine markierte Wahrheit):

| Variante | findet | Rechenaufwand |
|---|---|---|
| jedes Bild 3× bewertet | 90 % | 3 |
| jedes Bild 1×, benachbarte Bilder | 79 % | 1 |
| **jedes Bild 1×, Bildabstand 2 (Standard bei 60 fps)** | **83 %** | **1** |
| nur jedes 2. Bild | 84 % (der bewerteten) | 0,5 |
| TrackNet | 66 % | ~7 |

Der Bildabstand entspricht 30 fps wie im Trainingsmaterial, bei 120 fps also 4. INT8: 1,7 statt 6 MB,
auf einem nicht zum Kalibrieren benutzten Video bleiben 75 von 77 Treffern (97 %), seit die Normalisierung vorher in die
Faltungen eingerechnet wird (davor 87 %). Welche Fassung sich lohnt, entscheidet die Messung am Handy.

## Erkenntnisse
- WASB verpasst große, nahe Bälle; TrackNet verwechselt Kappen und Schlägerköpfe mit dem Ball.
- Kappen fallen durch die Schwerkraft-Prüfung: Ein fliegender Ball beschleunigt im Bild immer nach unten.
- Bei tiefer Kamera sind „fliegt weg“ und „kommt zurück“ kaum zu unterscheiden. Die Aufsprung-Physik
  (`BOUNCE_KEEP`) löst das; in der Simulation 27/27 statt 24/27 Aufsprünge.
- Hinten bleibt In/Out längs ungenau (± 6–16 cm bei 1,8–2,1 m Kamerahöhe) → Kamera ≥ 3 m.
