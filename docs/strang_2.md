# Strang 2, Schlagarten: Übergabe – Stand 26.12.2026, abends

Zweig `claude/schlagarten`, ausgehend von 7920173 (App 0.31.1). Auftrag und Regeln: [PARALLEL.md](PARALLEL.md).

## In Kürze

- **Neue Regel:** Vorhand oder Rückhand entscheidet zuerst die **Drehung der Schultern beim Ausholen**, der Ball hilft nur noch. Entwicklungsdaten, 539 Schläge aus fünf Videos: 490 richtig, 8 falsch, 41 offen statt 384 / 49 / 106.
- **Fertig:** Python, Kotlin-Kern (108 Tests grün) und App. Der Gerätetest ist grün (Commit 56d7af4, Lauf 51965526474), `Haltungssuche` und `Gelenknetz` sind darin gelaufen.
- **Alte Auswertungen ohne Video** behalten jede Vorhand und Rückhand von 0.31.1.
- **Ein Match ausgelassen:** 491 / 9 / 39 statt 489 / 7 / 43. Bei den Volleys ist der Unterschied größer: 18 statt 22 von 24 erkannt.
- **Ehrlicher Schlusstest am neuen Sandvideo:** 191 richtig, 5 falsch, 44 offen statt 135 / 42 / 63.
- **Offen:** Beim Schlusstest wurde der hintere Spieler oft nicht erkannt.

## Alte Auswertungen

- **Messdaten:** Die Zeile `haltung` (Hände, bis 0.31) wird weiter gelesen und geschrieben, bis nach den Schultern gesehen wurde; die stehen in der Zeile `schultern`. In der Auswertung sind es die JSON-Felder `haende` und `schultern`. `FORMAT` ist unverändert.
- **Nicht angesehen** (`Haltung` fehlt oder `drehung` ist null): genau die Regel von 0.31.1, zuerst der Ball, sonst die Schlaghand. Beim nächsten Nachrechnen wird wieder nachgesehen.
- **Niemand erkannt** (`drehung` ist NaN): nur der Ball. Die alten Hände zählen dann nicht mehr; im NTRP-Video brachten sie da einen richtigen und zwei falsche.
- **Geprüft:** alter gegen neuen Kern ohne Video an allen sechs Messdaten, 2151 Schläge: keine Vorhand oder Rückhand anders (NTRP 146 / 28 / 27, Sand 17 min 116 / 9 / 17 und einer nicht gefunden). Die neue Volleyregel gilt auch hier: neun gemeldete Volleys weniger, keiner mehr.
- **Fragezeichen in der Einblendung** (`Schlagart.unsicher`): Drehung unter der Schwelle, niemand erkannt, oder nur aus den Händen. Nicht angesehen und vom Ball bestimmt gilt wie bisher als sicher.

## Wie die Regel arbeitet

1. **Schulterdrehung:** Tiefe der rechten minus Tiefe der linken Schulter aus dem Gelenknetz, in Körperhöhen, Median aus drei Bildern 12, 9 und 6 Dreißigstelsekunden vor dem Treffer (0,4 / 0,3 / 0,2 s). Beim Rechtshänder geht zur Vorhand die rechte Schulter nach hinten.
2. Ab 0,15 Körperhöhen entscheidet sie allein. Darunter muss der Ball dazu passen, sonst bleibt der Schlag offen. Ist niemand zu erkennen, entscheidet der Ball allein wie bisher.
3. **Kein Spielerkasten:** Der Spieler wird neben dem Ball gesucht, seine Größe folgt aus der Kamera (`ball_box`, `Look`; Kotlin `Koerper.amBall`, `Blick.sieh`). Die Bewegungserkennung von Strang 1 bleibt unverändert.
4. **Volley:** höchstens 1,8 s Flug statt 2,0. Neu zählt es als Aufsprung, wenn der Ball fällt und im Bild tiefer ist als die Füße des hinteren Spielers (`fell_below_feet`, `unterDenFuessen`).

**Warum die alte Regel so oft falsch lag:** Nach Augenschein war der Ball bei den meisten der 22 allein aus dem Ball falschen im NTRP-Video zur gemeldeten Trefferzeit schon wieder unterwegs, vor allem vorn. Je Ursache gezählt ist das **nicht**, danach hatte die Koordination gefragt.

## Messwerte

**Vorhand/Rückhand, richtig / falsch / offen.** „Neu“ ist die ganze Kette: Kotlin-Kern wählt die Bilder, das Gelenknetz sieht sie am PC an (nach `Look` in Python), der Kotlin-Kern entscheidet. `Blick.sieh` in Kotlin lief mit dem echten Netz an gezeichneten Figuren, am PC und im Gerätetest mit denselben Werten.

| Video | 0.31.1 | neu |
|---|---|---|
| Sand 17 min (143) | 123 / 9 / 11 | 138 / 0 / 5 |
| Halle 5 min (47) | 32 / 4 / 11 | 37 / 2 / 8 |
| Halle 9 min (42) | 39 / 1 / 2 | 41 / 0 / 1 |
| NTRP 4.0 (201) | 149 / 27 / 25 | 189 / 4 / 8 |
| Hartplatz (106) | 41 / 8 / 57 | 85 / 2 / 19 |
| zusammen (539) | 384 / 49 / 106 | **490 / 8 / 41** |

- **Bis Commit 56d7af4 stand hier 489 / 6 / 44.** Damals las `haltung.py` manche Bilder um eins versetzt, im NTRP-Video durchweg eins zu früh. Jetzt zählen die genauen Bildzeiten wie in der App. Ein Bild Versatz ändert also rund zwei Schläge; kleinere Unterschiede sagen nichts.
- Die Spalte 0.31.1 ist mit dem Gelenknetz am PC gerechnet, noch mit den ungenauen Bildzeiten. Mit der Haltung vom S23: NTRP 146 / 28 / 27.
- NTRP und Hartplatz waren für **0.31.1** ein ehrlicher Test, für die neue Regel sind sie Entwicklungsdaten.
- **Linkshänder** (nur in Sand 17 min): 71 / 0 / 2, Rechtshänder dort 67 / 0 / 3.
- **Falsch:** NTRP 610,7 / 628,2 / 994,4 / 1024,1 s, Hartplatz 47,5 / 277,1 s, Halle 5 min 61,6 / 256,3 s.

**Niemand schlägt** (94 Fälle „keiner“): 45 trotzdem benannt statt 41 mit 0.31.1. Von 4 Aufschlägen, die als Schlag gemeldet sind, wurden vor der Umstellung der Bildzeiten 4 benannt statt 0. Hier ist die neue Regel etwas schlechter.

**Volley:** 22 von 24 erkannt wie bisher, 11 statt 17 zu viel.

| Video | erkannt | zu viel neu |
|---|---|---|
| Sand 17 min | 3 von 3 | 3 (470,8 / 888,0 / 899,3 s) |
| Halle 5 min | 8 von 9 | 0 |
| Halle 9 min | 2 von 2 | 1 |
| NTRP 4.0 | 7 von 8 | 3 |
| Hartplatz | 2 von 2 | 4 |

Bei Sand 899,3 s kommt wirklich ein Schmetterball, aber erst 1,0 s später.

## Ein Match ausgelassen

Zeitfenster (acht), Schwelle (sechs) und Volleyregel (Flugzeit, Fallhöhe, Netzabstand) an den übrigen Videos gewählt, am ausgelassenen gemessen (`ohne_eins.py`). Vorher festgelegt: größtes richtig − 3 × falsch, bei Volleys kleinstes übersehen + zu viel. Halle 5 und 9 min zählen als ein Match.

| Ausgelassen | Regel der App | an den übrigen gewählt | gewählte Einstellung |
|---|---|---|---|
| Sand 17 min | 138 / 0 / 5 | 139 / 2 / 2 | 12, 9, 6 Bilder; 0,05 |
| Halle 5 min | 37 / 1 / 9 | 37 / 1 / 9 | 12, 9, 6; 0,15 |
| Halle 9 min | 40 / 0 / 2 | 40 / 0 / 2 | dieselbe |
| NTRP 4.0 | 189 / 4 / 8 | 190 / 4 / 7 | 12, 9, 6; 0,05 |
| Hartplatz | 85 / 2 / 19 | 85 / 2 / 19 | 12, 9, 6; 0,1 |
| zusammen | 489 / 7 / 43 | **491 / 9 / 39** | |

- **Das Zeitfenster ist stabil**, die Schwelle schwankt zwischen 0,05 und 0,15. Zählt ein falscher Schlag nur einfach, ergibt das Auslassen 499 / 9 / 31, zählt er fünffach, 485 / 9 / 45.
- **Die App bleibt bei 0,15**: weniger falsche. 0,05 brächte an allen Videos zehn richtige und zwei falsche mehr.
- **Was das nicht prüft:** Das Merkmal selbst (Schulterdrehung) und die Suche am Ball sind an allen fünf Videos zugleich ausgewählt worden.
- Zwei Schläge weniger entschieden als in der Kette, weil hier nur Schläge in erkannten Ballwechseln zählen.

| Volley, erkannt / übersehen / zu viel | 0.31.1 | Regel der App | an den übrigen gewählt |
|---|---|---|---|
| Sand 17 min | 3 / 0 / 6 | 3 / 0 / 3 | 3 / 0 / 3 |
| Halle 5 min | 8 / 1 / 0 | 8 / 1 / 0 | 5 / 4 / 0 |
| Halle 9 min | 2 / 0 / 1 | 2 / 0 / 1 | 1 / 1 / 0 |
| NTRP 4.0 | 7 / 1 / 3 | 7 / 1 / 3 | 7 / 1 / 2 |
| Hartplatz | 2 / 0 / 7 | 2 / 0 / 4 | 2 / 0 / 3 |
| zusammen | 22 / 2 / 17 | 22 / 2 / 11 | **18 / 6 / 8** |

**Die Volleyregel ist nicht abgesichert.** Fast die Hälfte der Volleys kommt aus dem Hallenmatch. Ohne dieses Match würde man höchstens 1,6 s Flug und 8,0 m Netzabstand wählen und dort vier von elf Volleys mehr verlieren. An einem fremden Video kann sie also deutlich schlechter sein als 22 von 24.

## Wie Zeitfenster, Schwelle und Volleyregel gewählt wurden

**Alles an denselben fünf Videos zugleich.** Was das ausmacht, steht unter „Ein Match ausgelassen“. Fenster und Schwelle sind mit den genauen Bildzeiten nachgerechnet, Merkmal und Reihenfolge der Bilder nicht.

- **Merkmal:** 42 Größen aus dem Gelenknetz einzeln verglichen (Hände, Ellbogen, Schultern in sechs Zeitfenstern). Die Schulterdrehung trennte bis 0,13 s vor dem Treffer mit 0,98 bis 1,00 (AUC) am besten, die bisher benutzte Hand mit 0,85 bis 0,94.
- **Zeitfenster:** acht Fenster zu je drei Bildern, von 15 / 12 / 9 bis 8 / 5 / 2 Dreißigstelsekunden vor dem Treffer (`fensterdaten.py`). Die Trennung ist überall ähnlich gut (AUC je Video 0,975 bis 1,000); näher am Treffer gibt es mehr falsche, bei 8 / 5 / 2 sind es 14 statt 7. Drei Bilder statt fünf oder neun nur wegen der Rechenzeit.
- **Reihenfolge der Bilder:** Vorwärts wie im Video statt rückwärts vom Treffer kostet etwas (486 / 7 / 46 statt 491 / 8 / 40), hält die App aber einfach.
- **Schwelle** (Studie in Python mit Suche am Ball, „niemand erkannt: Ball“):

  | Schwelle | Sand 17 | Halle 5 | Halle 9 | NTRP | Hartplatz | alle |
  |---|---|---|---|---|---|---|
  | 0,10 | 138 / 1 / 4 | 41 / 1 / 5 | 40 / 0 / 2 | 189 / 4 / 8 | 85 / 2 / 19 | 493 / 8 / 38 |
  | **0,15** | 138 / 0 / 5 | 37 / 1 / 9 | 40 / 0 / 2 | 189 / 4 / 8 | 85 / 2 / 19 | 489 / 7 / 43 |
  | 0,20 | 137 / 0 / 6 | 36 / 1 / 10 | 40 / 0 / 2 | 189 / 4 / 8 | 84 / 2 / 20 | 486 / 7 / 46 |

- **Volleyregel:** Der längste echte Volley flog 1,76 s, die Grenze 1,8 liegt also knapp darüber und ist an nur 24 Volleys gewählt. Das ist die schwächste Stelle. `GEFALLEN` 0,3 ist geschätzt.

## Verworfen oder zurückgestellt

Wo nichts anderes steht, noch mit den ungenauen Bildzeiten gemessen.

- **Ball und Haltung müssen übereinstimmen, sonst offen:** 414 / 10 / 115 statt 442 / 10 / 87 (neun Bilder, Schwelle 0,2, ohne Suche am Ball). Mehr offene, nicht weniger falsche.
- **Niemand erkannt, dann offen statt Ball:** 480 / 5 / 54 statt 489 / 7 / 43 (genaue Bildzeiten). Zwei falsche weniger, dafür neun richtige weniger.
- **Suche am Ball nur hinten:** 484 / 8 / 47, bringt nichts.
- **Aufsprung an der Umkehr der Ballbahn im Bild:** entfernte keine zusätzliche Falschmeldung.
- **Ball beim Treffer in Bodennähe ist kein Volley:** Sparte zwei Falschmeldungen, kostete aber einen echten Volley.
- **Schmetterball als eigene Art:** acht Beispiele, Trefferzeit oft 0,5 bis 1,0 s daneben, hohe Rückhandvolleys und Aufschläge liegen ähnlich hoch. Braucht außerdem neue Anzeigen in Strang 3. Koordination einverstanden.
- **Nicht untersucht:** zweihändige Rückhand, Slice und Rückhand-Return getrennt; ob die Haltung zeigt, dass niemand ausholt.

## Prüfdaten und ihre Schwächen

Neu sind `sand_24min`, `halle_21min` und `hartplatz_7min_schlagart.json`, dazu Volleys in `sand_17min_schlagart.json`. In den drei neuen Dateien steht jeder Schlag, den 0.31.1 im Ballwechsel meldet, blind markiert und vor dem Messen committet.

- **Treffer außerhalb des Bilds:** Verlässt der Spieler kurz vor dem Treffer das Bild, zählte beim Markieren die Ausholbewegung. Genau die nutzt auch die neue Regel. Diese Schläge sind jetzt einzeln gekennzeichnet, `nach_ausholen` (NTRP 8, Hartplatz 10), dazu `angeschnitten`, wenn der Spieler nur teilweise und der Schlagarm nicht zu sehen ist (7 und 1). Betroffen ist nur der vordere Spieler. Beurteilt an vier Bildern von −0,25 bis +0,1 s; vorgelegt wurden alle Schläge ohne Spielerkasten nah am Treffer oder mit einem am Bildrand.

  | | alle | ohne `nach_ausholen` | ohne beide |
  |---|---|---|---|
  | NTRP, 0.31.1 (S23) | 146 / 28 / 27 | 144 / 27 / 22 | 144 / 21 / 21 |
  | NTRP, neu | 189 / 4 / 8 | 183 / 4 / 6 | 180 / 1 / 5 |
  | Hartplatz, 0.31.1 (nur Messdaten, ohne Haltung) | 35 / 7 / 64 | 33 / 7 / 56 | 33 / 7 / 55 |
  | Hartplatz, neu | 85 / 2 / 19 | 81 / 2 / 13 | 81 / 2 / 12 |

  Die gekennzeichneten Schläge haben das Ergebnis also nicht geschönt. Drei der vier falschen im NTRP-Video sind angeschnittene Spieler.
- **Volleys** nur unter den gemeldeten Schlägen gesucht. Was der Kern gar nicht meldet, fehlt. Darum hatte die Koordination gebeten.
- **Volleys in Sand 17 min sind nicht blind:** angesehen nur die zehn Fälle nah am Netz ohne erkannten Aufsprung. Übersehene Volleys fielen dort nicht auf.
- **Bildzeiten beim Markieren:** Auch `bogen.py`, `lupe.py` und `flug.py` lasen bis zu ein Bild daneben, im NTRP-Video durchweg eins zu früh (0,03 s). Die Bildnummern in den Prüfdaten sind davon nicht betroffen, sie kommen aus der Trefferzeit der App. Vorhand oder Rückhand ändert ein Bild auch nicht. `versatz_s` ist geschätzt, mindestens 0,3 s groß und im NTRP-Video dadurch um rund 0,03 s zu hoch. Beim neuen Sandvideo ist es nicht nachgesehen. Die Skripte lesen jetzt genau.

## Schlusstest am neuen Sandvideo

**Ehrlicher Test, ein einziger Durchlauf** am 26.12.2026 mit Commit 429b1a0, Regel und Schwellen vorher festgelegt. Blind markiert, 240 Schläge, beide Spieler Rechtshänder. Vorher geprüft: Die gelesenen Bilder passen genau zu den Bildzeiten, die Wahrheit ist seit d8ebb62 unverändert.

| richtig / falsch / offen | 0.31.1 | neu |
|---|---|---|
| vorn (121) | 88 / 20 / 13 | 110 / 3 / 8 |
| hinten (119) | 47 / 22 / 50 | 81 / 2 / 36 |
| zusammen (240) | 135 / 42 / 63 | **191 / 5 / 44** |
| niemand schlägt, trotzdem benannt | 10 von 15 | 8 von 15 |
| Volley | 3 von 4, 1 zu viel | 3 von 4, 1 zu viel |

- **0.31.1** lief mit der Haltung vom S23, die neue Regel mit dem Gelenknetz am PC. Derselbe Kern ohne Drehungen ergibt genau die Zahlen von 0.31.1.
- **Gegen die Entwicklungsdaten** (489 / 7 / 43 von 539): richtig 80 statt 91 %, falsch 2,1 statt 1,3 %, offen 18 statt 8 %. Von den benannten Schlägen stimmen 97 statt 99 %, bei 0.31.1 waren es hier 76 %. Die Entwicklungsdaten waren also zu gut, vor allem bei den offenen.
- **Woher die offenen kommen:** Hinten war bei 36 von 119 Schlägen niemand zu erkennen, in den Entwicklungsvideos bei 21 von 282. Auf beiden Seiten zusammen war bei 33 der 44 offenen niemand zu erkennen, die übrigen 11 waren zu wenig gedreht.
- **War die Drehung deutlich**, stimmten 178 von 180.
- **Falsch:** 107,2 / 309,1 / 341,5 s vorn, 590,7 / 740,6 s hinten. Bei dreien war niemand zu erkennen und der Ball falsch.

**Das Video ist damit verbraucht:** Wer daran weiterentwickelt, braucht für den nächsten ehrlichen Test ein neues.

**Ideen für später:**
- Warum hinten so oft niemand erkannt wird (inzwischen untersucht, siehe „Breite Suche“). Die Körperhöhe ist mit rund 60 Pixeln dieselbe wie in Sand 17 min, an der Größe allein liegt es nicht.
- Nur aus dem Ball bestimmte Schläge offen lassen, wenn niemand erkannt ist: hier 3 falsche weniger, aber auch 6 richtige.

## Breite Suche: warum hinten so oft niemand erkannt wird (01.01.2027, in der App ab 0.45.0)

Der Nutzer will Vorhand und Rückhand genauer. Nachgemessen mit dem Rechenkern von 0.44.1 (Gelenknetz am PC): neues Sandvideo jetzt 185 / 5 / 50, hinten 80 / 2 / 37.

- **Ursache:** Nicht das Gelenknetz, sondern die Stelle. Auf allen 38 angesehenen Bildern ohne erkannten Spieler hinten ist er mit bloßem Auge zu sehen. Mal steht der Kasten der Bewegungserkennung neben ihm, mal liegt der gemeldete Ball auf dem Nachbarplatz.
  Bei 15 der 38 sieht die App gar nicht erst hin, weil sie weder Kasten noch Ball hat; viele davon sind Returns.
- **Versuch** (`studie_schlagart/breite_suche.py`): Nur wo heute niemand erkannt wird, sucht ein kleiner Personenfinder (YOLOX-nano, Apache-2.0, 3,7 MB) auf ganzer Platzbreite und folgt dem Menschen über die drei Bilder. Gelenknetz und Schwelle bleiben gleich.

  | hinten, richtig / falsch / offen | heute | mit breiter Suche |
  |---|---|---|
  | neues Sandvideo (119) | 80 / 2 / 37 | **113 / 0 / 6** |
  | Hartplatz (57) | 45 / 1 / 11 | **51 / 0 / 6** |
  | NTRP 4.0 (117) | 114 / 0 / 3 | **116 / 0 / 1** |
  | Sand 17 min (57, mit Linkshänder) | 57 / 0 / 0 | 57 / 0 / 0, auch sie allein |
  | zusammen (350) | 296 / 3 / 51 | **337 / 0 / 13** |

- **Kein ehrlicher Test:** An allen vier Videos wurde die Regel schon früher entwickelt. Die Suche selbst ist aber nicht an ihnen eingestellt: Die drei am Sandvideo verglichenen Fassungen (zwei Netzgrößen, zwei Kachelgrößen) lagen dicht beisammen: 113 oder 114 richtig, keiner falsch. Vor dem Einbau in die App braucht es ein neues Video.
- **Kehrseite:** Gemeldete Schläge, bei denen niemand schlägt, bekommen öfter einen Namen, hinten 29 statt 23 von 35.
- **Vorn bringt es wenig:** neues Sandvideo 109 / 2 / 10 statt 105 / 3 / 13, Hartplatz 41 / 1 / 7 statt 39 / 1 / 9, NTRP unverändert. Der Spieler steht dort meist außerhalb des Bilds; da hilft nur die Kamera weiter hinten.
- **Rechenzeit, geschätzt:** Eine Kachel kostet am PC das 1,4-Fache eines Gelenknetz-Laufs, am S23 also wohl knapp 30 ms. Für das neue Sandvideo wären das unter 10 s, dazu das Lesen der Bilder.
- **Eingebaut in 0.45.0-uhr10** auf Wunsch des Nutzers (`Personen.kt`, `Blick`, `Personenfinder.kt`; Python: `Strip`, `follow`, `Look` in `strokes.py`). Gemessen mit der ganzen Kette (`messlauf.sh`, `haltung.py --finder`, `eval_app.py`):

  | richtig / falsch / offen | hinten bisher | hinten jetzt | gesamt bisher | gesamt jetzt |
  |---|---|---|---|---|
  | neues Sandvideo | 80 / 2 / 37 | **111 / 0 / 8** | 185 / 5 / 50 | **216 / 3 / 21** |
  | Hartplatz | 45 / 1 / 11 | **51 / 0 / 6** | 84 / 2 / 20 | **90 / 1 / 15** |
  | NTRP 4.0 | 114 / 0 / 3 | **117 / 0 / 0** | 189 / 4 / 8 | **192 / 4 / 5** |
  | Sand 17 min | 57 / 0 / 0 | 57 / 0 / 0 | 136 / 0 / 6 | 136 / 0 / 6 |
  | zusammen | 296 / 3 / 51 | **336 / 0 / 14** | 594 / 11 / 84 | **634 / 8 / 47** |

  Niemand schlägt, trotzdem benannt: 42 statt 41 von 61. Alle vier bleiben Entwicklungsdaten, **der ehrliche Test an einem neuen Video steht aus.**
  - **Anders als in der Studie:** Der Streifen kommt aus der Lage des Platzes (Grundlinie hinten, 10 m links und rechts der Mitte) statt aus den Kästen aller Schläge, damit er auch bei kurzen Aufnahmen stimmt; beides liegt in allen vier Videos auf wenige Pixel gleich. Gesucht wird nur in den Bildern,
    in denen der alte Weg niemanden fand, und die Drehung wird gleich für jeden Gefundenen gemessen. So muss kein Bild zweimal gelesen werden.
  - **Grenze nach oben und unten** (1,5 Körperhöhen): Ohne sie gingen im Sandvideo neun Schläge verloren: Die Kachel reicht bis in die vordere Hälfte, und ihr Rand schneidet den vorderen Spieler auf die passende Größe zu. Von 0,7 bis 3 Körperhöhen ist das Ergebnis gleich.
  - **Alte Auswertungen:** Format 29, Öffnen genügt. Ist das Video da, wird hinten noch einmal gesucht, wo bisher niemand erkannt war; die Messdaten merken sich das mit einer 1 hinter dem Wert in der Zeile `schultern`, damit es bei dem einen Mal bleibt.
  - **Am S23 gelaufen** (Bericht des Nutzers, 01.01.2027, neues Sandvideo beim Öffnen nachgerechnet): 55 Schläge noch einmal angesehen, 51 erst mit der breiten Suche gefunden, 44 entschieden; am PC 56, 52 und 45. 298 Kacheln zu 29,4 ms (Ausschnitt 5,5, Netz 23,9), also 9 s; alles zusammen mit dem Lesen der Bilder 24 s.
  - **Fehlt der Finder oder scheitert er**, gilt alles wie vorher. Der Bericht nennt in der Zeile „Körperhaltung“, wie oft gesucht wurde, wie lange eine Kachel dauert und wie viele Schläge erst so gefunden wurden.
- **Verworfen:** der Personenfinder aus MediaPipe (`pose_detector`). Er meldet Zaun und Bäume und übersieht den kleinen Spieler.
- **Noch nicht untersucht:** dieselbe Suche für die Kästen selbst (Standort, Kleidung, „Wer ist wer?“). Die könnten davon auch etwas haben.

## Rechenzeit

- **Umfang, Sand 17 min:** 382 Schläge angesehen statt 76, 1283 Netzläufe statt 346. Neues Sandvideo (23,6 min): 248 Schläge statt 108, 1122 Netzläufe statt 530; dort brauchte 0.30.0 am S23 52 s.
- **Lesen bremst, nicht das Netz.** Das Video hat nur alle 5,4 s ein Schlüsselbild. Mit der alten Sprungregel (ab 0,7 s Abstand springen) wären 54689 Bilder zu lesen, mehr als das Video hat; wird nur gesprungen, wenn ein Schlüsselbild dazwischenliegt, sind es 34356. Eigene Aufnahmen mit häufigen Schlüsselbildern sind viel günstiger. Simuliert aus den Schlüsselbildern.
- **Neu in `Haltungssuche`:** dieses klügere Springen, und das Netz läuft neben dem Lesen. `Dekoder` ist unverändert.
- **Ausschnitt** am PC 1,7 statt 6,5 ms bei 300 Pixeln Körperhöhe, 1,7 statt 2,7 ms bei 60 Pixeln. Mittlere Abweichung der Farben unter 0,001.
- **Am S23 gemessen:** 52 s für ein ganzes Match (74 min, 30 Bilder/s, 463 Schläge). **Vorher geschätzt:** 1,5 bis 2,5 Minuten statt 46 bis 52 s bei diesem Video, mit den Änderungen vielleicht 1,5. Der Nutzer hat 1 bis 2 Minuten mehr freigegeben (26.12.2026).

## Nächste Schritte

1. **Rechenzeit am S23 bei 60 oder 120 Bildern/s** ansehen, die Zeile „Körperhaltung“ im Bericht. Mehr als 1 bis 2 Minuten zusätzlich je 17 Minuten Video melden.
2. **Keine Änderung mehr an Regel und Schwellen:** Bilder 12 / 9 / 6, Drehung 0,15, Volley höchstens 1,8 s Flug, 9,5 m Netzabstand, Fallhöhe 0,3.

**Für `UEBERGABE.md`** (macht die Koordination):
- **Regel:** Vorhand und Rückhand an der Schulterdrehung 0,4 bis 0,2 s vor dem Treffer, bei schwacher Drehung muss der Ball passen, ist niemand zu erkennen, entscheidet er allein. Alle Schläge im Ballwechsel werden angesehen.
- **Zahlen:** Schlusstest 191 / 5 / 44 statt 135 / 42 / 63 (ehrlich), Entwicklungsdaten 490 / 8 / 41 statt 384 / 49 / 106.
- **Volley:** gleich viele erkannt, weniger falsche an den Entwicklungsdaten (11 statt 17), an fremden Videos nicht abgesichert. Im Schlusstest unverändert.
- **Alte Auswertungen:** Messdaten behalten die Zeile `haltung`, neu ist `schultern`; in der Auswertung neben `haende` das Feld `schultern`. Keine neue Ballsuche nötig. Mit Video wird die Haltung einmal neu angesehen, dafür muss `FORMAT` steigen. Ohne Video bleiben Vorhand und Rückhand wie mit 0.31.1; die neue Volleyregel gilt auch dort, dadurch fallen vermeintliche Volleys weg.
- **Fragezeichen** hinter der Schlagart: kaum gedreht, niemand erkannt oder nur an den Händen erkannt.
- **Werkzeuge:** `messlauf.sh`, `haltung.py`, `eval_app.py`; Bilder aus Videos nur nach genauen Bildzeiten lesen (`frame_times`), nicht nach Bildnummer durch Bildrate.
- **Rechenzeit am S23** ist nur an einem Video mit 30 Bildern/s gemessen (52 s für 74 min), nicht bei 60 oder 120.

**Für `README.md`:** Vorhand und Rückhand erkennt die App an der Schulterdrehung beim Ausholen und sonst am Ball; an einem Video, das beim Entwickeln nicht benutzt wurde, stimmten 191 von 240, 5 waren falsch, 44 blieben offen.

## Läufe wiederholen

Videos, Messdaten und Gewichte liegen im Release-Entwurf, Abruf siehe `UEBERGABE.md`, „Testdaten“. Datenordner außerhalb des Repos, sein Pfad steht in `BALLISTIC_DATEN`:

| Pfad im Datenordner | Inhalt | Nummer der Datei im Entwurf |
|---|---|---|
| `daten/paket/x/*.txt` | `Messdaten-Paket.zip`, entpackt | 945647462 |
| `daten/lk/v.mp4` | Sand 17 min | 943197055 |
| `daten/ntrp/v.mp4` | Halle NTRP 4.0 | 944412480 |
| `daten/d1/v.mp4` | Hartplatz 7 min | 942446026 |
| `daten/h5/v.mp4`, `daten/h9/v.mp4` | Halle 5 und 9 min | 926291474, 928264633 |
| `modell/gelenke.tflite`, `modell/yolox_nano.onnx` | Gelenknetz und Personenfinder, Quelle und Prüfsumme in `android/app/build.gradle.kts` | – |
| `neu/`, `dev/`, `aus/`, `sdk/` | leer anlegen, für Ergebnisse | – |

```bash
pip install numpy opencv-python-headless ai-edge-litert onnxruntime scikit-learn pytest      # dazu ffmpeg
export BALLISTIC_DATEN=/pfad/zum/datenordner
cd python/tools/prototyp
bash studie_schlagart/android_sdk.sh; export ANDROID_HOME=$BALLISTIC_DATEN/sdk   # braucht schon Gradle zum Übersetzen des Kerns
./messlauf.sh --baue                                                             # nach jeder Änderung am Kern
nohup bash studie_schlagart/kette.sh > $BALLISTIC_DATEN/neu/kette.txt &           # Tabelle oben; rund 7 min auf 4 Kernen
OHNE=1 bash studie_schlagart/kette.sh                                            # nur neu entscheiden, unter 1 min
python eval_app.py $BALLISTIC_DATEN/neu/ntrp.json --arten pruefdaten/halle_21min_schlagart.json --ohne nach_ausholen angeschnitten
```

`kernlauf/` gibt es nicht mehr, `Messlauf.kt` in den Kern-Tests hat es ersetzt (`messlauf.sh`, `eval_app.py`).

`studie_schlagart/` sind die Skripte zur Regel, wenig aufgeräumt:
- **Ein Match auslassen:** `fensterdaten.py` je Video (rund 4 min zusammen), `Volleydaten.kt.txt` zum Kern dazulegen und je Video laufen lassen, dann `ohne_eins.py`.
- **Markieren:** `probe.py`, `bogen.py`, `lupe.py`, `flug.py`, `schreibe.py`. Blinde Ausgabe mit `messlauf.sh … --blind`; `probe.py` erwartet noch das Format aus `Lauf_0311.kt.txt`.
- **Erste Studie zur Regel:** Eingang ist `dev/<Video>.json` aus `Lauf_0311.kt.txt`, das nur mit dem Kern von 7920173 übersetzt: ein kleines Gradle-Projekt mit dieser Datei und den Kern-Quellen aus einem Arbeitsbaum dieses Stands. Dann `alle_haltungen.sh`, `suche_am_ball.py` je Video, danach `fenster.py`, `fenster_regeln.py`, `wahl.py`, `kopf.py`, `offen.py`, `fehler.py`.
- **Volley:** `vregel.py`, `volley.py`.
