# Übergabe – Stand 23.12.2026

Diese Datei fasst alles zusammen, was ein neuer Chat wissen muss, um nahtlos weiterzumachen.
Arbeitsbranch: `claude/relaxed-hypatia-7ulnse` (enthält alles aus `claude/clever-bell-tx5c81`). Kommunikation mit dem Nutzer auf Deutsch.

## Ziel

Android-App für das **Samsung Galaxy S23** (SM-S911B, Android 16): Handykamera hinter der Grundlinie
misst Schlagtempo, In/Out, Platzierung, Schlagart (Vorhand/Rückhand, Topspin/Slice), zählt automatisch
(Punktbeginn über Aufschlag, 1./2. Aufschlag), führt ATP-ähnliche Statistik und speichert den letzten
Ballwechsel auf Zuruf/Knopfdruck als Highlight.

## Festgelegte Entscheidungen (gemessen am S23)

| Thema | Entscheidung | Grund |
|---|---|---|
| Bildrate | **1080p, 120 fps, Constrained High-Speed, Belichtungskorrektur −2 EV** | Normale Streams für Dritt-Apps max. 30 fps (60 fps wird nicht angeboten) |
| Belichtung | Automatik mit −2 EV → draußen **1/1108 s, ISO 50** gemessen | Manuelle Belichtung im High-Speed-Modus nicht möglich |
| Analyse | **Aufnehmen, zwischen den Punkten auswerten** (keine Live-Analyse) | High-Speed-Session erlaubt keinen ImageReader |
| 240 fps | verworfen | ~25 % Bildlücken auch bei Tageslicht |
| Rückfallebene | 30 fps live mit manuell 1/1000 s (stabil) | |
| Kamera-Aufstellung | **≥ 3 m hoch**, mittig, ~6–8 m hinter Grundlinie | Bei ≤ 2 m ist die hintere Hälfte nur ~15 px hoch (Fremdvideo-Test) |

Details und Messwerte: [MACHBARKEIT.md](MACHBARKEIT.md), Aufnahmeanleitung: [AUFNAHME.md](AUFNAHME.md).

## Was es gibt

**Python-Kern** (`python/ballistic/`, nur numpy, 37 Tests grün inkl. Ereignissuche, Vorlage für Kotlin-Port):
`court.py` (Geometrie, In/Out, Aufschlagfelder), `camera.py` (Kamera aus Boden-Homographie),
`physics.py` (Flug mit Luftwiderstand + Magnus), `trajectory.py` (Aufsprünge/Schläge aus 2D-Spur,
Aufsprung als 3D-Anker), `rally.py` (Fehler/Punkt/Ass), `scoring.py` (Zählung inkl. Tiebreak, Undo),
`stats.py` (ATP-Statistik), `io.py` (Kalibrierung JSON, Spur-CSV).
Jeder erkannte Schlag trägt `ShotMetrics` (`trajectory.py`): Abfluggeschwindigkeit (= Höchstwert direkt nach
dem Schläger, wie Radar/Hawk-Eye), Ø-Tempo, Tempo vor dem Aufsprung, Treffpunkt-Höhe und Abstand zur
Grundlinie, Netzüberquerung, Scheitelhöhe, Spin. Prototyp-Pipeline schreibt zusätzlich `schlaege.csv` und
rechnet Schläge der Gegenseite aus der Anflugbahn des Aufsprungs zurück (als „zurückgerechnet“ markiert).
Werkzeuge: `python/tools/` (`setup_check.py`, `calibrate.py`, `analyze.py`, `demo_synthetic.py`).

**Die App „Ballistic“** (`android/ballistic/`, v0.1.0, Jetpack Compose, `applicationId` `app.ballistic`) – zählt
von Hand, noch ohne Kamera. APK per GitHub Actions („Android-Apps“, Artefakt `ballistic-apk`):
- Start (laufende/gespielte Matches), neues Match (Namen, 5 Formate, No-Ad, Aufschläger und Seite), Anzeigetafel
  mit zwei großen Punktflächen, Platz in Kameraperspektive (wer steht wo, Zielfeld), Break-/Satz-/Matchball,
  Seitenwechsel, Statistik (Zahlen je Satz, Punktevorsprung, Verlauf je Spiel), Teilen als Text, hell/dunkel,
  Hoch-/Querformat.
- Art des Punkts (Ass, Winner, leichter/erzwungener Fehler …) wird **nach** dem Punkt freiwillig nachgetragen.
- Zählen vom Platz: Bluetooth-Auslöser/Lautstärketaste (1× Spieler 1, 2× Spieler 2, 3× Aufschlagfehler, lang =
  zurück) und Ansage des Stands per Sprachausgabe; beides ab Werk aus.
- Gespeichert werden je Match nur Konfiguration + Eingaben (`files/matches/<id>.json`), der Rest wird nachgespielt –
  Rückgängig geht deshalb auch nach einem Neustart.
- **Noch nicht am echten S23 ausprobiert**: Fernauslöser (welche Taste sendet er?), Sprachausgabe, Lesbarkeit in
  der Sonne. Bisher nur Tests auf dem PC (Robolectric).

**Kotlin-Kern** (`android/core/`, reine JVM, keine Android-Abhängigkeit): Port von `scoring.py`, `stats.py` und der
Platzgeometrie aus `court.py` (ohne Homographie). `Match` ist unveränderlich, `undo()` liefert den Vorgänger.
Dazu Ansagetexte (`Announcer`), Klick-Deutung (`ClickDecoder`), Dateiformat (`SavedMatch`).
**Parität mit Python:** `python/tools/export_golden_matches.py` erzeugt 20 Zufalls-Matches (4011 Eingaben),
`GoldenMatchTest` vergleicht jeden Zwischenstand und die Statistik. Wer `scoring.py`/`stats.py` ändert, muss die
Datei neu erzeugen und Kotlin nachziehen – sonst schlagen die Tests fehl.

**Android-Kamera-Test-App** (`android/app/`, v0.2.1, reines SDK, APK per GitHub Actions
„Android-Apps“, Artefakt `ballistic-kamera-test-apk`, fester Debug-Schlüssel):
Tests A/A2/B/C/D/E, 120-fps-Aufnahme mit EV-Wahl nach `Movies/Ballistic`.

**Prototyp Ballerkennung auf echten Videos** (`python/tools/prototyp/`, siehe README dort):
Linien-Kalibrierung automatisch (2–5 px), Objektiv-Entzerrung, klassische Erkennung,
**TrackNet ohne torch** (Gewichte → ONNX, onnxruntime), Fusion, Auswertung, Kontrollvideo.
Zweiter Ballerkenner **WASB** (MIT-Lizenz, Tennis-Gewichte, **jetzt empfohlen**) ebenfalls ohne torch als ONNX
(`build_onnx_wasb.py`, `wasb_infer.py`), Vergleich ohne markierte Wahrheit mit `compare_detectors.py`.

**Recherche Open Source** ([RECHERCHE_OPEN_SOURCE.md](RECHERCHE_OPEN_SOURCE.md)): keine fertige App zum
Übernehmen; WASB und TrackNetV4 als sauber lizenzierte Ballmodelle, Teniq-1 (Apache-2.0) als Code-Spender.
Unser jetziges TrackNet (yastrebksv) hat **keine Lizenz** → vor einer Veröffentlichung ersetzen.

## Testdaten (nicht im Repo)

GitHub-Release-**Entwurf** „Testvideo-1“ (Tag `Testvideo-1`, nur für Repo-Besitzer sichtbar; per
`gh api repos/Bertosos/Ballistic/releases` und `.../releases/assets/<id>` mit
`Accept: application/octet-stream` ladbar):
- 3 Fremdvideos (YouTube, nur für private Tests): Hartplatz 26 s + 77 s (gleiche Kamera, 1080p60),
  Rasen 18 s (1080p50, Weitwinkel, Schnitt bei Bild 64).
- `model_best.pt` – TrackNet-Gewichte (yastrebksv/TrackNet, Legacy-PyTorch-Format, keine Lizenz).
- `wasb_tennis_best.pth.tar` – WASB-Tennis-Gewichte (nttcom/WASB-SBDT, MIT) – **empfohlener Ballerkenner**.

Neue Testvideos lädt der Nutzer am Handy in diesen Entwurf hoch („Save draft“, nicht „Publish“).
Das Repo ist öffentlich – Videos daher nie committen (`.gitignore` schließt `*.mp4` aus).

**Auf dem lokalen PC:** Datenordner `D:\Eigene Dateien\Ballistic-Daten\` (außerhalb des Repos) mit
`videos\`, `modelle\` und `auswertung\<video>\`. Vom Handy kommen Videos per Dropbox in
`D:\Eigene Dateien\Dropbox\Ballistic-Upload\` und werden von dort nach `videos\` übernommen.

## Ergebnisse mit Fremdvideos

- Hartplatz-Video 1: 4 Aufsprünge erkannt (3 vordere Hälfte, 1 hintere an der Aufschlaglinie, Bild
  für Bild geprüft), Schläge 77–90 km/h, Aufsprung-Tempo 43–72 km/h.
- Rasen-Video: 2 Aufsprünge vorne (geprüft); ein Schlag nahe am Körper wurde zunächst als Aufsprung
  erkannt → per Tempo-Filter verworfen.
- Schwächen: hintere Hälfte bei niedriger Kamera; TrackNet verwechselt weiße Kappen mit dem Ball;
  Aufsprung vs. Schlag nahe am Spieler; Schlag-Höhe/Tempo für Schläge der hinteren Hälfte oft
  unplausibel (werden verworfen). Hartplatz-Video 2 (77 s): 8 Schläge mit Kennzahlen (49–119 km/h, meist zurückgerechnet), 11 Aufsprünge;
  Ball-Auftippen vor dem Aufschlag (< 35 km/h) wird ausgefiltert. Kamera-Schnitte bei Bild 199, 882, 2398, 2632, 2848, 3528.
- **Sand-Video** (Medenspiel, YouTube-Ausschnitt, 1080p30, 14 s, lokal auf der GPU ausgewertet; Ordner
  `Ballistic-Daten\auswertung\medenspiel_sand\`): Kamera 3,5 m hoch, 7,0 m hinter der Grundlinie – fast unsere
  Zielaufstellung. Video ist ein **Bildausschnitt** (Hauptpunkt 889/436 statt Bildmitte) → 3D-Kamera aus der
  Homographie lag bis 80 px daneben; gelöst mit Netzpunkten + freiem Hauptpunkt (`calib_from_lines.py --net`,
  1,2 px im Mittel). WASB fand den Ball in 347 von 420 Bildern (TrackNet 230). Erkannt: Aufschlag hinten
  (zurückgerechnet, Treffpunkt 2,5 m, 116 km/h) + Aufsprung im Aufschlagfeld IN; die übrigen ~4 Aufsprünge
  des Ballwechsels nicht – bei 30 fps zu wenige Bilder pro Flugphase für die Knick-Erkennung.
- **Langes Sand-Video** (gleiches Medenspiel, 190 s, 30 fps, Punkte aneinandergeschnitten): Kamera nach Bild 997
  um 11,5 px verschoben → zwei Kalibrierungen (`medenspiel_lang_A`/`_B`, 1,5 bzw. 1,9 px).
- **Prüfdatensatz + neue Ereigniserkennung** (`python/tools/prototyp/pruefdaten/`, `rally_events.py`,
  `eval_events.py`): 32 bildgenau markierte Ereignisse. F1 Aufsprünge 0,29/0,20 → 0,83/0,57, Schläge 0,29/0,17 →
  0,62/0,84 (Sand-Clip/Teil A). Kennzahlen mit Fehlerband und Stufe (gemessen/geschätzt/unsicher/unbekannt),
  z. B. Aufschläge 109 ± 6 und 104 ± 7 km/h (gemessen). An denselben Daten abgestimmt → optimistisch.
- **Getrennter Testsatz Teil B1** (Bild 997–2026, 2 Punkte, 24 Ereignisse, `pruefdaten/sand_lang_teilB.json`,
  markiert *nach* der Abstimmung): F1 Aufsprünge **0,33**, Schläge **0,21** (Teil A: 0,57/0,84) → die Regeln
  sind überangepasst. Befunde: Punkt 1 (7 Ereignisse) komplett verpasst, obwohl die gesäuberte Spur ihn enthält;
  klare Aufsprünge vorn ~4 Bilder zu früh (1509 statt 1513, 1633 statt 1637) bzw. Schlag vorn als Aufsprung
  (1536/1657); hinten fast nichts (Lücken von 20–40 Bildern, Lob-Bälle). Zwischen den Punkten spielen sich
  die Spieler Bälle zu bzw. heben sie mit dem Schläger auf – sieht in der Spur wie Ballwechsel aus (`ignore`).
- **Kontrollvideo** `render_events.py`: Spur, Aufsprünge IN/OUT, Schlag-Infotafel mit Fehlerband/Stufe und – mit
  `--truth` – je Ereignis RICHTIG / FALSCHE KLASSE / FEHLALARM / VERPASST; Schlusstafel mit Trefferquoten.
  Langes Video: `auswertung\medenspiel_lang\kontrolle_neu.mp4`.
- **Neues Video** `medenspiel_lang2` (gleiches Spiel, 107 s, 30 fps, Kamera wie Teil B → deren Kalibrierung;
  Schnitte 294, 684, 1151, 1606, 1799, 1965, 2447, 3151): WASB auf der GPU, `rally_events.py` → 41 Ereignisse,
  aber nur 2 Schläge mit Stufe gemessen/geschätzt. Noch nicht markiert – als nächster ehrlicher Testsatz aufheben.

- **Globale Suche statt Anker-Regeln** (23.12.2026, `rally_search.py`, Standard in `rally_events.py`; Aufbau und
  Tabelle in `python/tools/prototyp/README.md`): erklärt den ganzen Ballwechsel auf einmal, damit kein Punkt mehr
  leer bleibt. **Ehrliche Erstmessung** an Hartplatz 2, Teil 2 (vor dem Lauf markiert): Aufsprünge F1 **0,86**
  (alt 0,56), Schläge **0,83** (alt 0,27); kein Zeitversatz vorn. Restfehler dort meist vom Ballerkenner (folgt der
  Schlaghand des Gegners bzw. einem rollenden Zweitball). **An den Sand-Daten noch nicht gemessen** – die lagen
  nur auf dem Windows-PC, in der Cloud-Sitzung war kein PC verbunden.

## Offene Punkte / nächste Schritte

1. Eigene Videos des Nutzers vom Platz (S23, 120 fps, −2 EV, Kamera ≥ 3 m) auswerten – entscheidend.
   Mit WASB als Ballerkenner (siehe Punkt 5) und `rally_events.py`.
   **Zuerst die neue Suche am Sand messen:** auf dem PC im Projektordner
   `.venv\Scripts\python python\tools\prototyp\messen.py "D:\Eigene Dateien\Ballistic-Daten\auswertung" --verbose`
   (Sand-Clip, Teil A, Teil B1 = Entwicklungsdaten). Ohne PC: je Ordner (`medenspiel_sand`, `medenspiel_lang`,
   `medenspiel_lang_A`, `medenspiel_lang_B`, `medenspiel_lang2`) `wasb.npy`, `calib.json`, `camera.json` in den
   Release-Entwurf laden. Prüfen, ob Punkt 1 in B1 jetzt gefunden wird und der Versatz vorn weg ist.
   Danach **ehrlich an Teil B2** (Bild 2026–3091) bzw. `medenspiel_lang2` messen – erst dann markieren
   (dafür werden auch die Videos gebraucht).
2. Pose-Erkennung (MediaPipe) zur Unterscheidung Schlag/Aufsprung und Vorhand/Rückhand.
3. Punkt-Segmentierung und automatische Zählung auf echten Videos (`rally.py` + `scoring.py`).
4. App-Grundgerüst: Zählung, Bluetooth-Auslöser, Ansage und Statistik sind **fertig** (siehe oben), müssen aber
   am S23 ausprobiert werden. Es fehlt der **Ringpuffer + „Highlight speichern“**: 120-fps-Aufnahme aus der
   Kamera-Test-App (`FpsTest.record`) übernehmen, laufend in kurze Stücke schreiben, auf Knopfdruck die letzten
   behalten. Punktgenaue Zeitstempel liegen schon in jeder Eingabe (`MatchAction.atMs`). Nur am Gerät prüfbar.
5. **Ballerkenner: WASB statt TrackNet** (Vergleich 19.12.2026, siehe `python/tools/prototyp/README.md`):
   findet auf allen drei Fremdvideos mehr Bälle (v. a. hintere Hälfte), keine Kappen-/Schläger-Verwechslung,
   6× schneller, 6 MB, MIT-Lizenz. Schwäche: große, nahe Bälle → klassische Erkennung ergänzen.
   Gewichte `wasb_tennis_best.pth.tar` im Release-Entwurf; ONNX per `load_legacy_pt.py` + `build_onnx_wasb.py`.
   Nächster Schritt: `pipeline.py` mit `wasb.npy` laufen lassen (Kalibrierung neu erzeugen), dann aufs Handy
   (ONNX/LiteRT, NPU). Überblick über weitere Open-Source-Bausteine: [RECHERCHE_OPEN_SOURCE.md](RECHERCHE_OPEN_SOURCE.md).

## Umgebungshinweise für den nächsten Chat

**Lokaler Windows-PC des Nutzers** (Claude-Desktop-App, Befehle laufen direkt auf dem PC):
- i7-8700K, 16 GB RAM, **GTX 1080 (8 GB)**. Projekt-Umgebung `.venv` (Python 3.12, nicht im Repo) mit
  OpenCV, onnx und **onnxruntime-directml** – `tracknet_infer.py` und `wasb_infer.py` nehmen die GPU
  automatisch (TrackNet ~16, WASB ~27 Bilder/s inkl. Dekodieren). ffmpeg kommt aus `imageio-ffmpeg`.
  Nicht die neueste `onnxruntime-gpu` installieren (braucht CUDA 13, kein Support für GTX 10xx).
- `gh` ist nicht installiert. `model_best.pt` und `wasb_tennis_best.pth.tar` liegen in
  `D:\Eigene Dateien\Ballistic-Daten\modelle\`.
- Remote Control ist an: Der Nutzer steuert die lokale Session auch vom Handy oder von claude.ai/code.

**Cloud-Umgebung** (claude.ai/code):
- `dl.google.com` ist in der Umgebung „Standard“ seit 22.12.2026 freigegeben → die Apps lassen sich dort bauen und
  testen. Das SDK muss je Sitzung geladen werden (Command-line Tools von
  `https://dl.google.com/android/repository/`, dann `sdkmanager "platforms;android-35" "build-tools;34.0.0"`),
  `ANDROID_HOME` setzen, dann in `android/`: `gradle :core:test :ballistic:testDebugUnitTest assembleDebug`.
  Bilder aller Bildschirme liegen danach in `android/ballistic/build/outputs/roborazzi/`.
- Maven Central (`repo1.maven.org`) antwortet dort oft mit 429; Googles Spiegel
  `https://maven-central.storage-download.googleapis.com/maven2/` funktioniert (per Init-Skript, nicht im Repo).
- YouTube, Google Drive und Hugging Face nicht erreichbar; GitHub-Release-Downloads gehen.
- Für den Prototyp nötig: `pip install opencv-python-headless onnx onnxruntime scipy matplotlib`.
- TrackNet nur auf der CPU: ~1 s pro Bild (4 Kerne) → lange Videos im Hintergrund laufen lassen.
