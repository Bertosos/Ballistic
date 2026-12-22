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

**Python-Kern** (`python/ballistic/`, nur numpy, 64 Tests grün, Vorlage für den Kotlin-Kern):
`court.py` (Geometrie, In/Out, Aufschlagfelder), `camera.py` (Kamera aus Boden-Homographie),
`physics.py` (Flug mit Luftwiderstand + Magnus), `trajectory.py` (Aufsprünge/Schläge aus 2D-Spur,
Aufsprung als 3D-Anker), `rally.py` (Fehler/Punkt/Ass), `scoring.py` (Zählung inkl. Tiebreak, Undo),
`stats.py` (ATP-Statistik), `io.py` (Kalibrierung JSON, Spur-CSV), `lens.py` (Objektiv), `autocalib.py`
(Kamera + Objektiv aus Platzlinien, 5 grobe Punkte genügen), `linking.py` (Ballspur aus Kandidaten),
`arcs.py` (freie Flugstücke, Flugrichtung → Schläge), `shots.py` (Tempo je Schlag, geprüfte Aufsprünge, IN/OUT/ZU KNAPP/UNKLAR; Aufsprung und Schlag auch
aus dem Knick der Bildspur, Flugbahn dann ab dem Spielerstandort).
Jeder erkannte Schlag trägt `ShotMetrics` (`trajectory.py`): Abfluggeschwindigkeit (= Höchstwert direkt nach
dem Schläger, wie Radar/Hawk-Eye), Ø-Tempo, Tempo vor dem Aufsprung, Treffpunkt-Höhe und Abstand zur
Grundlinie, Netzüberquerung, Scheitelhöhe, Spin. Die Pipeline schreibt `schlaege.csv` und
markiert Schläge, deren Aufsprung nicht zu sehen war, als „geschätzt“; manche haben gar kein messbares Tempo.
Werkzeuge: `python/tools/` (`setup_check.py`, `calibrate.py`, `analyze.py`, `demo_synthetic.py`, `bench_fit.py`).

**Kotlin-Rechenkern** (`android/kern/`, ohne Android, `./gradlew :kern:test`): Kalibrierung, Ballsuche, Ballspur, 3D-Flug,
In/Out, `Auswerter` (Bild für Bild → Ergebnis). Port von `python/ballistic` und `prototyp/detectors.py`. Neues zuerst in
Python ändern, dann übertragen und mit `python/tools/kern_referenz.py` die Vergleichswerte neu erzeugen.

**Android-App** (`android/app/`, v0.5.3, APK per GitHub Actions „Android-App“, Artefakt `ballistic-kamera-test-apk`, fester
Debug-Schlüssel). Die Videoauswertung lief mit v0.4.1 auf dem S23, aber nur mit 3 Bildern je Sekunde:
- `VideoActivity`: vorhandenes Video wählen → Platz einpassen (`KalibrierAnsicht`) → auswerten (`Modell` = WASB auf dem KI-Chip,
  sonst Prozessor) → Player (`Abspieler`, `Einblendung`) mit 0,05×–2×, Einzelbild, Aufsprung-Sprung, Platzkarte, Knöpfe „Anzeige“ und „Export“.
  Ergebnisse liegen als JSON in `filesDir/auswertungen`. Die Auswertung läuft nur, solange die App offen ist.
- Aufnahme mit Ton (`Tonaufnahme`) in nummerierten Teilen (`Teilschreiber`): alle 5 min oder per Lauter-Taste. Auf dem S23
  5 s lang geprüft: Datei mit Ton entsteht (kein ungefiltertes Mikrofon, daher Quelle CAMCORDER). Teilwechsel dort noch offen.
- **v0.5.3** (auf dem S23 noch nicht gelaufen): behebt einen Fehler aus 0.5.2. Langsame Flecken am nahen Spieler konnten eine gute Spur unter die
  Mindestgeschwindigkeit ziehen, dann fiel sie ganz weg (Video 964: zwei Schläge bei 31,8 und 33,2 s verloren). Ob eine Spur ein Ball ist,
  entscheiden jetzt nur die echten Kandidaten. Außerdem fallen einzelne falsche Punkte auf einer sonst glatten Bahn weg (`_glitches` /
  `einzelfehler`): Fliegt der Aufschlag vor dem Kopf des Aufschlägers vorbei, lag ein Treffer 5 px daneben und zerriss die ganze Bahn, der
  Aufschlag in Video 964 hatte deshalb kein Tempo und kein In/Out. Echte Knicke bleiben (Grenze 10-fache Streuung, ein Knick erreicht 8,5).
  Offen: Der Ballwurf ganz am Videoanfang zählt in 961 als zwei Schläge ohne Tempo.
- **v0.5.2** (Gerätetest auf dem Emulator bestanden): Platz einpassen mit **vier** Kreisen, die gelben Linien laufen genau durch ihre Mitte, der Kreis
  folgt dem Finger 1:1 (vorher Ausgleich über fünf Punkte und halbe Fingerbewegung, das verwirrte). Flecken am nahen Spieler verlängern
  die Ballspur schon beim Verknüpfen (`spur(..., amSpieler)`), zählen aber höchstens so viel wie die KI-Treffer der Spur. Ein Aufsprung ohne
  gesehenen Absprung gilt nicht, wenn der Ball danach weiter fällt. Damit ist der letzte Ball von Video 964 auch mit dem Handy-Modell OUT.
- **v0.5.1** (Gerätetest auf dem Emulator bestanden): Tempo steht gleich groß immer oben links bis zum nächsten Schlag, ohne „vorn/hinten“.
  Schalter „In/Out“ unter „Anzeige“, gilt auch für den Export. **Lupe** (`Lupe` in `Zeichnen.kt`): Knopf hält an und zeigt den nächstgelegenen
  Aufsprung groß, Ring = Messgenauigkeit im Bild; zwei Finger zoomen, einer schiebt, Doppeltippen schaltet um, „Aufsprung ⏮ ⏭“ springt dabei
  von Aufsprung zu Aufsprung. UNKLAR statt ZU KNAPP ab ± 50 cm. Gespeicherte Auswertungen älterer Fassungen werden nicht mehr gelesen
  (`Ergebnis.FORMAT`), die App bittet um neues Auswerten.
- **v0.5.0** (auf dem S23 bestanden: KI-Test, Videoauswertung, Export mit Ton): 16-Bit-Modell für den KI-Chip, sonst 8 Bit, sonst Prozessor; das übersetzte Modell wird
  aufgehoben (`fertig_*.onnx`), damit das Laden nur beim ersten Mal rund 20 s dauert. Der Bericht nennt den Grund, wenn der Chip nicht geht.
  Netz und Bewegungserkennung laufen parallel zum Lesen. `Export.kt` legt die Einblendungen per OpenGL übers Video, Ton wird kopiert.
  Schriftgrößen hängen jetzt an der Bildhöhe (`Anzeige`). Gebaut wird ohne `debuggable`, sonst bremst Android die App.
- v0.4.1: Ab Android 15 zeichnen Apps unter Titel- und Navigationsleiste; „Video auswerten“ war deshalb auf dem S23
  verdeckt. `haltAbstand()` (`Rand.kt`) hält jede Ansicht frei. Der Gerätetest läuft jetzt mit Android 16 und S23-Maßen.
- **120 fps mit Energiesparmodus:** drinnen nur 106–112 statt 118,5 fps, 3–6 Aussetzer je Sekunde, mit Ton nicht mehr als ohne. Vermutlich
  bremst der Energiesparmodus (war an, Akku 25 %); Gegenprobe ohne ihn steht aus. Die App warnt jetzt davor.
- **Gerätetest** (`Geraetetest.kt`, `geraetetest.sh`) auf dem Emulator in der CI, mit gezeichnetem Platz und bekanntem Ballflug
  (`kern/src/szene`). Das neuronale Netz ist dort ersetzt, NPU und Kamera werden nicht geprüft. Bildschirmfotos stehen
  als Base64 im Protokoll (Zeilen `FOTO …`).

Schon länger drin: Tests A/A2/B/C/D/E, EV-Wahl, Speicherort `Movies/Ballistic`, **KI-Test** (`ModelBench.kt`) misst WASB
auf Prozessor und KI-Chip (ONNX Runtime 1.22.0 mit Qualcomm QNN). Die Modelle kommen als `ballistic-modell-2.zip`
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

26 Aufsprünge (9 hinten) und 65 Schläge auf drei Videos, früher 17 und 21. Alle 26 im Bild geprüft, alle echt.
Tabellen und Vergleich mit TrackNet: `python/tools/prototyp/README.md`. Nicht geprüft: Tempowerte (keine Referenz)
und wie viele Aufsprünge fehlen.

**Schlagerkennung gegen SwingVision** (sieben Hallenvideos): 71 von 74 Schlägen, 6 zusätzliche. Die beiden folgenden Absätze
sind mit der **alten** Schlagerkennung entstanden und beschreiben vor allem die Kamera- und Aufschlagprobleme.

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

**Sechs weitere Hallenvideos** (22.12.2026, SwingVision-Exporte, 30 fps, gleiche Halle, Kamera 1,30 m hoch): 24 Schläge,
29 Aufsprünge. Durchschnittstempo gegen SwingVision: 21 Grundschläge im Median 8 km/h auseinander (größte Abweichung 30),
drei Aufschläge 23–43 km/h. Sieben auffällige Aufsprünge im Bild angesehen, alle echt. Bei einem davon zeigt das Bild
unseren Ort (2,8 m hinter dem Netz); SwingVision zeichnet ihn etwa 3 m weiter hinten ein. Bekannte Fehler:
Aufschläge von hinten starten bis 7,6 m im Feld; ein Aufsprung mit unplausiblen 149 km/h Ankunft; hintere Grundlinie bei
dieser Kamerahöhe teils nur auf ± 1 m genau. In Video 968 stand die Kamera anders: eigene Punkte nötig (Kalibrierung meldet
das jetzt über `CalibrationFit.ok`).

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
bei kleinerer Eingabe (256x192).

**Gemessen auf dem S23 (v0.4.1), je Durchlauf mit 3 Bildern:** Prozessor 903 ms, Prozessor INT8 248 ms, KI-Chip INT8 41 ms (nur
teilweise auf dem Chip, Laden 19 s), KI-Chip FP16 stürzt ab, Grafikchip geht nicht.

**Gemessen auf dem S23 (v0.5.0), vollständig auf dem KI-Chip:** 16 Bit **14,5 ms** (12 von 12 Bällen wie am PC), 8 Bit 6,5 ms
(10 von 12, wie am PC), Prozessor 8 Bit 194 ms. Laden 0,2 s, sobald das Modell einmal übersetzt ist. 300 Durchläufe ohne Erwärmung.

**Ganzes Video** (1080p, 30 fps, 46 s, jedes Bild 3× bewertet): 29,4 s = 47 Bilder/s, vorher 3 Bilder/s. Je Bild: Netz 13,3 + Verkleinern
5,5 ms (ein Thread), Bewegung 18,0 ms (eigener Thread), Lesen 20,8 ms (enthält das Warten auf die beiden anderen). Die drei
Stufen sind also etwa gleich lang; ein schnelleres Netz allein bringt nichts mehr. Bei 120 fps wird jedes Bild nur 1× bewertet, dann bremst
die Bewegungserkennung: grob 2,2–2,5 s Rechenzeit je Sekunde Video.

**Schläge dieses Videos gegen SwingVision (v0.5.0):** 23 von 24 erkannt, 2 zusätzliche, Durchschnittstempo im Mittel 9,5 km/h niedriger
(Schläge von vorn 15, von hinten 4), drei Schläge ohne messbares Tempo.

**Prüfung unabhängig von SwingVision:** Treffpunkt, Aufsprung und Flugzeit von 20 Schlägen von vorn im Bild nachgemessen. v0.5.0 war wirklich
zu niedrig (17 vergleichbare Schläge, im Mittel rund 8 km/h). Ursachen: Hinten war der Aufsprung oft nicht erkannt, die Flugzeit wurde
zu lang geschätzt; und Bälle dicht am vorderen Spieler gingen verloren. Seit v0.5.1:

| Schläge von vorn gegen Handmessung | Mittel | mittlere Abweichung (Median) |
|---|---|---|
| 13 Schläge, an denen verbessert wurde | −3,4 km/h | 3,0 km/h |
| 7 Kontrollschläge aus anderen Videos | +2,3 km/h | 3,1 km/h |

Robustheit: sieben Hallenvideos, je fünfmal zusätzlich mit 8 % fehlenden KI-Treffern und leichtem Zittern: im Mittel rund 71 von 74 Schlägen, Tempo gleich genau.
Zwei Ausreißer bleiben (17 und 32 km/h zu niedrig, Video 964 bei 38,5 und 42,0 s). Schläge von hinten sind nicht von Hand nachgemessen. Beginnt
ein Video mitten im Ballwechsel, gilt der erste Schlag als Aufschlag, sein Tempo ist dann bis etwa 15 % daneben.
**Fernsehvideos** taugen nicht als Test: Die Auswertung setzt eine feststehende Kamera voraus.

Datenfluss: Video → MediaCodec → GPU-Verkleinerung auf 512x288 (und 960x540) → NPU; volle Auflösung nur im
kleinen Ausschnitt um den Treffer. Nie ganze 1080p-Bilder in Kotlin kopieren.

## Offene Punkte / nächste Schritte

Reihenfolge und Ziele: [PLAN.md](PLAN.md). Dauertest über 75 min erst, wenn wieder Tennis ansteht (keine frischen Aufnahmen
möglich). Bis dahin: vorhandene Videos auf dem S23 auswerten.

0. **v0.5.1 auf dem S23 prüfen** (Lupe, Anzeige, Bericht eines neu ausgewerteten Videos). Danach **Aufschlagtempo** (wenige Beispiele,
   noch nicht unabhängig nachgemessen).
1. **Tempo der Auswertung bei 120 fps**: Bewegungserkennung und Lesen beschleunigen, Pausen zwischen den Punkten überspringen.
2. **Eigene Videos** (S23, 120 fps, −2 EV, Kamera ≥ 3 m), möglichst mit Radar/Referenz fürs Tempo.
   Aufschlag erkennen und den Treffpunkt hinter die Grundlinie zwingen.
3. Markierte Wahrheit für einige Videos (Aufsprünge, Schläge), damit auch Verpasstes gezählt wird.
4. Echte Zeitstempel je Bild statt fester Bildrate (High-Speed-Modus hat ~1 % Lücken); Rolling Shutter.
5. Punkt-Segmentierung und Zählung auf echten Videos (`rally.py` + `scoring.py`); Volleys und Netzbälle fehlen.
6. App-Grundgerüst unabhängig von KI: Zählung per Tipp/Bluetooth-Auslöser, Statistik; dafür `scoring.py`, `rally.py` und
   `stats.py` nach Kotlin übertragen. Auswertung als Hintergrunddienst.
7. Pose-Erkennung für Vorhand/Rückhand; Schlagton zur genauen Trefferzeit.

## Umgebungshinweise für den nächsten Chat

- Kein lokales Android-SDK (dl.google.com gesperrt) → APK nur über GitHub Actions bauen.
- App trotzdem lokal kompilieren: Kotlin-JVM-Projekt gegen `org.robolectric:android-all` und `classes.jar` aus dem
  ONNX-Runtime-AAR (Fehler zu `CameraManager?`, `PowerManager?`, `AudioManager?` sind dabei harmlos).
- Maven Central drosselt manchmal; Googles Spiegel `maven-central.storage-download.googleapis.com/maven2` geht.
- YouTube, Google Drive und Hugging Face sind nicht erreichbar; GitHub-Release-Downloads gehen, Uploads dorthin nicht.
- Für den Prototyp nötig: `pip install opencv-python-headless onnx onnxruntime scipy matplotlib`.
- WASB auf der CPU hier: ~0,15 s pro Bild (4 Kerne) → Videos über 1 min im Hintergrund laufen lassen.
- `cap.set(POS_FRAMES)` springt auf den Hartplatz-Videos 1 Bild daneben → zum Prüfen von vorn lesen.
