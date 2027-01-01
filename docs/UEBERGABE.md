# Übergabe – Stand 28.12.2026

Diese Datei fasst alles zusammen, was ein neuer Chat wissen muss, um nahtlos weiterzumachen.
Seit dem 23.12.2026 sind die beiden früheren Arbeitsstränge zusammengeführt: Kamera-App mit Videoauswertung
(`claude/awesome-pascal-w65lxt`, bis v0.5.3) sowie Zähl-App und zweite Ereigniserkennung (`claude/relaxed-hypatia-7ulnse`).
Neues immer auf dem Hauptbranch aufbauen. Kommunikation mit dem Nutzer auf Deutsch.
**Arbeitsstränge** (Stand 26.12.2026): Schlagarten und Oberfläche sind mit v0.32.0 bis v0.33.1 im Hauptbranch, Tempo ist beendet und nicht übernommen, „Punkte und Gewinner“ ist seit dem 27.12.2026 mit v0.36.0 im Hauptbranch. Alle vier sind beendet. Aufteilung, Zweige und Regeln in [PARALLEL.md](PARALLEL.md).
**Nächstes Thema** (nur Ideen, wartet auf den Nutzer): Kamera hoch aufhängen, Linien selbst finden, „Ding“ wenn es passt: [EINRICHTEN.md](EINRICHTEN.md).
**Garmin-Uhr** (Versuch, Zweig `claude/exciting-shannon-l4uwa6`): zählt an der echten Uhr, überträgt ans Handy, die Punkteliste kann die Punkte übernehmen, ab 0.44.1-uhr3 startet und stoppt die Uhr das Video und holt ein Kamerabild (läuft an der echten Uhr). Ab 0.44.1-uhr4 nimmt die App bei ausgeschaltetem Bildschirm auf, in HEVC mit weniger Speicher und wahlweise 60 Bildern ([AUFNAHME.md](AUFNAHME.md)); geht am S23 zu Hause. Ab 0.44.1-uhr5 hält die Pause an der Uhr auch das Video an, und Netzroller zählen nicht mehr als 2. Aufschlag; an der echten Uhr noch nicht ausprobiert. Ab 0.44.1-uhr6 wertet die App alle Teile eines Spiels als ein Video aus ([AUFNAHME.md](AUFNAHME.md), „Ganzes Spiel auswerten“); am S23 noch nicht ausprobiert. Es fehlt ein echtes Spiel mit Video und Uhr zugleich. Stand, Messungen und Ausbau: [GARMIN.md](GARMIN.md).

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

**Python-Kern** (`python/ballistic/`, nur numpy, 247 Tests grün, Vorlage für den Kotlin-Kern):
`court.py` (Geometrie, In/Out, Aufschlagfelder), `camera.py` (Kamera aus Boden-Homographie),
`physics.py` (Flug mit Luftwiderstand + Magnus), `trajectory.py` (Aufsprünge/Schläge aus 2D-Spur,
Aufsprung als 3D-Anker), `rally.py` (Fehler/Punkt/Ass), `scoring.py` (Zählung inkl. Tiebreak, Undo),
`stats.py` (ATP-Statistik), `io.py` (Kalibrierung JSON, Spur-CSV), `lens.py` (Objektiv), `autocalib.py`
(Kamera + Objektiv aus Platzlinien, 5 grobe Punkte genügen), `linking.py` (Ballspur aus Kandidaten),
`arcs.py` (freie Flugstücke, Flugrichtung → Schläge), `shots.py` (Tempo je Schlag, geprüfte Aufsprünge, IN/OUT/ZU KNAPP/UNKLAR; Aufsprung und Schlag auch
aus dem Knick der Bildspur, Flugbahn dann ab dem Spielerstandort), `camera_motion.py` (verrutschtes Handy ausgleichen),
`serves.py` (Aufschläge und Punktanfänge, seit v0.6.0 auch in der App), `points.py` (Punktende, Gewinner, Abgleich mit dem Spielstand; seit v0.7.0 auch in der App),
`players.py` (Spieler an der Farbe des Oberteils unterscheiden, daraus Seitenwechsel; seit v0.8.0 auch in der App),
`sound.py` (Trefferzeit der Aufschläge aus dem Schlagton; seit v0.21.0 auch in der App).
Jeder erkannte Schlag trägt `ShotMetrics` (`trajectory.py`): Abfluggeschwindigkeit (= Höchstwert direkt nach
dem Schläger, wie Radar/Hawk-Eye), Ø-Tempo, Tempo vor dem Aufsprung, Treffpunkt-Höhe und Abstand zur
Grundlinie, Netzüberquerung, Scheitelhöhe, Spin. Die Pipeline schreibt `schlaege.csv` und
markiert Schläge, deren Aufsprung nicht zu sehen war, als „geschätzt“; manche haben gar kein messbares Tempo.
Werkzeuge: `python/tools/` (`setup_check.py`, `calibrate.py`, `analyze.py`, `demo_synthetic.py`, `bench_fit.py`).

**Kotlin-Rechenkern** (`android/kern/`, ohne Android, `./gradlew :kern:test`): Kalibrierung, Ballsuche, Ballspur, 3D-Flug,
In/Out, Aufschläge (`Aufschlaege.kt`), Gewinner (`Gewinner.kt`, `Spielstand.kt`), Animation zu knappen Bällen (`KnapperBall.kt`), Spieler (`Kleidung.kt`), Punkteliste mit Angaben des Nutzers und Tiebreak (`Punktetafel.kt`), Filter (`Punktfilter.kt`), schnellste Schläge (`Schnellste.kt`), `Auswerter` (Bild für Bild → Ergebnis), `Zwischenstand` (sichern und fortsetzen). Port von `python/ballistic` und `prototyp/detectors.py`. Neues zuerst in
Python ändern, dann übertragen und mit `python/tools/kern_referenz.py` die Vergleichswerte neu erzeugen.

**Kamera-App** (`android/app/`, v0.45.0, APK per GitHub Actions „Android-Apps“, Artefakt `ballistic-kamera-test-apk`, fester
Debug-Schlüssel). Die Videoauswertung lief mit v0.4.1 auf dem S23, aber nur mit 3 Bildern je Sekunde:
- `VideoActivity`: vorhandenes Video wählen → Platz einpassen (`KalibrierAnsicht`) → auswerten (`Modell` = WASB auf dem KI-Chip,
  sonst Prozessor) → Player (`Abspieler`, `Einblendung`) mit 0,05×–2×, Einzelbild, Aufsprung-Sprung, Platzkarte, Knöpfe „Anzeige“ und „Export“.
  Ergebnisse liegen als JSON in `filesDir/auswertungen`. Seit v0.11.0 läuft die Auswertung als Dienst weiter, wenn die App nicht vorn ist.
- Aufnahme mit Ton (`Tonaufnahme`) in nummerierten Teilen (`Teilschreiber`): alle 5 min oder per Lauter-Taste. Auf dem S23
  5 s lang geprüft: Datei mit Ton entsteht (kein ungefiltertes Mikrofon, daher Quelle CAMCORDER). Teilwechsel dort noch offen.
- **v0.45.0** (auf `claude/exciting-shannon-l4uwa6`, als 0.45.0-uhr10 mit Garmin-Teil; Gerätetest grün, Lauf 53201939126; am S23 gelaufen, fast dieselben Zahlen wie am PC): Findet die App den hinteren Spieler vor einem Schlag weder an der Bewegung noch neben dem Ball, sucht ihn ein kleiner Personenfinder (YOLOX-nano, 3,7 MB, Apache 2.0, beim Bauen geladen) auf der ganzen Platzbreite. Vorhand und Rückhand hinten
  an vier Entwicklungsvideos 336 / 0 / 14 statt 296 / 3 / 51 (richtig / falsch / offen), vorn unverändert. Am S23 9 s mehr für 24 min Video. Format 29. Näheres: [strang_2.md](strang_2.md), „Breite Suche“.
- **v0.44.1** (auf `claude/relaxed-brown-79lf9d`, am 28.12.2026 an den Nutzer geschickt; Gerätetest grün, Lauf 52274127669, zweiter Anlauf, 28 Prüfungen; am S23 noch nicht gelaufen): In der Szenenliste steht der Ausgang („Break“, „abgewehrt“, „Satzgewinn“) jetzt vorn in der zweiten Zeile. In 0.44.0 stand er hinten und war auf dem Handy abgeschnitten; im Video ändert sich nichts
- **v0.44.0** (auf `claude/relaxed-brown-79lf9d`, am 28.12.2026 an den Nutzer geschickt; Gerätetest grün, Lauf 52270645593, 28 Prüfungen; am S23 noch nicht gelaufen): **Highlights laufen zu Ende, die Titel verraten nichts, Vorspann mit Namen, Datum und Ort.** Wünsche des Nutzers vom 28.12.2026, nachdem er die Match-Highlights am S23 gespeichert hatte
  - **Zu frühes Ende, zwei Ursachen:** Jede Szene endete 2 s nach dem letzten erkannten Schlag, und der Wischer zum nächsten Titel verdeckte davon 0,45 s. Und in den Match-Highlights kam die Zeitlupe schon 1 s nach dem letzten Schlag, mitten in die Szene (`Schnitt.einschub`); im Kurzvideo kam sie schon immer am Ende
  - **Jetzt** geht es 5 s weiter (`Kurzvideo.WEITER`, einstellbar 2 bis 8 s: „Ende: Sekunden nach dem letzten Schlag“), Zeitlupe und Animation kommen am Ende der Szene (`Kurzvideo.nach`). Beginnt kurz danach der nächste Punkt (geschnittene Videos), endet die Szene spätestens, wo dessen Szene beginnt, aber nie früher als bisher. In der Halle (9 min) kommt nach dem letzten erkannten Schlag manchmal noch einer: bei Punkt 5 schlägt der vordere Spieler 2 s danach noch einmal
  - **Preis:** Die Match-Highlights des 74-min-Matches werden 45 s länger (6:34 → 7:19 min), geschnittene Videos 0 bis 19 s. Im Kurzvideo von 1:30 min fehlt dafür in zwei der sieben Testvideos eine Szene; bei 2:00 min sind es überall fünf oder sechs
  - **Titel verraten nichts** (`Anlass.text`, `Titelkarte.wert`): „Breakball“ und „Satzball“ mit „Chance für Anna“, egal wie es ausgeht. Damit „Satzball“ nicht immer Satzgewinn heißt, sind auch die abgewehrten dabei (`Anlass.SATZBALL`; in den Testvideos null bis vier Szenen mehr). Wie es ausging (`Anlass.ausgang`), steht nur in der Liste der App: „Break“, „abgewehrt“, „Satzgewinn“
  - **Spielstand** im Kurzvideo und in den Match-Highlights springt erst 1,5 s nach dem letzten Schlag um (`Schnitt.spannend`), nicht schon nach dem vermuteten Ende. Vorher stand er im 74-min-Match in 3 von 16 Szenen schon vor dem letzten Schlag da, in geschnittenen Videos in bis zur Hälfte. Player und die übrigen Exporte sind unverändert
  - **Vorspann** (`Vorspann.kt`, `Titelkarte.vorspann`; Zeile über den Szenen, aus, bis man ihn einschaltet): fragt beim ersten Mal nach Namen, Datum und Ort und merkt es sich je Video (`Wertung.vorspann`). Vorbelegt sind die Namen aus der Punkteliste, der Ort vom letzten Mal und der Tag aus dem Dateinamen, sonst aus dem Video. Ist er beim nächsten Video noch an, fragt „Speichern“ noch einmal. Die Namen gelten nur dort, dürfen also ausführlicher sein. Er steht 5 s (einstellbar) und zählt zur Länge
  - **Nicht geändert:** Bei „Punkt für Punkt“ kommt eine Animation weiter 1 s nach dem letzten Schlag, danach läuft der Punkt zu Ende
- **v0.43.0** (auf `claude/relaxed-brown-79lf9d`; am S23 noch nicht gelaufen): **Netz mit Maschen, Mittelgurt und Pfosten in der Animation, mittlere Abschlaghöhe je Spieler in der Statistik.** Beides am 28.12.2026 vom Nutzer so gewählt: Variante A, und die Treffhöhe „einmal nur für die Service“
  - **Netz** (`Platzzeichner.BODEN`, Vorlage `knapper_ball.py`): je Bildpunkt im Grafikchip gerechnet, Sehstrahl gegen die Ebene y = 0 und die beiden Rohre. Fäden von 3,2 mm alle 4,5 cm; sind sie feiner als ein Bildpunkt, bleibt ein gleichmäßiger Schleier, damit nichts flimmert. Den Schleier und den Strich aus Dreiecken gibt es nicht mehr. Wände, Schiedsrichterstuhl und Bänke (Varianten B und C) will er nicht; der Entwurf dazu steht in `python/tools/prototyp/platz_vorschlag.py` bis Commit 3600566
  - **Abschlaghöhe** (`Abschlaghoehe.kt`, Vorlage `contact.py`, 36 Vergleichswerte `abschlag` in `referenz.txt`): Bahn des Balls 0,16 s vor und nach dem Treffen, jeweils bis zum Treffen verlängert; der Sehstrahl dorthin schneidet die Ebene knapp vor der Grundlinie. Gerechnet wird beim Öffnen aus der gespeicherten Ballspur (`Ergebnis.ball`), deshalb gilt sie auch für alte Auswertungen und kostet beim Auswerten nichts. Nur für Aufschläge mit gemessenem Flug, bei den anderen ist manchmal auch der Augenblick des Treffens nur erschlossen
  - **In der Statistik** steht der Median („Mittlere Abschlaghöhe“, auf 10 cm), mit „~“ bei weniger als fünf Aufschlägen. Hervorgehoben wird niemand: Höher heißt nicht besser. Fehler zählen mit
  - **Wie gut sie ist:** An sieben Videos sind 73 von 131 (Fernsehschnitt) bis 27 von 27 Aufschlägen messbar. Derselbe Spieler kommt vorn und hinten auf Werte, die in den ungeschnittenen Videos 0 bis 0,17 m auseinanderliegen, hinten meist etwas tiefer. Eine nachgemessene Höhe zum Vergleich fehlt; an künstlichen Aufschlägen liegt sie höchstens 10 cm daneben
  - **Geprüft:** Gerätetest grün (Lauf 52255966291, 28 Prüfungen), Fotos angesehen. Er misst jetzt auch Pfosten und Gurt an ihrem Ort und die bekannte Abschlaghöhe des Testvideos (2,59 statt 2,60 m). Der Grafikcode lief zusätzlich am PC im Browser gegen `knapper_ball.py`: gleich bis auf die Kanten
  - **Offen:** Im Emulator (rechnet ohne Grafikchip) dauert das Speichern der Animation doppelt so lang, 48 statt 24 s für 447 Bilder. Am S23 nicht gemessen. Ruckelt es dort, `netz`, `pfosten` und den Schatten in `BODEN` früh überspringen, wo nichts davon im Bild ist
- **v0.42.0** (auf `claude/relaxed-brown-79lf9d`; am S23 noch nicht gelaufen): **Auswertungen aus der Liste entfernen, im Kurzvideo jeder Punkt nur einmal und mit ganzem Ballwechsel, Zeiten einstellbar.**
  - **Liste der Videos:** Der Eimer hinter jedem Video löscht nach einer Rückfrage Auswertung, Angaben, Messdaten und Bilder (`Ergebnis.entferne`), nie das Video selbst. Läuft dort gerade eine Auswertung, geht es nicht. Auch eine unterbrochene Auswertung lässt sich so verwerfen
  - **Jeder Punkt nur einmal** (`Kurzvideo.jePunkt`): Alle Szenen aus demselben Punkt sind ein Teil, der sie alle umfasst, mit einem Titel („Längster Ballwechsel + Schnellste Vorhand“) und einer Zeitlupe. Bis 0.41.0 konnten vom selben Punkt zwei Stücke kommen, wenn vom längsten Ballwechsel nur das Ende dabei war. Highlight und Break weichen lieber auf einen anderen Punkt aus; der härteste Aufschlag bleibt der härteste. Beim Tauschen kommen nur Punkte, die noch nicht dabei sind, außer dem besten Schlag seiner Art
  - **Ganze Ballwechsel** auch um den schnellsten Schlag. Nur der längste (25 s), ein langes Break (12 s) und der knappe Ball dürfen gekürzt sein, wenn der Platz fehlt. Weil das mehr Zeit braucht, kommt der zweitlängste Ballwechsel jetzt zuletzt an die Reihe, und es gibt 2:00 min. An den sieben Videos passt die schnellste Vorhand bei 1:30 min in fünf hinein, bei 2:00 min in allen
  - **„Einstellungen“** neben „Wie lang höchstens?“ (`Tafelzeiten`): Titel 1,5 bis 4 s (Vorgabe 2,5 statt 1,4), Statistik nach einem Satz und am Ende 6 bis 20 s (Vorgabe 10 und 12 statt 6 und 8). Gleich gemerkt; die Auswahl der Szenen bleibt. Die Wischer dauern 0,45 und 0,5 s statt 0,35 und 0,4 s
  - **Geprüft:** Im ersten Gerätetest (Lauf 52250116172) war nur „Zeitlupe in der Vorschau“ rot. Das lag am Test: `tippe()` kam erst zurück, als sie schon fertig war (das Foto zeigt ihr letztes Bild). Jetzt liest er ab dem Antippen jedes gezeigte Bild mit. Danach grün (Lauf 52253622064). Nicht einzeln verschickt, steckt in 0.43.0
  - **Gemessen (Laufwege und Treffhöhen; davon ist seit 0.43.0 nur die Höhe beim Aufschlag eingebaut):** `python/tools/prototyp/wege_hoehen.py` an fünf Videos. Beides kommt aus Daten, die schon da sind (Ballspur, Spielerkästen, Kamera), also ohne weiteren Lauf der Netze. Eine unabhängige Wahrheit zum Vergleich fehlt
    - **Treffhöhe beim Aufschlag:** fast immer messbar (38 von 49 bis 71 von 75), im Mittel 2,5 bis 2,9 m, Streuung meist 0,10 bis 0,20 m. Die 2,70 m, mit denen die App das Tempo rechnet, sind weiter eine Annahme
    - **Treffhöhe der Schläge:** vorn bei 56 bis 75 % messbar, hinten bei 16 bis 55 %, im Mittel 1,0 bis 1,5 m. Zwischen vorn und hinten liegen bis 0,5 m, vermutlich wegen des geschätzten Standorts. Vor einem Einbau zuerst das klären
    - **Laufweg:** im Mittel 6 bis 14 m je Punkt. Brauchbar bei 3,4 m Kamerahöhe (gerade und ungerade Bilder 4 % auseinander, Nachbau 6 bis 9 % zu kurz). Bei 1,3 bis 1,8 m Höhe ist der hintere Spieler zu selten gut zu sehen (auf dem Hartplatz in 0 von 37 Punkten), einzelne Werte sind unglaubwürdig (48 m)
- **v0.41.0** (auf `claude/relaxed-brown-79lf9d`; am S23 noch nicht gelaufen): **Tennisball mit Naht in der Animation, schnelle Aufschläge bei 30 Bildern/s gehen nicht mehr verloren.**
  - **Ball** (`Tennisball.kt`): neongelb mit weißer Naht, vom Nutzer am 27.12.2026 aus drei Varianten gewählt (B; ein erster Entwurf mit Flecken und Fransen war ihm zu dreckig). Maßstäblich, dreht sich vorwärts; die 1800 Umdrehungen je Minute sind angenommen, nicht gemessen. Vor größeren Änderungen an der Animation will er erst ein Beispiel sehen.
  - **Verkettung** (`link_track`, `Verknuepfung.spur`): Drei Bilder mussten auf 9 px genau (30 fps) auf einer Geraden mit gleichen Schritten liegen, sonst begann keine Spur. Ein Aufschlag von vorn wird im Bild aber von Bild zu Bild um bis zu 30 % langsamer; fehlte er in einem Bild, ging er ganz verloren (gerechnet schon ab 170 km/h). Jetzt darf er in Flugrichtung bremsen, wenn das Netz ihn in allen drei Bildern sah und er seitlich höchstens 3 px abweicht. An den sieben Testvideos: Punkte und Aufschläge gleich, Gewinner mit Spielstand 393 statt 395 von 494 (nur im geschnittenen Sandvideo, dessen Spielstand bei jeder kleinen Änderung um einige Punkte schwankt), als sicher gemeldet und falsch 18 statt 19. Ohne die Bedingung mit dem Netz oder mit pauschal mehr Toleranz war es schlechter.
  - **Geprüft:** Gerätetest grün (Lauf 52133306266), Fotos angesehen, APK am 27.12.2026 an den Nutzer geschickt. Den Ball im Flug zeigte keines der Fotos, seitdem macht der Test eigene (`animation_ball_…`).
- **v0.40.0** (auf `claude/relaxed-brown-79lf9d`; am S23 noch nicht gelaufen): **Kurzvideo selbst zusammenstellen, Vorschau mit Zeitlupe und Animation, fester Belag in der Animation.** Rückmeldungen des Nutzers zu 0.39.0 vom 27.12.2026.
  - **Die Auswahl bleibt stehen** (`Exportfenster.wahl`, `Kurzvideo.stelleZusammen`): Haken, Tauschen und Zeitlupe ändern nur diese eine Szene und die Zeit oben. Das Video darf dadurch länger werden als gewählt, dann steht ein Hinweis da. Neu vorgeschlagen wird nur bei anderer Länge oder neuen Highlights, und dabei bleibt, was der Nutzer selbst entschieden hat (`plane(laenge, fest)`).
  - **Zeitlupe je Szene:** Uhr-Knopf in jeder Zeile, auch bei den Match-Highlights. Der Haken „Danach Zeitlupe, wo sie lohnt“ setzt alle auf einmal.
  - **Mehr vom Ballwechsel:** Schnellste Vorhand und Rückhand sowie Aufschläge zeigen bis zu 10 s rund um den Schlag, bei wenig Platz bis zu 4 s davor und danach; kürzere Ballwechsel ganz. An den Messdaten der sieben Videos 6 bis 10 s statt rund 3 s; in Halle 74 min passt bei 1:30 keine der beiden mehr von selbst hinein.
  - **Ballspur** im Kurzvideo: „Aus“, „In der Zeitlupe“ (Vorgabe) oder „Immer“. In der Zeitlupe ist es jetzt dieselbe Spur wie im Player, sie blendet sich ab dem Schlag ein; der ganze gezeichnete Flug aus 0.38.0 ist weg.
  - **Vorschau zeigt alles:** `Ablauf` legt fest, was wann kommt, der `Abspieler` spielt `Strecke`n (Bilder, Tempo, Halte davor). Zeiten und Balken gelten für das neue Video. Zeitlupe kostet nichts extra. Für eine Animation legt `Filmbild` nur so lange eine zweite Bildfläche mit eigenem Decoder darüber (`Filmspieler`, derselbe wie im Fenster „Knapper Ball“). `Filmstueck.aus` bestimmt die Reihenfolge für Vorschau und `Export` gemeinsam. Die Zeitlupe ist in der Vorschau stumm.
  - **Belag wechselte die Farbe:** Am S23 war derselbe grüne Hallenboden beim zweiten Abspielen einer Animation lila. Die Farbe kam bis dahin aus einem einzigen Bild, dem ersten nach dem Sprung, und bei jedem Abspielen neu. Jetzt ist es der Median aus fünf Bildern, und „Nochmal“ nimmt dieselben Farben. **Die Ursache ist nicht bewiesen:** vermutet ist ein fehlerhaftes erstes Bild des Decoders. Der Gerätetest spielt denselben Ball dreimal und vergleicht.
  - **Radarvergleich:** Im fremden Fernsehvideo mit eingeblendetem Radar erkennt 0.39.0 am S23 den ersten Aufschlag mit rund 191 km/h, das Radar zeigte 188 (0.35.0: rund 162). Ein Wert, mehr nicht. Warum er bei einem Lauf mit 0.36.0 fehlte, ist offen, dessen Messdaten gibt es nicht.
  - **Geprüft:** Gerätetest grün (Lauf 52131643742). Zwei Läufe davor waren rot, beide Male lag es am Test: Das Exportfenster arbeitet mit einer Kopie der `Anzeige`, der Test las das Original. Nicht einzeln verschickt, steckt in 0.41.0.
- **v0.39.0** (auf `claude/relaxed-brown-79lf9d`; am S23 noch nicht gelaufen): **Break im Kurzvideo, Match-Highlights Satz für Satz, echte Abtastrate des Mikrofons.** Wünsche des Nutzers vom 27.12.2026.
  - **Break** (`Anlass.BREAK`): im Kurzvideo nach Highlight das Wichtigste; gezeigt wird das Break mit den meisten Schlägen, höchstens die letzten 12 s, solange kein Platz übrig ist. Doppelfehler zum Break kommen nicht infrage. Der zweitlängste Ballwechsel ist seitdem immer ein anderer Punkt als das Break.
  - **Match-Highlights** (`Kurzvideo.planeMatch`, `Matchliste.kt`; dritte Wahl unter „Wie lang höchstens?“): keine Grenze für die Länge. Je Satz die drei längsten Ballwechsel, alle Highlights, alle Breakbälle (gewonnene heißen „Break“) und der Punkt zum Satzgewinn, in der Reihenfolge des Matches. Der viert- und fünftlängste stehen zum Dazunehmen in der Liste. Über dem Titel steht der Spielstand („1. Satz · Anna 4:3 Ben“).
  - **Statistiktafel** (`Statistikkarte.kt`, `Statistik.kurz`): 6 s nach jedem Satz, 8 s am Ende für das Match; bei nur einem Satz nur am Ende. Asse, Doppelfehler, 1. Aufschlag im Feld, Punkte mit 1. und 2. Aufschlag, Breakbälle genutzt, Punkte gewonnen. Antippen in der Liste zeigt sie in der Vorschau. Schalter „Statistik nach jedem Satz und am Ende“, Vorgabe an.
  - `Wischkarte` ist die gemeinsame Grundlage von Titel und Tafel. `Export` und `Vorschau` nehmen je Bereich eine Liste von Karten davor und eine nach dem letzten (`Titelkarte.zu`). Unter einer Tafel läuft der Ton des Platzes weiter; endet das Video vorher, ist es unter ihr still.
  - An den Messdaten der sieben Videos werden die Match-Highlights 1:27 bis 5:51 min lang (3 bis 20 Szenen). Ein Break steht in fünf der sieben Kurzvideos, in den übrigen zwei gab es keines mit Ballwechsel.
  - Grenzen: Break, Satz und Statistik hängen am erkannten Spielstand; falsch gezählte Punkte berichtigt der Nutzer in der Punkteliste. Die Quote „1. Aufschlag im Feld“ ist an geschnittenen Videos weiter zu hoch. Endet das Video vor dem letzten Punkt, gibt es keinen Satzgewinn.
  - **Mikrofon** (`Mikrofon` in `Tonaufnahme.kt`): Das Protokoll einer Aufnahme nennt jetzt, was das Mikrofon wirklich liefert (`activeRecordingConfiguration`), vorher stand dort fest „48 kHz“. Neu im Kameratest: „Mikrofon: welche Abtastrate?“ probiert 48, 96 und 192 kHz. **Aufgenommen wird weiter mit 48 kHz:** Ein Wert dauert 0,02 ms, die Trefferzeit aus dem Ton streut um 3 bis 12 ms, und ausgewertet wird nur bis 6 kHz in Schritten von 2 ms. Die Laufzeit des Schalls (343 m/s, vom Treffpunkt zur Kamera) ist seit v0.21.0 je Aufschlag abgezogen; Hitze oder Kälte ändern daran bei 30 m höchstens 3 ms.
  - **Gerätetest grün** (Lauf 52099791385, Stand fc140fb; Statistiktafel, Titel und Zeitlupe im gespeicherten Video geprüft; der Emulator liefert bei 48, 96 und 192 kHz immer 48 kHz), Fotos angesehen, APK am 27.12.2026 an den Nutzer. Ein ganzes Match-Highlight-Video wurde noch nicht gespeichert, nur seine Bestandteile. Offen: Ja zum Hauptbranch, Ergebnis des Mikrofontests am S23.
- **v0.38.0** (auf `claude/relaxed-brown-79lf9d`; am S23 noch nicht gelaufen): **Zeitlupe mit Ballspur im Kurzvideo**, Wunsch des Nutzers vom 27.12.2026 („zuerst ohne die Ballspur, dann in Slow-Mo, und dort die Ballspur einfaden“).
  - Im Kurzvideo ist die Ballspur im normalen Lauf immer aus, der Schalter dafür fehlt dort. Platzlinien, Spielstand usw. gelten wie eingestellt, auch in der Zeitlupe.
  - **Was langsam kommt** (`Kurzszene.lupe`, `Zeitlupe`): bei Ballwechseln und Highlights der letzte Schlag, wenn der Punkt nicht mit einem Fehler endete (auch bei offenem Ende, denn Winner von vorn meldet die App nicht selbst), und der härteste Aufschlag. Schnellste Vorhand und Rückhand nur, wenn noch Platz ist. Nicht, wo ohnehin die Animation zum knappen Ball läuft.
  - 0,3 s vor dem Schlag bis 0,4 s nach dem Aufsprung, Tempo 25 / Bildrate, mindestens ein Drittel, höchstens die Hälfte. Ein Wischer führt hin und zurück, darunter läuft der Ton des Platzes normal weiter. `Zeitlupenfilm.kt` malt, `Anzeige.flugAb` zeichnet den ganzen Flug. Die Vorschau zeigt die Zeitlupe nicht. Schalter „Danach Zeitlupe mit Ballspur“, Vorgabe an.
  - An den Messdaten der sieben Videos kommen bei 1:30 min ein bis vier Zeitlupen dazu (62 bis 90 s), in einem Video weicht dafür die schnellste Rückhand. Bei 1:00 min sind es ein bis drei.
  - **Gerätetest grün** (Lauf 52094722908, zweiter Anlauf, Stand 7706f17; Kurzvideo 12,22 s, geplant 12,21 s; Ballspur an 100 % der Ballorte), Fotos angesehen, APK am 27.12.2026 an den Nutzer. Der erste Anlauf brach nach zehn Minuten mitten in einem Foto ab, ohne erkennbaren Absturz der App; Ursache offen.
- **v0.37.0** (auf `claude/relaxed-brown-79lf9d`; am S23 noch nicht gelaufen): **Titel im Kurzvideo**, Wunsch des Nutzers vom 27.12.2026 („kurze Überblendung im ATP-Stil, mit was jetzt kommt“).
  - Vor jeder Szene wischen schräge Streifen das Bild zu (0,35 s), dann steht 1,4 s lang da, was kommt („Längster Ballwechsel · 23 Schläge“), dann wischen sie wieder auf (0,4 s). Farben der Spielstandstafel, keine Zeichen der ATP. Nur die 1,4 s verlängern das Video (`Kurzvideo.TITEL`), sie zählen zur Höchstlänge. Schalter „Titel vor jeder Szene“, Vorgabe an.
  - Liegen Szenen dicht beieinander, sind sie ein Teil mit **einem** Titel, der Rest steht klein darunter (`Kurzplan.gruppen`). Nach ⇄ folgt der Titel dem echten Rang (`Kurzszene.titel`): aus „Härtester Aufschlag“ wird „Harter Aufschlag“.
  - `Titelkarte.kt` malt nach der Zeit seit Beginn des Titels. `Export` fügt je Titel einen gemalten Teil ein und legt dieselbe Karte über das Ende davor und den Anfang danach. Darunter läuft schon der Originalton der nächsten Szene, am Anfang des Videos Stille. In der Vorschau hält der `Abspieler` das erste Bild jedes Ausschnitts so lange an (`vorspann`), ohne Ton.
  - An den Messdaten von sieben Videos bleiben bei 1:30 min alle Szenen dabei (54 bis 90 s), nur sehr lange Ballwechsel werden kürzer. Bei 1:00 min fällt in zwei Videos die schnellste Rückhand weg.
- **v0.36.0** (seit 27.12.2026 im Hauptbranch, mit Ja des Nutzers; am S23 noch keine Rückmeldung): **Genaueres Aufschlagtempo und Kurzvideo.** Beides vom Nutzer am 27.12.2026 freigegeben.
  - **Treffen am Ende des Ballwurfs** (`shots.toss_hit`, `Bildknicke.treffen`): Die Flugbahn passt oft auch, wenn sie schon im Ballwurf beginnt; dann ist die Flugzeit zu lang und das Tempo zu niedrig. Ist im Bild zu sehen, wie der Ball fast senkrecht fällt und dann wegschießt, zählt dieser Knick. Der Schlagton hat Vorrang, jeder andere Knick zählt nicht.
  - **Gemessen** (nur Aufschläge mit Knick; Maßstab Schlagton): Halle 21 min, 50 von 129 Aufschlägen: hinten Tempofehler im Median 4 → 2 km/h, in 90 % der Fälle höchstens 17 → 4; vorn unverändert 2 und 6. Von Hand bestimmte Zeiten (Halle 5 und 9 min, 10 Aufschläge): 8 besser, 1 gleich, 1 um 12 ms schlechter. Hartplatz-Fernsehvideo: 35 von 48, bis 184 ms und 50 km/h Unterschied; am Bildverlauf nachgesehen, der Ball fällt dort wirklich noch.
    Einfach den nächsten Knick zu nehmen (`image_hit`) war schlechter: Ausreißer 16 → 39 km/h. Die Schwelle für den Sprung (6 m/s) ist unempfindlich, 4 und 8 ergeben dasselbe.
  - **Alle sieben Videos** (Kern der App, vorher/nachher): Punkte 495 von 499, zu viel 4, Gewinner 395, alles unverändert. „Sicher“ richtig/falsch 218/16 → 217/19: Im Sandvideo mit 24 min rutschen drei schon vorher falsche Gewinner eines Spiels knapp über die Grenze. Geändertes Tempo bei 98 Aufschlägen in fünf Videos, meist um 6 bis 11 km/h; Halle 21 und 74 min unverändert, dort entscheidet der Ton.
  - **Kurzvideo** (`Kurzvideo.kt` im Kern, `Kurzliste.kt`, `Exportfenster.kt`): Vorschlag von höchstens 1:00 oder 1:30 min (Vorgabe 1:30, 1:00 war dem Nutzer zu knapp). Rangfolge: längster Ballwechsel (höchstens die letzten 25 s), Highlight, härtester Aufschlag, knapper Ball mit Animation (Winner zuerst), zweitlängster Ballwechsel, schnellste Vorhand und Rückhand. Gezeigt in der Reihenfolge des Matches. Haken nimmt eine Szene heraus oder erzwingt sie, ⇄ nimmt die nächstbeste.
    An vier Messdaten ergibt 1:30 zwischen 50 und 76 s. Vorhand und Rückhand zum Auffüllen will der Nutzer erst ausprobieren.
  - **Gerätetest grün** (Lauf 52085795180, Stand 500b4fc, 0 von 375 Bildern ohne Fenster; gespeichertes Kurzvideo 8,65 s wie geplant), Fotos angesehen, APK am 27.12.2026 an den Nutzer.
  - **Bekannte Grenze, bleibt so: Sehr hohe Kamera.** Künstliche Aufschläge von vorn findet `serve_candidates` ab 5 m Kamerahöhe nur noch zur Hälfte, bei 7 m und bei der Fernsehkamera (10,3 m, Tele) fast nie; von hinten immer. Ursache: Das Raster (1,5 m/s, 1/30 s) ist für `MAX_RMS` zu grob, weil ein Fehler in der Tiefe von oben gesehen zur Seite im Bild wird. Bis 3,5 m ist alles in Ordnung. **Entscheidung des Nutzers (27.12.2026): nicht einbauen**, so hoch hängt er die Kamera nie; es betrifft nur Fernsehbilder mit Radaranzeige. Fehlt dort ein Aufschlag von vorn, das Tempo aus den Messdaten einzeln nachrechnen.
    Beim Nutzer fehlte der Finale-Aufschlag in einem neuen Durchlauf mit 0.36.0 ganz. Mit den alten Messdaten findet ihn die App auch bei 12 px Zittern der Eckpunkte und 0,2 s späterem Beginn, aber mit 0,7 px Zittern und 5 % Lücken in den Balltreffern geht er in 5 von 8 Läufen verloren (dann gewinnt ein falscher Aufschlag vor Videobeginn). Dasselbe aus 1,8 und 3 m Höhe: 32 von 32 gefunden. Die neuen Messdaten hat er noch nicht hochgeladen.
- **v0.35.0** (Strang 4 und zwei Korrekturen; am S23 noch nicht gelaufen): **Mehr Punkte in geschnittenen Videos, weniger falsche Gewinner.** Regeln, Messwerte, Verworfenes, Läufe wiederholen: [strang_4.md](strang_4.md). Die Nummer 0.34.0 gab es nur auf `claude/performance`, sie war nie beim Nutzer.
  - **Aufschläger am Standort** (`serves.after_cuts`, `Aufschlagsuche`): Nach einem Schnitt zeigt der Standort beider Spieler, wer von welcher Hälfte aufschlägt. Ist der Aufschlag nicht zu sehen, wird er aus dem Return erschlossen (`Aufschlag.erschlossen`): kein Tempo, kein IN/OUT.
  - **Punktende am Schnitt** (`points.judge_all`, `Gewinnersuche.beurteileAlle`): Geschnitten wird fast immer gleich lange nach dem Punktende. Gilt nur, wenn nach drei von vier Punkten ein Schnitt folgt. Für alle Videos neu: Folgt auf einen vermeintlichen Netzball noch ein Schlag, war es meist keiner.
  - **Gemessen** (Kern der App, Messdaten vom S23, alle sieben Videos, von der Koordination nachgerechnet): Punkte 469 → 495 von 499, zu viel 8 → 4; Gewinner mit Spielstand 370 → 395; „sicher“ richtig/falsch 195/18 → 218/16. Kein gefundener Punkt geht verloren. Der Gewinn kommt fast ganz vom Sandvideo mit 24 min (104 → 128 von 130). **Alles Entwicklungsdaten**, ein ehrlicher Test braucht ein neues Video.
  - **Eigene, ungeschnittene Aufnahmen:** Punkte und Gewinner mit Spielstand gleich, aus dem Ball 4 Gewinner mehr. Im ganzen Match bleiben 5 „sichere“ Gewinner falsch.
  - **Gerätetest grün** (Lauf 52015723016, 0 von 386 Bildern ohne Fenster), Fotos angesehen, APK am 26.12.2026 an den Nutzer.
  - **Offen:** Erschlossene Aufschläge sind in der Punkteliste nicht gekennzeichnet und zählen in der Statistik als „1. Aufschlag im Feld“; bei 6 der 14 am Sandvideo war es der zweite. An geschnittenen Videos ist die Quote deshalb zu hoch. Vorschlag: Feld „erschlossen“ in `Punktvorschlag` und `Ergebnis.kt`, die Quote lässt solche Punkte aus.
  - **Alte Auswertungen** rechnet die App beim Öffnen neu (`FORMAT` 26). Angaben des Nutzers bleiben: `Punktetafel.rette` legt eine Angabe bis 4 s daneben auf den neu gefundenen Punkt, damit er nicht doppelt dasteht. Ausnahme: War ein Punkt mit dem nächsten zusammengezogen, gilt die Angabe danach für den ersten der beiden.
  - **Offen:** Erschlossene Aufschläge nennt nur der Bericht, die Punkteliste nicht; in der Statistik zählen sie als 1. Aufschlag im Feld. An geschnittenen Videos ist die Quote des 1. Aufschlags ohnehin zu hoch, weil Fehlaufschläge herausgeschnitten sind.
  - **Bereichswechsel:** Das alte Fenster geht erst nach dem zweiten fertigen Bild des neuen zu. Ohne das schlug die Prüfung im Gerätetest in 2 von 4 Läufen an (je 1 Bild), damit in drei Durchgängen nicht (370, 349, 362 Bilder).
  - **Lupe:** Lag der Finger erst 0,5 s still, ließ sich das vergrößerte Bild nicht mehr schieben (langes Drücken von Android). Behoben, mit Prüfung im Gerätetest.
- **v0.33.1** (Strang 3): **Zwei Fehler, die der Nutzer am S23 mit 0.33.0 gefunden hat.**
  - **Flackern in der Leiste:** Beim Wechsel Statistik ↔ Export ↔ Bericht war kurz der Player mit „Punkte“ zu sehen, weil das alte Fenster zuging, bevor das neue gezeichnet war. Jetzt geht das alte erst zu, wenn das neue es verdeckt (`Bereichsfenster.deckt`), und die Fenster erscheinen ohne Einblendung. Der Gerätetest sieht beim Wechseln jedes Bild der App an und dazu eine Aufnahme des Bildschirms. **Vom Nutzer am S23 bestätigt** (26.12.2026: „es flackert nicht mehr“).
    Auf dem Hauptbranch schlug diese Prüfung danach einmal an (Lauf 52001447703, 1 von 342 Bildern; zwei Läufe mit demselben Code 0). Vermutlich war der Emulator so langsam, dass das zweite Bild des neuen Fensters erst nach 0,2 s kam. Seit v0.35.0 wartet die App dieses zweite Bild ab.
  - **Bildrate bei der Aufnahme:** Die Seite zeigte rund 59 statt 113 bis 118 Bilder/s. Die Aufnahme selbst war in Ordnung: Die Kamera des S23 meldet ihre Angaben im High-Speed-Modus nur zu jedem zweiten Bild. Anzeige und Protokollzeile je Minute zählen jetzt die Bilder in der Datei (`FpsTest.Aufnahmetakt`).
- **v0.33.0** (Strang 3; seit 26.12.2026 beim Nutzer auf dem S23; Fotos des Gerätetests dem Nutzer gezeigt: „Oberfläche passt so“): **Neue dunkle Oberfläche „Schaltpult“.** Aufbau, Regeln der Bausteine, Bauen und Fotos: [strang_3.md](strang_3.md).
  - **Aussehen:** dunkelgrün mit Gelb, Schrift Barlow Condensed (OFL, `assets/LIZENZ_SCHRIFT.txt`). Links eine feste Leiste, Fragen als `Blatt` am rechten Rand neben dem Video. Farben und Maße nur aus `Bausteine.kt`.
  - **Start mit drei Seiten:** Videos (Vorschaubild, Namen, Spielstand, zwischengespeichert in `files/uebersicht`), Aufnehmen (große Uhr, Bildrate, gelbe Warnung bei Hitze und wenig Speicher), Technik (Ballmodell, KI-Test, Kamera-Tests, Protokoll). Prozentzahl und Balken beim Auswerten und Speichern, Bericht als eigenes Fenster.
  - **Karten und Videobild:** Kreis Vorhand, Quadrat Rückhand, Dreieck Aufschlag, Raute nicht erkannt; IN mit Haken, OUT mit Kreuz. Größe von Tempo, Karte und Spielstand im Bild wie bisher, so wollte es der Nutzer.
  - **Gerätetest:** Knöpfe werden am Namen gefunden, Gewähltes mit `gilt` geprüft. Neu: alle Knöpfe von Player und Punkteliste bei Systemschrift 130 % (mindestens 40 dp, nichts abgeschnitten), Aufnahmeseite mit nachgemachter Kamera, Bericht, Statusleiste nach App-Wechsel und Schriftwechsel. `gradle :app:testDebugUnitTest` baut die Fenster am PC und läuft im Job „build“ mit.
  - **Behoben:** Nach geänderter Schriftgröße lag die Statusleiste über „Zurück“ und „Filter“. Android führte sie als ausgeblendet, zeichnete sie aber weiter; der Player blendet sie dann einmal ein und wieder aus.
  - **KI-Test aus Strang 1** (`ModelBench`, `Messreihe`, `Netzdatei`, Stand 9ca7226): misst am Handy 13 Fassungen der Ballerkennung (weniger Zeilen, kleiner Ausschnitt, 8 Bit, zwei überlappend, Einstellungen des Chips) in rund 5 Minuten, übersteht Fehler und Abstürze. **Die Auswertung selbst rechnet unverändert** wie in v0.31.1: `Auswerter` fragt noch nie nach einem kleineren Netz (`Ballnetz.fuer`). Dabei bleibt es, Strang 1 ist beendet ([PARALLEL.md](PARALLEL.md)).
  - **APK an den Nutzer:** Gerätetest zu 0f38f9e grün (Lauf 51973469788). Artefakte von GitHub Actions lädt eine Cloud-Sitzung nicht (Speicher-Adresse gesperrt), die APK ist deshalb in der Sitzung aus demselben Stand gebaut: SDK wie in `python/tools/prototyp/studie_schlagart/android_sdk.sh`, dann in `android/` `gradle :app:assembleDebug` (gut 1 min). Der feste Schlüssel ist derselbe, sie lässt sich also über ältere installieren.
  - **Rückmeldung vom S23 (26.12.2026):** KI-Test lief ohne Absturz durch, Modelldatei unverändert. Zwei Fehler, beide in v0.33.1 behoben: Beim Wechsel zwischen Statistik, Export und Bericht blitzt kurz der Player mit „Punkte“ auf (altes Fenster geht zu, bevor das neue da ist). Die Aufnahmeseite zeigt 59 Bilder/s, weil sie die Metadaten der Kamera zählt, die es nur zu jedem zweiten Bild gibt.
  - **KI-Test am S23** (ms je Durchlauf, 16 Bit, kühl): ganzes Bild 14,6 (am Ende 13,8), 224 Zeilen 13,6, 192 Zeilen 12,0, kleiner Ausschnitt 3,0, Ausschnitt und 192 Zeilen im Wechsel 7,0, dasselbe überlappend 5,7, ganzes Bild überlappend 12,6; immer derselbe Ball wie am PC. 8 Bit: 192 Zeilen 4,7, Ausschnitt 1,8, aber nur 10 von 12 Bällen gleich. Einstellungen des Chips bringen nichts (14,3 bis 15,4). **Weniger Zeilen sparen also wenig, der kleine Ausschnitt viel.**
  - **Probeaufnahme am S23** (drinnen, dunkel, 3,2 s): 360 wirklich verschiedene Bilder, Abstand 8,33 und 8,5 ms, 8 Lücken zu je 2 Bildern, also 113 statt 118,5 Bilder/s, Ton dabei. **Neu gesehen, Ursache offen:** Die Helligkeit springt genau alle vier Bilder (zwei heller, zwei dunkler, rund 14 %), im ganzen Bild gleichzeitig. Das kommt nicht von der Lampe, sondern aus der Kamera. Bei einer Aufnahme mit Tageslicht nachsehen, ob es dort auch so ist und ob es die Bewegungserkennung stört.
  - **Noch nicht geprüft, nur am S23 möglich:** Lesbarkeit in der Sonne, ältere Bälle auf der kleinen Karte.
  - Die Entwürfe (16 MB) liegen nicht im Hauptbranch, sondern nur auf `claude/oberflaeche` unter `docs/entwuerfe/` (Commit b33031c).
- **v0.32.0** (Strang 2; am S23 noch nicht gelaufen): **Vorhand und Rückhand an der Schulterdrehung.** Einzelheiten, Prüfdaten, verworfene Ideen und wie man die Läufe wiederholt: [strang_2.md](strang_2.md).
  - **Regel** (`strokes.stroke_by_body`, `Look`; Kern `Schlagart.aus`, `Koerper`, `Blick`): Beim Rechtshänder geht zur Vorhand die rechte Schulter nach hinten, zur Rückhand die linke. Das Gelenknetz sieht jetzt **jeden** Schlag im Ballwechsel an, in drei Bildern 0,4 bis 0,2 s vor dem Treffer. Ab 0,15 Körperhöhen Drehung entscheidet sie allein, darunter muss der Ball dazu passen, sonst bleibt es offen. Ist niemand zu erkennen, entscheidet der Ball allein wie bisher. Fehlt der Spielerkasten, wird der Spieler neben dem Ball gesucht.
  - **Ehrlicher Test** am neuen Sandvideo, ein einziger Durchlauf nach dem Festlegen (richtig / falsch / offen, Gelenknetz am PC):

    | | v0.31.1 | v0.32.0 |
    |---|---|---|
    | vorn (121) | 88 / 20 / 13 | 110 / 3 / 8 |
    | hinten (119) | 47 / 22 / 50 | 81 / 2 / 36 |
    | zusammen (240) | 135 / 42 / 63 | **191 / 5 / 44** |
    | niemand schlägt, trotzdem benannt | 10 von 15 | 8 von 15 |
    | Volley | 3 von 4, 1 zu viel | 3 von 4, 1 zu viel |

  - **Entwicklungsdaten** (539 Schläge, fünf Videos): 490 / 8 / 41 statt 384 / 49 / 106. Schwellen ohne das gemessene Match gewählt: 491 / 9 / 39 von 539, das Merkmal selbst wurde aber an allen fünf ausgesucht.
  - **Offen bleibt vor allem hinten:** Dort war im neuen Sandvideo bei 36 von 119 Schlägen niemand zu erkennen, in den Entwicklungsvideos bei 21 von 282. Die App sucht ihn meist nur an der falschen Stelle; seit 0.45.0 sucht sie dort auf ganzer Platzbreite: im Sandvideo hinten 111 statt 80 von 119 richtig, keiner falsch ([strang_2.md](strang_2.md), „Breite Suche“). Das Sandvideo ist als ehrlicher Test für Schlagarten jetzt verbraucht.
  - **Volley:** höchstens 1,8 s Flug statt 2,0, und ein Ball, der fällt und tiefer im Bild ist als die Füße des hinteren Spielers, zählt als aufgesprungen. Entwicklungsdaten 22 von 24 erkannt wie bisher, 11 statt 17 zu viel. **An fremden Videos nicht abgesichert:** Mit ausgelassenem Match gewählt, waren es 18 von 24.
  - **Alte Auswertungen:** Format 25, Öffnen genügt. Ist das Video da, wird die Haltung einmal neu angesehen (Messdaten: Zeile `schultern` neben `haltung`, Auswertung: Feld `schultern` neben `haende`). Ohne Video gilt für Vorhand und Rückhand genau die Regel von v0.31.1; die Volleyregel gilt auch dort. Nachgerechnet von der Koordination an NTRP 4.0, Sand 17 min und Hartplatz: Vorhand/Rückhand gleich, bei Sand und Hartplatz je drei vermeintliche Volleys weniger.
  - **Fragezeichen** hinter der Schlagart (`Schlagart.unsicher`): kaum gedreht, niemand erkannt oder nur an den Händen erkannt.
  - **Rechenzeit am S23 gemessen** (ganzes Match in der Halle, 74 min, 30 Bilder/s): 463 Schläge, 350 entschieden, 2011 Bilder in 52 s; je Bild Ausschnitt 2,5 und Netz 19,3 ms, davon 15 s auf das Netz gewartet. Das ist viel weniger als geschätzt (1,5 bis 2,5 Minuten für 17 min). Bei 60 oder 120 Bildern/s noch nicht gemessen.
  - **Aufnahme ohne Ton fällt jetzt auf:** Hat ein Teil keinen einzigen Ton, steht im Protokoll „OHNE TON“ und wie weit der letzte Ton vom letzten Bild weg war (`Teilschreiber.schliesse`). Anlass: Im Gerätetest zu 1c75248 fehlte einem der beiden 0,6 s langen Teile der Ton, einmal in 28 Läufen, bei unverändertem Aufnahmecode. Die Ursache ist nicht belegt, vermutlich hing das Mikrofon des Emulators.
  - **Beim Nachmessen am PC:** Bilder aus Videos nur nach genauen Bildzeiten lesen (`frame_times`), nicht nach Bildnummer durch Bildrate. Das lag im NTRP-Video durchweg ein Bild daneben.
- **v0.31.1** (Gerätetest grün, Commit d1960a2; zwei Rückmeldungen des Nutzers zum neuen Sandvideo): **Einen Gewinner anzutippen vertauscht niemanden mehr, und ein unklares Bild kommt nicht wieder.**
  - **Ursache 1:** Wer wo steht, rechnete die App nach jeder Angabe neu, auch aus dem Spielstand. Im Sandvideo las sich der Anfang mit dem berichtigten ersten Punkt als ganzes Spiel (3 Punkte), daraus folgte ein Seitenwechsel, und die Namen kippten. Die Kleidung konnte nicht widersprechen: Vor Punkt 3 war sie nicht gemessen, das erste zugeordnete Bild stammte von Punkt 5.
  - **Regel** (`Punktetafel.ohneTausch`): Beim Antippen von Gewinner, Winner/Fehler, „zählt nicht“ und 2. Aufschlag bleibt jeder, wo er stand. Was dafür festzuhalten ist, steht als `gesehen` in der Angabe und gilt wie ein zugeordnetes Bild. Die Kleidungsrechnung erfährt davon nur, wo sie es anders sieht, und rechnet dann nach, bis alles passt: Von einem Punkt zu wissen, ordnete sonst die daneben um. Seiten ändern nur ⇄, neue Bilder (`gesehenNach` dreht Gesehenes mit um), „Seitenwechsel“ und „Neuer Satz oder Tiebreak“.
  - **Gemessen:** Im Sandvideo kippte der angetippte Punkt vorher bei 3 von 216 möglichen Angaben, ein früherer bei 7, jetzt nie. An drei Matches mit bekanntem Ergebnis der Reihe nach alle wahren Gewinner angetippt, mit und ohne Farben: kein Kippen mehr, der Spielstand am Ende gleich gut oder besser. Ohne Farben machte das Antippen vorher bis zu 35 Namen zusätzlich falsch. Dazu 16 erfundene Matches mit schwer messbarer Kleidung, jeder Punkt für jeden angetippt: kein Kippen; drei davon stehen als Kern-Test fest. Kosten: im Mittel höchstens 0,05 s je Tipp am PC.
  - **Ursache 2:** „?“ bei „Wer ist wer?“ wurde nirgends gemerkt, deshalb kam dieselbe Frage bis zur dritten Runde. Jetzt merkt sich `Wertung.unklar` das Bild; danach kommt ein anderes aus demselben Abschnitt oder keine Frage. Unter „Wer ist wer? ✎“ lässt sich ein „?“ berichtigen, wenn es dort kein anderes Bild gibt.
  - **Leere Bilder:** Die App nahm auch Kästen, in denen keine Kleidung zu messen war. Im Sandvideo war das genau das eine leere Bild; alle 73 anderen Bilder von vorn zeigen einen Spieler. Solche Kästen kommen jetzt zuletzt.
  - Neue Spalte in `punkte.csv`: `gesehen_angabe`.
  - **Offen:** Im Sandvideo übersieht die Suche die Seitenwechsel vor Punkt 7, 14 und 107 (Farben der beiden Hemden in Sonne und Schatten zu ähnlich gemessen). Eine falsch zugeordnete Kachel (Punkt 11) hat das verstärkt: Die App könnte nachfragen, wenn ein Bild den anderen widerspricht.
- **Ehrlicher Test von v0.31.1 am neuen Sandvideo** (23:35, 50 Bilder/s, geschnitten; gemessen am 26.12.2026, bevor jemand daran gelernt hat; Rechenkern der App auf den Messdaten vom S23, ohne Angaben des Nutzers):

    | | v0.31.1 |
    |---|---|
    | Punkte | **104 von 130** gefunden, 4 zu viel |
    | Aufschläge | **110 von 131** gefunden, 10 Fehlalarme (alle 120 gemeldeten im Bild nachgesehen) |
    | Gewinner nur aus dem Ball | **60 von 104**, davon „deutlich“ 30 von 46 |
    | Gewinner mit Spielstand | 58 von 104, davon als sicher gemeldet 18 von 24 |
    | Vorhand/Rückhand | **135 richtig, 42 falsch, 63 offen** von 240 (vorn 88 / 20 / 13, hinten 47 / 22 / 50) |
    | Volley | 3 von 4 erkannt, 1 zu viel (zu wenige für eine Aussage) |

  - **Deutlich schlechter als an den Videos, an denen die Regeln entstanden sind** (Sand 17 min: 86 von 86 Punkten, 73 von 86 Gewinnern), Punkte wie beim vorigen ehrlichen Test (84 von 105, v0.27.0), Gewinner schwächer (dort 55 von 84).
  - **Die 26 fehlenden Punkte:** Bei 6 ist der Aufschlag erkannt, aber über einen Schnitt hinweg mit dem nächsten Punkt zusammengezogen (8, 10, 17, 29, 47, 81). Bei 20 fehlt der Aufschlag. Die Fehlalarme sind Rückschläger oder Schläge im Ballwechsel.
  - **Vorhand/Rückhand:** Jeder vierte benannte Schlag ist falsch, am 17-min-Sandvideo war es jeder sechzehnte. Beide Wege sind betroffen: aus dem Ball 80 richtig, 27 falsch; aus der Körperhaltung 55 richtig, 15 falsch. Von 15 gemeldeten Schlägen, bei denen niemand schlägt, benennt die App 10.
    Markiert hat Strang 2 alle 261 im Ballwechsel gemeldeten Schläge, nur mit Zeit und Seite vor Augen (`pruefdaten/sand_24min_schlagart.json`, Zweig `claude/schlagarten`, Commit d8ebb62). Gegenprobe der Koordination an 24 davon, blind und vor allem dort, wo die App abweicht: alle bestätigt, einer erst nach genauerem Hinsehen.
  - **Kein Ausreißer:** An zwei weiteren blind markierten Videos ist v0.31.1 ebenfalls schwächer als gedacht. Vorhand/Rückhand (richtig / falsch / offen): Hallenvideo NTRP 4.0 146 / 28 / 27 (vorn 22 von 73 benannten falsch), Hartplatz 41 / 8 / 57 (Haltung am PC gerechnet; nur aus dem Ball 35 / 7 / 64). Falsch unter den benannten: Sand 17 min 6 %, NTRP und Hartplatz je 16 %, neues Sandvideo 24 %.
    Volley: NTRP 7 von 8, 3 zu viel; Hartplatz 2 von 2, 7 zu viel. Am Hartplatz fehlt hinten meist der Spielerkasten. NTRP und Hartplatz sind für Strang 2 ab jetzt Entwicklungsdaten, das neue Sandvideo bleibt sein ehrlicher Test.
  - **Wahrheit:** `pruefdaten/sand_24min_punkte.json`, aus der Punktetafel gelesen und gegen die eingeblendete Match-Statistik geprüft (63:69 Punkte, Aufschlagpunkte 38 von 74 und 33 von 58, alles gleich). Von 132 Punkten zeigt das Video 2 nicht. Die früher genannten „108 Punkte“ waren die Zahl der App.
  - **Nachmessen:** `Messlauf` (Kern-Tests) rechnet Messdaten mit dem Kotlin-Kern nach, `python/tools/prototyp/eval_app.py` vergleicht. Gegenprobe an den alten Videos: Sand 86 von 86, deutlich 50 von 51; NTRP 103 von 105. Schlagarten am 17-min-Sandvideo ergeben damit 116 / 9 / 17 statt 124 / 8 / 11, weil in dessen Messdaten bei 24 Schlägen die Körperhaltung fehlt. Für vorher/nachher immer dasselbe Werkzeug nehmen.
- **v0.31.0** (dem Nutzer geschickt, Gerätetest grün; Rückmeldung des Nutzers: Im Hallenvideo NTRP 4.0 stand oft das Auftippen vor dem Aufschlag in der Liste der Animationen): **Auftippen ist kein Aufsprung mehr.**
  - **Ursache:** Die Suche unterstellt, dass jeder Ball vom Gegner kommt. Aus dem Ball, der an der Grundlinie aus der Hand fällt, machte sie einen Schlag mit 40 bis 116 km/h, der knapp vor der Linie landet. Die alte Grenze (unter 35 km/h) griff deshalb selten.
  - **Regel** (`shots._dropped_by_hand`, `Schlagauswertung.ausDerHand`): Nur vorn, von 1,3 m vor bis 2,5 m hinter der Grundlinie. An die Bilder 0,2 s vor und nach dem Aufsprung wird ein Ball gelegt, der fast senkrecht fällt und fast senkrecht zurückspringt. Passt er (Abweichung unter 4, Drift unter 1,0 m/s), war es Auftippen. Gilt für beide Wege, auf denen Aufsprünge entstehen (3D-Bahn und Knick im Bild). Sind davor oder danach weniger als 3 Bilder zu sehen, bleibt es ein Aufsprung.
  - **Gemessen an sechs echten Videos:** 29 Aufsprünge fallen weg, 16 davon im NTRP-Video (dort 7 statt 14 Bälle mit Animation). 19 davon an Bildern nachgesehen, alle 19 waren Auftippen; die übrigen 10 liegen in einem Teil des Matches, zu dem hier kein Video mehr da ist. Drift beim Auftippen höchstens 0,8 m/s (einmal 1,0, ohne Bild), bei echten Bällen dort mindestens 1,3 m/s, oder die Bahn passt nicht. Alle Punkte und Gewinner bleiben gleich.
  - Mit weg sind die erfundenen Tempi des Schlags davor (zum Beispiel „192 km/h“) und die falschen Punkte auf der Minikarte.
  - Alte Auswertungen rechnet die App beim Öffnen selbst neu (`FORMAT` 24).
  - **Offen:** Hinten ist der Ball für diese Prüfung zu klein. In der Liste der Animationen stand dort in den sechs Videos kein Auftippen.
- **v0.30.0** (dem Nutzer geschickt, Gerätetest grün; Rückmeldungen des Nutzers zu 0.29.0):
  - **Ball löst sich beim Aufprall auf** und gibt den Abdruck frei (0,55 s). Vorher flog er nach einer eigenen Kurve weiter, die an wenige Bilder angepasst war: bei 4 von 47 Bällen fast rückwärts, bei 3 schneller als vorher. Auch richtige Kurven wirkten von oben wie ein Knick.
  - **Animation auch zu knappen Aufschlägen**, Titel „KNAPPER AUFSCHLAG“. Dafür gilt ± 15 cm statt ± 10 cm und beide Platzhälften, weil die Aufschlaglinie weiter weg ist. In sechs echten Videos 16 statt 7; mit den 40 anderen Bällen zusammen 56. Aufschläge hinten nahe der Aufschlaglinie sind meist nur auf ± 34 cm genau und bleiben ohne Animation (20 von 25).
    `Ergebnis.kt` leitet den Aufschlag aus der Marke davor ab, deshalb gilt es auch für alte Auswertungen.
  - **Kamerafahrt:** Fliegt der Ball von der Kamera weg, zielt der Blick zu 70 % auf den Ball statt nur auf den Aufsprung, sonst lag er hinter dem Schild oder unter dem Bild. Alle anderen Fahrten sind unverändert.
  - **„Beim Speichern dabei“ wirkt immer.** Vorher merkte sich der Stern nur den Ball, und die Animation fehlte im Video, solange im Speichern-Fenster „Nein“ stand (Voreinstellung). Jetzt steht dort „★ Markierte“, sobald ein Ball markiert ist, auch für „Clip“; „Alle“ nimmt markierte mit, die weiter als 30 cm neben der Linie liegen.
  - **Liste der Highlights** im Speichern-Fenster (`Highlightliste.kt`): Antippen spielt nur diesen Ballwechsel in der Vorschau, ★ nimmt ihn heraus, er bleibt mit ☆ stehen. „▶ Alle N“ spielt alle hintereinander. Punkteliste und Stern im Player ziehen mit. Gespeichert werden immer alle markierten, nicht nur der gerade gezeigte.
- **v0.29.0** (dem Nutzer geschickt, Gerätetest grün; der Nutzer hat die Animation gesehen, Rückmeldungen siehe v0.30.0): **Knappe Bälle als Animation.** Ablauf 7,45 s: 1,5 s echtes Bild in Zeitlupe mit Ballspur, 0,55 s Überblendung auf denselben Blick in einen gezeichneten Platz, 2,3 s Kamerafahrt zum Aufsprung, dann der Abdruck mit Urteil und Unsicherheitsring.
  - **Welche Bälle:** Aufsprung vorn, höchstens 30 cm neben der Linie, höchstens ± 10 cm unsicher, und der Ball ist davor oft genug zu sehen. In sechs echten Videos sind das 47 (nach Abstand und Genauigkeit allein 53). Hinten ist die Messung zu ungenau, dort gibt es keine Animation.
  - **Bedienung:** Player-Knopf „Animation“ (gelb, wenn im laufenden Punkt ein knapper Ball liegt), im Fenster ⏮/⏭ zu den anderen knappen Bällen, „Nochmal“ und „☆ Beim Speichern dabei“ für einzelne Bälle. Beim Speichern „Nein / Alle / ★ Markierte“, die Animation steht dann nach dem Ballwechsel, mit stummem Ton. Die Vorschau zeigt sie nicht. Filter „Knapper Ball“ in Punkteliste und Speichern.
  - **Platzfarben:** keine feste Liste. `Platzfarben.aus` misst je Ball im Videobild die Farbe innerhalb und außerhalb des Felds und wie körnig der Boden ist. Neue Farben gehen also von selbst. Grenze: Roter Hartplatz bekommt die Körnung von Sand.
  - **Kamera:** Die Fahrt beginnt genau am kalibrierten Standort mit demselben Blick und derselben Linse, darum decken sich gezeichnete und echte Linien beim Übergang.
  - **Urteil:** Die App misst bis zur Ballmitte, zu sehen ist aber der Rand des Abdrucks. Bei OUT nennt die Animation die sichtbare Lücke, die Tafel den Abstand der Mitte. Berührt der gezeichnete Abdruck die Linie, obwohl OUT gemeldet ist, steht in der Animation „ZU KNAPP“. Die Form des Abdrucks ist eine Faustformel.
  - **Aufbau:** `closeup.py` (Vorlage) → `KnapperBall.kt`, `Schnitt.einschub`; App: `Mischer` (OpenGL, aus `Export.kt` herausgelöst), `Platzzeichner` (Shader, rechnet dasselbe wie die Vorlage), `Ballfilm` (ein Zeichner für Player und Export), `Ballfenster`, `Einlage` in `Export.kt`. Markierte Bälle liegen in der `Wertung` (`baelle`).
  - **Ältere Auswertungen** muss man nur öffnen (`FORMAT` bleibt 23): Abstand und Unsicherheit liest die App dann aus dem gespeicherten Text, auf ganze Zentimeter.
  - **„Wer ist wer?“ behoben:** War auf allen Bildern nur der zweite Spieler, ließ sich das nicht angeben, weil mindestens ein Bild des ersten verlangt war. Jetzt fragt die App nach („Ja, überall B“). Außerdem sucht sie die Bilder über die Zeit (± 1,5 s) statt über den genauen Dateinamen, sonst fehlten welche, sobald eine Neuberechnung einen Aufschlag verschob.
- **v0.28.0** (dem Nutzer geschickt, Gerätetest grün; am S23 noch nicht gelaufen): **Fehlenden Punkt richtig nachtragen, Schnitte bei stehender Kamera, späte Aufschläge.** Anlass: ein neues fremdes Hallenvideo mit Punktetafel (21:35, 720p30, zwischen den Punkten geschnitten), am S23 mit v0.26.0 ausgewertet.
  - **Erster ehrlicher Test:** Das Video hatte bei keiner Regel mitgeredet. **v0.27.0 fand nur 84 von 105 Punkten** (1 zu viel), Gewinner aus dem Ball 55 von 84, als „deutlich“ gemeldet 51, davon 36 richtig. An den Videos, an denen die Regeln entstanden sind, sah das viel besser aus.
  - **„Fehlenden Punkt hinzufügen“** bot nur „A (hinten)“ und „B (vorn)“ an, nach dem Seitenwechsel also beides falsch. Jetzt sind es zwei Fragen: **Wer schlägt auf?** und **Von wo?** Vorgeschlagen ist der wahrscheinlichste Fall: Ist das Spiel davor zu Ende und fehlt dem nächsten der Anfang, dessen erster Aufschlag, sonst der nächste im laufenden Spiel (`Punktetafel.fehlender`, `Wertung.fehlender`).
    Die Angabe legt auch fest, wer ab dort vorn steht. „Stand am Anfang eingeben“ steht nur noch in den ersten Punkten zur Wahl.
  - **Schnitte bei stehender Kamera** (`serves.jump_cuts`, `Aufschlagsuche.spruenge`): Springen nur die Spieler, ändert sich das Bild kaum, und 32 von 106 Schnitten blieben unerkannt. Neu: Ein einzelnes Bild ändert sich viel stärker als seine je 3 Nachbarn, und zwar im Anteil stark geänderter Pixel und am stärksten geänderten Block zusammen (Produkt der beiden Spitzen über 1,4).
    Gemessen nur unterhalb der Bildzeile 3 m über der hinteren Grundlinie, darüber stehen eingeblendete Spielstände. Wo Bilder ausgelassen sind (Abstand 1,5- bis 10-fach), zählt es nicht. In 21 Minuten ohne Schnitt höchstens 1,05; Fehlwerte im neuen Video höchstens 1,31. Die alte Regel gilt daneben weiter.
    `Zwischenstand.FASSUNG` ist jetzt 6: Eine halb fertige Auswertung aus v0.27.0 lässt sich nicht fortsetzen.
  - **Später Aufschlag** (`after_cuts`, `nachSchnitten`): Lässt sich der Aufschläger Zeit (Ball auftippen, 5,4 s statt sonst 2,65 s nach dem Schnitt), sucht die App jetzt im ganzen Stück, falls vorher und nachher derselbe aufschlägt. So kommt der vom Nutzer gemeldete Punkt bei 3:20 dazu.
    **Ein dritter Aufschlag nach einem Schnitt** beginnt einen neuen Punkt (`group_points`, `punkte`).
  - **Gewinner:** Mit einem einzelnen Fehlaufschlag endet kein Punkt. Ist nur ein Aufschlag erkannt und nicht gesehen, dass er ins Aus ging, zählt der Fehler viel weniger (`LONE_SERVE`, `EINZELN` 0,3): In fünf Videos gewann der Aufschläger 19 von 24 solcher Punkte. Eine berechnete Landung über 24 m hinter dem Netz gilt als unbekannt (`FARTHEST`, `WEITESTENS`).
  - **Gemessen** (Gewinner nur aus dem Ball; „deutlich“ = mindestens 80 %):

    | Video | Punkte v0.27.0 | v0.28.0 | Gewinner v0.27.0 | v0.28.0 | deutlich v0.27.0 | v0.28.0 |
    |---|---|---|---|---|---|---|
    | neues Hallenvideo, neu ausgewertet | 84 von 105 | **103, 1 zu viel** | 55 von 84 | **74 von 103** | 36 von 51 | 46 von 58 |
    | dasselbe, nur geöffnet | 84 von 105 | 89, 1 zu viel | 55 von 84 | 62 von 89 | 36 von 51 | 38 von 50 |
    | Turniervideo Sand | 86 von 86 | 86 | 74 | 73 | 50 von 51 | 50 von 51 |
    | fremdes Video (v0.24.1) | 35 von 36 | 35 | 28 | 31 (neu ausgewertet 30) | 20 von 25 | 19 von 22 |
    | ganzes Match, Halle | gleich | gleich | 88 von 105 | 88 | 60 von 64 | 57 von 61 |

    5 und 9 min unverändert. Die neuen Regeln sind an dem neuen Video entstanden, seine Zahlen sind ab jetzt **kein ehrlicher Test** mehr. Neue Schnitte findet nur eine neue Auswertung, alles andere rechnet die App beim Öffnen neu.
  - **Geprüft:** Der Auswerter der App fand auf dem PC in zwei Stücken des Originals (1300 und 1200 Bilder, ohne Ballsuche) alle 10 Schnitte, am Handy waren es 3. Python und Kotlin rechnen gleich (`spruenge`, `oben`, `kette` in `referenz.txt`).
  - **„▶“ blieb selten stehen** (`Dekoder.naechstes`): Kurz vor dem Schluss hat der Decoder das Video schon ganz gelesen. Nach einem Sprung zurück kam im Gerätetest einmal gar kein Bild, vermutlich weil noch die alte Meldung „Ende“ anstand. Kommt nach einem Sprung kein einziges Bild, springt der Decoder jetzt noch einmal (bis zu dreimal). Neuer Prüfschritt „Vom Ende des Videos zurück“ mit 80 Sprüngen. **Die Ursache ist nicht bewiesen:** In diesen 80 Sprüngen trat es kein einziges Mal auf. Bleibt „▶“ noch einmal stehen, im Geräteprotokoll nach „Altes Ende nach dem Sprung“ suchen.
  - **Noch offen in diesem Video:** Punkte 31 und 89 fehlen. Von 29 falschen Gewinnern sind 12 „deutlich“.
  - **Prüfdaten:** `pruefdaten/halle_21min_punkte.json` (105 Punkte aus der Tafel).
- **v0.27.0** (dem Nutzer geschickt, Gerätetest grün; am S23 noch nicht gelaufen): **Fehlende Punkte nach Schnitten und mehr richtige Gewinner.** Alles am PC aus den vorhandenen Messdaten gerechnet, Öffnen genügt, neu auswerten ist nicht nötig.
  - **Aufschlag nach dem Schnitt** (`serves.after_cuts`, `Aufschlagsuche.nachSchnitten`): In geschnittenen Videos kommt der Aufschlag nach jedem Schnitt fast gleich spät (Median 1,98 s im Turniervideo, 1,64 s im fremden Video aus v0.24.1). Diesen Vorlauf lernt die App aus den gefundenen Aufschlägen.
    Fehlt in einem Stück einer, sucht sie ihn dort: erst unter den Stellen, die ihr zu unsicher waren, dann beim ersten Schlag dessen, der gerade aufschlägt, falls der Gegner danach zurückschlägt. Die Hälfte sagt der Ball beim Treffen, sonst der Return, sonst der Punkt davor.
    Danach zählen im selben Stück weder Aufschläge der anderen Seite (35 s lang) noch hohe Bälle, vor denen der Gegner schon geschlagen hat. Ein zweiter Aufschlag mit hohem Ballwurf bleibt. So ergänzte Aufschläge haben **kein Tempo**, weil der Treffmoment unsicher ist.
    Die Regel gilt nur ab 5 Stücken und wenn in mindestens 60 % davon kurz nach dem Schnitt ein Aufschlag kommt. **Ungeschnittene Videos ändern sich nicht** (5 min, 9 min, ganzes Match: gleiche Punkte).
  - **Ballspur am Ende des Punkts verlängern** (`points.extend_track`, `_look_again`; `Gewinnersuche.verlaengert`, `siehNochmal`): Beim Verknüpfen fehlt oft gerade das Ende, obwohl das Netz den Ball noch sieht. Nach dem letzten Schlag hängt die App jetzt die einzelnen Treffer an (Lücke höchstens 0,24 s) und sucht darin den Aufsprung.
    Kommt der Ball binnen 1,4 s weniger als 1 m hinter dem Netz auf, war es ein Netzfehler, sonst gilt der Abstand zur Linie. Später zählt es nicht: Dann ist es meist schon der Ball des Gegners.
  - **Rührt sich der Gegner noch?** (`REACTION`, `REGUNG` = 1,5): War vom letzten Ball von vorn weder Aufsprung noch Netz zu sehen, war er eher gut, wenn der Gegner danach noch einen (zweifelhaften) Schlag hatte, sonst eher ein Fehler.
  - **Gemessen:** (Gewinner nur aus dem Ball; „deutlich“ = mindestens 80 %)

    | Video | Punkte v0.26.0 | v0.27.0 | Gewinner v0.26.0 | v0.27.0 | deutlich v0.26.0 | v0.27.0 |
    |---|---|---|---|---|---|---|
    | Turniervideo Sand | 77 von 86, 4 zu viel | **86, 0 zu viel** | 60 von 77 | **74 von 86** | 36 von 39 | 50 von 51 |
    | fremdes Video (v0.24.1) | 34 von 36 | 35 von 36 | 27 von 34 | 28 von 35 | 19 von 24 | 20 von 25 |
    | ganzes Match, Halle | gleich | gleich | 85 von 105 | 88 von 105 | 58 von 61 | 60 von 64 |

    Das 5- und das 9-min-Video sind Ausschnitte dieses Matches, also **keine eigenen Belege**: 15 von 17 wie bisher und 15 statt 14 von 17.
    Alle Regeln sind an diesen Videos entstanden, die Zahlen sind also **kein ehrlicher Test**.
  - **Geprüft und nicht übernommen:** Alle Wahrscheinlichkeiten in `points.py` neu angepasst, je ein Match ausgelassen: 185 statt 186 von 226 richtig, also kein Gewinn (mit angepasster Aufschlägerquote 190, die hängt aber an den Spielern). Ball, der am Netz liegen bleibt: 1 Gewinner mehr, nur in einem Video. Verlängerte Spur bei allen Schlägen statt nur beim letzten: 1 weniger.
  - **Noch falsch** im Turniervideo: Punkte 13, 15, 16, 23, 30, 42, 44, 57, 71, 78, 81 und 82 von 86. Teils fehlt der letzte Schlag ganz, teils zählt ein Schlag nach dem Ende mit.
- **v0.26.0** (dem Nutzer geschickt, Gerätetest grün; am S23 noch nicht gelaufen): **Turniervideo auf Sand – verpasste Aufschläge, Gewinner, Vorhand/Rückhand, Anzeige.** Anlass: ein fremdes Video (17:37, 50 fps, zwischen den Punkten hart geschnitten, Punktetafel im Bild), ausgewertet mit v0.24.1 am S23.
  - **Aufschläge:** 77 statt 64 der 86 Punkte gefunden, 4 statt 2 zu viel. (a) Der Ton warf 10 Aufschläge „ohne Knall“ weg, obwohl der Versatz nur bei 38 % der Aufschläge passte. Hier knallt es 2,35-mal je gehörter Sekunde (Halle 0,84), da passt fast jeder Versatz zufällig. Der Ton gilt jetzt erst, wenn die Hälfte der Aufschläge passt (`MIN_SHARE`, `MIN_ANTEIL` 0,5; Halle 59 bis 86 %).
    (b) Der nächste Punkt hing oft als „weiterer Aufschlag“ am vorigen. Liefen nach dem Aufschlag mindestens 4 Schläge im Wechsel und kam dann ein Schnitt oder mehr als 5 s Pause, beginnt ein neuer Punkt (`group_points`, `Aufschlagsuche.punkte`).
    Es fehlen noch die Punkte 5, 10, 11, 35, 51, 61, 67, 73 und 79, meist wegen eines Scheinschlags des Gegners direkt nach dem Schnitt. Eine längere Frist nach Schnitten (1,0 oder 1,5 s) brachte 1 Punkt mehr und 2 falsche, also nicht übernommen.
  - **Gewinner:** 60 von 77 richtig statt 44 von 64; als sicher gemeldet 39, davon 36 richtig. Neu: **Ein Schnitt beendet den Punkt** (`find_winners`, `Gewinnersuche.finde(schnitte)`), denn dahinter läuft schon der nächste, auch wenn dessen Aufschlag fehlt. Das allein machte 7 Gewinner mehr richtig.
  - **Vorhand/Rückhand** an 143 von Hand bestimmten Schlägen dieses Videos (Links- und Rechtshänder, vorn und hinten), mit Körperhaltung: **124 richtig, 8 falsch, 11 offen** statt 106 / 10 / 27. Nur aus dem Ball: 107 / 6 / 30 statt 85 / 7 / 51.
    (a) Vorn fehlte bei 51 von 189 Schlägen der Spieler, weil er im Ausfallschritt breiter als hoch ist oder die Beine unten aus dem Bild ragen. Für die Körperseite und die Haltung genügt das jetzt (`reaching_box`, `Messdaten.schlaeger`), für Standort und Volley nicht.
    (b) Kommt der Ball quer auf den Körper zu, zählt, wo er gleich danach wäre: Gerade durch die Ballorte der letzten 4/30 s, um 2/30 s verlängert (`TREND`, `AHEAD`).
  - **Gegenprobe an den eigenen Videos:** Punkte unverändert (5 min 18, 9 min 17, ganzes Match 107, das geschnittene Video aus v0.24.1 34 von 36). Gewinner allein aus dem Ball: 9 min 14 von 17 wie bisher, geschnittenes Video 27 statt 26 von 34, **5 min 15 statt 16 von 17** (Punkt 12: Er war nur durch einen Schlag hinter dem Schnitt richtig). Schlagart nur aus dem Ball: 9 min 33 / 1 / 8 wie bisher, 5 min 25 / 0 / 22 statt 26 / 1 / 20.
    Alle Regeln sind an dem Turniervideo gewählt, seine Zahlen sind also **kein ehrlicher Test**.
  - **Anzeigetafel:** Mit Vorsprung stand nach jedem Spiel kurz „30:0“, auch wenn der letzte Punkt des Spiels noch fehlte (etwa nach 40:15). Fehlt der letzte Punkt, bleibt der wahre Stand jetzt bis zum nächsten Aufschlag stehen; ist das Spiel wirklich zu Ende, sind die Punkte bis dahin leer (`Punktetafel.tafel`).
  - **„1,3 m ± 0,0 m“** war nur gerundet (133 ± 5 cm). Kleine Unsicherheiten stehen jetzt in cm. An 12 Bildern geprüft: Die berechneten Linien liegen vorn und an den Seiten 1 bis 2 cm neben den echten, die Mittellinie 4,5 cm, hinten rund 7 cm. ± 5 cm ist also ehrlich.
  - **Prüfdaten:** `pruefdaten/sand_17min_punkte.json` (86 Punkte aus der Tafel) und `sand_17min_schlagart.json` (157 Schläge). Neu auswerten ist nicht nötig, Öffnen rechnet aus den Messdaten neu; nur die Körperhaltung für neu erkannte Schläge braucht das Video.
  - **Rechenzeit am S23 (v0.24.1, dieses Video):** 1057 s Video in 604 s, 87 Bilder/s. Jetzt bremst der KI-Chip: 31561 Durchläufe zu 14,2 ms sind 448 s davon. Körperhaltung 46 s, Ton 22 s; höchstens 46 °C, ein Drittel der Zeit „stark“ erwärmt.
- **v0.25.0** (dem Nutzer geschickt, Gerätetest grün; am S23 gelaufen): **Stand am Anfang einfach eingeben, Vorsprung in jedem Spiel, Spieler neu zuordnen** (Rückmeldung zum fremden Video aus v0.24.1).
  - **Anlass:** Im fremden Video beginnt der stärkere Spieler **jedes Spiel mit 30:0**. Die Zählung kannte das nicht, die Spiele endeten an der falschen Stelle, und nach dem Seitenwechsel stand derselbe Name noch vorn. Der Stand am Anfang war nur als „Aufschläger : Rückschläger“ aus einer langen Liste zu wählen, das war nicht zu verstehen.
  - **Stand am Anfang** (`Anfangsfrage.kt`, Knopf „Anfang 0:0 ✎“ ganz oben in der Punkteliste oder „⋮“): je Spieler 0/15/30/40/Vorteil antippen, Spiele mit − und +, Haken **„Jedes Spiel beginnt mit diesem Stand (Vorsprung)“**. Passt der Stand nicht zur Hälfte des ersten Aufschlags, steht das gleich da; dann fehlt davor wohl ein Punkt.
    Kern: `Anfangsstand` (`Punktetafel.kt`), `Spielstand.passe(vorsprung, sicher, vorne)`, Python `fit_score(lead, sure, front)`. Im Tiebreak gibt es keinen Vorsprung. Der Stand gehört dem Namen, nicht dem Aufschläger; ohne Namen dem, der zuerst vorn steht. Alte gespeicherte Stände werden übernommen.
  - **Spieler zuordnen:** Knopf „Wer ist wer? ✎“ oben in der Liste, beliebig oft; was gilt, ist angekreuzt, und auf jeder Kachel stehen Name und Zeit. Gefragt wird jetzt **ein Bild je Spiel** statt je Abschnitt, denn einen übersehenen Seitenwechsel konnte der Nutzer sonst nicht melden. Im aufgeklappten Punkt vertauscht der Knopf „⇄“ zwischen den beiden Namen nach einer Rückfrage das ganze Spiel.
    Findet eine neue Auswertung Abschnitte ohne Bild, fragt die App einmal danach. Genau das fehlte: Die Antworten stammten aus der Zeit, als die ersten drei Minuten noch nicht erkannt wurden.
  - **Seiten an der Kleidung** (`players.py`, `Kleidung.kt`): Alle Seitenwechsel werden jetzt gemeinsam gesucht statt einer nach dem anderen, jedes Bild des Nutzers gilt dabei als sicher. Zählt die App mit Vorsprung, entscheiden Spielstand und Bilder zusammen, sonst wie bisher zuerst die Kleidung (gemessen besser).
  - **Gemessen am PC mit den Messdaten des Nutzers** (Wahrheit: Punktetafel im Bild, 36 Punkte; Entwicklungsdaten): Seiten falsch bei 0 statt 5,9 % der Punkte. Mit leicht verfremdeten Farben und Aufschlägen rund 6 statt 20 bis 30 %, stark verfremdet 7 bis 20 %. Der Stand vor dem Punkt stimmt bei 24 von 36, nur mit „30:0 am Anfang“ bei 8, ohne Angabe bei 3.
    Zwei echte Punkte (154 s, 349 s) hält die App mit Vorsprung für „wohl kein Punkt“; antippen holt sie zurück. Gewinner richtig weiter nur bei 24 von 36, die übrigen muss der Nutzer berichtigen.
    Gegenprobe ohne Vorsprung an zwei langen eigenen Matches mit verfremdeten Daten und zufälligen Bildern: 0 bis 1 % falsch bei leichter, 1 bis 7 % bei starker Störung.
  - **Fehlenden Punkt hinzufügen** fragt jetzt „Wer schlägt auf?“ und „Bei welchem Stand?“, das Wahrscheinlichste ist vorgewählt. Neu auswerten ist für v0.25.0 nicht nötig, Öffnen genügt.
- **v0.24.1** (dem Nutzer geschickt, Gerätetest grün; am S23 gelaufen): **Fremde, geschnittene Videos mit 60 Bildern/s.** Anlass: ein Ausschnitt aus einem fremden Video (392 s, 60 fps, draußen, hart geschnitten), bei dem erst ab 3:05 etwas erkannt wurde.
  - **Drei Minuten fehlten**, weil Licht und Kamera wechselten: Bei 3:13 kippte die Kamera um 37 Pixel, zugleich kam das Flutlicht. Das Standbild stammt aus der Zeit danach; davor war das Bild ihm zu unähnlich (0,39 bis 0,50, Schwelle 0,45), die Stellung galt als unbekannt, und die Linien passten nicht.
    Jetzt entscheiden bei Zweifeln (ab 0,25) die Platzlinien (`Kalibrierung.passtIn`, Python `lines_fit`): Deckung mindestens 0,4 und 60 % der Deckung bei der Kalibrierung. Gemessen: richtig 0,44 bis 0,64, 15 Pixel daneben höchstens 0,35, fremder Platz höchstens 0,16 (Ähnlichkeit dort auch höchstens 0,16).
    Gegenprobe an den beiden Hallenvideos (8735 Messbilder, derselbe Lauf mit und ohne): Die Linien werden 3-mal gefragt, die Kameralage ist in jedem Bild gleich.
  - **Aufschläge von hinten fehlten**, weil zwei Regeln Bilder statt Zeit zählten (`Aufschlagsuche.jeBild`, Python `_per_frame`): Der Ballwurf wog bei 60 Bildern/s doppelt so viel, und der Knick beim Treffen wurde im halben Zeitfenster gesucht. **Wichtig für die Aufnahmen mit 120 Bildern/s**, dort wäre es das Vierfache gewesen.
  - **Nach einem Schnitt** ist der erste Schlag meist der Aufschlag: Solange der Gegner seither nicht geschlagen hat, zählt ein „Anflug“ nur noch 30 %. Schläge in den ersten 0,4 s nach einem Schnitt beweisen keinen laufenden Ballwechsel. Der Wechsel der Hälfte darf auch auf einen vermuteten Schnitt folgen.
  - **Geprüft an der eingeblendeten Punktetafel** (36 Punkte; alles am PC mit den Messdaten vom S23 gerechnet): Punkte 18 → **34**, Gewinner richtig 12 → **26**, als sicher gemeldet 10 (6 richtig) → 21 (16 richtig), kein Punkt zu viel. Die Regeln sind an diesem Video entstanden, also **kein ehrlicher Test**.
    Gegenprobe an vier Messdaten mit 30 Bildern/s (5 min, 9 min, ganzes Match, ein zweites Fremdvideo): keine Zeile der Punktanfänge und Gewinner anders. Es fehlen noch 2:37 (Bahn läuft glatt durch den Treffpunkt) und 5:35 (Spur folgt nach dem Treffen dem Schläger).
  - **Linien und Verzerrung geprüft, nichts geändert:** Das Video ist kaum verzerrt. Mit und ohne Verzerrung liegt die Kalibrierung gleich gut (Median 1,05 und 1,09 Pixel). Die App rechnet eine kleine hinzu (k1 -0,075, k2 +0,12), dadurch biegt sich die Grundlinie ganz am Bildrand.
  - **Ton geprüft, nichts geändert:** Er kommt hier rund 0,2 s nach dem Bild, die Schläge heben sich aber nur um 9 bis 13 dB ab (Halle 13 bis 28), deshalb bleibt er außen vor. Lässt man leisere Knalle gelten, findet die Suche einen falschen Versatz (0,34 s).
  - Format 20: Vorhandene Auswertungen rechnen beim Öffnen neu. Wo ein Abschnitt als „passen die Linien nicht zum Platz“ ausgelassen wurde, hilft nur **neu auswerten**.
- **v0.24.0** (am S23 gelaufen, 25.12.2026: Fremdvideo mit 10 angesehenen Schlägen, 4 davon entschieden, 43 Bilder in 3 s, je Bild Ausschnitt 12,1 und Netz 31,3 ms): **Vorhand und Rückhand auch an der Körperhaltung.**
  - **Wann:** nur bei Schlägen in Ballwechseln, bei denen der Ball nichts verrät (zu nah am Körper oder nicht gesehen). Nach der Auswertung liest `Haltungssuche` je Schlag fünf Bilder kurz vor dem Treffer noch einmal aus dem Video.
  - **Wie:** Das Gelenknetz aus MediaPipe Pose Landmarker „full“ (`Gelenknetz`, LiteRT 1.4.0 auf dem Prozessor) findet Schultern, Hüfte und Hände im Spielerkasten; eine eigene Menschensuche braucht es nicht. Liegt die Schlaghand im Median mehr als 0,08 Körperhöhen rechts der Körpermitte, ist es
    beim Rechtshänder die Vorhand, unter -0,02 die Rückhand, dazwischen bleibt es offen (`Koerper.art`, Python `stroke_by_hands`). Der Ball geht immer vor.
  - **Ergebnis** an den 89 von Hand bestimmten Schlägen, ganze Kette mit den Messdaten vom S23, am PC gerechnet (richtig / falsch / offen): 60 / 3 / 26 → **74 / 4 / 11** (5 min 26 / 2 / 19 → 33 / 3 / 11, 9 min 34 / 1 / 7 → 41 / 1 / 0).
    **Optimistisch:** Grenze und Zweifelzone sind an denselben Schlägen gewählt. Ein ehrlicher Test braucht ein neues Video. Steht der Spieler nicht im Bild, hilft auch das nicht.
  - **Anzeige:** „Vorhand?“ und „Rückhand?“ mit Fragezeichen, wenn nur die Haltung dafür spricht. In Karte, Filtern und Statistik zählen sie mit.
  - **Ohne neue Auswertung:** Format 19; beim Öffnen sieht die App die offenen Schläge einmal an und merkt sich das in den Messdaten (Zeile `haltung`). Fehlt das Video, bleiben sie offen. Der Bericht nennt Zahl und Rechenzeit („Körperhaltung: …“).
    Umfang beim ganzen Hallenmatch (Messdaten aus 0.22.2, am PC gezählt): 467 Schläge in Ballwechseln, 201 offen, davon 139 mit sichtbarem Spieler; das sind 672 Bilder an 138 Stellen.
  - **Netz und Lizenz:** `gelenke.tflite` (6,4 MB, Apache 2.0, Hinweis in `assets/LIZENZ_KOERPERHALTUNG.txt`) liegt nicht im Repo. Der Task `HoleGelenknetz` lädt es beim ersten Bauen von Google und prüft die Prüfsumme. Die App selbst hat weiter kein Internet-Recht.
  - **Test ohne echte Menschen:** `Figur.kt` zeichnet einen Spieler, den das Netz in drei Größen erkennt; der Gerätetest vergleicht seine Hände mit den am PC gerechneten.
- **v0.23.0** (am S23 bestätigt, 25.12.2026: 392 s Video mit 60 fps in 231 s, **102 Bilder/s** auf allen acht Kernen; je Bild Lesen 2,7, Verkleinern 2,3, Bewegung 3,7, Kamera 1,8 ms, Netz 13,8 ms je Durchlauf; höchstens 39 °C): **Schneller auswerten.**
  - **Kameralage nur bei Bedarf** (`Ruheprobe`, Python `StillCheck`): Zehnmal je Sekunde werden nur noch die rund 2000 Vergleichspunkte der feinsten Stufe nachgesehen, je 4 × 4 Pixel. Voll gemessen wird, wenn sich etwas bewegt hat, und sonst einmal je Sekunde.
    Solange die Kamera steht, zählt der Median aller guten Messungen der letzten 10 s. Einzelne Messungen lagen bis zu 10 Pixel daneben, wenn jemand dicht vor der Kamera vorbeiging, obwohl sich nichts bewegt hatte.
    Drei ganze Videos (26 min) gegen „immer voll“: 1838 statt 15 734 volle Messungen, am PC 2,5 → 0,9 ms je Messung, dieselben Rucke, Lage je Bild in der Mitte 0,05 bis 0,11 Pixel anders. Punkte und Gewinner gleich, 630 Ereignisse gleich bis auf eines.
    Dieses eine (5-min-Video, Schlag vorn bei 2:08,3, gemeldet bei 2:09,8) steht auf der Kippe: Mit den Messdaten vom S23 kommt der falsche Zeitpunkt auch bei winzig verschobener Lage in 14 von 16 Fällen heraus.
    Künstliche Rucke von 0,3 bis 60 Pixel fallen an echten Bildern alle auf, in der strukturarmen Testszene ab 1 Pixel; kleinere sieht spätestens die Messung nach 1 s. Zwischenstände älterer Fassungen gelten nicht mehr (`FASSUNG` 4).
  - **Offene App, dunkler Bildschirm** (`Dunkel.kt`): Beim Auswerten bleibt die App vorn, damit Android ihr alle acht Kerne lässt. Nach 20 s ohne Berührung wird alles schwarz, bis auf eine schwache Zeile mit dem Stand, die jede Minute wandert (OLED). Der erste Tipper macht nur hell, auch auf „Abbrechen“.
    Ist die Auswertung im Dunkeln fertig, darf der Bildschirm von selbst ausgehen. Bildschirm ausschalten oder etwas anderes öffnen geht weiter wie bisher, nur langsamer.
  - **Bericht:** Lief ein Teil im Hintergrund, stehen dort Bilder je Sekunde im Hintergrund und mit offener App. **Am S23 zu messen:** wie viel schneller, wie warm.
- **v0.22.2** (dem Nutzer geschickt, Gerätetest grün; am S23 gelaufen, im Hauptbranch): **Auch Aufschläge, deren Spur erst spät einsetzt.**
  - **Erste Messung am ganzen Match** (v0.22.1 am S23, 74 min): Ton +118 ms neben dem Bild, 105 von 150 Aufschlägen passen genau, 284 Stellen in 15 s angehört. 11 Aufschläge fielen weg: 10 Fehlalarme (6 hatte der Nutzer selbst mit „zählt nicht“ markiert, bei 4 ist auf den Bildern keiner zu sehen) und ein echter, der 2. bei 57:34.
    Dort setzt die Ballspur erst 0,27 s nach dem Treffen ein, gesucht wurde nur bis 0,25 s davor. Jetzt bis 0,35 s, aber nur, wenn näher dran nichts knallt und die Flugbahn ab dort passt. Die Fehlalarme bei 3:13 und 6:18 mit ähnlich frühem Knall bleiben verworfen, denn von dort passt keine Bahn.
    Nachgerechnet: 10 von 10 Fehlalarmen weg, 57:34 wieder da und mit 107 statt unsicheren 166 km/h. Spielstand und alle 107 gezählten Punkte sind unverändert, Gewinner aus dem Ball allein 86 statt 85 von 107. Die Grenze ist an diesem einen Fall gewählt.
    **Am S23 bestätigt:** Die Messdaten zeigen genau dieses Ergebnis, sonst hat sich an der Punkteliste nichts geändert, und der Nutzer bestätigt 57:34 als 2. Aufschlag. Den Punkt ab 57:22 gibt die App jetzt von selbst richtig an (Fehler hinten, im Aus).
  - **Wo die Gewinner-Erkennung noch irrt** (21 von 107 im ganzen Match, einer davon ohne Vorschlag): 11-mal hat die App das Ende des Ballwechsels nicht gesehen („vermutet“ oder „kommt nicht zurück“), 5-mal meldet sie falsch „Netz“, 4-mal falsch „aus“. Ist sie sich sicher (über 80 %), stimmen 59 von 62, sonst 27 von 45.
- **v0.22.1** (dem Nutzer geschickt, Gerätetest grün; am S23 gelaufen, siehe v0.22.2): **Ruhige Stellen gelten nicht mehr als stumm.**
  - **Fehler in v0.22.0:** Schon ein Schritt von 2 ms unter −90 dB machte eine Stelle „stumm“. In echten Aufnahmen hat das jedes dritte Stück von 2 s, und vor Aufschlägen ist es besonders ruhig: Am S23 fielen 180 von 284 Stellen aus, von 150 Aufschlägen blieben 5, der Ton passte „nicht zu den Aufschlägen“.
    Geprüft hatte ich den Filter an vorher berechneten Knallen, nicht mit `Tonhoerer` am echten Ton. Jetzt zählt erst 0,1 s am Stück als stumm (in den drei Originalvideos höchstens 34 ms, im App-Export dreimal 0,1 bis 0,23 s), und `versatz` lässt nicht angehörte Aufschläge weg.
  - **Mit `Tonhoerer` am echten Ton der drei Videos nachgestellt:** 0 von 130 Stellen stumm, dieselben 5 Fehlalarme fallen weg, kein anderer Aufschlag. Die Knalle weichen an rund jeder vierten Stelle etwas vom Anhören am Stück ab (anderes 2-ms-Raster), das Ergebnis nicht.
  - **Das Abhören am S23 stimmt:** Seine 29 Knalle im Ausschnitt 61:51 bis 73:31 liegen alle höchstens 2 ms neben denen aus dem Original. Dauer für 284 Stellen (11,3 min): 41 s.
  - **Ganze Auswertung am S23 mit v0.22.0** (25.12.2026): 2126 s statt 2585 s (v0.19.0), Kameralage 9,9 statt 17,0 ms je Bild. Die stehen gebliebene Fläche ab 25:49 ist weg (hängende Flächen zusammen 31 statt 310 s).
    **Bremse:** 91 % der Zeit lief sie im Hintergrund, und 90 % der Zeit durfte sie nur auf die Kerne 0 bis 2. Bei offener App und eingeschaltetem Bildschirm wären es alle acht; wie viel das bringt und wie warm das Handy dabei wird, ist nicht gemessen.
- **v0.22.0** (dem Nutzer geschickt, Gerätetest grün; am S23 fiel der Ton aus, siehe v0.22.1): **Kein Knall, kein Aufschlag; Ton nur noch an den nötigen Stellen.**
  - **Filter:** Ein gemeldeter Aufschlag fällt weg, wenn dort nichts ab 9 dB knallt oder der Knall mehr als 0,1 s zu früh kommt und die Flugbahn nicht ab dort passt (`Schlagton.treffer`, `Aufschlag.passtAb`). Was daran scheitert, verdrängt auch keinen Aufschlag kurz danach (`Aufschlagsuche.waehle`).
    Er gilt je Seite und nur, wenn Aufschläge dort sicher zu hören sind (`hoerbar`: mindestens 4 und 70 % gehört, Mittel − 2,5 Streuungen über 9 dB). Für die genaue Trefferzeit zählen weiter nur Knalle ab 12 dB.
  - **Gemessen** (5-min-, 9-min-Video und Match 61:51 bis 73:31, 77 gemeldete Aufschläge): Alle 5 Fehlalarme fallen weg (9-min 8:27; Match 64:04, 64:24, 72:08, 72:21), keiner der 72 anderen. Von diesen sind die 25 im Match nicht einzeln am Bild geprüft. Gewinner im Match-Ausschnitt mit Spielstand weiter 18 von 18, aus dem Ball allein 17 statt 16.
    Gegenprobe: Um 3,7 s verschobener oder 6 dB leiserer Ton wirft nichts weg. Die Grenzen sind an denselben Videos gewählt; draußen und an anderen Hallen ist nichts geprüft.
  - **Ton nur an den nötigen Stellen:** `Messdaten.werteAus(hoere)` nennt die Stellen, an denen ein Aufschlag möglich ist (0,7 s davor bis 1,3 s danach), `Tonspur` springt dorthin, mit drei Lesern gleichzeitig. Im ganzen Match sind das 283 Stellen, 11 von 74 Minuten. Dieselben Aufschläge wie beim Anhören am Stück.
    Anlass: Am S23 dauerte das Anhören des ganzen Matches in v0.21.0 „sehr, sehr lange“ und endete ohne einen einzigen Knall; die Aufschläge blieben also ungenau, und die App sagte nichts dazu. Woran es scheiterte, steht nicht in den Messdaten (eine Tonspur hat die Datei).
    Jetzt wird eine gescheiterte Stelle mit neuem Decoder wiederholt, der Bericht nennt Zahl, Dauer oder den Grund („Ton: …“), und nach einem Fehlschlag versucht es die App beim nächsten Öffnen noch bis zu zweimal.
  - Wo der Ton fehlt oder stumm ist, gilt „kein Knall“ nichts (`Knalle.gehoert`; Messdaten: Zeile `gehoert`, dazu `knalle ab90` für die Schwelle in 0,1 dB; ohne `ab` waren es 12 dB).
- **v0.21.0** (auf dem Hauptbranch, Gerätetest grün; am S23 ohne Ton gerechnet, siehe v0.22.0): **Trefferzeit der Aufschläge aus dem Schlagton.**
  - `Tonspur` las neben der Auswertung die ganze Tonspur (`MediaExtractor`/`MediaCodec`), `Tonhoerer` merkt sich nur Zeit und Stärke der Knalle, `Schlagton` findet den Versatz zum Bild und die Trefferzeit (Port von `sound.py`).
    Im Bericht steht dann „Ton: +130 ms neben dem Bild (15 von 27 Aufschlägen, …)“ oder dass er nicht passt. Ohne Ton oder bei einem Lesefehler rechnet die App wie bisher.
  - **An den Messdaten vom S23 gemessen:** Tempofehler der Aufschläge hinten im Median 6 → 3 km/h, vorn 8 → 1 km/h (34 Aufschläge, gegen die eigene genaue Trefferzeit, kein Radar). Mehr Aufschläge mit Tempo gibt es dadurch nicht. Einzelheiten: [RECHERCHE_OPEN_SOURCE.md](RECHERCHE_OPEN_SOURCE.md), „Schlagton im Rechenkern“.
  - Messdaten: neue Kopfzeile `knalle` (Zeit in 0,1 ms, Anstieg in 0,1 dB) vor `bilder`; ältere Dateien bleiben lesbar. Ältere Auswertungen rechnet die App beim Öffnen neu und hört dafür einmal das Video ab (Format 15).
    (mit Fortschritt in Prozent). Weil sich Aufschläge dabei verschieben, erkennt `Ergebnis.frischeAuf` denselben Punkt jetzt bis 0,4 s daneben wieder (vorher 0,02 s), sonst müssten die Spieler neu verglichen werden.
  - **Vor dem Zusammenführen nachgemessen** am Originalausschnitt 61:51 bis 73:31 des ganzen Matches (HEVC mit AAC, S23), den die Tonerkennung vorher nicht kannte: Versatz +132 ms, 18 von 29 Aufschlägen belegen ihn, um 37 bis 401 s verschobener Ton wird abgelehnt (4 von 4).
    Gewinner: mit Spielstand weiter 18 von 18, aus dem Ball allein 16 → 17, sicher 8 (alle richtig). Größte Tempoänderung 161 → 140 km/h.
  - **Dabei gefundener Fehler:** Bei 73:16 stand ein falscher Schlag des Rückschlägers 50 ms vor dem Aufschlag im Bild. Der gehörte Aufschlag rutschte davor, der falsche Schlag galt als Return, der Punkt ging an den Falschen.
    Was der Aufschlag beim Verschieben überholt, fällt jetzt weg (`Aufschlag.verschiebe`, `shots._hear_serves`).
  - „Kein Knall, kein Aufschlag“ passt auch hier: Von den 29 gemeldeten sind 64:04 und 72:08 ohne Knall (bei 72:08 ist auf den Bildern kein Aufschlag zu sehen), bei 64:24 und 72:21 liegt er rund 0,2 s daneben (dort wird nur ein Ball zurückgespielt). Seit v0.22.0 eingebaut.
  - Anzeigetafel: Spalte eines Match-Tiebreaks breiter. Gerätetest „Player trifft jedes Bild“: Beim Ton zählt jedes gezeigte Bild einmal, vorher zählte ein hängendes Bild bis zu zehnmal (Lauf zu v0.20.0 dadurch rot, 93 ms; je gezeigtem Bild sind es 4 ms).
- **v0.20.0** (nur zusammen mit v0.21.0 ausgeliefert; Gerätetest: siehe dort): **Satz und Tiebreak von Hand, Punkte im Player durchgehen** (Wünsche des Nutzers).
  - **Von Hand:** Punkt antippen, „⋮ → Neuer Satz oder Tiebreak ab Punkt N“: neuer Satz, Tiebreak bis 7 (entscheidet den laufenden Satz, die Spiele davor gelten als ausgeglichen), Match-Tiebreak bis 10 (eigener Satz, steht mit seinen Punkten auf der Tafel, etwa 10:8),
    oder „es geht normal weiter“, wo die App von selbst einen Satz oder Tiebreak beginnen ließe (Satz ohne Tiebreak, oder sie hat sich verzählt). Im Kern `Satzbeginn` in `Angabe.beginn`, gezählt von `Punktetafel.Satzzaehler`; dort fängt `Spielstand.passe` neu bei 0:0 an.
  - **Ergebnis des Satzes davor:** Wird nach einem neuen Satz gefragt und lässt sich berichtigen (`Satzbeginn.davor`), denn meist hat sich die App dort verzählt. Hat sie den Satz davor schon kurz vorher beendet (niemand hat danach 4 Spiele), fragt sie, ob die Punkte dazwischen noch dazugehören.
  - Zählt der markierte Punkt nicht, gilt die Angabe für den nächsten. Neue Spalten in `punkte.csv`: `beginn_angabe`, `satz_davor_angabe`. In der Punkteliste steht über jedem Satz sein Ergebnis.
  - **Seitenwechsel im Tiebreak:** Endete er kurz nach einem Wechsel (7:0, 10:3), hielt die Kleidungserkennung die ein bis drei Punkte danach für Ausreißer und gab sie dem Falschen. Jetzt zählt die Aufschlagfolge: Zweimal nacheinander wechselt die Aufschlagseite nur um einen Seitenwechsel herum
    (`Punktetafel.werVorn`). Geprüft an durchgespielten Matches mit allen Ergebnissen bis 10:8, noch an keinem Video.
  - **Filter in der Punkteliste** (`Filterwahl.kt`, dieselben Knöpfe wie im Speichern-Fenster, dazu Highlights): Die Liste zeigt nur, was passt, und der Player spielt nur diese Punkte, einen nach dem anderen, mit Vor- und Nachlauf wie zuletzt beim Speichern (`Abspieler.beschraenke`).
    ◂ ▸ springen zwischen den Punkten, ✕ schaltet den Filter aus. Ein gerade geöffneter Punkt bleibt stehen, auch wenn er nach einer Änderung nicht mehr passt.
  - Das ganze Match des Nutzers ergibt mit seinen 115 Angaben weiter 6:2, 3:6.
- **v0.19.3** (dem Nutzer geschickt, Gerätetest grün; am S23 noch keine Rückmeldung): **Aufschläge mit sehr hohem Ballwurf.**
  - **Anlass:** Die im ganzen Match verpassten Aufschläge bei 67:10 und 69:08, geprüft am Originalausschnitt 61:51 bis 73:31 (Matchbild = Ausschnittbild + 111352, bei 73 min um 1 verschoben).
    Die Suche fand beide und bewertete sie gut (Kosten 3,7 und 3,1 von erlaubten 11). Verworfen wurden sie, weil weniger als 3 s davor ein Schlag gemeldet war: Der Ball ist dort 1,4 s in der Luft und fliegt 0,5 s lang über dem Bild. Das Hochwerfen selbst zählte als Schlag, der Ballwechsel schien also noch zu laufen.
    Ob das passiert, hing an Kleinigkeiten in der Spur; v0.18.1 hatte Glück.
  - **Neue Regel** (`Aufschlagsuche.hochwurf`, Vorlage `_high_toss`): Steigt und fällt der Ball vor dem Treffen mit der Erdbeschleunigung an derselben Stelle und endet die Bahn am Treffpunkt (± 0,8 m), war es der Ballwurf. Schläge davor zählen dann nicht.
  - **Gemessen** (Entwicklungsdaten): In den Messdaten des ganzen Matches kommen genau drei Aufschläge dazu, alle echt (67:10, 69:08 und ein zweiter Aufschlag bei 61:17, den auch v0.18.1 übersah). Alle 115 Angaben des Nutzers finden ihren Aufschlag direkt, 6:2, 3:6.
    Gewinner ohne Angaben 96 von 106 statt 94 von 104, „sicher“ 53 von 58 statt 52 von 57. In den Messdaten der beiden anderen Hallenvideos ändert sich nichts.
  - **Verworfen:** die Regel auch bei Bahnen ohne Knick am Treffpunkt. Dann gehen Lobs als Ballwurf durch (2 falsche Aufschläge je Video). Hinten ist der Knick manchmal zu klein, dort kann ein hoher Wurf weiter durchrutschen.
  - **Ohne neue Auswertung:** Format 14, die App rechnet vorhandene Messdaten beim Öffnen neu.
  - **Spieler nach dem Lichtwechsel** am selben Ausschnitt gegen YOLOX (vorn 395, hinten 547 Bilder): v0.18.1 40 / 45 %, v0.19.0 86 / 92 % (beide vom S23), v0.19.2 am PC nachgerechnet 92 / 97 %. Die Nachrechnung lernt den Hintergrund aus dem Ausschnitt statt aus dem ganzen Match, der letzte Schritt ist also nicht allein der neuen Fassung zuzuschreiben: Die 10-s-Regel ändert hier nur 4 Bilder.
  - **Offen:** Bei 60:49 fehlt seit v0.19.0 ein Aufschlag hinten (kein Ballwurf zu sehen, Kosten 8,2, davor gemeldete Schläge). Daraus wird bei 61:04 ein zusätzlicher Punkt, den die Zählung selbst als „wohl kein Punkt“ einstuft. Bei 64:04 stehen beide nur herum, die Suche meldet dort trotzdem einen Aufschlag.
- **v0.19.2** (Gerätetest grün; am S23 noch nicht gelaufen): **Falsch gelernter Hintergrund löst sich nach 10 s auf.**
  - **Anlass:** Die Fläche von 25:49 bis 28:24 im ganzen Match. Der Nutzer lud dazu einen Export der App hoch (25:00 bis 35:18 ohne Pausen, mit Einblendung). Die Matchzeit jedes Bilds ergibt sich aus der eingeblendeten Ballspur.
    Dort steht niemand: Der Hintergrund war falsch gelernt, vermutlich weil in der Pause davor (25:40 bis 25:55, im Export nicht enthalten) jemand dicht vor der Kamera stand. Die Fläche ist so groß wie ein Mensch und blieb geschützt, weil immer ein Spieler durchlief.
    Gegen YOLOX war v0.19.0 dort **schlechter** als v0.18.1: vorn 48 statt 86 %, hinten 25 statt 87 % (je 114 Bilder). Nach dem Kippen der Kamera (28:29) war sie besser: 29:00 bis 31:42 vorn 62 statt 53 %, hinten 52 statt 25 %.
  - **Neue Regel** (`Bewegung.FREMD_S`, Vorlage `WRONG_S`): Weicht eine Stelle 10 s lang ununterbrochen vom Hintergrund ab und ist gerade 3 s still, wird sie trotz Schutz übernommen.
  - **Gemessen** mit nachgestelltem falschem Hintergrund am selben Ausschnitt: Die Fläche ist nach 10 s weg statt nie. Danach vorn 87 bis 95 %, hinten 86 bis 87 %, wie ohne die Störung. An fünf Abschnitten der beiden anderen Hallenvideos (je 100 s) ändert sich nichts, nach dem Kippen der Kamera fast nichts (vorn 27 → 34 % kurz danach, 67 Bilder).
  - **Auch der Versuch in v0.19.1 war falsch angelegt** (die nachgestellte Fläche blieb dort gar nicht hängen). „5 s Stillstand“ hätte hier ebenfalls geholfen, erkennt wartende Spieler aber schlechter.
  - **Bericht:** dazu Akkustand, Akkutemperatur und ob geladen wurde.
- **v0.19.1** (Gerätetest grün; am S23 noch nicht gelaufen): **Angaben überstehen eine neue Auswertung, Bericht zeigt, was das Handy bremst.**
  - **Fehler behoben:** Erkannte eine neue Auswertung einen Aufschlag nicht mehr, verschwand die Angabe des Nutzers zu diesem Punkt aus der Liste (gespeichert blieb sie). Im ganzen Match waren das mit v0.19.0 zwei von 107 (67:10 und 69:08), und damit fehlte ein ganzes Spiel (3:6 → 2:6).
    `Punktetafel.rette` ordnet sie jetzt dem anderen Versuch desselben Punkts zu oder behält sie als hinzugefügten Punkt. An den Messdaten geprüft: wieder 107 Angaben und 6:2, 3:6. Wirkt beim Öffnen, ohne neue Auswertung.
  - **Kameralage billiger, gleiches Ergebnis:** Bildstufen werden wiederverwendet statt je Messung neu angelegt (2 MB), die Objektivkorrektur rechnet in Vektorbefehlen, `Graubild` kopiert nicht mehr. Am PC 2,3 → 1,9 ms je Messung; am S23 nicht gemessen.
  - **Bericht:** neue Zeile „Handy: Kerne …; Wärme: …“ (`Bremsen`, Probe alle 5 s) und der Energiesparmodus über die ganze Zeit, nicht nur am Ende.
  - **Verworfen:** Auch in geschützten Kästen übernehmen, was 5, 10 oder 20 s stillsteht (gegen die Fläche bei 25:49 bis 28:24, siehe v0.19.0). An einer nachgestellten Fläche half es nicht, mit 5 s wurden die Spieler schlechter erkannt (vorn 67 → 59 %).
- **v0.19.0** (Gerätetest grün; am S23 mit dem ganzen Match gelaufen): **Spieler auch nach einem Lichtwechsel, schneller auswerten** (Wünsche des Nutzers).
  - **Ursache:** Nicht nur das Licht. Wo sich in einem großen Kasten noch etwas bewegt, lernt der Hintergrund nicht dazu, damit ein wartender Spieler nicht zerfällt. Das galt aber auch für riesige Flächen: Fenster, der Platz nach einem Lichtwechsel, alles nach einem Kippen der Kamera.
    Solange ein Spieler darin läuft oder das Fenster flimmert, blieben sie für immer. Im ganzen Match war in den meisten Minuten über 90 % der Bilder ein solcher Kasten da, ab 64:39 fast die ganze obere Bildhälfte (dort 0 bis 3 % der Bilder mit hinterem Spieler).
    Bei 28:30 bis 34:41 war dazu die Kamera um über 200 Pixel gekippt (hinten 0 bis 37 %).
  - **Neue Regel** (`Kamera.menschMoeglich`, Vorlage `could_be_human`): Geschützt ist nur, was ein Mensch sein kann. Die Füße sagen, wie weit weg er steht; höher als 3 m (mit Schläger) oder viel zu breit ist keiner. Alles andere wird nach 3 s zum Hintergrund.
  - **Gemessen** an beiden Hallenvideos gegen einen unabhängigen Personenerkenner (YOLOX, nur zum Prüfen): Bilder mit riesiger Fläche 28 → 8 % (5 min) und 45 → 11 % (9 min), passender Kasten vorn 80 → 84 % und 80 → 83 %, hinten 85 → 86 % und 86 → 90 %.
    Mit nachgestelltem Lichtwechsel danach vorn 56 → 81 %, hinten 66 → 85 % (nur 16 bzw. 47 Prüfbilder). Aufschläge und Gewinner bleiben gleich (27 von 27, 20 von 21; 17 von 17, 15 von 17), je ein Punkt weniger gilt als „sicher“.
    Es muss am Handy neu ausgewertet werden, Auffrischen genügt nicht.
  - **Am S23 mit dem ganzen Match** (nur Messdaten, dort keine Bilder zum Vergleich): hinterer Spieler ab Minute 66 in 68 bis 85 % der Bilder statt 0 bis 2 %, vorderer meist 54 bis 77 % statt 0 bis 28 % (Minute 69 nur 16 %). Große Flächen, die mindestens 20 s stehen: 2755 → 310 s.
    Für Minute 11 bis 21 gibt es Bilder: vorn 74 bis 78 → 84 bis 88 %, hinten gleich gut. Gewinner ohne Angaben 94 von 104 statt 95 von 106, „sicher“ 52 von 57 statt 50 von 53: **unterm Strich nicht besser.** Zwei Aufschläge (67:10, 69:08) erkennt sie nicht mehr.
    Von 25:49 bis 28:24 steht eine Fläche, die der Größe nach ein naher Mensch sein könnte; der hintere Spieler verschwindet darin (Minute 28: 31 → 1 %). Behoben in v0.19.2.
  - **Grenze:** Läuft jemand gleich nach dem Lichtwechsel ohne Pause über dieselbe Stelle, bleibt dort eine Fläche, bis sie einmal 3 s frei ist.
  - **Schneller, gleiches Ergebnis:** Flecken suchen, Lücken schließen und Kameralage rechnen jetzt in C (`pixel.c`), an echten Bildern Bit für Bit wie Kotlin. Am PC Bewegung 3,2 → 2,4 ms und Kameralage 3,0 → 2,1 ms je Bild. Die Schlussrechnung sucht nur noch in der Umgebung statt in der ganzen Spur
    und verteilt sich auf alle Kerne (`nebeneinander`): ganzes Match 27 → 14 s am PC (vier Kerne), Ergebnis Byte für Byte gleich. Das hilft auch beim Auffrischen. **Am S23 nur 9 % schneller** (2585 statt 2833 s): Dort liefen auch unveränderte Schritte rund 1,8-mal so lang wie bei der Auswertung davor, das Handy war also insgesamt langsamer. Warum, sagte der Bericht nicht (seit v0.19.1 steht es darin). Längster Schritt war die Kameralage mit 17 ms je Bild.
  - **Verworfen:** Das Ballnetz auslassen, wo sich nichts Ballfarbenes bewegt: spart ein Viertel bis ein Drittel der Durchläufe, verliert aber 5 bis 23 % der Ballbilder.
- **v0.18.1** (Gerätetest grün; am S23 noch nicht bestätigt): **Kein unglaubwürdiges Tempo mehr, verständliche Durchschnitte, Zeit in Minuten, Clips schneller gespeichert** (Rückmeldung des Nutzers).
  - **Anlass:** Im Ballwechsel lag der eine Spieler vorn (81 gegen 80 km/h), bei Vorhand (82 gegen 79) und Rückhand (79 gegen 79) aber der andere. Richtig gerechnet: Bei 215 von 410 gemessenen Schlägen ist die Art nicht erkannt, und dort lag der erste vorn (82 gegen 80).
    Neue Zeilen „Übrige Ø (Art nicht erkannt)“ und „Art nicht erkannt“ machen das sichtbar.
  - **Hervorgehoben wird nur noch ein klarer Unterschied:** bei Mittelwerten mehr als das Doppelte des Standardfehlers (`Tempo.zufall`), sonst nie bei gleich angezeigten Werten. In diesem Match war keiner der drei Unterschiede größer als sein Standardfehler (2 bis 4 km/h).
  - **Player:** Die Zeit steht jetzt als „53:43,7“ statt „3223,65 s“, wie in der Punkteliste. Lässt man die Leiste los, rollt die Punkteliste zum passenden Punkt. Neue Knöpfe „−1 s“ und „+1 s“ neben den Einzelbildern („−1“, „+1“); ein laufendes Video läuft dabei weiter.
    ⏮ und ⏭ (Aufsprung) stehen dafür ohne Text da, sonst ragte „Export“ aus dem Bild.
  - **Anlass fürs Tempo:** Als schnellste Schläge standen ein Aufschlag mit 179 und eine Rückhand mit 133 km/h da, beides zu viel. An den Bildern der zwei Clips nachgemessen: etwa 105 bis 117 und 88 km/h.
    - **Aufschlag:** Die Flugbahn passte ab einem Bild mitten im Flug besser als ab dem Treffen (Drall zur Seite kennt sie nicht), damit fehlten 0,26 s Flugzeit. Läuft die Spur glatt durch den vermeintlichen Treffpunkt, zählt jetzt jeder frühere Beginn mit derselben Landung (Python und Kotlin).
      Bleibt sie auch danach glatt (unter 1 px, `Aufschlag.unterwegs`), gibt es kein Tempo. Mit künstlichem Drall waren 24 von 108 Aufschlägen zu spät erkannt; alle 24 fallen so auf, dazu 2 von 84 richtigen. Ebenfalls kein Tempo, wenn der Aufsprung nicht zu sehen war oder mehr als 1,5 m hinter der Aufschlaglinie liegt.
    - **Rückhand:** Der Aufsprung lag in einer Lücke der Ballspur und wurde 7 m zu weit hinten vermutet. Dagegen gibt es die `Gegenprobe` (nur Kotlin): Dort muss die Bahn durch alle Ballbilder gehen. Weicht das Tempo mehr als 15 % ab (bei gut gesehenem Aufsprung 30 %) oder ist sie selbst zu unsicher, zeigt die App keins.
      Geprüft an 211 Schlägen, deren gut gesehener Aufsprung versteckt wurde: über 20 % zu schnell waren vorher 13, unter den 156 übrigen keiner. Als Ersatz taugt die zweite Rechnung nicht, im Mittel ist sie nicht genauer. **Eingestellt und geprüft an denselben drei Videos**, die Zahlen sind also eher zu gut.
    - **Wirkung im ganzen Match:** Ein Tempo haben noch gut die Hälfte der Schläge. Schnellster Aufschlag 146 und 160 km/h (vorher 178 und 166), schnellste Rückhand 109 und 93 (vorher 109 und 133), im Ballwechsel im Mittel je 78. Der Abstand zwischen Schlägen von vorn und hinten schrumpft von 7,3 auf etwa 2 km/h (75 gegen 77), das ist nicht mehr als Zufall.
      Gewinner richtig: 95 statt 92 von 106, weil zwei Scheinaufschläge wegfallen; „sicher“ weiter 50 von 53. In den beiden älteren Videos ändert sich kein Punkt. Eine Referenz (Radar) fehlt weiterhin.
  - **Clips speichern:** Der Ton des ersten Ausschnitts wurde ab dem Anfang des Videos gesucht statt angesprungen. Bei einem Clip ab 41:54 stand die Anzeige deshalb lange bei 11 %.
- **v0.18.0** (Gerätetest grün; vom Nutzer am S23 benutzt, Nachrechnen und Statistik-Bild gehen): **Statistik als Bild, Gewinner öfter richtig** (Wunsch des Nutzers; Auswertung seiner fertigen Punkteliste zum ganzen Match).
  - **Statistik als Bild** (`Statistikbild`, im Statistikfenster „Teilen → Als Bild“): ein langes PNG im Hochformat, 1080 Pixel breit, für den gewählten Satz oder das ganze Match: Ergebnis je Satz, alle Werte, je Spieler die Karten für Aufschlag, Platzierung und Position.
    Es liegt in `Pictures/Ballistic`. Tabelle, Legende und Karten sind dieselben Bauteile wie im Fenster, gezeichnet mit fester Dichte und Schriftgröße, damit es auf jedem Handy gleich aussieht.
  - **Ergebnis des Matches nach den Angaben des Nutzers: 6:2, 3:6** (107 Punkte, 8 Fehlalarme, ein übersehener Punkt; `pruefdaten/halle_74min_punkte.json`). Ohne jede Angabe zählte v0.17.0 6:2, 5:3 und 85 von 106 Gewinnern richtig (als „sicher“ gemeldete: 46 von 50),
    v0.18.0 zählt 6:2, 3:5 und **92 von 106** (sicher: 50 von 53). Nur die Punkte ab 35, die in keinem Entwicklungsvideo vorkommen: vorher 55, jetzt 62 von 74.
    **Die neuen Zahlen sind zu gut**, denn eingestellt ist an denselben Punkten. Kreuzprobe je Spiel, nur aus dem Ball ohne Spielstand: 86 statt 81 von 106, Logverlust 0,402 statt 0,476. Der Nutzer sah die Vorschläge beim Angeben.
  - **Vorwissen über Fehler je Seite** (`FAULT`, `Gewinnersuche.FEHLER`): vorn 0,12, hinten 0,45 statt überall 0,25. Endete die gesehene Kette mit einem Schlag von vorn, gewann in Wahrheit jedes zweite Mal vorn, weil der letzte Schlag von hinten übersehen war. Darum ging der Punkt zu oft nach hinten.
  - **Vorteil des Aufschlägers** (`SERVER`, 0,6): Im Match gewann er 67 von 106 Punkten.
  - **Kein Aufschlag von der anderen Hälfte innerhalb von 4 s** (`SIDESTEP`): Bei 72:33 galt ein hoher Ball mitten im Ballwechsel als neuer Punkt. Ein Doppelfehler bei 72:04 ist jetzt ein Fehler im Ballwechsel, was zur Ballspur passt. Die Aufschläge der beiden älteren Videos bleiben gleich, ihre Gewinner auch (17 und 16 von 17).
  - **Ein Ass zählt erst, wenn der Nutzer den Punkt als Winner angibt:** Alle vier vermuteten Asse waren Fehler beim Return. **Winner und Fehler**, wenn der Gewinner feststeht (107 Punkte): 79 richtig, 8 falsch, 20 offen (v0.17.0: 82, 13, 12). Von 18 Winnern erkennt die App 8 statt 5, meldet aber auch 4 Fehler als Winner.
- **v0.17.0** (Gerätetest grün; am S23 vom Nutzer für die ganze Punkteliste benutzt): **Die schnellsten Aufschläge, Vorhände und Rückhände** (Wunsch des Nutzers).
  - **Speichern-Fenster:** bei „Schlag für Schlag“ nur die 10 oder 5 schnellsten oder der schnellste, für jede Schlagart und jeden Spieler; bei „Punkt für Punkt → Filter“ nur Ballwechsel mit solchen Schlägen (`Tempowahl`). Die Tempi stehen in der Zeile darunter.
    Im Video bleiben sie in der Reihenfolge des Matches. Statistik: „Schnellste Vorhand“ und „Schnellste Rückhand“ sind neu.
  - **Regel** (`Schnellste`): nur gezählte Punkte, Aufsprung drüben, rechtzeitig und nicht im Aus zu sehen, kein zweiter Schlag desselben Spielers innerhalb von 1,5 s, Vorhand und Rückhand höchstens in 2,3 m Höhe getroffen.
    Ohne sie lagen im ganzen Match sechs der sieben schnellsten Aufschläge bei 169 bis 210 km/h, alle mit einem Aufsprung weit neben dem Aufschlagfeld, dazu eine Vorhand mit 174 und ein Return mit 196 km/h.
    Mit ihr: 60 von 106 Aufschlägen, 43 von 122 Vorhänden, 45 von 91 Rückhänden; Spitze 179, 115 und 133 km/h. **Mit keinem Radar verglichen**, die 179 und die 133 sind geschätzt und fallen aus der Reihe.
  - **Genauigkeit:** Bei 30 fps macht ein Bild Unterschied beim Aufschlag rund 8 % aus, die Reihenfolge der Schnellsten ist also nur ungefähr. Ein Aufsprung, der nur im Bild gesehen wurde, ergibt fast dasselbe Tempo wie einer aus der 3D-Bahn
    (57 Aufschläge mit beidem: 2 weichen mehr als 10 % ab; 163 andere Schläge: 8). Deshalb zählen auch „geschätzte“ mit, anders als vorher beim schnellsten Aufschlag; sie tragen ein „~“.
- **v0.16.0** (Gerätetest grün; am S23 hat der Nutzer damit das ganze Match nachgerechnet und Punkt 1 bis 33 berichtigt: 29 von 31 Gewinnern stimmten, die beiden falschen trugen ein „?“, beide Fehlalarme waren erkannt. Kein ehrlicher Test: vier Angaben waren schon eingerechnet, und Punkt 1 bis 34 sind genau die Punkte der beiden Entwicklungsvideos): **Spielstand hält Fehlalarme und übersehene Punkte aus, Bilder statt „Wer ist wer?“** (Rückmeldung zum ganzen Match, 74 min).
  - **Anlass:** Im Match beendete ein einzelner falscher „Aufschlag von vorn“ nach 0:30 das Spiel, es stand 1:0. Außerdem wurden Aufschläge mit 43 bis 136 s Abstand zu einem Punkt zusammengelegt, einmal über den Seitenwechsel hinweg.
    Ab Minute 65 waren die Spieler nicht mehr zu erkennen, die App nahm trotzdem „kein Seitenwechsel“ an und zeigte den falschen Spieler.
  - **Zählung** (`Spielstand.passe`, Vorlage `fit_score`): Ein Punkt darf jetzt ein Fehlalarm sein (vorher angenommen: 30 % bei einem einzelnen Aufschlag ohne weiteren Schlag, sonst 1 %), und zwischen zwei Punkten dürfen bis zu sechs fehlen (je 3 %). Angaben des Nutzers gelten immer, auch zum Seitenwechsel (`gesagt`).
    Die Punkteliste zeigt „wohl kein Punkt“ und „Hier fehlt wohl ein Punkt“; wer bei einem verworfenen Punkt den Gewinner antippt, holt ihn zurück. Neue Spalten in `punkte.csv`: `fehlalarm`, `fehlt_davor`, `bild_angabe`.
  - **Aufschläge mit mehr als 35 s Abstand** sind verschiedene Punkte (`group_points`, `Aufschlagsuche.punkte`).
  - **Bilder** (`Spielersuche.fragen`, `Spielerfrage.werIstWer`): „Auf welchen Bildern ist …?“ zeigt je Abschnitt zwischen zwei Seitenwechseln ein Bild (bei langen zwei); der Nutzer tippt alle an, auf denen der erste der beiden zu sehen ist, zweimal tippen heißt „nicht zu erkennen“.
    Jedes Bild ist eine feste Angabe zu diesem Punkt (`Angabe.aVorn`) und berichtigt damit auch falsch erkannte Seitenwechsel. Entstehen dadurch neue Abschnitte ohne Bild, fragt die App nach, höchstens dreimal. Später über „⋮ → Wer ist auf welchem Bild?“ (seit v0.25.0 „Wer ist wer? ✎“, ein Bild je Spiel).
  - **Auffrischen** (`FORMAT` 11) liest das Video nur noch für Punkte, die es vorher nicht gab.
- **v0.15.0** (dem Nutzer geschickt, Gerätetest grün; am S23 noch nicht gelaufen): **Winner und Fehler je Spieler, Auswertung fortsetzen, schneller auswerten** (Wünsche des Nutzers).
  - **Winner und Fehler:** Die Punkteliste zeigt unter dem Gewinner zwei Knöpfe „Winner …“ und „Fehler …“. Heller Rand = erkannt, blau = vom Nutzer angegeben, ohne beides = offen („Winner oder Fehler?“). Statistik mit den Zeilen „Winner (ohne Asse)“ und
    „Fehler (ohne Doppelfehler)“, Filter „Mit Winner“ / „Mit Fehler“ beim Speichern, Spalten `abschluss` und `winner_angabe` in `punkte.csv`. Ältere Auswertungen rechnet die App beim Öffnen aus den Messdaten nach (`Ergebnis.FORMAT` 10). Messwerte unten.
  - **Fortsetzen** (`Zwischenstand.kt` im Kern, `Unterbrochen.kt` in der App): Einmal je Minute, beim Abbrechen und vor dem Rechnen am Schluss sichert der `Auswerter`, was gemessen ist und was sich jeder seiner Threads gemerkt hat, alle am selben Bild. Fortgesetzt
    kommt **Bit für Bit dasselbe** heraus (Kern-Test mit vier Abbrüchen in allen drei Betriebsarten, dazu 990 echte Bilder). Je Video ein Ordner in `filesDir/unterbrochen`: `auftrag` (Hintergrundbild, Kalibrierung, Einstellungen, Namen), `verlauf` (Messwerte je Bild,
    wächst nur an, bei 74 min rund 50 MB) und `stand` (8 MB, wird als Ganzes ersetzt). Nach der fertigen Auswertung wird er gelöscht; höchstens drei Videos bleiben liegen. Angeboten auf dem Startbildschirm („⏯ Auswertung fortsetzen“), in der Liste der Videos und beim Öffnen.
    **Achtung:** Wer die Bildverarbeitung oder die Dateien ändert, muss `Zwischenstand.FASSUNG` erhöhen, sonst mischen sich alte und neue Messwerte. Bleibt sie gleich, übersteht ein Zwischenstand auch ein App-Update.
  - **Schneller:** Kameralage und Bewegungserkennung laufen auf zwei Kernen statt nacheinander auf einem (je rund 4 ms von zusammen 8 ms je Bild am PC, dort 126 → 160 Bilder/s, Ergebnis bitgleich). Am S23 brauchten beide zusammen 16,6 ms je Bild und bremsten alles andere;
    wie viel es dort bringt, ist noch nicht gemessen. Im Emulator entfallen 14,8 ms auf die Bewegung und nur 4,3 ms auf die Kamera; bei dieser Verteilung wäre es rund ein Viertel schneller, nicht doppelt so schnell. Der Bericht nennt „Bewegung“ und „Kamera“ jetzt getrennt, die Werte sind also nicht direkt mit älteren Berichten vergleichbar.
- **v0.14.0** (dem Nutzer geschickt, Gerätetest grün; am S23 noch keine Rückmeldung): **Vorschau im Speichern-Fenster** (`Vorschau.kt`, Wunsch des Nutzers). Rechts neben der Auswahl läuft ein kleiner Player, der nur die gewählten Ausschnitte nacheinander abspielt, mit denselben Einblendungen wie
  beim Speichern; ⏮/⏭ springen zwischen den Ausschnitten, „Groß“ füllt das Fenster, „Zurück“ verkleinert es wieder. Welche Bilder das sind, rechnet `Schnittfolge` im Kern, auch für den Export. Der `Abspieler` kann seither Ausschnitte am Stück abspielen.
  Player und Vorschau teilen sich `Videobild` (Bildfläche mit Abspieler). Vor dem Speichern gibt die Vorschau ihren Decoder frei.
- **v0.13.1** (dem Nutzer geschickt, Gerätetest grün; am S23 noch nicht gelaufen): Filterknöpfe im Speichern-Fenster nicht mehr abgeschnitten (Knopfreihen brauchen `isBaselineAligned = false`, weil `schalter` die Schrift verkleinert). Die Benachrichtigung beim Auswerten und Speichern kommt
  sofort; Android hält sie sonst bis zu 10 s zurück. Der Gerätetest rollt im Speichern-Fenster zu Knöpfen, die weiter unten stehen.
- **v0.13.0** (dem Nutzer geschickt, Gerätetest rot wegen der beiden Punkte darüber): **Volley, Statistik je Satz, Tiebreak, Filter beim Speichern.**
  - **Volley** (`Schlagart.volley`, Vorlage `strokes.py`, 200 Vergleichswerte `volley` in `referenz.txt`): steht in der Tempo-Tafel, in Bericht, Statistik (Zahl, Punkte mit Volley gewonnen) und als Filter auf den Karten. Regel und Messwerte unten.
  - **Drall:** Die App nennt nur noch **Topspin**; „Slice“ und „flach“ stimmten zu selten (Messwerte unten). `spinText` ist sonst leer.
  - **Tiebreak** (`Punktetafel.Zaehlung`): Steht es 6:6, gehören die nächsten Punkte dazu, bis einer 7 mit zwei Vorsprung hat. Wer aufschlägt, steht dort nach der Nummer des Punkts fest; daraus folgt, wer wo steht, auch ohne Kleidung. Immer bei 6:6, auch
    im letzten Satz; einen Match-Tiebreak bis 10 legt man seit v0.20.0 von Hand fest. Geprüft an durchgespielten Matches, noch an keinem Video.
  - **Statistik je Satz:** Auswahl „Ganzes Match / Satz 1 / Satz 2“, sobald das Video mehr als einen Satz enthält. Der Bericht nennt alle Sätze.
  - **Filter** (`Punktfilter`, im Speichern-Fenster unter „Filter“): Satz, Aufschläger, Gewinner, Breakball, Spielball, Satzball, Druckpunkt (0:30, 15:30, 30:30, Einstand, Breakball, Tiebreak), 1. Aufschlag drin, 2. Aufschlag, Ass, Doppelfehler, ab 5 oder
    9 Schlägen, die 1, 5 oder 10 längsten. Alles kombinierbar. Bei „Schlag für Schlag“ dazu Aufschlag, Return, Vorhand, Rückhand, Volley. Grundlage ist die Punkteliste: Stimmt dort der Spielstand nicht, stimmen auch die Filter nicht.
  - **Ganzes Match (74 min, 133 000 Bilder):** Am PC mit achtmal aneinandergehängten Messdaten gerechnet: 120 MB Speicher von erlaubten 512 MB, Rechenzeit wächst gleichmäßig mit (30 s statt 6,6 s für ein Achtel). Messdaten gehen jetzt gleich in die Datei statt
    erst als Text in den Speicher. Der Gerätetest speichert und lädt eine Auswertung dieser Größe.
- **v0.12.0** (vom Nutzer am S23 benutzt; 9-min-Video in **305 s**, 56 Bilder/s, davon 261 s im Hintergrund): **Vorhand und Rückhand.** Regel und Messwerte im Abschnitt „Vorhand und Rückhand“ unten.
  - **Kern:** `Schlagart.kt` (Vorlage `ballistic/strokes.py`, 200 Vergleichswerte in `referenz.txt`). Gespeichert wird `Ereignis.rechts` / `Marke.rechts`: Ball rechts vom Körper, vom Spieler aus. Erst die Schlaghand macht daraus
    Vorhand oder Rückhand; wer sie ändert, muss darum nicht neu auswerten.
  - **Linkshänder:** Haken bei den Namen (`Spielerfrage.namen`, später unter „⋮ → Spielernamen und Linkshänder“), gespeichert in `Wertung` (`Spielerpaar`). Folgt dem Spieler über die Seitenwechsel. Ohne Namen oder solange „Wer ist wer?“
    offen ist, gelten beide als Rechtshänder. Der Bericht nennt die Linkshänder, in den Messdaten ohne Namen.
  - **Anzeige:** Gold = Vorhand, Violett = Rückhand (`farbeFuer(Schlagart)`, auch bei Farbschwäche zu unterscheiden), grau = nicht erkannt, auf der Platzkarte weiß = Aufschlag. Die Form sagt weiter IN, OUT oder zu knapp. Die Tempo-Tafel nennt
    die Schlagart mit demselben Farbpunkt. Statistik: Anteil und Tempo je Schlagart, Filter bei „Platzierung“ und „Position“.
  - **Alte Auswertungen** rechnet die App beim Öffnen aus ihren Messdaten nach (Format 8).
  - **An echten Videos** (5 und 9 min) bekommen rund 60 % der Punkte auf den Karten eine Farbe.
- **v0.11.0** (vom Nutzer am S23 benutzt; bei gesperrtem Bildschirm lief sie weiter, die Meldung am Ende kam). **Gemessen am S23:** 5-min-Video in **174,6 s**, davon 160 s im Hintergrund, 5338 Durchläufe, 27 von 27 Aufschlägen, 18 von 18 Punktanfängen,
  kein Fehlalarm. Davor waren es 164 s (v0.6.1), 279 s (v0.6.2) und 323 s (v0.6.0), wohl je nach Wärme. Ein Vergleich unter gleichen Bedingungen fehlt also. Am längsten dauert je Bild jetzt die Bewegungserkennung (16,7 ms), die auf einem Kern läuft: **schnellere Auswertung, läuft im Hintergrund weiter.** Anlass: 396 s für das 9-min-Video, Engpass war die Bewegungserkennung (17–30 ms je Bild).
  - **Pixelschleifen in C** (`kern/src/main/c/pixel.c`, aufgerufen über `Nativ.kt`; NDK 27.2.12479018 mit `ndkBuild`, kein CMake): Verkleinern, Netzeingabe, Vordergrund, Ballflecken, Kameradrehung. **Bitgleich** mit der
    Kotlin-Fassung, die als Rückfall bleibt (`Nativ.an`). `KernTest` übersetzt das C mit `cc` und vergleicht beide, der Gerätetest vergleicht die fertigen Messdaten. Wer eine Schleife ändert, muss **beide** ändern; `-ffp-contract=off` nicht
    entfernen, sonst rundet arm64 anders. Am PC an 900 echten Bildern bitgleich, ein Kern braucht rund 3,4 ms je Bild statt drei Kerne 5 ms.
  - **Weniger Netz-Durchläufe** (`Durchlaeufe`): Jedes Bild kommt einmal dran; nur wo der Ball kurz fehlt (Lücke bis 0,33 s), sieht das Netz mit versetzten Fenstern noch einmal hin (`LUECKEN`). „Gründlich“ rechnet weiter alles
    dreimal (`DREIMAL`), ab 70 Bildern je Sekunde bleibt es bei `EINMAL`. Gemessen am ganzen 5-min-Video (am PC, alle 8998 Fenster echt gerechnet): 5418 statt 8998 Durchläufe, dieselben 26 von 27 Aufschläge ohne Fehlalarm,
    dieselben 16 Punktanfänge und Gewinner, 6 zusätzliche und 8 fehlende von rund 198 Ereignissen.
  - **Verworfen:** pauschal weniger Durchläufe (nur jedes 3. Fenster: 35–42 von 191 Ereignissen fehlen). **Pausen überspringen:** spart im ungeschnittenen Video nur rund 25 %, im geschnittenen unter 10 %, und kostet teils Aufschläge.
  - **Dienst** (`Arbeitsdienst.kt`, `Auftrag`): Auswerten und Speichern laufen bei ausgeschaltetem Bildschirm oder unter einer anderen App weiter, mit Fortschritt in der Benachrichtigung und „Auswertung fertig“ am Ende (Antippen öffnet
    das Video). Immer nur ein Auftrag zugleich. Der Bericht nennt die Zeit im Hintergrund, weil Android dort drosseln kann. Neue Rechte: Vordergrunddienst, Benachrichtigungen, wach halten; weiterhin **kein** Internetzugriff.
- **v0.10.0** (Gerätetest grün, dem Nutzer geschickt, Rückmeldung steht aus): **Wünsche des Nutzers zu Anzeige, Statistik und Export.**
  - **Tempo:** Im Video und in der Statistik steht nur noch das Tempo gleich nach dem Schlag („wie Radar“), dazu „1. Aufschlag“ oder „2. Aufschlag“. Der technische Bericht nennt weiter auch den Durchschnitt.
  - **Aufschlagtempo** zählt nur Aufschläge, mit denen gespielt wurde, auch wenn die App sie als AUS gemessen hat. Bis v0.9.0 zählten Aufschlagfehler mit.
  - **Platzkarte:** weiter das laufende Spiel (seit v0.7.0); „Anzeige → Platzkarte nur mit dem laufenden Ballwechsel“ schränkt sie ein.
  - **Statistik** mit drei Reitern: Aufschlag (Filter 1./2. und Einstand/Vorteil), Platzierung (wohin), Position (von wo). Ohne Winner und Fehler: Wer zuletzt schlug, stimmt nur bei 14 von 17 Punkten, von 3 Winnern wurde einer erkannt.
  - **Highlights:** ☆ im Player und in der Punkteliste; Spalte `favorit` in `punkte.csv` der Messdaten.
  - **Export** (`Exportfenster.kt`, Vorbild SwingVision): ganzes Video, Punkt für Punkt oder Schlag für Schlag, Sekunden davor und danach, mit oder ohne Aufschlagfehler, alle oder nur Highlights.
- **v0.9.0** (vom Nutzer am S23 benutzt: Statistik und Messdaten; Rückmeldung zu Schnitt und Clip fehlt): **Statistik je Spieler, Schnitt ohne Pausen, Clip je Punkt.**
  - **Knopf „Statistik“** (`Statistikfenster.kt`): links der Vergleich wie im Tennisfernsehen, rechts die Aufschlagfelder aus Sicht des Aufschlägers. Punkt = gewonnen, Ring = verloren, Kreuz = Fehler; Antippen spielt den
    Aufschlag ab. „Teilen“ gibt den Text aus, er steht auch im Bericht (in den Messdaten ohne Namen).
  - **Rechnung** im Kern (`Statistik.kt`, `KernTest`): eigene, kleine Zählung statt `android/core`, weil hier Aufschlag, Länge und Tempo unbekannt sein dürfen. Unbekanntes zählt nicht mit und steht als „–“ da.
    Tempo = Abflug; „~“ = mindestens die Hälfte nur geschätzt; der schnellste Aufschlag nimmt nur gemessene (geschätzte liegen einzeln weit daneben, z. B. 174 km/h).
  - **`Punktende.schlaege`** (Python `PointEnd.strokes`): Länge des Ballwechsels aus derselben Kette, die den Gewinner bestimmt. Endet ein Punkt mit nur einem Aufschlag angeblich durch dessen Fehler, ist die Länge unbekannt
    (es käme ja ein zweiter). **Verworfen:** dieselbe Überlegung beim Gewinner. Logisch richtig, aber im 9-min-Video kippen damit Punkt 4 und 11 auf falsch, weil die Returns dort fälschlich als Netz gelten.
  - **Berichtigen:** „⋮ → Punkt n lief mit dem 1./2. Aufschlag“ (`Angabe.zweiter`), etwa nach einem Netzroller, den die App für einen Fehler hält.
  - **Export** fragt: ganzes Video, nur die Punkte, oder der gezeigte Punkt; „Clip“ steht auch bei jedem Punkt in der Liste. `Export` nimmt dafür Bereiche in Sekunden, setzt Bild und Ton mit demselben Versatz aneinander.
  - **Schnittregel** (`Schnitt.kt`): 2 s vor dem Aufschlag bis 3 s nach dem **letzten Schlag vor einer Pause**, nicht nach dem vermuteten Punktende; Fehlaufschläge kurz; Ballwechsel ohne erkannten Aufschlag ab 4 messbaren Schlägen.
  - **Auffrischen** von v0.8.0 liest das Video nicht noch einmal, die Farben der Spieler werden übernommen (`FORMAT` 7).
  - Alte Auswertungen ohne Messdaten: Statistik ohne Tempo und Karte.
- **v0.8.0** (auf dem S23 gelaufen: 9-min-Video aufgefrischt, Messdaten geteilt; eine ganze neue Auswertung und die Tafel im Export sind dort noch nicht bestätigt): **Spieler mit Namen, Spielstand wie im Tennisfernsehen, Lupe ohne Zeitsprung.**
  - **Ablauf:** „Auswerten“ fragt zuerst nach beiden Namen (`Spielerfrage.kt`, vorbelegt mit den letzten; im Doppel keine Frage). Nach der Ballsuche sieht `Spielersuche.kt` zu jedem Aufschlag bis zu 8 Bilder je Seite
    noch einmal an, misst die Farbe des Oberteils und hebt je Punkt und Seite einen Ausschnitt auf. Danach „Wer ist wer?“ mit bis zu drei Ausschnitten je Spieler (seit v0.16.0 stattdessen Bilder zum Antippen). Beides auch später über „⋮ → Spielernamen“.
  - **Datenschutz:** Ausschnitte (`filesDir/spieler`) und Namen (`filesDir/wertungen`) bleiben im privaten Speicher der App. Geteilte Messdaten enthalten nur Farbwerte (`spieler.csv`) und „vorn/hinten“; „Bericht als Text“ nennt Namen.
  - **Anzeigetafel** (`Anzeigetafel.kt`, Vorbild ATP/Tennis TV, vom Nutzer gewünscht): unten links im Video und im Export, abschaltbar unter „Anzeige → Spielstand“, dieselbe Tafel in jeder Zeile der Punkteliste. Farben und Maße sind
    aus dem Bild des Nutzers abgenommen. `Punktetafel.tafel` zählt Spiele und Sätze je Spieler (kein Tiebreak); während des Ballwechsels steht der alte Stand, 1,5 s nach dem Ende der neue. Beginnt das Video mitten im Satz: „Anfang … ✎“ oben in der Liste (bis v0.24.1 „⋮ → Gewonnene Spiele am Anfang“).
  - **Seitenwechsel** erkennt die App an der Kleidung, sonst am Spielstand; berichtigen über „⋮ → (Kein) Seitenwechsel vor Punkt n“ (`Angabe.wechsel`).
  - **Lupe** vergrößert genau das gezeigte Bild um Ball oder Aufsprung herum. Nur die Aufsprung-Knöpfe springen weiter.
  - Auswertungen ab v0.6.1 werden beim Öffnen aufgefrischt; dafür liest die App jetzt noch einmal Bilder aus dem Video (grob eine halbe bis eine Minute) und fragt danach nach den Namen.
- **v0.7.1** (Gerätetest bestanden, auf dem S23 nicht bestätigt): Gewinner-Vorschlag auch für **ungeschnittene** Videos brauchbar (`Gewinner.kt`: `MAX_PAUSE`, `HIN_UND_ZURUECK`; Messung unten bei „Punktende und
  Gewinner“). Auswertungen ab v0.6.1 frischt die App beim Öffnen selbst auf, die Angaben des Nutzers bleiben.
- **v0.7.0** (auf dem S23 gelaufen, Messdaten mit Angaben zu allen 17 Punkten geteilt): **Punkteliste mit Gewinner-Vorschlag** neben dem Video (Knopf „Punkte“).
  - Antippen spielt das Ende des Ballwechsels ab und klappt „Punkt hinten“, „Punkt vorn“, „▶ ganz“, „▶ Ende“, „zählt nicht“ auf. „Prüfen“ springt zum nächsten unsicheren Punkt. Unter „⋮“: Punkt
    hinzufügen, Spielstand am Anfang des Videos, eigene Angaben verwerfen. Spieler heißen nur „vorn“ und „hinten“; nach einem Seitenwechsel ist „vorn“ also der andere.
  - **Angaben des Nutzers** (`Wertung.kt`, je Video in `filesDir/wertungen`) überstimmt der Spielstand-Abgleich nie; er rechnet die übrigen Punkte darum herum neu. Sie hängen an der Zeit des
    Aufschlags (± 1,5 s) und überstehen „Neu auswerten“.
  - Passt die Folge der Aufschläge zu keinem Spielstand (Punkt übersehen, Fehlalarm), steht „?“ statt eines geratenen Stands, bis die andere Seite aufschlägt.
  - Geteilte Messdaten enthalten zusätzlich `punkte.csv` (Vorschlag und Angabe je Punkt). `messdaten.py <zip>` rechnet die Vorschläge **ohne** die Angaben neu und zählt sie dagegen. Vorsicht beim Deuten:
    Wer den Vorschlag schon sieht, stimmt ihm leichter zu, und oft werden nur die unsicheren Punkte bestätigt.
  - Auswertungen aus v0.6.1 und v0.6.2 werden beim Öffnen aus ihren Messdaten in Sekunden aufgefrischt (`Ergebnis.frischeAuf`), ältere brauchen „Bericht → Neu auswerten“.
  - **Minikarte:** nur die Aufsprünge des laufenden Spiels, die letzten fünf kräftiger.
- **v0.6.2** (auf dem S23 gelaufen, Messdaten geteilt): Netzaufschlag steht auf der richtigen Seite, Schmetterball nach einem Lob gilt nicht mehr als Aufschlag
  (`Aufschlaege.NETZBALL`, `WURF_HOCH`). Messung unten bei „App v0.6.2 am S23“ und „Ungeschnittenes 9-min-Video“.
- **v0.6.1** (auf dem S23 gelaufen, Messdaten geteilt; Ergebnis unten bei „App v0.6.1 am S23“):
  - **Scheinschläge vor dem Aufschlag** (`Aufschlagsuche.laeuft`, `serves._running`): Ein Schlag beweist nur noch dann, dass der Ballwechsel läuft, wenn in den
    2,5 s davor (und seit dem letzten Schnitt) ein Ball zu sehen war. Messung unten bei „App v0.6.0 am S23“.
  - **Messdaten teilen** (`Messdaten.kt`; Bericht → Teilen → „Messdaten als Datei“): ZIP mit allem, was die Bildverarbeitung gemessen hat, ohne Bilder, rund
    0,7 MB für 5 min; liegt in `Download/Ballistic`. Am PC: `prototyp/messdaten.py <zip> [--serves …]`. Gerechnet wird schon am Handy mit den gerundeten Werten der
    Datei, darum ergibt das Nachspielen exakt dasselbe (Kern-Test und Gerätetest). Auswertungen aus älteren Fassungen haben keine Messdaten.
    **Datei nicht ins Repo legen**, sie stammt aus einem echten Video.
  - **Schneller:** Verkleinern, Netz, Bewegung und Schnittsuche laufen nebeneinander, die Bewegungserkennung zusätzlich zeilenweise auf 3 Helfern (`Zeilenhelfer`);
    Ergebnis unverändert. Am PC im Wechsel gemessen 8,0 statt 12,3 ms je Bild (Median aus 3 Läufen, Netz mit 3 ms nachgeahmt). Am S23: **164 s** für 5 min.
    Der Ton-Test im Gerätetest misst nur noch, solange das 1,2-s-Testvideo sicher läuft, und beginnt sonst neu; vorher fragte er manchmal zu spät („Ton setzt aus“).
    „Lesen“ im Bericht enthält die Wartezeit auf freie Bilder nicht mehr, ist also nicht mit älteren Berichten vergleichbar.
- **v0.6.0** (auf dem S23 gelaufen, Bericht unten): **Aufschläge und Punktanfänge werden erkannt** (`Aufschlaege.kt`, Port von `serves.py`; auf sieben echten
  Ballspuren findet er dieselben 40 Aufschläge wie Python). Aufschläge werden am richtigen Aufschlagfeld gemessen, der Bericht listet die Punktanfänge.
  Alte Auswertungen (`format` 2) bleiben lesbar, die App weist aber auf „Bericht → Neu auswerten“ hin.
  - **Hintergrund lernt mit** (`Bewegung.lerne`, `MotionDetector._learn`): Sackt das Handy nur 1–2 px nach, galten sonst Netz, Fenster und Pfosten dauerhaft als
    Spieler (im 5-min-Video 10–17 falsche Kästen je Bild) und verdeckten den Ball. Was 3 s lang gleich bleibt, wird deshalb zum Hintergrund. Ausnahme: große
    Kästen, in denen sich noch etwas bewegt, sonst zerfiel ein wartender Spieler in Stücke. Außerdem wächst der Rand um den nahen Spieler mit dem Alter
    des Kastens (er wird nur jedes 4. Bild neu bestimmt), sonst galt der Schuh beim Ausfallschritt als Ball und verhinderte einen Aufschlag.
  - **Player:** Nach schnellem Tippen auf „+1“/„−1“ blieb die Einblendung selten 1–2 Bilder hinter dem Bild zurück (Gerätetest manchmal rot). Vermutlich
    ersetzt ein Bild das vorige im letzten Moment, ohne dass `onSurfaceTextureUpdated` es meldet. Ruht der Player, wird jetzt abgeglichen (`beiRuhe`).
    Im Gerätetest griff das bei 12 schnellen Tippfolgen und den Schritten davor 19-mal; auf dem trägen Emulator sind darunter auch nur verspätete Meldungen.
- **v0.5.5** (Gerätetest auf dem Emulator bestanden, auf dem S23 noch nicht gelaufen): **Ton im Player.** Bis dahin war der Player immer stumm, weil er nur Bilder dekodiert; Export und
  Aufnahme hatten Ton. `Begleitton` ist ein MediaPlayer ohne Bildfläche. Bei 1× stellt er das Bild sanft nach, bremst es aber nie (läuft er
  mehr als 0,25 s davon, setzt er neu an oder bleibt aus); bei anderem Tempo, Pause und Sprung ist er still. Gerätetest bestanden, im Mittel 2 ms Versatz. SwingVision-Exporte haben selbst einen wachsenden Versatz: Im 5-min-Video kommt der Ton anfangs 0,2 s, am Ende rund 0,9 s zu spät. (**Nachgemessen am 24.12.2026** an allen 27 Aufschlägen, Ton mit ffmpeg ausgelesen: nur 0,12 bis 0,25 s. Gegen die genaue Trefferzeit ist der Versatz sogar fest, rund 0,12 s; der scheinbare Anstieg kam von der Handmarkierung.)
- **v0.5.4** (Auswertung des 5-min-Videos auf dem S23 gelaufen: 222 s für 300 s Video, 40 Bilder/s, KI-Chip 16 Bit): **verrutschtes Handy wird ausgeglichen** (`Kamerabewegung.kt`, Port von `camera_motion.py`,
  auf 31 echten Bildern höchstens 0,06 px Unterschied zu Python). Anlass: Im 5-min-Hallenvideo steht das Handy nach 15 s um 50 px verdreht. Im
  Median der 31 Standbilder verschmierten dadurch die Linien, die Deckung lag bei 0,35 (nötig 0,55) und „Auswerten“ blieb trotz richtiger Punkte
  gesperrt. Jetzt 0,80 mit denselben Punkten.
  - Ein Handy, das in der Halterung rutscht, **dreht** sich fast nur. Eine Drehung verschiebt jeden Bildpunkt unabhängig von der Entfernung, die
    Ballspur lässt sich also exakt in die kalibrierte Stellung zurückrechnen; eine Kalibrierung genügt. Gemessen wird rund zehnmal je Sekunde
    gegen das Standbild (Helligkeit an verteilten Punkten; Ähnlichkeit ≥ 0,45, richtig 0,55–0,95, falsch höchstens 0,36). Unter 1 px bleibt alles
    wie bisher. Einblendungen, Lupe und Export folgen dem Bild (`Ergebnis.kameraBei`).
  - Wird das Handy **versetzt**, hilft die Drehung nicht. `Linienkontrolle` prüft jede Sekunde die Platzlinien; Abschnitte ab 5 s, in denen sie
    nicht mehr passen, stehen im Bericht und werden nicht ausgewertet. **Es fehlt:** für so einen Abschnitt erneut nach den vier Punkten fragen.
  - Knopf **„Meine Punkte verwenden“**, wenn sich keine Linien finden lassen (`Kalibrierung.ausPunkten`, ungenauer), dazu eine Meldung mit dem
    gefundenen Anteil der Linien.
  - Player: Schnelle Tipps auf „+1“/„−1“ gingen verloren, solange das vorige Bild noch gelesen wurde (alter Fehler, im Gerätetest aufgefallen).
  - Verworfen: empfindlichere Liniensuche. Auf Rasen fielen dann 4 von 5 richtigen Startwerten durch, falsche kamen auf bis zu 0,62.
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
  Schalter „In/Out“ unter „Anzeige“, gilt auch für den Export. **Lupe** (`Lupe` in `Zeichnen.kt`): Knopf zeigte bis v0.7.1 den nächstgelegenen
  Aufsprung groß (seit v0.8.0 das gerade gezeigte Bild), Ring = Messgenauigkeit im Bild; zwei Finger zoomen, einer schiebt, Doppeltippen schaltet um, „Aufsprung ⏮ ⏭“ springt dabei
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
  - **Abbruch mitten im Lauf** (28.12.2026): Zweimal (Läufe 52092673293 und 52274127669) endete der Test ohne Fehlermeldung, während die App weiterlief; beide Male riss die Ausgabe beim Übertragen eines Fotos ab. Der Auslöser im Emulator ist nicht belegt. Seitdem läuft der Test auf dem Gerät unabhängig von der Verbindung, legt die Fotos dort ab (`Android/data/app.ballistic.probe/files/fotos`), und `geraetetest.sh` holt sie am Ende. Bei einem roten Lauf steht im Protokoll jetzt auch, ob Android einen Prozess beendet hat (`ActivityManager:I`, `lmkd:I`)

Schon länger drin: Tests A/A2/B/C/D/E, EV-Wahl, Speicherort `Movies/Ballistic`, **KI-Test** (`ModelBench.kt`) misst WASB
auf Prozessor und KI-Chip (ONNX Runtime 1.22.0 mit Qualcomm QNN). Die Modelle kommen als `ballistic-modell-2.zip`
über die Dateiauswahl (`handy_paket.py` baut sie), nicht ins Repo. ONNX Runtime nicht blind aktualisieren: 1.29.0 bringt
Telemetrie und Internet-Berechtigung mit; der CI-Build prüft das.

**Zähl-App „Ballistic“** (`android/ballistic/`, v0.1.0, Jetpack Compose, `applicationId` `app.ballistic`) – zählt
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

**Kotlin-Kern der Zählung** (`android/core/`, reine JVM, keine Android-Abhängigkeit): Port von `scoring.py`, `stats.py` und der
Platzgeometrie aus `court.py` (ohne Homographie). `Match` ist unveränderlich, `undo()` liefert den Vorgänger.
Dazu Ansagetexte (`Announcer`), Klick-Deutung (`ClickDecoder`), Dateiformat (`SavedMatch`).
**Parität mit Python:** `python/tools/export_golden_matches.py` erzeugt 20 Zufalls-Matches (4011 Eingaben),
`GoldenMatchTest` vergleicht jeden Zwischenstand und die Statistik. Wer `scoring.py`/`stats.py` ändert, muss die
Datei neu erzeugen und Kotlin nachziehen – sonst schlagen die Tests fehl.

**Auswertung echter Videos** (`python/tools/prototyp/`, siehe README dort): `pipeline.py` macht in einem Befehl
aus Video + groben Linienpunkten eine Schlagliste und ein Kontrollvideo. Ballerkenner ist **WASB** (MIT, ONNX),
ergänzt um eine klassische Erkennung für große, nahe Bälle. TrackNet wird nicht mehr gebraucht.

**Zwei Ereigniserkennungen** (Schläge und Aufsprünge aus der Ballspur), in getrennten Chats entstanden:
- `ballistic/arcs.py` + `shots.py` (Kotlin: `Flugstuecke.kt`, `Schlaege.kt`): steckt in der App und in `pipeline.py`, gegen SwingVision geprüft.
- `prototyp/rally_search.py` (globale Suche, nur Python): gegen bildgenau markierte Ereignisse geprüft (`pruefdaten/`, `messen.py`).

**Recherche Open Source** ([RECHERCHE_OPEN_SOURCE.md](RECHERCHE_OPEN_SOURCE.md)): keine fertige App zum
WASB und TrackNetV4 als sauber lizenzierte Ballmodelle, Teniq-1 (Apache-2.0) als Code-Spender.
**Nachtrag vom 24.12.2026** dort am Ende: TennisTracker bringt kaum etwas, zacks-court (MIT, iPhone) ist das nächste Vorbild. Gemessen: Schlagton als Trefferzeit und Pose (`studie_ton.py`, `studie_pose.py`), dazu eine Empfehlung mit Reihenfolge.
Unser jetziges TrackNet (yastrebksv) hat **keine Lizenz** → vor einer Veröffentlichung ersetzen.

## Testdaten (nicht im Repo)

GitHub-Release-**Entwurf** „Testvideo“ (Tag `Testvideo-1`, nur für Repo-Besitzer sichtbar; per
`gh api repos/Bertosos/Ballistic/releases` und `.../releases/assets/<id>` mit
`Accept: application/octet-stream` ladbar):
- 3 Fremdvideos (YouTube, nur für private Tests): Hartplatz 26 s + 77 s (gleiche Kamera, 1080p60),
  Rasen 18 s (1080p50, Weitwinkel, Schnitt bei Bild 64).
- `model_best.pt` – TrackNet-Gewichte (yastrebksv/TrackNet, Legacy-PyTorch-Format, keine Lizenz).
- `wasb_tennis_best.pth.tar` – WASB-Tennis-Gewichte (nttcom/WASB-SBDT, MIT) – **empfohlener Ballerkenner**.
- `12-22-2026-Alle-Punkte.mp4` – eigenes Hallenvideo, SwingVision-Export, 1080p30, 5 min, Kamera 1,30 m hoch. Bei 14,7–16,2 s ist das Handy
  heruntergefallen oder war in der Hand; danach steht es fast an derselben Stelle, um rund 50 px verdreht, und sackt langsam weiter ab.
  Echtes Match mit Aufschlägen von beiden Seiten und Seitenwechsel bei etwa 190 s.
- Ungeschnittener Abschnitt desselben Matches: 9:33 min, 1080p30, gleiche Kamera, keine SwingVision-Schnitte. Bild 0–2270 deckt sich mit den letzten 45 s des 5-min-Videos.
  Aufschläge markiert in `pruefdaten/halle_9min_aufschlaege.json`; Gewinner sind bei 1,30 m Kamerahöhe im Bild nicht sicher abzulesen, dafür braucht es die Punktliste des Nutzers.
- `medenspiel_lang2.zip` – `wasb.npy`, `calib.json`, `camera.json` zum unmarkierten Sand-Video (3215 Bilder).

- Turniervideo auf Sand (17:37, 1080p50, geschnitten, Punktetafel im Bild), fremd, nur für private Tests. Wahrheit in `pruefdaten/sand_17min_*.json`.

Neue Testvideos lädt der Nutzer am Handy in diesen Entwurf hoch („Save draft“, nicht „Publish“).
Das Repo ist öffentlich – Videos daher nie committen (`.gitignore` schließt `*.mp4` aus).

**Auf dem lokalen PC:** Datenordner `D:\Eigene Dateien\Ballistic-Daten\` (außerhalb des Repos) mit
`videos\`, `modelle\` und `auswertung\<video>\`. Vom Handy kommen Videos per Dropbox in
`D:\Eigene Dateien\Dropbox\Ballistic-Upload\` und werden von dort nach `videos\` übernommen.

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

**5-min-Hallenvideo mit verrutschtem Handy** (`12-22-2026-Alle-Punkte.mp4`, 9000 Bilder, Kamera 1,30 m hoch): Die mitgeführten Platzlinien
passen in 298 von 300 geprüften Sekunden, nur bei 15–16 s nicht, als das Handy nicht auf dem Stativ war (dort entsteht mindestens ein Scheinschlag, 15,1 s). 122 Schläge, 54 Aufsprünge; bei dieser Kamerahöhe sind
92 der Schläge nur geschätzt. Ohne Ausgleich (`--no-turn`) läge der Aufsprung bei 7,4 s um 2,7 m falsch. Die Schlagliste ist **nicht** von Hand
geprüft, nur die Aufschläge.

**Punktende und Gewinner** (`ballistic/points.py`, gemessen mit `prototyp/eval_points.py`): Wahrheit ist die Punktliste eines Spielers
(`pruefdaten/halle_5min_punkte.json`, Punkt 1–15; 16 und 17 im Bild geprüft; 18 bricht mit dem Video ab). Sie bestätigt 10 + 5 Punkte in den ersten beiden Spielen.
- **Weg:** Je Schlag eine Fehlerwahrscheinlichkeit aus Aufsprung und Linie, Netz (Ball verliert schlagartig das Tempo quer, springt auf der eigenen Seite auf
  oder kommt vorn nie an) und vorhergesagter Landung. Schläge nach dem Punktende werden erwartet. `fit_score` sucht dann die wahrscheinlichste gültige Punktfolge
  und findet auch das Spielende nach Punkt 10, das an den Aufschlägen nicht zu sehen ist.
- **Ergebnis:** 17 von 17 mit Spielstand, 15 von 17 nur aus dem Ball (Punkt 8 und 12 korrigiert erst der Spielstand). **Entwicklungsdaten, also zu optimistisch:**
  Die erste Fassung traf 10 von 15, die Regeln entstanden an diesen Punkten. Vom ehrlichen Test (16 und 17, vorher festgelegt) stimmte einer von zwei; der Fehler
  (Ball springt vor dem Netz auf) ist behoben. Alle Konstanten zufällig um rund 35 % verstellt: im Mittel 16,8 von 17. Ein ehrlicher Wert braucht ein neues Video mit Punktliste.
- **Mit den Messdaten vom S23** (v0.6.1 und v0.6.2, Regeln unverändert): je **17 von 17**, nur aus dem Ball 16 von 17 (Punkt 8), 10 als sicher gemeldet, alle richtig. Gleiches Video, also weiter
  optimistisch, aber die Ballspur vom Handy genügt. Kotlin und Python stimmen bei allen 36 Punkten überein.
- **Ehrliche Erstmessung am ungeschnittenen 9-min-Video** (v0.7.0 am S23, Regeln vorher unverändert; Wahrheit: Angaben des Nutzers in der Punkteliste, `pruefdaten/halle_9min_punkte.json`; er sah die
  Vorschläge dabei). Punkt 1 und 2 stehen auch im alten Video und zählen nicht mit:

  | Fassung | Gewinner | nur aus dem Ball | als sicher gemeldet |
  |---|---|---|---|
  | v0.7.0, ehrlich | **10 von 15** | 11 von 15 | 7 von 9 richtig |
  | v0.7.1, danach nachgebessert, optimistisch | 14 von 15 | 14 von 15 | 7 von 8 richtig |

  - **Ursache:** Das alte Video war von SwingVision geschnitten. Ungeschnitten wird der Ball nach dem Punkt noch zurückgespielt oder eingesammelt; bei Punkt 6 zählte ein Schlag 110 s später, nach dem
    Seitenwechsel. Jetzt endet der Ballwechsel, wenn 5 s lang kein Schlag kommt (`MAX_GAP`; im Spiel höchstens 3,7 s, danach meist über 5 s; 4 bis 8 s ergeben dasselbe).
  - **Übersehener Return:** Schlägt der Aufschläger noch einmal, wird ein Return dazwischen angenommen (`BOTH_WAYS`). Vorher fiel sein zweiter Schlag einfach weg.
  - **Offen:** Punkt 15 (letzter Ball nur vorhergesagt, „aus“ stimmt nicht, trotzdem als sicher gemeldet). „Sicher“ heißt also nicht fehlerfrei.
  - **Verworfen:** einen letzten, nicht gesehenen Schlag des Gegners einrechnen (kein Punkt mehr richtig, weniger als sicher gemeldet).
  - Mit den Handy-Messdaten des 5-min-Videos bleibt es bei 17 von 17. Der nächste ehrliche Wert braucht wieder ein neues Video.
- **Landevorhersage** gegen gesehene Aufsprünge: quer im Mittel etwa 0,2 m daneben, längs 1,5 m (Schläge von hinten) bis 3 m (von vorn). Knapp zu lange Bälle hinten sind
  bei 1,30 m Kamerahöhe so nicht zu erkennen (Punkt 4).
- **Grenzen:** Ohne Angabe gilt 0:0 beim ersten Punkt (`start`, in der App unter „⋮“ einstellbar). Kein No-Ad; ein Match-Tiebreak bis 10 nur auf Ansage. Erzwungene und unerzwungene Fehler werden nicht unterschieden.
  Der Grund im Bericht ist unsicherer als der Gewinner (Punkt 7: Gewinner richtig, falscher Schlag genannt).
- **Winner oder Fehler** (`was_winner` in `points.py`, `Punktzeile.abschluss`; 32 Punkte aus beiden Hallenvideos: 28 Fehler, 3 Winner, 1 Doppelfehler; **Entwicklungsdaten**, beim 9-min-Video an Einzelbildern beurteilt, nicht vom Spieler):
  25 von 28 Fehlern richtig, 3 bleiben offen, keiner fälschlich als Winner gezählt. Von den 3 Winnern (alle vom hinteren Spieler) wird 1 erkannt, 2 zählen als Fehler. **Die Zahl der Winner ist also eher zu niedrig**, bis der Nutzer sie antippt.
  Ein vermuteter Winner des **vorderen** Spielers bleibt immer offen: Hinten übersieht die App den letzten Schlag manchmal (3 von 13 Fehlern, vorn 0 von 15), der Fehler dort sieht dann wie ein Winner aus. Der Abstand zwischen Ball und Gegner half nicht beim Trennen.
  Nachmessen: `messdaten.py <Messdaten.zip> --endings pruefdaten/halle_5min_punkte.json`.
- **Hausregel in diesem Video:** Jeder hatte einen Doppelfehler frei; darum zählen in Punkt 10 vier Aufschläge.

**Erster oder zweiter Aufschlag:** Die Zahl der Aufschläge je Punkt stimmt im 5-min-Video bei allen 15 Punkten mit der Punktliste des Nutzers überein (S23-Messdaten, v0.6.2). Quote und gewonnene Punkte je Aufschlag
lassen sich daraus rechnen. Im 9-min-Video fehlt ein Aufschlag (470,8 s), einer ist falsch (507,1 s).

**Aufschläge und Punktbeginn** (`ballistic/serves.py`, gemessen mit `prototyp/eval_serves.py`, Tabelle in `prototyp/README.md`): Alle 27 Aufschläge des
5-min-Videos sind im Bild geprüft und markiert (`pruefdaten/halle_5min_aufschlaege.json`, 18 Punkte: Spiel 1 mit 10, Spiel 2 mit 5, Spiel 3 läuft).
- **Ehrliche Erstmessung** (Fassung vorher eingefroren): letzte 110 s der Halle 10 von 10, 1 Fehlalarm, 7 von 8 Punktanfängen; Sand 3 von 6.
- **Danach nachgebessert**, also optimistisch: Halle 27 von 27 und 18 von 18 Punktanfängen, Hartplatz 9 von 9, Sand 4 von 6, kein Fehlalarm. Ein neuer
  ehrlicher Test braucht ein neues Video.
- **App-Kern v0.6.0 am selben Video** (am PC gerechnet, mit den Netztreffern aus der Cloud statt vom KI-Chip): alle 27 Aufschläge, kein
  Fehlalarm, 18 von 18 Punktanfängen, Zeitfehler im Mittel 0,03 s. Das Video ist Entwicklungsmaterial, die Zahl also optimistisch. Beim zu langen Aufschlag
  bei 202,9 s fehlen Tempo und Aufsprung: Dort entscheidet ein halber Pixel, ob der Knick als Aufsprung gilt (Python zeigt OUT).
- **App v0.6.0 am S23** (Bericht des Nutzers, KI-Chip): **23 von 27 Aufschlägen, kein Fehlalarm, 15 von 18 Punktanfängen.** Es fehlen 17,1, 79,6, 191,2 und 212,1 s
  (Punkt 2 beginnt dadurch zu spät, 11 und 12 stecken in Punkt 10). An der Schwelle liegt es nicht (Kosten am PC 0,5–4,9 bei Grenze 11). Vor jedem dieser Aufschläge meldet
  das Handy 1–2 s vorher einen „Schlag vorn“, den die Pipeline am PC nicht hat; dann gilt der Ballwechsel als noch laufend. Mit den Schlägen aus dem Bericht und der Ballspur vom PC fallen
  191,2 und 212,1 s genauso weg. Bei 17,1 und 79,6 s reicht das nicht als Erklärung, dort weicht wohl auch die Ballspur ab. Bei 191,2 s liegt der Scheinschlag 0,02 s nach einem Schnitt,
  bei 212,1 s vor dem ersten Ballbild.
  - **Behoben in v0.6.1:** 191,2 und 212,1 s (geprüft mit den Schlägen aus dem Bericht und der Ballspur vom PC: 27 von 27). Die beiden anderen findet v0.6.1 am S23 ebenfalls (nächster Punkt).
  - **Nachbildung am PC** (Rechenkern wie am Handy, jedes Bild dreimal bewertet, alle 8998 Fenster gerechnet): 26 von 27, kein Fehlalarm
    (58,7 s fehlt; Stand v0.11.0). **Berichtigt am 24.12.2026:** Hier standen 24 von 27 mit einem Fehlalarm. Zwischen Bild 600 und 4200 waren die Netztreffer ein Bild verschoben, weil OpenCV nach dem Springen im Video daneben landet
    (`CAP_PROP_POS_FRAMES`, siehe Umgebungshinweise). Der Schluss, der PC könne das Handy nicht nachstellen, war damit falsch. Prüfung für künftige Nachbauten: Netz- und Bewegungstreffer müssen im selben Bild auf wenige Pixel übereinanderliegen.
  - **Härtetest** (Netztreffer zufällig weggelassen, Fremdbälle eingestreut, je 8 Läufe): Mit der neuen Regel 0,2–0,8 Aufschläge und 0,3–1,3 Punktanfänge mehr, Fehlalarme
    höchstens +0,13. Verworfen: Schläge ignorieren, die länger als 1,7 oder 2,0 s zurückliegen (bis zu dreimal so viele Fehlalarme).
  - Auswertung 322,6 s statt 222,3 s mit v0.5.4; Lesen, Verkleinern und Bewegung sind alle rund 45 % langsamer, das Netz nicht. Am neuen Code liegt nur ein kleiner Teil
    (am PC rund 10 %), denn auch das unveränderte Verkleinern war 49 % langsamer. Wahrscheinlich war das Handy warm und gedrosselt.
- **App v0.6.1 am S23** (Messdaten vom Handy, KI-Chip): **27 von 27 Aufschlägen, kein Fehlalarm**, aber der Netzaufschlag bei 17,1 s stand auf der falschen Seite (vorn statt
  hinten), deshalb 19 statt 18 Punktanfänge. Auswertung **164,2 s** (55 Bilder/s; v0.6.0 322,6 s, v0.5.4 222,3 s). Je Bild: Lesen 5,8, Verkleinern 6,4, Bewegung 17,3 ms, Netz 13,9 ms je
  Durchlauf. `messdaten.py` ergibt am PC exakt denselben Bericht. Das Video ist Entwicklungsmaterial, die Trefferquote also optimistisch.
  - **Ursache bei 17,1 s:** Die Suche nahm das längste Flugstück, das irgendwie passte (0,55 s, Kosten 14 bei Grenze 11), und versuchte das kürzere nicht mehr (0,4 s, Kosten 0,1).
    Bei einem Netzaufschlag knickt die Bahn aber am Netz ab.
  - **Behoben nach v0.6.1** (`serves.NET_BALL`, `Aufschlaege.NETZBALL`): Passt das längere Stück zu schlecht, wird weiter gekürzt; das kürzere zählt nur, wenn die Bahn am Netz unter
    1,2 m liegt. Mit denselben Messdaten: 27 von 27 auf der richtigen Seite, 18 von 18 Punktanfängen. Simuliert: 20 statt 10 von 48 Netzaufschlägen richtig, der Rest gilt weiter als
    Aufschlag von vorn.
- **App v0.6.2 am S23** (Messdaten vom Handy, gleiches 5-min-Video): 27 von 27 Aufschlägen, kein Fehlalarm, 18 von 18 Punktanfängen, Netzaufschlag bei 17,1 s auf der richtigen Seite. Auswertung **279,1 s**
  statt 164,2 s mit v0.6.1, obwohl sich am Messcode nichts geändert hat. Je Bild: Lesen 10,1, Verkleinern 10,7, Bewegung 29,8 ms, Netz 15,1 ms: alles langsamer, vermutlich ein warmes, gedrosseltes Handy.
- **Ungeschnittenes 9-min-Video, ehrliche Erstmessung** (nur der neue Teil ab 76 s; Fassungen eingefroren, dann blind markiert, dann gemessen; Ballspur am PC gerechnet):

  | Fassung | Aufschläge | Fehlalarme | Punktanfänge |
  |---|---|---|---|
  | v0.6.1 (`741a1fa`) | 16 von 17 | 3 | 13 von 15 |
  | mit Netzaufschlag-Fix (`0618b4a`) | **17 von 17** | **3** | **14 von 15** |
  | v0.6.2 (danach nachgebessert, optimistisch) | 17 von 17 | 1 | 14 von 15 |

  Feldhälfte immer richtig, Zeitfehler im Mittel 0,03 s, in der 75 s langen Pause mit Seitenwechsel kein Fehlalarm.
  - **Behoben:** 342,0 und 425,0 s waren Schläge über Kopf mitten im Ballwechsel. Der Lob davor sah wie ein langer Ballwurf aus und hob deshalb die Regel „Ballwechsel läuft noch“
    auf. Jetzt gilt: Mehr als 2,5 m über dem Treffpunkt ist kein Ballwurf (echte Aufschläge in allen Prüfsätzen höchstens 1,2 m), und ohne Knick beim Treffen zählt der Wurf nicht als sicher.
  - **Offen:** 507,4 s (Ball wird zwischen den Punkten übers Netz gespielt); er verschiebt auch den Anfang von Punkt 31 (523,3 s).
    **Verworfen:** Bahnen ohne Knick 1,5-fach zu bewerten. Am PC-Video verschwindet damit auch dieser Fehlalarm, mit den Messdaten vom S23 gehen aber zwei echte Aufschläge verloren
    (40,1 und 202,8 s; Kosten am Handy 7,8 und 7,7, am PC 1,4 und 5,3). **Änderungen also immer auch an den Handy-Messdaten prüfen.**
  - **Mit v0.7.0 am S23** (Messdaten vom Handy, neuer Teil): 16 von 17 Aufschlägen (470,8 s fehlt), 1 Fehlalarm (507,1 s), 13 von 15 Punktanfängen. Auswertung 395,7 s für 573 s Video.
- **App v0.5.4 am selben Video** (Bericht vom S23): nur 3 von 27 als Aufschlag beschriftet, 1 falsch; 26 waren als Schlag da, 18 davon zu früh (meist
  am Ballwurf), deshalb auch das Tempo zu niedrig.
- **In/Out beim Aufschlag:** Der Abstand gilt immer zur nächsten Linie des Feldes, in das der Ball muss. Ohne erkannten Aufschlag nimmt die App das ganze
  Feld; darum galten zwei zu lange Aufschläge (138,2 und 202,8 s) als IN. Mit `serves.py` zählt nur das richtige Aufschlagfeld: Von 21 Aufschlägen
  mit sichtbarem Aufsprung stimmen 17 mit dem Spielverlauf überein, 3 sind zu knapp oder unklar, einer (183,2 s) widerspricht. Er liegt im Bild knapp
  hinter der Linie, es wurde aber weitergespielt.
- Grenzen: 3 von 72 simulierten einzelnen Grundschlägen gelten als Aufschlag. Auf Sand fehlen Aufschläge, wenn die Ballspur um den Treffpunkt Lücken hat.
- **Spielende ist aus der Aufschlagseite allein nur jedes zweite Mal zu sehen:** Nach ungeraden Spielen wechseln Seite *und* Aufschläger, der nächste
  Aufschlag kommt also wieder vom selben Ende. Dafür braucht es den Punktgewinner, die lange Pause oder **wer** aufschlägt.
  - **Idee des Nutzers, am 9-min-Video geprüft:** Wer hinten steht, ist an der Kleidung zu erkennen. Helligkeit des Oberteils (Median der Kastenmitte um den Aufschlag, LAB-L von 0 bis 255):
    Spiel 3 117–140, Spiel 4 und 5 6–34, also an allen 16 messbaren Punkten eindeutig. Vorn war die einfache Messung unbrauchbar (Kasten zu ungenau, Drehung beim Aufschlag). Nur ein Video und
    zwei sehr verschieden gekleidete Spieler. Seit v0.8.0 eingebaut, siehe nächster Absatz.

**Spieler an der Kleidung** (`ballistic/players.py`, `Kleidung.kt`, seit v0.8.0): Farbe (Y, U, V) zwischen Schultern und Hüfte, nur an Pixeln, die vom leeren Platz abweichen; Median über die Bilder um den Aufschlag.
Ein Seitenwechsel gilt, wenn hinten und vorn gegenläufig die Farbe tauschen und es zwei Messungen Unterschied erklärt, sonst „unklar“ (dann entscheidet wie bisher der Spielstand).
- **Beide Hallenvideos genau richtig:** Wechsel vor Punkt 11 (5 min) und vor Punkt 7 (9 min), sonst keiner. Geprüft mit dem Kotlin-Code der App an Messdaten vom S23 und den echten Videobildern, das 9-min-Video auch am S23 selbst. (Helligkeiten vom S23 nutzen den vollen Bereich 0–255, ffmpeg am PC 16–235; dunkle Hemden sind dort daher etwa 14 Stufen dunkler.) Entwicklungsdaten, dieselben zwei Spieler (weiß und schwarz).
- **Belastungsprobe** mit verfremdeten echten Farben (je 100 Fälle, Licht gleich, langsam dunkler, plötzlich dunkler, Farbunterschied bis 0,6-fach): mit Wechseln kein falscher und kein verschobener, höchstens einer verpasst, der Rest „unklar“; ohne Wechsel einer von 200 falsch, wenn das Licht plötzlich auf die Hälfte fällt.
- **Grenzen:** Ähnliche Kleidung ist nicht an echten Videos geprüft. Zieht sich der hintere Spieler um, während der vordere nicht ganz im Bild ist, gilt das in 23 von 100 Proben als Seitenwechsel.
- **Wirkung auf die Gewinner:** 5-min-Video weiter 17 von 17. Im 9-min-Video stimmen jetzt Zahl der Spiele und Endstand, die Gewinner aber nur bei 15 statt 16 von 17 (Punkt 13 und 15, beide als unsicher markiert).
- **„Sicher“ neu:** Wahrscheinlichkeit des Gewinners über alle möglichen Spielstände ≥ 0,9 (`CERTAIN`). 15 von 15 und 9 von 9 richtig statt 10 von 10 und 9 von 10; optimistisch, weil an denselben Videos gewählt.

**Seit v0.32.0 entscheidet zuerst die Schulterdrehung** (siehe v0.32.0 oben und [strang_2.md](strang_2.md)); der folgende Teil zu Ball und Händen gilt noch, wenn niemand zu erkennen ist oder das Video fehlt.

**Vorhand und Rückhand** (Studie vom 24.12.2026, `ballistic/strokes.py`, in der App seit v0.12.0; nachmessen mit `prototyp/schlagart.py`): Der Ball entscheidet, **ohne weiteres KI-Modell**; wo er nichts verrät, seit v0.24.0 die Körperhaltung (siehe dort, die Zahlen hier sind ohne sie). Kurz vor dem Treffer liegt der Ball beim Rechtshänder auf der Vorhandseite rechts vom Körper, beim
Spieler hinten, der zur Kamera schaut, links. Gemessen wird der Abstand zur Mitte des Spielerkastens; unter 0,12 Körperhöhen, ohne Ball oder ohne Spieler bleibt die Schlagart offen.
- **Prüfdaten:** 148 von der App gemeldete Schläge von Hand angesehen (`pruefdaten/halle_9min_schlagart.json` Entwicklung, `halle_5min_schlagart.json` Test, erst nach dem Festlegen der Regel markiert).
- **Ergebnis mit den Messdaten vom S23 und dem Rechenkern der App** (am PC gerechnet; richtig / falsch / offen):

  | | vorn | hinten | zusammen |
  |---|---|---|---|
  | 9 min (Entwicklung, optimistisch) | 14 / 1 / 3 | 21 / 0 / 3 | 35 / 1 / 6 |
  | 5 min (**ehrlicher Test**) | 13 / 3 / 5 | 14 / 0 / 12 | **27 / 3 / 17** |

  Wenn die Regel etwas sagt, stimmt es also bei 27 von 30; bei gut einem Drittel sagt sie nichts.
  Bei gemeldeten Schlägen, die keine sind, schweigt sie fast immer (45 von 48). `schlagart.py` rechnet mit dem Python-Kern und kommt auf 35/0/7 und 26/2/19, dort 44 von 48.
- **Fehler:** alle vorn und bei geschätzter Trefferzeit. Der Schlag ist dort schon vorbei, der gesehene Ball fliegt bereits weg. **Offen bleibt** es hinten meist, weil der vordere Spieler den hinteren verdeckt oder der Ball fehlt.
- **Mit den Messdaten aus v0.11.0** (dasselbe 5-min-Video, neu ausgewertet; fertiger Kern): 26 / 1 / 19, ein Schlag wurde nicht gefunden. Der fertige Kern und `schlagart.py` stimmen überein (26 / 2 / 19 mit den Messdaten aus v0.6.2, 35 / 0 / 7 im 9-min-Video).
- **Seit v0.26.0** zählen auch Spieler im Ausfallschritt oder mit abgeschnittenen Beinen und die Flugrichtung des Balls (Zahlen dort).
- **Nächste Schritte:** Trefferzeit vorn verbessern, etwa mit dem Schlagton; fehlende Ballorte aus der berechneten Flugbahn nehmen. In den offenen Fällen des 9-min-Videos war der Ball vor dem Treffer meist gar nicht zu sehen. Ein Schlag
  über Kopf zählt bisher als Vorhand oder Rückhand (am Netz dazu als Volley). Ein Linkshänder kam noch in keinem Video vor. Für einen neuen ehrlichen Test braucht es ein neues Video.
- **Nebenbefund:** Rund ein Drittel der gemeldeten Schläge in Ballwechseln sind keine (48 von 148 „keiner“). Teils ist der Spieler beim Schlag nicht im Bild, teils schlägt wirklich niemand. Schlagzahlen in der Statistik sind darum mit Vorsicht zu lesen.

**Volley** (24.12.2026, `strokes.is_volley`; nachmessen mit `prototyp/schlagart.py`): kein Aufsprung auf der eigenen Seite seit dem Schlag des Gegners, der Ball höchstens 2 s unterwegs, der Spieler höchstens 9,5 m vom Netz (Median der Füße über ±0,6 s, sonst
Treffpunkt aus der Flugbahn), nur im laufenden Ballwechsel, nie der Return. **Entwicklungsdaten, also optimistisch:** 10 von 11 echten Volleys in beiden Hallenvideos, eine Falschmeldung. Mit den Messdaten aus v0.11.0 sind es im 5-min-Video 7 statt 8 von 9.
- Der Netzabstand ist nötig: An der Grundlinie wird fast jeder zweite Aufsprung übersehen. Volleyspieler standen bis 8,7 m vom Netz, alle anderen ab 10,4 m. Wird der Aufsprung eines kurzen Balls übersehen, hält die Regel den Schlag für einen Volley.
- Schmetterbälle zählen mit. Der Ball war bei beiden gesehenen rund 0,3 Körperhöhen über dem Kopf, bei allen anderen höchstens 0,1; für eine eigene Regel sind zwei zu wenig.

**Drall** (24.12.2026): Schlägerbewegung an 52 Schlägen angesehen (`schwung` in `halle_*_schlagart.json`), bevor das Urteil der App bekannt war.

  | Schwung im Bild | App: Topspin | flach | Slice | nichts |
  |---|---|---|---|---|
  | aufwärts (32) | 20 | 5 | 6 | 1 |
  | abwärts (5) | 0 | 0 | 4 | 1 |
  | nicht erkennbar (15) | 3 | 7 | 5 | 0 |

- „Topspin“ war also in allen 20 beurteilbaren Fällen richtig, „Slice“ nur in 4 von 10. Eine Grenze hilft nicht: Falsche und richtige Slices liegen beide am Anschlag (−0,25). Zwischen zwei Auswertungen desselben Videos bleibt das Urteil bei 120 von 127 Schlägen gleich,
  der Fehler ist also systematisch: Die Flugbahn ist bei geschätzten Schlägen zu ungenau.
- **Slice** ginge wohl nur über die Schlägerbewegung selbst; dafür müsste die App den Schläger erkennen.

**Sand-Videos und Prüfdatensatz** (Prototyp, 30 fps):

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
  Schlaghand des Gegners bzw. einem rollenden Zweitball). **Sand gemessen** (23.12.2026, ohne Nachbessern): Sand-Clip Aufsprünge
  1,00 / Schläge 0,77 (alt 0,80 / 0,80), Teil A 0,78 / 1,00 (alt 0,53 / 0,78); Versatz nur noch −1 Bild statt rund 4. Teil B1 fehlt noch.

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
ein Video mitten im Ballwechsel, galt bis v0.5.5 der erste Schlag als Aufschlag; seit v0.6.0 entscheidet die Flugbahn.
**Fernsehvideos** taugen nicht als Test: Die Auswertung setzt eine feststehende Kamera voraus (kleine Rutscher gleicht sie aus).
**Erster Vergleich mit einem Radarwert** (27.12.2026): Fernsehvideo eines Profi-Finales (50 B/s, 17,6 s, Kamera 10,3 m hoch und 33 m hinter der Grundlinie), Aufschlag laut Einblendung 188 km/h. 0.35.0 zeigte 162: Der Treffer lag 74 ms zu früh, noch im Ballwurf, die Flugzeit war also zu lang.
Mit dem Ende des Ballwurfs (0.36.0) sind es 191, mit dem Treffpunkt aus dem Bild (3,1 m hoch) 189. Der Schlagton bestätigt die Zeit. Das Flugmodell passt also, **kein Korrekturfaktor**. Ein einzelner Wert, der Nutzer sucht weitere Radar-Videos (Kamera ruhig, kein Zoom, keine Zeitlupe).
**Zweites und drittes Radarvideo** (27.12.2026, `VN20261227_161513.mp4` im Entwurf „Testvideo“, 30 B/s, ohne Ton, Kamera 2,4 m hoch und 8,7 m hinter der Grundlinie, Tafel rechts hinten in mph, springt rund 1 s nach dem Aufschlag um):

| Aufschlag von vorn | Radar | App 0.39.0 | 0.41.0 | Ursache |
|---|---|---|---|---|
| Fernsehvideo | 188 | 191 | 191 | |
| 1,90 s, durch die Mitte | 128 mph = 206 | 239 | 239 | Aufsprung 24 ms zu früh: Der Ball ist hinter dem Netz, Bild 68 fehlt, in Bild 69 sitzt der Punkt auf dem Netzband. Mit dem Aufsprung aus dem Bild (2,249 s) 207 bis 218, je nach Treffpunkt |
| 6,56 s, nach außen | 119 mph = 191,5 | nicht erkannt | 215 | Treffer und Aufsprung stimmen (im Bild geprüft), der Rest ist offen |

Alle drei liegen über dem Radar. Bekannte Anteile: Die App setzt den Treffpunkt auf die Grundlinie (y = −11,9); aus dem Fall des Ballwurfs sind es −11,6 ± 0,25 m, das macht rund 2 % aus. Beim Aufschlag nach außen misst ein Radar hinter der Grundlinie schräg, geschätzt 3 % zu wenig. **Noch kein Korrekturfaktor**, dafür sind es zu wenige.
Ein Bild sind bei 30 B/s 33 ms, also rund ein Zehntel der Flugzeit; ist der Aufsprung hinter dem Netz verdeckt, liegt ein einzelner Aufschlag leicht 10 bis 15 % daneben. Aus der Bahn allein (Treffpunkt fest, ohne Aufsprung) kommt das Tempo nur auf ± 26 bis 38 km/h, das hilft nicht. Aufnahmen mit 60 oder 120 B/s haben das Problem kaum.
Im Mittel über 10 Aufschläge streut es bei 30 fps geschätzt um 2,5 km/h. Mit 15 bis 20 Aufschlägen (beide Seiten, erster und zweiter, Kamera ruhig, kein Zoom, keine Zeitlupe, am besten 50 oder 60 B/s) ließe sich ein fester Fehler von der Streuung trennen.

Datenfluss: Video → MediaCodec → GPU-Verkleinerung auf 512x288 (und 960x540) → NPU; volle Auflösung nur im
kleinen Ausschnitt um den Treffer. Nie ganze 1080p-Bilder in Kotlin kopieren.

## Offene Punkte / nächste Schritte

Reihenfolge und Ziele: [PLAN.md](PLAN.md).

**Statistik und Schnitt an den echten Videos** (Messdaten vom S23):
- **5 min:** Bei allen 15 Punkten der Punktliste des Spielers stimmt, ob es der 1. oder 2. Aufschlag war, dazu Doppelfehler, Punkte je Aufschlag, Breakball und Aufschlagspiele. Der abgeschnittene 18. Punkt am Videoende zählt mit, bis man
  „zählt nicht“ wählt.
- **9 min:** 1. oder 2. Aufschlag bei 15 von 17 richtig (ein übersehener Fehlaufschlag bei 470,8 s, ein Fehlalarm bei 507,1 s).
- **Nicht geprüft:** Asse (in keinem Video gibt es eins; im ganzen Match waren vier falsch gemeldet, siehe v0.18.0), Länge der Ballwechsel (nicht nachgezählt, etwa ±1), Tempo (keine Referenz), Aufschlagorte (Aufsprung bei 6 von 6, 15 von 21 und 12 von 15 zu sehen).
- **Schnitt:** 9:34 min werden 3:54 min. Alle 17 Punkte sind vollständig drin (Enden an Einzelbildern geprüft). Das 5-min-Video hatte SwingVision schon geschnitten, dort bleiben 4:06 von 5:00.

1. **Beide Ereigniserkennungen am selben Prüfdatensatz vergleichen** (`pruefdaten/`), die bessere bzw. eine Kombination in die App.
2. **Neue Suche an Sand Teil B1 messen:** Es fehlt nur `medenspiel_lang\wasb.npy` (ganzes Video); `tn.npy` von Teil A endet bei Bild 997. Auf dem PC:
   `.venv\Scripts\python python\tools\prototyp\messen.py "D:\Eigene Dateien\Ballistic-Daten\auswertung" --verbose`
   Danach ehrlich an Teil B2 (Bild 2026–3091) bzw. `medenspiel_lang2` – erst dann markieren (dafür auch die Videos).
3. **Am S23 ausprobieren:** Zähl-App (Fernauslöser, Ansage, Lesbarkeit in der Sonne), Kamera-App (neue Videos auswerten, **Punkteliste berichtigen, Messdaten teilen**; Ton, Lupe, Anzeige). Danach: versetzte Kamera im selben Video neu einpassen lassen.
4. **Tempo der Auswertung:** Mit v0.12.0 brauchte das S23 305 s für 573 s Video (56 Bilder/s), mit v0.14.0 fürs ganze Match 2833 s für 4461 s (47 Bilder/s, Bewegung 19,1 ms je Bild). Seit v0.15.0 läuft die Bewegungserkennung auf zwei Kernen, seit v0.19.0 rechnet sie mehr in C: 2585 s (52 Bilder/s, fast ganz im Hintergrund). Im nächsten Bericht (ab v0.19.1) nachsehen, ob Kerne, Wärme, Laden oder Energiesparmodus gebremst haben (der Akku war zu Beginn fast leer, dann lud das Handy während der Auswertung), und einmal mit der App im Vordergrund vergleichen. Danach bei 120 fps messen.
   **Idee des Nutzers für später (noch nicht umsetzen): schon während der Aufnahme auswerten.** Bei 120 fps nicht in vollem Umfang: Die High-Speed-Aufnahme gibt keine Bilder her (kein `ImageReader`), man müsste die fertigen Teile (`Teilschreiber`, alle 5 min) wieder lesen, und 120 Bilder/s schafft das S23 nicht.
   Denkbar: nur jedes vierte Bild (30 fps) für einen vorläufigen Spielstand, genaues Tempo und In/Out danach. `Zwischenstand` kann schon fortsetzen. Zuerst Wärme, Akku und Aussetzer am S23 messen.
5. **Eigene Videos** (S23, 120 fps, −2 EV, Kamera ≥ 3 m), möglichst mit Radar/Referenz fürs Tempo. Aufschlagtempo ist noch nicht
   unabhängig nachgemessen.
6. Echte Zeitstempel je Bild statt fester Bildrate (High-Speed-Modus hat ~1 % Lücken); Rolling Shutter.
7. Punkt-Segmentierung und automatische Zählung (`rally.py` + `scoring.py`), danach Zähl- und Kamera-App zu **einer** App verbinden.
   Punktbeginn, Gewinner-Vorschlag und Korrektur stecken seit v0.7.0 in der App, Spieler mit Namen und Anzeigetafel seit v0.8.0, Statistik, Schnitt und Clips seit v0.9.0, Highlights seit v0.10.0, Vorhand und Rückhand seit v0.12.0, Volley, Tiebreak, Statistik je Satz und Filter seit v0.13.0, Vorschau vor dem Speichern seit v0.14.0, Winner und Fehler seit v0.15.0, Fehlalarme und übersehene Punkte seit v0.16.0, die schnellsten Schläge seit v0.17.0, Statistik als Bild seit v0.18.0.
   **Originalausschnitte des Matches:** 61:51 bis 73:31 ist ausgewertet (siehe v0.19.3). 25:00 bis 35:18 liegt nur als Export mit Einblendung vor, für die Spieler genügte das. Eine neue Auswertung des Matches ist für die Aufschläge nicht nötig; sie zeigt, ob v0.19.2 die Fläche bei 25:49 am S23 auflöst und was das Handy bremst (voller Akku).
   **Ganzes Match** (74 min): Der Nutzer hat die Punkteliste fertig, Ergebnis 6:2, 3:6 (siehe v0.18.0). 53:42 hat er am Video bestätigt: Punkt vorn, der Return ging knapp übers Netz und kam nicht zurück. Zwischen 55:28 und 57:00 fehlt wohl noch ein Punkt für hinten, dort ist kein Ball zu sehen.
   Das Match ist jetzt Entwicklungsdaten. Ein neues Video mit berichtigter Punkteliste als nächster ehrlicher Test, am besten mit ähnlicherer Kleidung (Messdaten teilen, `messdaten.py`).
   **Wunsch des Nutzers zur Minikarte** (`Einblendung.karte`): nur das laufende Spiel (fertig in v0.7.0, wahlweise nur der Ballwechsel seit v0.10.0); Vorhand und Rückhand in verschiedenen Farben wie bei SwingVision (fertig in v0.12.0).
8. „Highlight speichern“ **während der Aufnahme**: letzter Ballwechsel auf Knopfdruck (für fertige Videos: „Clip“ seit v0.9.0); Zeitstempel liegen in jeder Eingabe (`MatchAction.atMs`).
9. **Schlagton zur genauen Trefferzeit:** beim Aufschlag in der App (v0.21.0, 25.12.2026), in Python `sound.py`; `pipeline.py --no-sound` zum Vergleich, `messdaten.py <Messdaten.zip> --video <Video>` zeigt die Änderung je Aufschlag. Ergebnisse: Nachtrag in
   [RECHERCHE_OPEN_SOURCE.md](RECHERCHE_OPEN_SOURCE.md), „Schlagton im Rechenkern“. **Als Nächstes:**
   - **Am nächsten Video prüfen:** ein schon ausgewertetes Video öffnen (rechnet neu), im Bericht die Zeilen „Ton: …“ ansehen: wie viele Stellen in welcher Zeit (v0.22.0), wie viele Aufschläge zum Versatz passen und wie viele wegfielen.
   - Aufschläge ohne Tempo: Es fehlt fast immer der Aufsprung, nicht der Treffer. Dort ansetzen.
   - „Kein Knall, kein Aufschlag“ ist seit v0.22.0 in der App und am ganzen Hallenmatch geprüft (siehe v0.22.2). Offen: draußen (verlorene echte Aufschläge wären schlimmer als Fehlalarme).
   - Dann **Vorhand und Rückhand**, die in gut einem Drittel der Schläge offen bleiben, und die übrigen Punkte der Recherche.
10. **Wo am ganzen Match noch etwas fehlt** (Messdaten vom S23 aus App 0.19.0, gerechnet mit dem Kern von v0.21.0 ohne Ton, 25.12.2026; Zahlen je gemeldetem Ereignis, Fehlalarme eingeschlossen):
   - Aufschläge 151: Tempo gezeigt bei 101. Von vorn 42 von 74, denn nur bei 27 ist der Aufsprung drüben zu sehen; von hinten 59 von 77 (Aufsprung bei 63).
   - Schläge im Ballwechsel 804: Tempo gezeigt bei 418, Vorhand oder Rückhand offen bei 417 (vorn 210 von 378, hinten 207 von 426).
   - Aufsprünge 402: 33 unklar (29 davon hinten), 15 zu knapp. Hinten begrenzt die Kamerahöhe von 1,3 m, nicht das Programm.
   - Reihenfolge der Vorschläge: Knall als Fehlalarm-Filter (fertig, v0.22.0), Pose für Vorhand/Rückhand (fertig, v0.24.0), Platz automatisch finden. Rechenzeit erst nach einer neuen Messung am S23 (die 17 ms je Bild für die Kameralage stammen noch aus 0.19.0).
11. **Geprüft am 25.12.2026** (umgesetzt davon: Kameralage in v0.23.0, Körperhaltung in v0.24.0; vier Hallenausschnitte desselben Matches mit Ton, Körperpunkte an den 89 von Hand markierten Vor- und Rückhänden):
   - **Ton am Ende des Ballwechsels hilft nicht (verworfen).** Idee: Kein Knall beim letzten gemeldeten Schlag, also war der Punkt vorher zu Ende; Knall danach, also kam der Ball zurück. Gewinner allein aus dem Ball: ohne Ton 56 von 69, mit Ton 56 bis 57 (je drei Ausschnitte gelernt, am vierten geprüft), das Fehlermaß wird nicht besser.
     Absichtlich verschobener Ton ist genauso gut, und selbst an denselben Punkten gelernt und geprüft bleibt es bei 56 bis 57. Grund: Nach dem Punkt wird vorn oft weitergeschlagen, Aufsprünge knallen auch, und hinten sind nur 59 % der echten Schläge ab 8 dB zu hören.
   - **Ton als Zeitsparer hilft nicht (verworfen).** Nur auswerten, wo es ab 12 dB knallt (3 s davor bis 5 s danach): 80 bis 86 % des Videos blieben nötig, und 3 von 35 Punkten wären nicht mehr ganz dabei. Die Ballwechsel selbst sind nur 25 % des Matches.
   - **Vorhand/Rückhand heute:** Von 89 echten Schlägen 60 richtig, 3 falsch, 26 offen. Offen bleiben in den vier Ausschnitten 157 von 324 gemeldeten Schlägen: 70-mal kein Spieler gefunden (vorn 49 von 154), 56-mal der Ball vor dem Treffer nicht gesehen, 24-mal zu nah am Körper, 7-mal nie beides zugleich.
   - **Der vordere Spieler steht oft nicht im Bild:** Bei 16 Stichproben ohne Spieler vorn war er 11-mal ganz außerhalb, 3-mal am Rand abgeschnitten, 2-mal zu sehen und übersehen. Die Kamera stand 6,3 m hinter der Grundlinie und sieht 1 m hinter ihr nur rund 4 m nach jeder Seite. Mit 2 m mehr Abstand sind es 5,5 m, wie in [AUFNAHME.md](AUFNAHME.md) empfohlen (mindestens 8 m).
   - **Körperhaltung (MediaPipe Pose „heavy“, Apache-2.0) als Lückenfüller:** Wo die Regel schweigt, 17 bis 18 von 26 richtig, 4 bis 5 falsch, 4 offen (Grenze jeweils am anderen Video gelernt, Lage der Schlaghand 6 bis 2 Bilder vor dem Treffer, auch mit Schwungrichtung). Allein ist sie schlechter als die Regel (5 min: 33 / 11 / 3).
     Nur ein einzelnes Bild zu nehmen, sah am Lernvideo perfekt aus und fiel im Test durch. Braucht einen zweiten Durchgang nur rund um die Schläge; Rechenzeit am S23 nicht gemessen (am PC 85 ms je Ausschnitt auf dem Prozessor).
   - **Rechenzeit am S23 (v0.22.0):** 15,9 ms je Bild, davon Netz nur 8,0, der KI-Chip wartet also die halbe Zeit auf den Prozessor (37,5 ms Arbeit je Bild auf meist drei Kernen). Hier stand, die Kameralage werde in jedem Bild gerechnet und jedes 5. reiche. **Das war falsch:** Sie wurde schon nur in jedem 3. Bild gemessen, teuer war die einzelne Messung (rund 30 ms). Gelöst in v0.23.0 mit der `Ruheprobe`.
     Mit offener App und allen acht Kernen wäre im besten Fall fast die Hälfte drin (Grenze ist dann der KI-Chip), gemessen ist das nicht.
   - **Empfohlene Reihenfolge:** Kameralage nur bei Bedarf und Auswerten mit dunklem Bildschirm (beides v0.23.0, am S23 zu messen), dann Pose als Lückenfüller mit Kennzeichnung „unsicher“ (v0.24.0, am S23 zu messen). Beim nächsten Video Kamera weiter hinten.

12. **Nächste Schritte ohne neue eigene 120-fps-Aufnahmen** (Vorschläge vom 26.12.2026, Zahlen vom Turniervideo auf Sand):
   - **Fremder Prüfstein:** Das Hallenvideo aus v0.28.0 war der erste (84 von 105 Punkten, 55 von 84 Gewinnern). Seine Zahlen sind verbraucht, für v0.28.0 braucht es wieder ein neues Video mit Punktetafel.
   - Erledigt mit v0.27.0 und v0.28.0: fehlende Punkte nach Schnitten; mehr richtige Gewinner.
   - **Gewinner, Rest:** 12 von 86 falsch, davon 1 deutlich. Es fehlt der letzte Schlag, oder ein Schlag nach dem Ende zählt mit.
   - **Ball und Haltung zusammen:** die Haltung für alle Schläge rechnen und bei Widerspruch „offen“ melden: 120 / 4 / 19 statt 124 / 8 / 11, also halb so viele falsche. Kostet am S23 grob das Vierfache der heutigen 46 s Haltungsarbeit, nicht gemessen.
   - **Weniger Netz-Durchläufe:** Der KI-Chip braucht drei Viertel der Zeit. Zwischen den Punkten seltener hinsehen, wo sich niemand bewegt; vorher messen, dass kein Aufschlag verloren geht.

13. **Knapper Ball als Animation** (Wunsch des Nutzers, 26.12.2026): **eingebaut mit v0.29.0, erweitert mit v0.30.0**, Beschreibung dort. Noch offen:
   - **Die Vorschau** im Speichern-Fenster zeigt die Animationen nicht, sie nennt nur ihre Zahl und in der Highlights-Liste „mit Animation“.
   - **Rechenzeit am S23** (Player und Speichern) ist nicht gemessen.
   - **Wie viele Bälle:** Aufsprünge bis 30 cm neben einer Linie, vorn: 15 (Halle, 21 min), 15 (Sand, 17 min), 27 (ganzes Match, 74 min). Davon ist der Abstand größer als die Unsicherheit bei 13, 13 und 12. Hinten sind nur 7 von 34, 1 von 6 und 0 von 15 auf 10 cm genau, dort keine Animation.
   - **Wie genau:** Aus geraden und ungeraden Bildern getrennt gerechnet, streut der Abstand zur Linie vorn um 0,7 / 1,2 / 2,5 cm (50 / 68 / 90 %, Sand, 107 Bälle), beim 60-fps-Video 0,4 / 0,8 / 2,2 cm (40 Bälle). Die angegebenen ± 4 cm sind also eher vorsichtig.
     Darin fehlen Fehler der Kalibrierung (Linien vorn 1 bis 2 cm) und jeder Vergleich mit einem echten Abdruck. **Auf Sand leicht nachzuholen:** Abstand einiger Abdrücke zur Linie mit dem Maßband messen, Uhrzeit im Video notieren.
   - **Bilder für einen beliebigen Ball am PC:** `python tools/prototyp/knapper_ball.py <Messdaten.zip> <Video> --t <s> --out <mp4>`.
   - Keine Physik-Engine und kein 3D-Paket: Die Bahn ist gemessen, und für eine Ebene mit Linien, Ball und Abdruck genügt ein eigener Shader. Eigenes Schild, keine fremden Marken nachbauen.

14. **Mittlere Return-Position** (Idee des Nutzers, 30.12.2026, vorgemerkt als einer der nächsten Schritte, noch nicht umsetzen): je Spieler, wie weit hinter der Grundlinie er beim Return steht, **getrennt nach 1. und 2. Aufschlag**. Gedacht als Gegenstück zur mittleren Abschlaghöhe, in der Statistik in der Gruppe „Return“.
   - **Schon da:** 1. oder 2. Aufschlag je Punkt, und die Füße beider Spieler auf dem Platz (`Messdaten.spielerY`, längs; `standorte`, quer). Es braucht also wohl keine neue Auswertung alter Videos, nur die Messdaten.
   - **Entschieden vom Nutzer (30.12.2026):** Es zählt, wo er den Ball **trifft**, nicht, wo er beim Aufschlag wartet. Also die Füße im Moment des Returns; Aufschläge ohne Return (Ass, Fehler, nicht gesehener Return) zählen nicht mit.
   - **Vorher messen:** wie oft der Rückschläger zu sehen ist und wie genau. Vorn steht er beim Return oft außerhalb des Bildes (siehe Punkt 11), hinten macht wenig Kamerahöhe die Tiefe ungenau. Fehlen vorn eher die weit hinten stehenden Returns, wäre der Mittelwert dort zu klein; dann lieber „–“ zeigen.

## Umgebungshinweise für den nächsten Chat

- **CI „Android-Apps“:** Die Oberflächentests der Zähl-App laden ein ganzes Android (Robolectric, 350 MB) nach. Maven Central drosselte die GitHub-Rechner mehrmals (alle Tests rot mit
  `MavenArtifactFetcher`), darum kommt es jetzt von Googles Spiegel und wird zwischengespeichert.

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
  `ANDROID_HOME` setzen, dann in `android/`: `gradle :kern:test :core:test :ballistic:testDebugUnitTest assembleDebug`.
  Bilder aller Bildschirme liegen danach in `android/ballistic/build/outputs/roborazzi/`.
- Maven Central (`repo1.maven.org`) antwortet dort oft mit 429; Googles Spiegel
  `https://maven-central.storage-download.googleapis.com/maven2/` funktioniert (steht in `settings.gradle.kts`).
- YouTube, Google Drive und Hugging Face nicht erreichbar; GitHub-Release-Downloads gehen.
- Für den Prototyp nötig: `pip install opencv-python-headless onnx onnxruntime scipy matplotlib`.
- TrackNet nur auf der CPU: ~1 s pro Bild (4 Kerne) → lange Videos im Hintergrund laufen lassen.
- WASB auf der CPU in der Cloud: ~0,15 s pro Bild (4 Kerne) → Videos über 1 min im Hintergrund laufen lassen.
- `cap.set(POS_FRAMES)` springt auf den Hartplatz-Videos und zwischen Bild 485 und 4087 des 5-min-Hallenvideos 1 Bild daneben → immer von vorn lesen.
- Fürs Bauen der Kamera-App braucht es seit v0.11.0 zusätzlich das NDK: `sdkmanager "ndk;27.2.12479018"`. `:kern:test` braucht `cc`.
