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
| Schläge, Aufsprünge, IN/OUT/ZU KNAPP/UNKLAR | `ballistic/arcs.py` (Flugrichtung), `trajectory.py`, `shots.py` | `schlaege.csv`, `bericht.txt` |
| Kontrollvideo mit Minikarte, Platzkarte | `render.py` | `kontrolle.mp4`, `karte.png` |

Vorhandene Zwischenergebnisse werden wiederverwendet (`--fresh` rechnet neu). Weitere Werkzeuge:
`compare_detectors.py` (zwei Erkenner vergleichen), `wasb_infer.py`/`tracknet_infer.py` (Erkenner einzeln),
`quantize_wasb.py` (Modell für den KI-Chip), `handy_paket.py` (Modell-ZIP für die App), `../bench_fit.py` (3D-Fit gegen bekannte Wahrheit).

## Ergebnisse (22.12.2026)
Alle 26 gemeldeten Aufsprünge wurden Bild für Bild angesehen, **alle 26 sind echt**. Wie viele fehlen, ist nicht
gezählt. Die Tempowerte sind an echten Videos **nicht** überprüft (keine Radar-Referenz).

| Video | Kalibrierfehler | Aufsprünge (davon hinten) | früher | Schläge | früher |
|---|---|---|---|---|---|
| Hartplatz 1, 26 s | 0,6 px (früher 2–4) | 5 (2) | 4 | 8 | 3 |
| Rasen, 18 s | 1,0 px (früher 4,7) | 4 (1) | 2 | 11 | 2 |
| Hartplatz 2, 77 s | 0,6 px | 17 (6) | 11 | 46 | 16 |

**Schläge gegen SwingVision** (sieben Hallenvideos, 30 fps, 74 von SwingVision gezeigte Schläge): 71 erkannt (früher 24), 6 zusätzliche.
Durchschnittstempo im Median 8,5 km/h auseinander, wenn der Aufsprung gesehen wurde (26 Schläge), sonst 11 km/h (27, in der
App „geschätzt“), bei Aufschlägen 19 km/h (nur 6, einer davon um 62 daneben). SwingVision ist dabei selbst keine Wahrheit.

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

Der Bildabstand entspricht 30 fps wie im Trainingsmaterial, bei 120 fps also 4.

### Fassungen für den KI-Chip (`quantize_wasb.py`)
Je 1,7 statt 6 MB, Farbbytes hinein, Wahrscheinlichkeit als Byte heraus. Gemeinsame Treffer mit dem Original:

| Video | 16 Bit | 8 Bit |
|---|---|---|
| Rasen | 96 % | 91 % |
| Halle 962 | 99 % | 99 % |
| Halle 968 | 100 % | 100 % |

Gemessen auf dem S23 mit der **vorigen** 8-Bit-Fassung: 41 ms je Durchlauf, aber nur teilweise auf dem Chip, weil dieser das
Hochskalieren mit `round_prefer_floor` nicht kann. Die neuen Fassungen nutzen `asymmetric/floor` und lassen sich am PC vollständig für
den Chip übersetzen (HTP v73, onnxruntime-qnn 2.9.0). Kommazahlen (FP16) stürzen auf dem Chip des S23 ab.
Mit den neuen Fassungen läuft auf dem S23 alles auf dem Chip: 14,5 ms (16 Bit) und 6,5 ms (8 Bit) je Durchlauf.

## Erkenntnisse
- Schläge aus der Flugrichtung zu lesen (weg/her) ist robuster als aus einzelnen Knicken: Innerhalb eines Ballwechsels müssen
  sich die Seiten abwechseln, auch wenn der Rückflug nicht zu sehen war.
- WASB verpasst große, nahe Bälle; TrackNet verwechselt Kappen und Schlägerköpfe mit dem Ball.
- Kappen fallen durch die Schwerkraft-Prüfung: Ein fliegender Ball beschleunigt im Bild immer nach unten.
- Bei tiefer Kamera sind „fliegt weg“ und „kommt zurück“ kaum zu unterscheiden. Die Aufsprung-Physik
  (`BOUNCE_KEEP`) löst das; in der Simulation 27/27 statt 24/27 Aufsprünge.
- Hinten bleibt In/Out längs ungenau (± 6–16 cm bei 1,8–2,1 m Kamerahöhe) → Kamera ≥ 3 m.
