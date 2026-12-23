# Prototyp: Ballerkennung auf echten Videos (Tests mit Fremdvideos)

Versuchsstand, Startwerte teils pro Video fest verdrahtet. Videos und Modellgewichte liegen **nicht** im Repo
(Release-Entwurf „Testvideo-1“, nur für den Repo-Besitzer sichtbar).

## Ablauf
1. `find_cuts.py video.mp4 diff.npy` – Schnitte finden (bei fester Kamera nur schwache Ausschläge).
2. Hintergrund = Median über ~80–120 Bilder (Spieler verschwinden).
3. `fit_court_lines.py bg.png [band] --approx approx.json --out ordner [--tophat 15]` – Linien an weiße Pixel
   fitten (grobe Lage je Linie in `approx.json`; `--tophat` findet auch blasse Linien, z. B. hinten auf Sand) →
   `calib_from_lines.py lines.json W H calib.json [--net net.json]` – Schnittpunkte → `Calibration.from_points`.
   Bei Weitwinkel (gebogene Linien) zuerst `lens.py` (radiales Modell k1/k2) an die Linienpunkte fitten
   und alle Punkte entzerren (`--lens`).
   **Videoausschnitte (Zoom/Crop):** Die 3D-Kamera aus der Homographie nimmt den Hauptpunkt in der Bildmitte an.
   Liegen die Linien im Kontrollbild verdreht neben den echten (Skript warnt bei > 6 px), Netzpfosten
   oben/unten und Netzmitte oben in `net.json` eintragen → `--net` fittet die Kamera mit freiem Hauptpunkt
   und schreibt `camera.json`, die `pipeline.py` automatisch nimmt.
4. Ballerkennung:
   - `ball_candidates.py video bg.png cands2.json [scoreX,scoreY]` – 3-Bild-Differenz + Farbe, Spieler-Boxen.
   - TrackNet: `load_legacy_pt.py model_best.pt weights.npz` (eingeschränkter Unpickler, kein torch nötig) →
     `build_onnx.py weights.npz tracknet.onnx` → `tracknet_infer.py tracknet.onnx video tn.npy [start] [stop]`
     (onnxruntime; nimmt automatisch die schnellste Ausführung: CUDA > DirectML > CPU, `--cpu` erzwingt CPU;
     auf dem S23 später per NPU). Tempo siehe unten.
   - **WASB (empfohlen)**: siehe Abschnitt „WASB statt TrackNet“ unten.
5. `pipeline.py <ordner> <video> <fps> [--lens] [--cuts] [--start] [--render]` – Fusion (TrackNet findet,
   klassischer Schwerpunkt verfeinert), Tracklets, `analyze_track` je Abschnitt, Plausibilitätsfilter,
   Kontrollvideo. Verknüpfungs-Toleranzen wachsen unter 50 fps mit der Bildrate mit. Ohne installiertes
   ffmpeg wird das aus `pip install imageio-ffmpeg` genommen.

### WASB statt TrackNet (empfohlen)
`load_legacy_pt.py wasb_tennis_best.pth.tar wasb.npz` (liest auch das neue ZIP-Format) →
`build_onnx_wasb.py wasb.npz wasb.onnx` → `wasb_infer.py wasb.onnx video out/wasb` → `out/wasb.npy` hat dasselbe
Format wie `tn.npy` und kann direkt als `tn.npy` in `pipeline.py` verwendet werden.
Ausführung wie bei TrackNet automatisch auf der Grafikkarte (`--cpu` erzwingt CPU).
Vergleich zweier Erkenner ohne markierte Wahrheit: `compare_detectors.py a.npy b.npy --net-y … --sheet video png`.

**Vergleich WASB (nttcom, MIT, 6 MB) vs. TrackNet (yastrebksv, ohne Lizenz, 43 MB)** auf den Fremdvideos:

| Video | Bilder | glatte Bahn WASB / TrackNet | über Netzkante | nur dieses Modell | Rechenzeit (CPU) |
|---|---|---|---|---|---|
| Hartplatz 1 | 1573 | **478** / 320 | **235** / 193 | **136** / 53 | 4 / 24 min |
| Rasen | 880 | **498** / 163 | **345** / 125 | **256** / 47 | 2 / 14 min |
| Hartplatz 2 (Bild 0–1800) | 1800 | **843** / 568 | **487** / 391 | **193** / 52 | 5 / 29 min |

Keiner der beiden traf das Spielstand-Overlay oder stehende Objekte. Stichproben (Bild für Bild angesehen):
„nur WASB“ war fast immer der echte Ball, vor allem klein in der hinteren Hälfte und am Netz. „Nur TrackNet“ war
auf Rasen überwiegend die **weiße Kappe** des fernen Spielers, auf Hartplatz teils der **Schlägerkopf** – aber auch
**große, nahe Bälle** (hohe Lobs vor der Kamera), die WASB verpasst (WASB ist auf kleine TV-Bälle trainiert).
→ WASB als Haupterkenner; für große, nahe Bälle die klassische Erkennung (`ball_candidates.py`) dazunehmen.

## Prüfdatensatz und neue Ereigniserkennung (`rally_events.py`)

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
| **Sand (Clip, Teil A, Teil B1)** | 26 A / 30 S | **noch nicht gemessen** | **noch nicht gemessen** | Daten liegen nur auf dem Windows-PC |

Hartplatz 1/2 sind auf 30 fps reduziert (jedes 2. Bild). Kein Zeitversatz bei Aufsprüngen vorn (Median 0 Bilder);
ob der Versatz von ~4 Bildern im Sand-Video weg ist, zeigt erst die Messung dort. Alle Hartplatz-Daten sind jetzt
Entwicklungsdaten; ehrliche Tests: Sand Teil B2 (Bild 2026–3091) und `medenspiel_lang2` – erst nach Änderungen markieren.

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

## Ergebnisse (19.12.2026)
| Video | Kamera | Kalibrierung | Ergebnis |
|---|---|---|---|
| Hartplatz, 1080p60, 26 s | 1,84 m hoch, 5,1 m hinter Grundlinie | 2–4 px | 3 Aufsprünge nah + 1 fern (an Aufschlaglinie, geprüft), Schläge 77–90 km/h |
| Rasen, 1080p50, 18 s, Weitwinkel | 2,1 m hoch, 6,7 m hinter Grundlinie | 4,7 px nach Entzerrung | 2 Aufsprünge nah (geprüft), Fehlalarm „Aufsprung“ beim Schlag per Tempo-Filter verworfen |
| Sand (Medenspiel, YouTube-Ausschnitt), 1080p30, 14 s | 3,5 m hoch, 7,0 m hinter Grundlinie, mittig | 1,2 px im Mittel (16 Punkte inkl. Netz, Hauptpunkt frei) | Aufschlag hinten zurückgerechnet (Treffpunkt 2,5 m, Abflug 116 km/h) + Aufsprung im Aufschlagfeld IN (im Kontrollvideo geprüft); restlicher Ballwechsel (~4 Aufsprünge) bei 30 fps nicht erkannt |

Erkenntnisse:
- TrackNet (Gewichte yastrebksv, trainiert auf TV-Bildern) findet den Ball auch in der hinteren Hälfte,
  verwechselt ihn aber mit weißen Kappen/Objekten → Kopf-Filter + Mindestbewegung nötig.
- TrackNet-Position (640x360-Heatmap) ist gröber als der klassische Schwerpunkt → Fusion.
- Niedrige Kamera (≤ 2 m): hintere Hälfte nur ~15 px hoch, Aufsprünge dort kaum als Knick sichtbar.
  → Für die App: Kamera ≥ 3 m.
- Aufsprung vs. Schlag nahe am Spieler wird teils verwechselt → Pose-Erkennung (Schläger/Hand) als nächster Schritt.
- Sand-Video: Bildausschnitt mit verschobenem Hauptpunkt (889, 436 statt 960, 540) → 3D-Kamera aus der
  Homographie lag bis 80 px daneben; mit Netzpunkten und freiem Hauptpunkt passt sie. WASB fand 347 von 420 Bildern
  (TrackNet 230), Ballspur über den ganzen Ballwechsel sauber. Bei 30 fps erkennt `analyze_track` aber nur
  Teile – die Knick-Erkennung braucht mehr Bilder pro Flugphase → für echte Auswertung 120 fps (S23) nötig.
