# Übergabe – Stand 22.12.2026

Diese Datei fasst alles zusammen, was ein neuer Chat wissen muss, um nahtlos weiterzumachen.
Arbeitsbranch: `claude/awesome-pascal-w65lxt`. Kommunikation mit dem Nutzer auf Deutsch.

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
| Analyse | **Aufnehmen, nach dem Match auswerten** (keine Live-Analyse) | High-Speed-Session erlaubt keinen ImageReader |
| 240 fps | verworfen | ~25 % Bildlücken auch bei Tageslicht |
| Rückfallebene | 30 fps live mit manuell 1/1000 s (stabil) | |
| Kamera-Aufstellung | **≥ 3 m hoch**, mittig, ~6–8 m hinter Grundlinie | Bei ≤ 2 m ist die hintere Hälfte nur ~15 px hoch (Fremdvideo-Test) |

Details und Messwerte: [MACHBARKEIT.md](MACHBARKEIT.md), Aufnahmeanleitung: [AUFNAHME.md](AUFNAHME.md).

## Was es gibt

**Python-Kern** (`python/ballistic/`, nur numpy, 47 Tests grün, Vorlage für Kotlin-Port):
`court.py` (Geometrie, In/Out, Aufschlagfelder), `camera.py` (Kamera aus Boden-Homographie),
`physics.py` (Flug mit Luftwiderstand + Magnus), `trajectory.py` (Aufsprünge/Schläge aus 2D-Spur,
Aufsprung als 3D-Anker), `rally.py` (Fehler/Punkt/Ass), `scoring.py` (Zählung inkl. Tiebreak, Undo),
`stats.py` (ATP-Statistik), `io.py` (Kalibrierung JSON, Spur-CSV), `lens.py` (Objektiv), `autocalib.py`
(Kamera + Objektiv aus Platzlinien, 5 grobe Punkte genügen), `linking.py` (Ballspur aus Kandidaten),
`shots.py` (geprüfte Schläge/Aufsprünge, IN/OUT/ZU KNAPP).
Jeder erkannte Schlag trägt `ShotMetrics` (`trajectory.py`): Abfluggeschwindigkeit (= Höchstwert direkt nach
dem Schläger, wie Radar/Hawk-Eye), Ø-Tempo, Tempo vor dem Aufsprung, Treffpunkt-Höhe und Abstand zur
Grundlinie, Netzüberquerung, Scheitelhöhe, Spin. Die Pipeline schreibt `schlaege.csv` und
rechnet Schläge der Gegenseite aus der Anflugbahn des Aufsprungs zurück (als „zurückgerechnet“ markiert).
Werkzeuge: `python/tools/` (`setup_check.py`, `calibrate.py`, `analyze.py`, `demo_synthetic.py`, `bench_fit.py`).

**Android-Kamera-Test-App** (`android/`, v0.3.0, APK per GitHub Actions
„Android Kamera-Test-App“, Artefakt `ballistic-kamera-test-apk`, fester Debug-Schlüssel):
Tests A/A2/B/C/D/E, 120-fps-Aufnahme mit EV-Wahl nach `Movies/Ballistic`. Neu: **KI-Test** (`ModelBench.kt`) misst WASB
auf Prozessor, Grafikchip und NPU (ONNX Runtime 1.22.0 mit Qualcomm QNN). Die Modelle kommen als `ballistic-ki-test.zip`
über die Dateiauswahl (`handy_paket.py` baut sie), nicht ins Repo. ONNX Runtime nicht blind aktualisieren: 1.29.0 bringt
Telemetrie und Internet-Berechtigung mit; der CI-Build prüft das.

**Auswertung echter Videos** (`python/tools/prototyp/`, siehe README dort): `pipeline.py` macht in einem Befehl
aus Video + groben Linienpunkten eine Schlagliste und ein Kontrollvideo. Ballerkenner ist **WASB** (MIT, ONNX),
ergänzt um eine klassische Erkennung für große, nahe Bälle. TrackNet wird nicht mehr gebraucht.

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

## Ergebnisse mit Fremdvideos

26 Aufsprünge (9 hinten) und 21 Schläge auf drei Videos, früher 17 Aufsprünge. Alle 26 im Bild geprüft, alle echt.
Tabellen und Vergleich mit TrackNet: `python/tools/prototyp/README.md`. Nicht geprüft: Tempowerte (keine Referenz)
und wie viele Aufsprünge fehlen.

**Eigenes Hallenvideo** (SwingVision-Export, 30 fps, Kamera nur 1,30 m hoch, 9,7 s): 3 von 4 Aufsprüngen gefunden.

| | Ballistic: Abflug / Ø | SwingVision | Aufsprung Ballistic | Kartenpunkt SwingVision |
|---|---|---|---|---|
| Aufschlag (hinten) | 97 / 84 | 100 | −3,3 / −5,2 IN | −3,8 / −4,6 |
| Schlag vorn | 96 / 75 | 69 | −0,5 / +9,7 IN (± 72 cm) | −0,4 / +7,7 |
| Schlag hinten | 75 / 56 (zurückgerechnet) | 60 | +4,5 / −10,3 OUT | +3,2 / −10,5 (Ring) |
| Schlag vorn | – | 49 | nicht gefunden | +0,5 / +8,1 |

Der OUT-Ball liegt im Bild klar im Doppelkorridor. SwingVision zeigt laut eigener Hilfe den Durchschnitt (gerade Strecke
durch Flugzeit). Schwächen: Unser Aufschlag startet 2,7 m vor der Grundlinie, was nicht sein kann; mit Treffpunkt an der
Grundlinie ergeben sich 94–100 km/h Durchschnitt statt 84, passend zu SwingVision; beim letzten Ball verdecken Netzkante und
Spieler den Aufsprung.

## Weg aufs Handy

**Neue Grundentscheidung: Auswertung nach dem Match**, Phasen und Rechenbudget in [PLAN.md](PLAN.md). Die folgende Rechnung
zwischen den Punkten gilt nur noch für ein späteres Live-Extra.

Rechnung für einen Punkt von 8 s (118 fps, 944 Bilder), Pause zwischen Punkten ~20–25 s:

| Baustein | Aufwand | Einschätzung |
|---|---|---|
| WASB, jedes Bild einmal | 315 Fenster à 28 GMAC | **Engpass**; NPU-Zeit muss gemessen werden (Ziel < 40 ms je Fenster) |
| WASB, jedes 2. Bild (= 60 fps, so getestet) | 158 Fenster | Reserve, halbiert die Zeit |
| klassische Erkennung + Verfeinern | ~14 ms je Bild am PC inkl. Dekodieren | auf der GPU in halber Auflösung unkritisch |
| 3D-Auswertung | 0,3–0,5 s je Sekunde Ballwechsel in Python | in Kotlin erwartbar deutlich schneller |

Anhaltspunkt: Das verwandte HRNet-Pose braucht laut Qualcomm AI Hub auf der NPU des S23 2,9 ms (FP16) bzw. ~1 ms (INT8),
bei kleinerer Eingabe (256x192). Für WASB gibt es keinen Messwert.

Datenfluss: Video → MediaCodec → GPU-Verkleinerung auf 512x288 (und 960x540) → NPU; volle Auflösung nur im
kleinen Ausschnitt um den Treffer. Nie ganze 1080p-Bilder in Kotlin kopieren.

## Offene Punkte / nächste Schritte

Reihenfolge und Ziele: [PLAN.md](PLAN.md). Als Nächstes Phase 0: Ton in die 120-fps-Aufnahme, Dauertest über 75 min.

1. **KI-Test auf dem S23 laufen lassen** (eingebaut, noch kein Messwert) und den Bericht auswerten.
   Davon hängt ab, ob jedes oder nur jedes 2. Bild ausgewertet wird.
2. **Eigene Videos** (S23, 120 fps, −2 EV, Kamera ≥ 3 m), möglichst mit Radar/Referenz fürs Tempo.
   Aufschlag erkennen und den Treffpunkt hinter die Grundlinie zwingen.
3. Markierte Wahrheit für einige Videos (Aufsprünge, Schläge), damit auch Verpasstes gezählt wird.
4. Echte Zeitstempel je Bild statt fester Bildrate (High-Speed-Modus hat ~1 % Lücken); Rolling Shutter.
5. Punkt-Segmentierung und Zählung auf echten Videos (`rally.py` + `scoring.py`); Volleys und Netzbälle fehlen.
6. App-Grundgerüst unabhängig von KI: Zählung per Tipp/Bluetooth-Auslöser, Statistik, Highlight-Ringpuffer;
   dann Kern nach Kotlin portieren (Tests = Spezifikation).
7. Pose-Erkennung für Vorhand/Rückhand; Schlagton zur genauen Trefferzeit.

## Umgebungshinweise für den nächsten Chat

- Kein lokales Android-SDK (dl.google.com gesperrt) → APK nur über GitHub Actions bauen.
- YouTube, Google Drive und Hugging Face sind nicht erreichbar; GitHub-Release-Downloads gehen.
- Für den Prototyp nötig: `pip install opencv-python-headless onnx onnxruntime scipy matplotlib`.
- WASB auf der CPU hier: ~0,15 s pro Bild (4 Kerne) → Videos über 1 min im Hintergrund laufen lassen.
- `cap.set(POS_FRAMES)` springt auf den Hartplatz-Videos 1 Bild daneben → zum Prüfen von vorn lesen.
