# Drei Entwürfe für die Oberfläche der Kamera-App (Strang 3, Schritt A)

**Das sind gezeichnete Entwürfe, keine echte App.** Es sind HTML-Seiten, mit Chromium in der Größe des Galaxy S23 fotografiert (360 × 780 dp, doppelte Auflösung). An der App ist nichts geändert. Spieler, Spielstand und Videos sind erfunden, die Tennisszene ist gezeichnet.
Alle drei zeigen dasselbe Match, dieselben Zahlen und dieselben Funktionen.

- Je Vorschlag ein Übersichtsbild: `a_00_uebersicht.jpg`, `b_00_uebersicht.jpg`, `c_00_uebersicht.jpg`
- Die wichtigsten Fenster nebeneinander: `vergleich.jpg`
- Einzelbilder: gleiche Nummer = gleiches Menü, zum Beispiel `a_13_…`, `b_13_…`, `c_13_…` für „Punkt prüfen“

## A „Schaltpult“ (quer)

**Wofür:** Alles hat einen festen Platz und ist mit einem Tipp erreichbar. Links die Bereiche (Punkte, Statistik, Export, Bericht), in der Mitte das Video mit allen Knöpfen, rechts die Punkteliste über die ganze Höhe. Fragen kommen rechts, das Video bleibt daneben stehen. Dunkelgrün mit Kreideweiß und Tafelgelb wie eine alte Vereinstafel, die Ziffern hängen als kleine Täfelchen; schmale Schrift.

**Nachteil:** Das Video ist etwas kleiner als heute (372 statt rund 430 dp breit), und es ist das vollste der drei Bilder. Einzelne Knöpfe sind nur 30 bis 33 dp breit (aber 37 bis 46 dp hoch).

## B „Flutlicht“ (quer)

**Wofür:** Das Video füllt die ganze Höhe, rund 1,5-mal so breit wie heute. Daneben stehen wenige sehr große Knöpfe. Die App fragt eins nach dem anderen: Wer den Punkt gewann, tippt man auf zwei Flächen über das halbe Bild an. Die Punkteliste ist ein Matchbogen, eine Zeile je Spiel, ein ganzer Satz auf einen Blick. Schwarz-weiß, also der stärkste Kontrast in der Sonne; breite Schrift.

**Nachteil:** Mehr Tipps. Einzelbild, Tempo und Anzeige liegen eine Ebene tiefer, Export geht in drei Schritten, und Liste und Video sind nie zugleich groß zu sehen. Einige Knöpfe im Player haben nur ein Zeichen ohne Wort. Die Kästchen im Matchbogen sind 52 × 34 dp klein.

## C „Hochkant“

**Wofür:** Handy aufrecht in einer Hand. Video oben, darunter Tafel, Tempo und Minikarte in lesbarer Größe statt klein im Bild, Reiter und Fragen unten am Daumen. Dreht man das Handy, wird das Video groß (`c_09b`). Beim Einpassen steht die Lupe fest unter dem Bild, der Finger verdeckt nichts. Dunkles Rotbraun wie ein Sandplatz am Abend, kräftige Schrift mit Serifen.

**Nachteil:** Hochkant ist das Video am kleinsten (360 dp breit), und im Player sind nur ein bis zwei Punkte der Liste zu sehen. Hochformat gibt es in der App heute nirgends, jedes Fenster müsste neu gebaut und der Player in beiden Lagen geprüft werden: mit Abstand der größte Umbau. Einzelne Auswahlknöpfe im Export sind nur 31 × 40 dp groß.

## Was es heute noch nicht gibt

**In allen drei Entwürfen**
- Start: Vorschaubild, Spielstand und Zahl der Punkte zu jedem Video (heute nur der Name)
- Aufnahme: große Uhr, Bildrate, Wärme und freier Speicher auf einen Blick (heute nur Textzeilen, jede Minute eine). Ein Live-Bild der Kamera gibt es weiterhin nicht.
- Auswerten: Prozentzahl und Balken groß (heute nur im Text und in der Benachrichtigung)
- Karten: Die Schlagart hat eine eigene Form, nicht nur eine Farbe: Vorhand Kreis, Rückhand Quadrat, Aufschlag Dreieck, nicht erkannt Raute. Gefüllt, leer und Kreuz bedeuten dasselbe wie heute.
- IN mit Haken, OUT mit Kreuz, zu knapp mit Raute, immer mit dem Wort dabei
- Tafel, Tempo und Minikarte im Video sind größer. Das gälte auch für gespeicherte Videos.
- Neuer Satz: Das Ergebnis des Satzes davor steht im selben Fenster (heute eine zweite Frage danach)

**Nur A:** alle Filter auf einer Seite ohne Rollen.
**Nur B:** Zeitleiste, in der jeder Balken ein Ballwechsel ist; Matchbogen; Blättern von Punkt zu Punkt beim Prüfen; Export in Schritten; Android-Tasten ausgeblendet (Wischen holt sie zurück).
**Nur C:** Hochformat; feste Lupe beim Einpassen; Tafel und Minikarte unter dem Video; „Nächster unsicherer“ direkt beim Prüfen.

**Nicht eigens gezeichnet:** kurze Rückfragen (Tauschen?, Angaben verwerfen?, Statistik als Bild oder Text, Ballmodell fehlt, auf keinem Bild) und der schwarze Bildschirm beim Auswerten. Sie bleiben und bekämen den Stil des gewählten Entwurfs.

## Geprüft

Das Skript `fotografieren.js` misst bei jedem Bild Kontrast, Schriftgröße, Tippflächen und abgeschnittenen Text.

| | A | B | C |
|---|---|---|---|
| Kontrast Text | 16,8 : 1 | 21 : 1 | 17,7 : 1 |
| Kontrast Nebentext auf der hellsten Fläche | 7,6 : 1 | 8,4 : 1 | 8,2 : 1 |
| Kontrast Hauptknopf | 12,0 : 1 | 21 : 1 | 8,7 : 1 |

Weiß auf IN 5,4 : 1, Weiß auf OUT 6,0 : 1. Kleinste Schrift der Bedienung 12,5 dp; im verkleinerten Video ist sie kleiner. Mit großer Systemschrift, in der Sonne und am echten Handy ist noch nichts geprüft.

Die Schriften (Barlow Condensed, Lexend, Zilla Slab, Atkinson Hyperlegible Next) sind frei (SIL Open Font License, Lizenzen in `schriften/`) und dürften in die App.

## Empfehlung

**A als Grundgerüst, dazu von B das Prüfen mit den großen Namensknöpfen und den Matchbogen als zweite Ansicht der Punkteliste.** A lässt alles so schnell erreichbar wie heute, ist am wenigsten Umbau, und der Gerätetest passt weitgehend weiter. Bs Prüfen macht die häufigste Handarbeit, den Gewinner bestätigen, deutlich leichter.
C lohnt sich, wenn das Handy meist aufrecht in der Hand liegt.

Mischen geht: Farben und Schrift sind vom Aufbau unabhängig („Aufbau A, Farben C“).

## Selbst öffnen

`a_schaltpult.html`, `b_flutlicht.html`, `c_hochkant.html` im Browser. Bilder neu machen: `node fotografieren.js a` (auch `b`, `c`), dann `node uebersicht.js`.
