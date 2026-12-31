# Entwicklungsplan

Stand 22.12.2026. Grundlage: Screenshots und Erfahrungsbericht zu SwingVision (als Orientierung für den Ablauf, eigenes
Design), Messungen am S23, Auswertung eines eigenen Hallenvideos.

## Grundentscheidung: auswerten nach dem Match

Bisher war geplant, zwischen den Punkten auszuwerten. Neu: **Das Match läuft als Aufnahme durch, gerechnet wird danach.**
SwingVision macht es genauso (rund 40 min Rechenzeit für 74 min Video).

- Kein Zeitdruck von 20 s pro Pause, das Handy bleibt beim Spielen kühler, ein Absturz der Analyse kostet kein Video.
- Die Auswertung kann vor- und zurückschauen: Der nächste Aufschlag verrät, wie der letzte Punkt ausging.
- Live bleibt nur die Zählung per Tipp oder Bluetooth-Auslöser (freiwillig). Live-In/Out ist ein späteres Extra.

**Rechenbudget** für 74 min bei 118,5 fps, wenn es höchstens 40 min dauern soll:

| Was ausgewertet wird | WASB-Durchläufe | erlaubte Zeit je Durchlauf |
|---|---|---|
| alles, jedes Bild | 175.000 | 14 ms |
| nur Ballwechsel (Annahme: 35 % der Zeit), jedes Bild | 61.000 | 39 ms |
| nur Ballwechsel, jedes 2. Bild | 31.000 | 78 ms |

Dekodieren und 3D-Rechnung kommen dazu. Folge: Zuerst mit wenig Aufwand die Ballwechsel finden, dann nur diese genau rechnen.

**Speicher:** 1080p120 mit 60 MBit/s sind 33 GB für 74 min. Die Aufnahme besteht deshalb aus nummerierten Teilen (alle
5 min oder per Lauter-Taste/Bluetooth-Auslöser, z. B. nach jedem Spiel). Automatisch nach jedem Spiel zu trennen, geht erst,
wenn die App das Spielende erkennt (Phase 5); die Teile lassen sich dann nachträglich danach ordnen. Nach dem Schnitt die Pausen auf Wunsch löschen. Ab 0.44.1-uhr4
HEVC mit 30 MBit/s (17 GB) oder 60 Bilder mit noch weniger, siehe [AUFNAHME.md](AUFNAHME.md).

## Was wir aus dem Hallenvideo gelernt haben

**Ton hilft, reicht aber nicht allein.** Von den sechs lautesten Knallen passen fünf zu einem Schlag oder Aufsprung im
Bild, darunter der zweite Aufsprung am Punktende. Der sechste passt zu einem Schlag, bei dem der Spieler nicht im Bild war.
Mit festem Versatz (92 ms) und Schall-Laufzeit liegen fünf im Bild bestimmte Ereignisse höchstens 24 ms daneben. Ferne
Aufsprünge sind teils kaum hörbar, und es gibt viele schwächere Störgeräusche. Das ist erst ein Video von 10 s, also ein Hinweis und noch kein Nachweis.
→ Ton als zusätzliche Zeitmessung in den 3D-Fit, nie als alleiniger Beweis. Ab v0.4.0 nimmt die App Ton auf.

**Der Aufschlag war bei uns zu langsam.** SwingVision: 100 km/h Durchschnitt, wir: 84. Setzt man den Treffpunkt an die
Grundlinie, kommen auch bei uns 94–100 km/h heraus. → Aufschlag erkennen und den Treffpunkt dort festhalten.

**Tempo richtig beschriften.** SwingVision zeigt den Durchschnitt (gerade Strecke durch Flugzeit) und nennt ihn 10 %
langsamer als Radar. Nach unserem Flugmodell sind es beim Aufschlag etwa 16 %, bei Topspin-Grundschlägen 21–27 %; mit
Radar geprüft ist das noch nicht. → Beide Werte zeigen: „Abflug (wie Radar)“ groß, „Durchschnitt“ klein.

**Sechs weitere Hallenvideos** (SwingVision-Exporte, 30 fps, Kamera 1,30 m hoch): 24 Schläge, 29 Aufsprünge.
Grundschläge liegen beim Durchschnittstempo im Mittel 8 km/h neben SwingVision (Median, 21 Schläge), die drei Aufschläge
23–43 km/h. Wer recht hat, ist ohne Radar offen; beim Aufschlag ist unser Treffpunkt sichtbar falsch.
→ Der Aufschlag bleibt die wichtigste Baustelle.

**Eine verrückte Kamera fällt jetzt auf.** In einem der Videos stand die Kamera anders, und die Platzlinien lagen daneben,
ohne dass es jemand gemerkt hätte. Die Kalibrierung prüft jetzt, unter welchem Anteil der berechneten Linien wirklich eine
Linie liegt (richtig: 0,61–0,94, falsch: höchstens 0,44 auf neun Videos).

**30 fps kosten Genauigkeit.** SwingVision selbst meldet bei diesen Aufnahmen „Reduced accuracy“ und empfiehlt 60 fps. Unsere
120 fps sind dafür der wichtigste Vorteil.

## Funktionen im Abgleich

| Funktion | Schon da | Fehlt noch | Phase |
|---|---|---|---|
| Abfrage vor dem Match: Sätze, Modus, wer schlägt auf | `MatchConfig` (Sätze, Tiebreak, No-Ad, Seite) | Oberfläche; Doppel | 1 |
| Ausrichthilfe für die Kamera | Kalibrierung aus groben Linienpunkten, Genauigkeitsrechnung | Live-Bild mit Platzschablone und Ampel | 1 |
| Aufnahme mit Ton | 120 fps, Ton, nummerierte Teile (v0.4.0) | Dauertest auf dem S23 | 1 |
| „Wo beginnt das Match?“ (Einspielen weglassen) | – | Auswahl im Video | 2 |
| Zeitlupe | Player mit 0,05× bis 2×, Einzelbild (v0.4.0) und Lupe auf das gezeigte Bild (v0.8.0) | Wischen | 2 |
| Fertiges Video speichern und teilen | Export mit Einblendungen und Ton (v0.5.0), ohne Pausen oder ein Punkt als Clip (v0.9.0), Punkt für Punkt, Schlag für Schlag oder nur Highlights (v0.10.0), Vorschau der Auswahl (v0.14.0) | am S23 prüfen | 2 |
| Punktliste mit Sprung ins Video | Punkteliste neben dem Video, bestätigen und berichtigen (v0.7.0), Punkt als Clip (v0.9.0), Highlights (v0.10.0) | – | 2 |
| Automatischer Schnitt bis kurz vor den Aufschlag | „Nur die Punkte, ohne Pausen“ beim Export (v0.9.0) | an einem ganzen Match prüfen; Pausen in der Originaldatei löschen | 3 |
| Minikarte, Tempo je Schlag | Auswertung am Handy (v0.4.0), schneller und im Hintergrund (v0.11.0, 5 min Video in 175 s), nach einem Abbruch fortsetzbar (v0.15.0) | Dauer bei 120 fps | 4 |
| In/Out mit Einzelbild | IN/OUT/ZU KNAPP im Player (v0.4.0), Lupe auf den Aufsprung (v0.5.1) | mit eigenen 120-fps-Videos prüfen | 4 |
| Spieler zuordnen | Namen, Seitenwechsel an der Kleidung (v0.8.0), Bilder antippen (v0.16.0) | nach Lichtwechsel; Test mit ähnlicher Kleidung, Doppel | 5 |
| Automatischer Spielstand | Zählung, Gewinner je Punkt mit Abgleich über mehrere Punkte, Vorschlag in der App (v0.7.0), Anzeigetafel im Video wie bei der ATP (v0.8.0), Fehlalarme und übersehene Punkte (v0.16.0) | ehrlicher Test an neuem Video; Tiebreak (v0.13.0) an echtem Video prüfen, Match-Tiebreak | 5 |
| Statistik je Spieler | Vergleich beider Spieler in der Kamera-App (v0.9.0), je Satz (v0.13.0), Winner und Fehler (v0.15.0, Winner noch oft übersehen), als Bild zum Verschicken (v0.18.0) | erzwungene Fehler, Schläge In %, Schläge pro Stunde | 6 |
| Karte der Aufschlag-Platzierung | Karte mit Anteil und gewonnenen Punkten je Zone, 1./2. Aufschlag, Antippen spielt ihn ab (v0.9.0) | Tempo je Zone | 6 |
| Karte der Schlag-Platzierung (gefüllt = IN, Ring = OUT, Anteile je Drittel und kurz/lang) | Karten „Platzierung“ und „Position“ je Spieler (v0.10.0), Farbe und Filter für Vorhand/Rückhand (v0.12.0) | weitere Filter | 6 |
| Vergleich mit dem Gegner und mit den eigenen letzten Matches | Statistik je Match | Speicher über Matches, Balken, Verlauf | 6 |
| Filter („Punkte, die ich gewonnen habe“) | beim Speichern: Satz, Aufschläger, Gewinner, Breakball, Spielball, Satzball, Druckpunkt, Aufschlag, Länge, Schlagart (v0.13.0), Winner/Fehler (v0.15.0), schnellste Schläge (v0.17.0) | auch in der Punkteliste | 6 |
| Vorhand/Rückhand/Volley | Studie: Ballseite zum Körper, ehrlich 27 von 30 richtig, bei 17 von 47 keine Aussage; in der App mit Linkshänder-Angabe (v0.12.0), Volley 10 von 11 mit einer Falschmeldung (v0.13.0, Entwicklungsdaten) | weniger offene Schläge, Schlag über Kopf | 7 |
| Topspin/flach/Slice | nur Topspin ist verlässlich (20 von 20), Slice nicht (4 von 10) und wird nicht mehr angezeigt (v0.13.0) | Slice an der Schlägerbewegung | 7 |
| Automatische Highlights | – | Auswahlregel (Länge, Tempo, Gewinnschlag) | 7 |

**Reihenfolge:** Gespielt wird hauptsächlich Einzel. Doppel bleibt deshalb in Phase 7.

## Phasen

Jede Phase liefert etwas, das man auf dem Platz benutzen kann. Neue Verfahren entstehen zuerst in Python am PC und werden
nach Kotlin übertragen, wenn sie an echten Videos bestehen. Die Python-Tests sind dabei die Vorgabe.

### Phase 0 – Grundlagen messen
- KI-Test auf dem S23: gemessen (Prozessor 903 ms, INT8 248 ms, KI-Chip teilweise 41 ms je Durchlauf). Mit dem
  neuen Modell in v0.5.0 läuft alles auf dem KI-Chip: **14,5 ms**.
- 120-fps-Aufnahme **mit Ton** in Teilen (eingebaut in v0.4.0). Dauertest über 75 min beim nächsten Tennis: Hitze, Lücken,
  Akku, Dateigröße.
- Bis dahin: vorhandene Videos auf dem Handy auswerten und Rechenzeit, Bedienung und Ergebnisse prüfen.
- Ein ganzes Match als Originaldatei ohne Einblendung, dazu die SwingVision-Auswertung als Vergleich.

*Fertig, wenn* feststeht, dass 120 fps ein Match lang durchhalten. Sonst 60 fps über einen anderen Weg oder 30 fps.

### Phase 1 – Aufnahme-App
- Abfrage: Einzel/Doppel, Sätze, Tiebreak-Regel, Namen, wer zuerst aufschlägt und auf welcher Seite.
- Ausrichthilfe: Platzschablone über dem Live-Bild, der Nutzer schiebt die Ecken grob auf die Linien, das Programm rastet
  ein. Ampel für „alle nötigen Linien im Bild“, Kamerahöhe und die zu erwartende Genauigkeit an der hinteren Grundlinie.
- Aufnahme in Abschnitten, damit bei Absturz oder leerem Akku nur der letzte fehlt. Warnung bei wenig Speicher.

*Fertig, wenn* ein ganzes Match samt Kalibrierung zuverlässig auf dem Handy liegt.

### Phase 2 – Ansehen und Zählen (noch ohne KI)
- Player: 0,05× / 0,1× / 0,25× / 0,5× / 1× / 2×, Einzelbild vor und zurück, Lupe. Bei 118 fps bleibt 0,25× flüssig.
- Matchbeginn im Video wählen, Punkte von Hand setzen, Punktliste mit Sprungmarken, Favoriten, Clip teilen.

*Fertig, wenn* man ein Match von Hand auswerten und Statistik sowie Clips bekommen kann. Diese Handarbeit liefert zugleich
die geprüften Daten, an denen die späteren Phasen gemessen werden.

### Phase 3 – Automatischer Schnitt
- Grobsuche über das ganze Video mit wenigen Bildern pro Sekunde: Ballbewegung, Spielerpositionen, Schlaggeräusche.
- Aufschlag erkennen (fertig, in der App seit v0.6.0), Schnitt kurz davor, Ende nach dem letzten Ball (fertig als Export, v0.9.0; im 9-min-Video alle 17 Punkte vollständig).
- Im Zweifel länger lassen: Ein verlorener Punkt ist schlimmer als ein paar Sekunden zu viel.

*Fertig, wenn* in einem ganzen Match mindestens 95 % der Punkte vollständig im Schnitt sind.

### Phase 4 – Schläge, Tempo, In/Out auf dem Handy
- Zuerst in Python: Aufschlag an der Grundlinie festhalten, Ton in den Fit, echte Zeitstempel je Bild.
- Danach Port: Dekoder → Verkleinern auf dem Grafikchip → WASB → Ballspur → 3D-Fit, als Hintergrunddienst mit Fortschritt.
- Im Player: Minikarte, Abflug und Durchschnitt, In/Out mit eingezeichnetem Aufsprung und „ZU KNAPP“.

*Fertig, wenn* Handy und PC dieselben Schläge liefern und 74 min Video in höchstens 40 min fertig sind.

### Phase 5 – Spielstand und Spieler
- Wer wo steht, folgt aus erstem Aufschläger und Seitenwechseln. Bilder zum Antippen dienen nur der Bestätigung.
- Stand aus mehreren Hinweisen: letzter Ball, Seite des nächsten Aufschlags (Einstand/Vorteil), gleiche Seite noch einmal =
  Fehler, Wechsel des Aufschlägers = Spielende. Widersprüche werden rückwirkend aufgelöst.
- Unsicheres bleibt leer und wird zum Bestätigen vorgelegt, statt geraten zu werden.

*Fertig, wenn* ein Match nach wenigen Korrekturen den richtigen Endstand hat (Ziel: höchstens 1 Korrektur pro Spiel).

### Phase 6 – Statistik und Karten
- Übersicht je Spieler, Aufschlag nach Einstand/Vorteil, Return, Grundschläge, Ballwechsellängen, Tempoverlauf.
- **Mittlere Return-Position** hinter der Grundlinie im Moment des Treffens, getrennt nach 1. und 2. Aufschlag (vorgemerkt, siehe Übergabe, Punkt 14).
- **Karte der Aufschlag-Platzierung:** Punkte im Aufschlagfeld, getrennt nach 1./2. Aufschlag und Einstand/Vorteil, je Zone
  Anteil, Tempo und gewonnene Punkte. Antippen spielt den Aufschlag ab.
- Filter nach Gewinner, Aufschläger, Länge, Schlagart, Spielstand (beim Speichern fertig, v0.13.0).
- **Minikarte im Player:** nur die Aufsprünge des laufenden Spiels (fertig, v0.7.0), Vorhand und Rückhand
  farblich getrennt wie bei SwingVision (fertig, v0.12.0).

### Phase 7 – Feinheiten
Vorhand/Rückhand daran, auf welcher Körperseite der Ball beim Treffen ist (kein Pose-Modell nötig, siehe Übergabe), Slice, automatische
Highlights, Doppel (vier Spieler, andere Aufschlagfolge), Netzroller, später Live-In/Out.

### Idee für später – Garmin-Uhr (Ziel: fēnix 7S, Connect IQ API 5.2)
Ausführlich mit Stufen und offenen Fragen: [GARMIN.md](GARMIN.md).

Spielstand am Handgelenk zählen und die Aufnahme steuern. Ein Datenfeld in der normalen Tennis-Aktivität reicht
voraussichtlich nicht: Es darf nicht frei mit dem Handy sprechen. Gangbar scheint eine eigene Connect-IQ-Uhr-App, die die
Tennis-Aktivität selbst aufzeichnet und über das Connect IQ Mobile SDK mit der Handy-App spricht. In Garmins Forum wird
von Verbindungsabbrüchen während einer Aufzeichnung berichtet; das muss zuerst ein kleiner Versuch auf der echten Uhr
klären. Bis dahin erfüllt ein Bluetooth-Auslöser einen Teil des Zwecks.

## Risiken

| Risiko | Gegenmittel |
|---|---|
| 120 fps halten kein ganzes Match durch (Hitze, Akku, Speicher) | Dauertest in Phase 0, bevor die App darauf aufbaut |
| Kamera zu tief: hintere Hälfte nur wenige Pixel hoch | Ausrichthilfe warnt, Unsicherheit wird angezeigt, Ziel ≥ 3 m |
| Halle: 1/120 s Belichtung verschmiert schnelle Bälle | eigene Hallenvideos mit der Test-App, notfalls 30 fps mit 1/1000 s vergleichen |
| Nachbarplätze stören Ton und Ballsuche | Ton nur zusammen mit dem Bild werten, Suchbereich auf den eigenen Platz begrenzen |
| Aufnahme von Mitspielern und Fremden | alles bleibt auf dem Handy, die App hat keinen Internetzugriff |
