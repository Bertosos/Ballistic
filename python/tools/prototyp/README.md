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
| Bildänderungen, Hintergrund ohne Spieler | `pipeline.scan` | `scan.json`, `aenderung.npz`, `bg.png` |
| Kamera + Objektiv aus den Platzlinien | `ballistic/autocalib.py`, `lens.py` | `calib.json`, `lens.json` |
| Schnitte, auch wenn nur die Spieler springen (braucht die Kamera, damit eingeblendete Spielstände nicht stören) | `pipeline.all_cuts`, `serves.jump_cuts` | in `scan.json` ergänzt |
| Ballerkennung und Kamerabewegung, ein Durchlauf | `detectors.py` (WASB + große, nahe Bälle klassisch), `ballistic/camera_motion.py` | `cands.json` (`turn` = Drehung je Bild, `lines` = Linienkontrolle) |
| eine Ballspur aus allen Kandidaten | `ballistic/linking.py` | `spur.csv` |
| Schläge, Aufsprünge, IN/OUT/ZU KNAPP/UNKLAR | `ballistic/arcs.py` (Flugrichtung), `trajectory.py`, `shots.py` | `schlaege.csv`, `bericht.txt` |
| Aufschläge und Punktanfänge | `ballistic/serves.py`, Trefferzeit aus dem Ton: `sound.py` (braucht `ffmpeg`, sonst ohne) | `punkte.csv`, `bericht.txt` |
| Punktende, Gewinner, Spielstand | `ballistic/points.py` | `gewinner.csv`, `bericht.txt` |
| Kontrollvideo mit Minikarte, Platzkarte | `render.py` | `kontrolle.mp4`, `karte.png` |

Vorhandene Zwischenergebnisse werden wiederverwendet (`--fresh` rechnet neu). Weitere Werkzeuge:
`compare_detectors.py` (zwei Erkenner vergleichen), `wasb_infer.py`/`tracknet_infer.py` (Erkenner einzeln),
`quantize_wasb.py` (Modell für den KI-Chip), `handy_paket.py` (Modell-ZIP für die App), `../bench_fit.py` (3D-Fit gegen bekannte Wahrheit).

**Modell-ZIP neu bauen** (so am 01.01.2027, rund 5 min): `onnx==1.18.0`, `onnxruntime==1.22.0`; `quantize_wasb.py` je einmal mit `--bits 16` und `--bits 8`,
`--calib` mit den beiden Hartplatz-Videos und dem Rasenvideo; `handy_paket.py` mit `VN20261227_161513.mp4`. Am PC derselbe Ball wie im Original: 12 von 12 mit 16 und mit 8 Bit,
auch in den kleineren Bildgrößen. Mit welchen Videos die erste Fassung entstand, ist nicht festgehalten.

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

## Kalibrierung bei Videoausschnitten (`fit_court_lines.py`, `calib_from_lines.py`)
`pipeline.py` nimmt den Hauptpunkt in der Bildmitte an. Bei gezoomten oder beschnittenen Videos (YouTube-Ausschnitte) stimmt
das nicht; die Linien liegen dann verdreht neben den echten. Dafür:
`fit_court_lines.py bg.png [band] --approx approx.json --out ordner [--tophat 15]` →
`calib_from_lines.py lines.json W H calib.json --net net.json` (Netzpfosten oben/unten und Netzmitte oben in `net.json`).
Ergebnis ist `camera.json` mit freiem Hauptpunkt; `rally_events.py` und `messen.py` nehmen sie automatisch.

## Prüfdatensatz und zweite Ereigniserkennung (`rally_events.py`)

Es gibt zwei Wege von der Ballspur zu Schlägen und Aufsprüngen: `ballistic/arcs.py` + `shots.py` (steckt in `pipeline.py`
**und in der App**, gegen SwingVision geprüft) und die globale Suche hier (nur Python, bildgenau geprüft). Entstanden in zwei
getrennten Chats.

**Prüfdatensatz** (`pruefdaten/*.json`): bildgenau markierte Schläge und Aufsprünge, Format
`{"fps", "range", "ignore": [[lo, hi], …], "events": [{"frame", "kind": "hit"|"bounce", "player"/"side", "tags"}]}`
(frame = Bild mit Schläger-/Bodenkontakt, ±1 Bild). Stand: 56 Ereignisse aus dem
Sand-Video und 97 aus den Hartplatz-Videos (je 30 fps); Videos selbst liegen nicht im Repo.
- Markieren: `label_sheet.py video spur.npy bild.png F1 F2 … [--at x,y]` – je Kandidat eine Bildreihe F±4 um den Ball.
  Liest **fortlaufend**: Springen per `CAP_PROP_POS_FRAMES` landet bei H.264 teils ±1 Bild daneben.
- Bewerten: `eval_events.py markierung.json events.json [--verbose]` – 1:1-Abgleich wie im
  tennis-bounce-hit-benchmark, Toleranz ±0,15 s; Präzision, Trefferquote, F1 je Klasse.

**`rally_events.py <ordner> <fps> [--track wasb.npy] [--cuts …] [--range lo,hi] [--methode suche|anker]`** → `events_neu.json`
1. Spur säubern (Teilspuren mit tempoabhängiger Toleranz; Nachbarplatz-Bälle, stehende Objekte fallen weg).
2. **Globale Suche (`rally_search.py`, Standard)**: Der ganze Ballwechsel wird auf einmal erklärt. Kandidaten für
   Aufsprünge sind alle Stellen, an denen die Bildbahn nach oben abknickt, plus Lückenränder. An jeden Kandidaten
   werden 3D-Flugbögen (Schwerkraft, Luftwiderstand, Spin) für alle möglichen Schlagzeiten angepasst; dynamische
   Programmierung sucht die Folge Schlag → Aufsprung drüben → Schlag → … mit den kleinsten Gesamtkosten
   (Abstand zur Ballspur, 3D-Stetigkeit am Schlag, Vorwissen zu Tempo/Treffpunkt/Zeiten, Strafe je unerklärtem Ball).
   Nicht gesehene Aufsprünge werden aus dem sichtbaren Flug nach dem Schlag berechnet (`estimated`).
   Grenzen: Volleys (Schlag ohne Aufsprung davor) fehlen; folgt der Ballerkenner länger etwas anderem als dem
   Ball (Schlaghand, rollender Zweitball), fehlt dieses Stück.
3. **Alter Weg (`--methode anker`)**, nur noch zum Vergleich: bestätigte Aufsprünge als Anker, dazwischen nach
   Reihenfolge-Regeln gefüllt. Ohne Anker blieb ein Punkt ganz leer.
4. **Kennzahlen mit Fehlerband**: ganzer Bogen Schlag → Aufsprung gefittet; Band = mittlere 68 % aus
   Wiederholungs-Fits mit verrauschten Bildpunkten + Schlagzeit ±1 Bild + Aufsprungzeit ±1 (vorn) bzw. ±3 Bilder
   (hinten/geschätzt). **Stufe**: *gemessen* (Ø ±≤ 6 km/h), *geschätzt* (±≤ 15 km/h oder Ereignis geschätzt),
   *unsicher* (mehr, oder Treffpunkt/Tempo unmöglich), *unbekannt* (kein Aufsprung danach).

**Messen:** `messen.py <auswertung> [--verbose]` vergleicht alten und neuen Weg auf allen Prüfdatensätzen, deren
Ordner da ist (schreibt nichts). Simulation mit bekannter Wahrheit: `sim_rallies.py --n 16 --cam sand|hart`.

### Ergebnisse der globalen Suche (23.12.2026, F1, Toleranz ±4 Bilder bei 30 fps)

| Prüfdatensatz | markiert | Aufsprünge alt → neu | Schläge alt → neu | Aussage |
|---|---|---|---|---|
| **Hartplatz 2, Teil 2 – Erstmessung** | 20 A / 22 S | 0,56 → **0,86** | 0,27 → **0,83** | **ehrlich**: vor dem ersten Lauf markiert |
| Hartplatz 2, Teil 1 – Erstmessung (früherer Stand `0d2cbcf`) | 19 A / 20 S | 0,37 → **0,95** | 0,22 → **0,78** | **ehrlich** |
| Hartplatz 1 / 2 Teil 1 / 2 Teil 2, heutiger Stand | 46 A / 51 S | → 1,00 / 1,00 / 0,92 | → 0,88 / 0,95 / 0,85 | daran abgestimmt, optimistisch |
| Simulation Sand / Hartplatz (neue Startwerte) | 198 A / 198 S | → 0,97 / 0,97 | → 0,97 / 0,96 | nur Funktionsprüfung, gleiche Physik wie die Suche |
| **Sand-Clip** | 6 A / 6 S | 0,80 → **1,00** | 0,80 → 0,77 | erste Messung, nichts nachgebessert |
| **Sand Teil A** | 9 A / 11 S | 0,53 → **0,78** | 0,78 → **1,00** | ebenso; Versatz −1 Bild statt rund 4 |
| Sand Teil B1 | 11 A / 13 S | offen | offen | `medenspiel_lang/wasb.npy` fehlt |

Hartplatz 1/2 sind auf 30 fps reduziert (jedes 2. Bild). Kein Zeitversatz bei Aufsprüngen vorn (Median 0 Bilder);
der Versatz von ~4 Bildern im Sand-Video ist auf 1 Bild geschrumpft. Alle Hartplatz-Daten sind jetzt
Entwicklungsdaten; ehrliche Tests: Sand Teil B2 (Bild 2026–3091) und `medenspiel_lang2` – erst nach Änderungen markieren.

### Aufschläge und Punktanfänge (`ballistic/serves.py`, 23.12.2026)
`eval_serves.py <Markierung.json> <calib.json> <spur.csv|wasb.npy|punkte.csv> [--scan scan.json]`, Toleranz 0,35 s.
Gewinner je Punkt: `eval_points.py pruefdaten/halle_5min_punkte.json <gewinner.csv>` (ungeschnittenes Video: `halle_9min_punkte.json`; ganzes Match: `halle_74min_punkte.json`, dort über die Zeit `t` zuordnen, nicht über die Nummer).
Messdaten vom Handy nachrechnen (App ab v0.6.1): `messdaten.py <Messdaten.zip> [--serves <Markierung.json>] [--winners gewinner.csv] [--endings <Punkte.json>]`.
`--endings` vergleicht, ob die Punkte mit Winner oder Fehler endeten (`ende` in `pruefdaten/*_punkte.json`). Ab App v0.15.0 hat `punkte.csv` dazu `abschluss` (Vorschlag) und `winner_angabe` (vom Nutzer: 1 = Winner, 0 = Fehler).
Ab App v0.16.0 stehen dort auch `fehlalarm` (Wahrscheinlichkeit, dass es kein Punkt war), `fehlt_davor` (übersehene Punkte davor) und `bild_angabe` (auf einem Bild gezeigt: 1 = der erste der beiden Namen steht vorn), ab v0.31.1 `gesehen_angabe` (dasselbe, aber so stand es da, als der Nutzer einen Gewinner antippte).
Ab App v0.7.0 liegt die Punkteliste dabei; das Werkzeug vergleicht dann die Vorschläge mit den Angaben des Nutzers.
Ab App v0.8.0 stehen in `spieler.csv` die Farben der Oberteile je Punkt; das Werkzeug rechnet daraus die Seitenwechsel nach.
Ab App v0.10.0 steht in `punkte.csv` zusätzlich `favorit` (1 = als Highlight markiert).
Vorhand, Rückhand und Volley nachmessen (Regel in `ballistic/strokes.py`): `schlagart.py <Messdaten.zip> [--truth pruefdaten/halle_5min_schlagart.json]`, Ergebnisse in `docs/UEBERGABE.md`.

Was der Schlagton an den Aufschlägen ändert: `messdaten.py <Messdaten.zip> --video <Video>`.

Knapper Ball als kurze Animation am PC, derselbe Ablauf wie in der App ab v0.29.0 (`ballistic/closeup.py`): `knapper_ball.py <Messdaten.zip> <Video> --t <Sekunde>`, siehe [UEBERGABE.md](../../../docs/UEBERGABE.md), offener Punkt 13. Braucht zusätzlich `pillow` und `ffmpeg`.
Studien vom 24.12.2026: `studie_ton.py` (Schlagton als Trefferzeit, genaue Zeiten in `pruefdaten/halle_treffer_genau.json`; beim Aufschlag in der App), noch nicht in der App `studie_pose.py` (Körperhaltung). Ergebnisse in `docs/RECHERCHE_OPEN_SOURCE.md`, Nachtrag.
Ab App v0.9.0 hat `punkte.csv` zwei Spalten mehr: `schlaege` (Länge des Ballwechsels, 0 = unbekannt) und `zweiter_angabe` (vom Nutzer berichtigt: 1 = 2. Aufschlag).

| Daten | Aufschläge | Erstmessung mit eingefrorener Fassung | nach dem Nachbessern |
|---|---|---|---|
| Halle 5 min, 0–190 s | 17 | Entwicklungsdaten | 17, Punktanfänge 10 von 10 |
| Halle 5 min, ab 190 s | 10 | **10, 1 falsch, Punktanfänge 7 von 8** | 10, Punktanfänge 8 von 8 |
| Halle 9 min ungeschnitten, ab 76 s | 17 | **17, 3 falsch, Punktanfänge 14 von 15** (App v0.6.1: 16, 3 falsch, 13 von 15) | 17, 1 falsch, Punktanfänge 14 von 15 |
| Hartplatz 1, 2 und 2 Teil 2 | 9 | Entwicklungsdaten | 9 |
| Sand-Clip und Teil A | 6 | **3** | 4 |

Nach dem Nachbessern ein einziger Fehlalarm (Ball zwischen den Punkten übers Netz gespielt) und immer die richtige Feldhälfte; der Treffpunkt liegt im Mittel 0,02–0,06 s daneben. Die rechte Spalte ist
optimistisch, weil danach an denselben Daten verbessert wurde. Die Schwelle der Verdachtsschnitte (`suspected_cuts`) wurde von Anfang an am ganzen
Hallenvideo gewählt. Mit dem mitlernenden Hintergrund (`MotionDetector._learn`) bleibt es in der Halle bei 27 und 18. In der Simulation gelten 3 von 72 einzelnen Grundschlägen als Aufschlag.

### Ergebnisse des alten Wegs (Sand)

| Clip (1080p30) | markiert | Aufsprünge F1 vorher → jetzt | Schläge F1 vorher → jetzt |
|---|---|---|---|
| Sand-Clip 14 s | 6 A / 6 S | 0,29 → **0,83** | 0,29 → **0,62** |
| Langes Video, Teil A (33 s, 5 Punkte) | 9 A / 11 S | 0,20 → **0,57** | 0,17 → **0,84** (Präzision 1,0) |
| **Getrennter Testsatz:** langes Video, Teil B1 (34 s, 2 Punkte) | 11 A / 13 S | – → **0,33** | – → **0,21** |

Vorsicht: Die Regeln wurden an den 32 Ereignissen von Sand-Clip und Teil A abgestimmt. Am erst danach
markierten Teil B1 (`pruefdaten/sand_lang_teilB.json`) bricht die Erkennung ein – überangepasst.
Hauptursachen: ein ganzer Punkt ohne Ereignis, klare Aufsprünge vorn ~4 Bilder zu früh, hinten Lücken von
20–40 Bildern. Teil B1 gilt ab jetzt als Entwicklungsdaten; ehrlich messen nur an Daten, die erst nach einer
Änderung markiert werden (Teil B2 ab Bild 2026, neues Video `medenspiel_lang2`). Beispiel-Kennzahlen:
Aufschläge 109 ± 6 und 104 ± 7 km/h Abflug (gemessen, Treffpunkt 2,5 bzw. 3,4 m); falsch erkannte Schläge
landen über unmögliche Treffpunkte als *unsicher*. Schwächen bei 30 fps: Aufsprünge/Schläge hinten (Ball dort
winzig, oft Lücken), einzelne WASB-Ausreißer nahe der Kamera.

**Kontrollvideo `render_events.py video fps out.mp4 --teil ordner[@lo-hi] … [--truth pruefdaten/….json …]`**:
Platzlinien, Ballspur (`uv_clean.npy`), Aufsprünge mit IN/OUT und Abstand zur Linie, Schlag-Infotafel
(Abflug/Ø ± Fehlerband, Treffpunkt, Stufe in Farbe; unsichere Werte grau). Mit `--truth` steht unten je
Ereignis RICHTIG / FALSCHE KLASSE / FEHLALARM / VERPASST (gleiche Zuordnung wie `eval_events.py`); am Ende
eine Tafel mit den Trefferquoten und eine Schlagliste (nur gemessen/geschätzt). Mehrere `--teil` für Videos mit
mehreren Kamerastellungen.

## Tempo und Einrichtung (Windows-PC)

TrackNet rechnet ~370 GFLOP pro Bild (640x360, 18 Faltungsschichten, volle Auflösung am Anfang und Ende).

| Rechner | Ausführung | Bilder/s | 1 min Video mit 120 fps |
|---|---|---|---|
| Windows-PC, GTX 1080 (8 GB) | DirectML, Batch 4, inkl. Dekodieren 1080p | ~16 (reines Netz ~22) | ~7,5 min |
| Windows-PC, GTX 1080 – **WASB** | DirectML, step 1, inkl. Dekodieren 1080p | ~27 | ~4,5 min |
| Windows-PC, i7-8700K | CPU | ~0,8 | ~2,5 h |
| Cloud-Umgebung, 4 Kerne | CPU | ~1 | ~2 h |

Daten auf dem Windows-PC (außerhalb des Repos, nie committen): `D:\Eigene Dateien\Ballistic-Daten\`
mit `videos\`, `modelle\` (model_best.pt, WASB-Gewichte, ONNX-Dateien) und `auswertung\<video>\`.
Vom Handy kommen Videos über Dropbox in `D:\Eigene Dateien\Dropbox\Ballistic-Upload\`.

Einrichtung Windows: `py -3.12 -m venv .venv` und
`.venv\Scripts\python -m pip install numpy scipy matplotlib opencv-python-headless onnx onnxruntime-directml`.
DirectML läuft auf jeder DirectX-12-Grafikkarte ohne CUDA-Installation und nutzt die GTX 1080 schon fast voll
aus (~8 TFLOP/s) – CUDA brächte kaum mehr. Achtung: `onnxruntime-gpu` ab 1.25 braucht CUDA 13, das
Pascal-Karten (GTX 10xx) nicht mehr unterstützt; letzte CUDA-12-Version ist 1.24.4. Batch 8 ist langsamer
als Batch 4.
