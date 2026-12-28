# Ballistic – Tennis-Tracking mit dem Handy

Ziel: eine Android-App (Galaxy S23), die mit der Handykamera Schlaggeschwindigkeit,
In/Out, Platzierung und Schlagart misst, automatisch mitzählt (inkl. 1./2. Aufschlag),
ATP-ähnliche Statistik führt und den letzten Ballwechsel auf Knopfdruck als
Highlight speichert.

**Stand (24.12.2026):** Es gibt zwei Apps fürs S23. **Ballistic** zählt von Hand (Tipp oder Fernauslöser) und führt die
Statistik. Die **Kamera-App** nimmt mit 120 fps auf, wertet Videos direkt auf dem Handy aus (Tempo, Aufsprünge, IN/OUT) und
zeigt sie in Zeitlupe. Die Kamera-Frage ist entschieden: **1080p mit 120 fps, −2 EV, aufnehmen und nach dem Match auswerten**.
Am PC läuft dieselbe Auswertung in einem Befehl (`python/tools/prototyp/`).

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
| Aufschläge und Punktanfänge aus der Ballspur | `python/ballistic/serves.py` | ✅ an Halle und Hartplatz gut, auf Sand lückenhaft; in der App ab v0.6.0 |
| Gewinner je Punkt mit Spielstand, als Vorschlag zum Bestätigen | `python/ballistic/points.py`, `Gewinner.kt` | 🔧 in der App ab v0.7.0; ehrlicher Test an einem neuen Video 10 von 15, seither verbessert |
| Spieler an der Kleidung unterscheiden, Seitenwechsel, Namen, Anzeigetafel im Video | `python/ballistic/players.py`, `Kleidung.kt`, `Anzeigetafel.kt` | 🔧 in der App ab v0.8.0; an zwei Hallenvideos richtig, ähnliche Kleidung ungeprüft |
| Statistik je Spieler mit Aufschlagkarte, Schnitt ohne Pausen, Clip je Punkt | `Statistik.kt`, `Schnitt.kt`, `Statistikfenster.kt`, `Export.kt` | 🔧 in der App ab v0.9.0; Zahlen an der Punktliste eines Spielers geprüft |
| Highlights, Export nach Wunsch, Karten der Schläge; Auswertung in C und im Hintergrund | `Exportfenster.kt`, `Arbeitsdienst.kt`, `kern/src/main/c/` | 🔧 in der App ab v0.10.0 / v0.11.0; 5-min-Video am S23 in 175 s |
| Vorhand/Rückhand an der Schulterdrehung beim Ausholen, sonst am Ball, auch für Linkshänder | `python/ballistic/strokes.py`, `Schlagart.kt`, `Haltung.kt` | 🔧 in der App ab v0.12.0, Schulterdrehung ab v0.32.0; ehrlicher Test an einem neuen Video: 191 richtig, 5 falsch, 44 offen |
| Volley, Tiebreak, Statistik je Satz, Filter beim Speichern (Breakbälle, längste Ballwechsel …) | `strokes.py`, `Punktetafel.kt`, `Punktfilter.kt` | 🔧 in der App ab v0.13.0 |
| Winner und Fehler je Spieler | `points.py`, `Gewinner.kt`, `Statistik.kt` | 🔧 in der App ab v0.15.0; Fehler meist richtig (25 von 28), Winner oft übersehen, zum Antippen |
| Spielstand trotz Fehlalarmen und übersehener Punkte, Spieler per Bild zuordnen | `points.py`, `players.py`, `Spielstand.kt`, `Spielerfrage.kt` | 🔧 in der App ab v0.16.0; an einem ganzen Match nachgerechnet, nur zum Teil geprüft |
| Die schnellsten Aufschläge, Vorhände und Rückhände | `Schnellste.kt` | 🔧 in der App ab v0.17.0; Tempo nicht mit Radar verglichen, bei 30 fps auf etwa 10 % genau |
| Abgebrochene Auswertung fortsetzen | `Zwischenstand.kt`, `Unterbrochen.kt` | 🔧 in der App ab v0.15.0; bitgleich zum Lauf ohne Abbruch |
| Ballwechsel → Fehlaufschlag / Punkt / Ass / Aus | `python/ballistic/rally.py` | ✅ synthetisch getestet |
| Zählung (Tiebreak, Match-Tiebreak, No-Ad, Seitenwechsel, Undo) | `python/ballistic/scoring.py` | ✅ getestet |
| ATP-Statistik (1st Serve %, Breakbälle, Rally-Längen, Tempo …) | `python/ballistic/stats.py` | ✅ getestet |
| App „Ballistic“: Zählung per Tipp/Fernauslöser, Ansage, Statistik, Verlauf | `android/ballistic/` | 🔧 gebaut, am S23 noch nicht ausprobiert |
| Zählung + Statistik in Kotlin, gegen Python geprüft | `android/core/` | ✅ getestet |
| Kamera-Test-App für das S23 (misst echte fps, Belichtung, Hitze) | `android/app/` | ✅ am S23 gemessen |
| Aufnahme 120 fps mit Ton in nummerierten Teilen | `android/app/` | 🔧 auf dem S23 kurz geprüft, Dauertest offen |
| Rechenkern in Kotlin (gleiche Ergebnisse wie Python) | `android/kern/` | ✅ getestet |
| Videos am Handy auswerten und in Zeitlupe ansehen | `android/app/` (`VideoActivity`) | ✅ läuft auf dem S23 |
| Kalibrierung aus Platzlinien inkl. Objektiv, Ballspur, geprüfte Schläge | `autocalib.py`, `lens.py`, `linking.py`, `shots.py` | ✅ getestet, an 3 echten Videos geprüft |
| Verrutschtes Handy ausgleichen, versetzte Kamera melden | `camera_motion.py`, `Kamerabewegung.kt` | 🔧 an einem echten Video geprüft, am S23 noch nicht |
| Video → Schlagliste (WASB als ONNX + klassische Erkennung) | `python/tools/prototyp/` | 🔧 Prototyp |
| Zweite Ereigniserkennung (globale Suche) mit bildgenauem Prüfdatensatz | `python/tools/prototyp/rally_search.py` | 🔧 Prototyp, noch nicht in der App |

Die Python-Module haben bewusst nur `numpy` als Abhängigkeit. Neues entsteht zuerst dort; der Kotlin-Kern
wird gegen Vergleichswerte daraus getestet (`python/tools/kern_referenz.py`, `./gradlew :kern:test`).

## Schnellstart (PC)

```bash
cd python
pip install numpy pytest opencv-python
python -m pytest -q                       # rund 120 Tests
python tools/demo_synthetic.py            # komplette Kette auf simulierten Ballwechseln
python tools/setup_check.py --compare     # Wie genau ist welche Kamera-Aufstellung?
python tools/setup_check.py --height 3 --behind 7 --png karte.png
```

Mit eigenem Video (sobald eine Ballspur als CSV vorliegt, z. B. `spur.csv` aus `prototyp/pipeline.py`):

```bash
python tools/calibrate.py --video match.mp4 --frame 100 --out calib.json   # Linien anklicken
python tools/analyze.py --calib calib.json --track ball.csv --fps 60 --video match.mp4 --out kontrolle.mp4
```

Videoauswertung mit Grafikkarte (Windows, Projektordner):

```powershell
py -3.12 -m venv .venv
.venv\Scripts\python -m pip install numpy scipy matplotlib pytest opencv-python-headless onnx onnxruntime-directml
```

`wasb_infer.py` und `tracknet_infer.py` nehmen die Grafikkarte dann automatisch –
Details und Messwerte im [Prototyp-README](python/tools/prototyp/README.md).

## Die App aufs S23

1. Auf GitHub unter **Actions → „Android-Apps“** den letzten Lauf öffnen und unten das
   Artefakt `ballistic-apk` herunterladen (ZIP mit `ballistic-debug.apk`).
2. APK aufs Handy kopieren und installieren. Kamera-Test-App und Ballistic sind zwei
   getrennte Apps und stören sich nicht.
3. **Neues Match** anlegen, auf den Spieler tippen, der den Punkt gewinnt. Wer mag, gibt danach
   an, wie der Punkt endete – nur dann füllen sich Asse, Winner und Fehler in der Statistik.

Vom Platz aus zählen (beim Anlegen oder über das Lautsprecher-Symbol einschalten): Bluetooth-Auslöser
oder Lautstärketaste, 1× = Punkt Spieler 1, 2× = Punkt Spieler 2, 3× = Aufschlagfehler, lang = zurück.
Die Ansage liest den Stand vor.

## Kamera-App aufs S23

1. Auf GitHub unter **Actions → „Android-Apps“** den letzten Lauf öffnen,
   unten das Artefakt `ballistic-kamera-test-apk` herunterladen (ZIP mit `app-debug.apk`).
2. APK aufs Handy kopieren und installieren („Installation aus unbekannten Quellen“
   für den Dateimanager einmalig erlauben).
3. Draußen bei Tageslicht, Handy auf Stativ: links **„Technik“**, dann **„Alle nacheinander“**.
4. **„Bericht teilen“** und den Text zurückgeben – daraus folgt die
   Architektur-Entscheidung (siehe unten).

Alternativ: Ordner `android/` in Android Studio öffnen und direkt aufs Handy spielen.

## Vorhandene Videos am Handy auswerten

1. Einmalig unter **„Technik“** auf **„Ballmodell laden (ZIP)“** und `ballistic-modell-2.zip` auswählen (die alte `ballistic-ki-test.zip` passt nicht mehr).
2. Unter **„Videos“** auf **„Video auswerten“**, Video wählen. Die vier Kreise mit ihrer Mitte auf die Linienkreuzungen ziehen, **„Linien anpassen“**.
   Die App sagt, wenn die Linien nicht zum Platz passen.
3. Bei SwingVision-Exporten den Haken **„SwingVision eingeblendet“** setzen, dann **„Auswerten“**.
4. Im Player (mit Ton bei 1×, ab v0.5.5): Tempo 0,05× bis 2×, Bild für Bild, Sprung zum nächsten Aufsprung, Platzkarte und In/Out.
   **„Anzeige“** blendet Ballspur, Platzkarte und Platzlinien ein und aus.
5. **„Export“** speichert das Video mit allem, was gerade eingeblendet ist, samt Ton in der Galerie (Ordner „Ballistic“): ganz, nur die Punkte, nur die Schläge oder nur die mit „☆“ markierten Highlights. Ab v0.13.0 auch gefiltert, etwa alle Breakbälle oder die 5 längsten Ballwechsel. Ab v0.14.0 zeigt eine Vorschau daneben gleich, was ausgewählt ist, ohne zu speichern. Ab v0.17.0 auch die 5 schnellsten Aufschläge, Vorhände oder Rückhände.
   Die Statistik gibt es ab v0.18.0 als langes Bild im Hochformat, je Satz oder fürs ganze Match: **„Statistik → Teilen → Als Bild“**.

Auswerten und Speichern laufen ab v0.11.0 weiter, wenn der Bildschirm ausgeht; am Ende kommt eine Benachrichtigung.
Schneller geht es ab v0.23.0 mit offener App: Der Bildschirm wird dann von selbst dunkel.
Ab v0.24.0 erkennt die App Vorhand und Rückhand auch an der Körperhaltung, wenn der Ball es nicht verrät. Dann steht ein Fragezeichen dahinter, denn das ist unsicherer.
Ab v0.24.1 kommt die App auch mit fremden, geschnittenen Videos besser zurecht (60 Bilder/s, wechselndes Licht). Meldet der Bericht, dass die Linien in einem Abschnitt nicht zum Platz passen, das Video bitte neu auswerten.
Beginnt das Video mitten im Spiel, tippst du ab v0.25.0 oben in der Punkteliste auf **„Anfang 0:0“** und gibst den Stand je Spieler ein. Spielt jemand immer mit Vorsprung, etwa ab 30:0, setzt du dort den Haken „Jedes Spiel beginnt mit diesem Stand“. **„Wer ist wer?“** daneben ordnet die Spieler neu zu, so oft du willst.
Ab v0.26.0 findet die App in geschnittenen Videos mehr Aufschläge und erkennt Vorhand und Rückhand häufiger, auch wenn vom vorderen Spieler unten die Beine fehlen. Schon ausgewertete Videos musst du nur öffnen.
Ab v0.27.0 fehlen in geschnittenen Videos kaum noch Punkte, und der Gewinner stimmt öfter. Auch dafür genügt Öffnen.
Ab v0.28.0 erkennt die App Schnitte auch, wenn die Kamera still steht und nur die Spieler springen. Dafür musst du das Video neu auswerten. Fehlt ein Punkt, wählst du beim Hinzufügen getrennt, wer aufschlägt und von wo.
Ab v0.29.0 gibt es zu knappen Bällen auf der vorderen Platzhälfte eine **Animation** bis zum Abdruck an der Linie: im Player der Knopf **„Animation“**, beim Speichern die Frage „Knappe Bälle als Animation zeigen?“ (alle oder nur die mit „☆“ markierten), in der Punkteliste der Filter „Knapper Ball“. Schon ausgewertete Videos musst du nur öffnen.
Ab v0.30.0 gibt es die Animation auch zu knappen Aufschlägen, dort auf beiden Platzhälften. Ein Ball mit „Beim Speichern dabei“ kommt immer mit ins Video, auch in Clips. Unter „Export → Highlights“ steht eine Liste: **Antippen** spielt den Ballwechsel, **★** nimmt ihn heraus oder wieder dazu.
Ab v0.31.0 zählt das Auftippen des Balls vor dem Aufschlag nicht mehr als Aufsprung und steht nicht mehr in der Liste der Animationen. Auch dafür genügt Öffnen.
Ab v0.31.1 bleiben beim Antippen eines Gewinners alle Spieler, wo sie stehen. Die Seiten tauschen nur **⇄**, die Bilder unter „Wer ist wer?“ und „Seitenwechsel“ im Menü ⋮. Ein Bild, das du mit „?“ markierst, kommt nicht noch einmal.
Ab v0.32.0 erkennt die App Vorhand und Rückhand daran, wie die Schultern beim Ausholen gedreht sind. Es sind deutlich weniger falsch und weniger offen; ein Fragezeichen steht nur noch, wenn sie sich nicht sicher ist. Das Auswerten dauert dafür etwas länger. Schon ausgewertete Videos musst du nur öffnen, das Video muss dafür noch auf dem Handy sein.
Ab v0.33.0 hat die App ein neues, dunkles Aussehen. Links steht immer dieselbe Leiste: auf dem Startbildschirm Videos, Aufnehmen und Technik, im Video Punkte, Statistik, Export und Bericht. Fragen erscheinen rechts neben dem Video. Auf den Karten hat jede Schlagart eine eigene Form: Kreis Vorhand, Quadrat Rückhand, Dreieck Aufschlag, Raute nicht erkannt. Beim Aufnehmen warnt ein gelbes Feld, wenn das Handy zu heiß wird oder der Speicher knapp ist.
Ab v0.35.0 findet die App in geschnittenen Videos mehr Punkte und verwechselt seltener, wer aufschlägt; Aufschläge, die nicht zu sehen sind, ergänzt sie ohne Tempo. Auch dafür genügt Öffnen, deine Angaben bleiben.
Ab v0.36.0 misst die App das Tempo beim Aufschlag genauer: Ist der Ballwurf zu sehen, zählt der Augenblick, in dem er endet. Schon ausgewertete Videos musst du nur öffnen. Neu unter „Export“ ist das **„Kurzvideo“** von höchstens 1:00 oder 1:30 min: der längste Ballwechsel, ein Highlight (oder der zweitlängste), der härteste Aufschlag, ein knapper Ball mit Animation und die schnellste Vorhand und Rückhand. **Antippen** spielt eine Szene, der **Haken** nimmt sie heraus, **⇄** nimmt die nächstbeste. Seit v0.37.0 sagt vor jeder Szene ein kurzer animierter **Titel**, was kommt, zum Beispiel „Längster Ballwechsel · 23 Schläge“; abschalten kannst du das mit „Titel vor jeder Szene“. Seit v0.38.0 läuft jeder Ballwechsel darin ohne Ballspur; den Siegschlag und den härtesten Aufschlag gibt es danach in **Zeitlupe**, und dort blendet sich die Ballspur ein („Danach Zeitlupe, wo sie lohnt“). Ab v0.39.0 gehört auch ein **Break** dazu, und neben 1:00 und 1:30 min gibt es die **„Match-Highlights“**: Satz für Satz die längsten Ballwechsel, deine Highlights, alle Breakbälle und der Satzgewinn, nach jedem Satz und am Ende eine **Statistiktafel**. Ab v0.40.0 bleibt deine Zusammenstellung stehen: Nimmst du eine Szene heraus, dazu oder tauschst du sie, ändert sich nur noch die Zeit oben. Die **Uhr** neben einer Szene schaltet ihre Zeitlupe an oder aus, unter **„Ballspur“** wählst du „Aus“, „In der Zeitlupe“ oder „Immer“, und die Vorschau zeigt auch Zeitlupe und Animation.
Ab v0.41.0 fliegt in der Animation zu knappen Bällen ein Tennisball mit Naht, der sich dreht (die Drehung ist gezeichnet, nicht gemessen). In Videos mit 30 Bildern je Sekunde gehen sehr schnelle Aufschläge von vorn seltener verloren; dafür genügt Öffnen. Beim Tempo gilt dort weiter: Ein einzelner Aufschlag kann 10 bis 15 % danebenliegen, besonders wenn das Netz den Aufsprung verdeckt.

Ab v0.42.0 lässt sich ein Video mit dem Eimer aus der Liste entfernen: Gelöscht wird nur die Auswertung, das Video bleibt auf dem Handy. Im Kurzvideo kommt jeder Punkt höchstens einmal vor, und auch um den schnellsten Schlag ist der ganze Ballwechsel zu sehen; dafür gibt es zusätzlich 2:00 min. Unter „Einstellungen“ stellst du ein, wie lange Titel und Statistik stehen.

Ab v0.43.0 steht in der Statistik unter „Aufschlag“ auch die **mittlere Abschlaghöhe** je Spieler, auf etwa 10 cm genau; ein „~“ heißt, dass sie aus weniger als fünf Aufschlägen stammt. Schon ausgewertete Videos musst du dafür nur öffnen. In der Animation zu knappen Bällen hat das Netz jetzt Maschen, einen Mittelgurt und Pfosten.

Ab v0.44.0 läuft in Kurzvideo und Match-Highlights jeder Ballwechsel nach dem letzten Schlag noch 5 Sekunden weiter; unter „Einstellungen“ sind 2 bis 8 möglich. Die Titel verraten nicht mehr, wie es ausgeht: Dort steht **„Breakball“** oder **„Satzball“**, auch bei abgewehrten, und der Spielstand springt erst nach dem letzten Schlag um. Auf Wunsch beginnt das Video mit einem **Vorspann**: wer gegen wen, Datum und Ort. Beim Einschalten fragt die App danach, mit dem Stift änderst du es.
Bricht die Auswertung ab (Akku leer, App beendet, „Abbrechen“), geht sie ab v0.15.0 an derselben Stelle weiter: **„Auswertung fortsetzen“** auf dem Startbildschirm. Verloren geht höchstens die letzte Minute.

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
