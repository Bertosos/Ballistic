# Strang 4: Punkte und Gewinner – Stand 26.12.2026

Zweig `claude/punkte`, ab Hauptbranch 4262876 (App 0.33.1). Auftrag und Regeln: [PARALLEL.md](PARALLEL.md).

## Stand

- **Fertig in Python und im Kern der App:** Aufschlagseite und Hälfte am Standort (Schritt 1), Punktende und Gewinner (Schritt 2). Kern und Python stimmen an allen sieben Videos überein, bis auf einen Punkt in Halle NTRP.
- **Geändert** außer den eigenen Dateien: `Schlaege.kt`, `Messdaten.kt`, `shots.py`, `messdaten.py`, `pipeline.py` (Standort durchreichen; erschlossene Aufschläge ohne Tempo und In/Out). Format der Messdaten unverändert.
- **Geprüft:** Kern 117 von 117 Tests, Python-Kern grün (Lauf 52012933730), Gerätetest 26 von 26 (Lauf 52014521462, Commit 2099da7). Ein früherer Lauf (52012933724) scheiterte nur an „Wechsel zwischen den Bereichen ohne Flackern“, wie schon am Ausgangsstand 4262876. Die Behebung (0dc7bcf) ist nicht auf diesem Zweig, der Test kann hier also wieder anschlagen.
- **Offen:** am S23 nicht gelaufen, kein ehrlicher Test an einem unbekannten Video.

Alle sieben Videos sind **Entwicklungsdaten**. Über unbekannte Videos sagt hier nichts etwas aus, bis ein neues Video mit Spielstand da ist.

## Ausgangswerte (Kern von 0.33.1, Messdaten vom S23, ohne Angaben des Nutzers)

| Video | Punkte | zu viel | Aufschläge | Fehlalarme | Ball | deutlich | mit Spielstand | sicher |
|---|---|---|---|---|---|---|---|---|
| Sand 24 min | 104 von 130 | 4 | 110 von 131 | 10 | 60 von 104 | 30 von 46 | 58 von 104 | 18 von 24 |
| Sand 17 min | 86 von 86 | 1 | – | mind. 1 | 73 von 86 | 50 von 51 | 78 von 86 | 49 von 49 |
| Halle NTRP 21 min | 103 von 105 | 1 | – | – | 75 von 103 | 46 von 57 | 79 von 103 | 38 von 41 |
| Hartplatz 7 min | 35 von 36 | 1 | – | – | 30 von 35 | 18 von 22 | 26 von 35 | 18 von 22 |
| Halle ganzes Match | 106 von 107 | 1 | – | – | 89 von 106 | 57 von 61 | 96 von 106 | 52 von 57 |
| Halle 5 min | 18 von 18 | 0 | 27 von 27 | 0 | 15 von 17 | 12 von 12 | 17 von 17 | 9 von 9 |
| Halle 9 min | 17 von 17 | 0 | 20 von 21 | 1 | 15 von 17 | 13 von 14 | 16 von 17 | 11 von 11 |

- „–“: Dort ist nicht jeder Aufschlag markiert. „Mind.“: So viele kamen sicher von der falschen Seite.
- Hartplatz: Jedes Spiel beginnt mit 30:0, das weiß die Messung nicht. „Mit Spielstand“ ist dort deshalb zu niedrig.
- Halle 5 und 9 min sind Ausschnitte des ganzen Matches, zusammen also ein Match.

## Ursachen am neuen Sandvideo

- **(a) 6 Punkte zusammengezogen:** Bei 8, 10, 17, 47 und 81 ist die Hälfte eines der beiden Aufschläge falsch gemessen, deshalb gilt er als 2. Aufschlag. Bei 29 fehlt der Punkt dazwischen.
- **(b) 20 Aufschläge fehlen:** 39, 50, 116, 119, 120: Der Rückschläger gilt als Aufschläger. 2, 128: Ein späterer Schlag gilt als Aufschlag. 13-mal ist nichts gemeldet.
- **(c) 10 Fehlalarme:** 5 sind diese Rückschläger, 5 Schläge im Ballwechsel.
- **(d) 16 falsche „deutliche“ Gewinner:** Bei 12 folgt nach dem angeblichen Ende noch mindestens ein Schlag. In den vier geschnittenen Videos stimmt „deutlich“ mit zwei oder mehr Schlägen danach 20-mal und ist 17-mal falsch, sonst 124 zu 15.

## Befunde

- **Schnitte:** In Sand 24, Sand 17 und Halle NTRP beginnt nach einem Schnitt fast immer ein neuer Punkt, am Hartplatz liegt er auch mal zwischen 1. und 2. Aufschlag. Ein Aufschlag folgt aber überall, meist 1,6 bis 2,6 s danach (Sandvideos).
- **Standort:** Kurz nach dem Schnitt steht der Aufschläger meist 0,3 bis 2,3 m neben der Mitte, der Rückschläger 2,6 bis 4,3 m, beide auf der Seite der Hälfte. Am Hartplatz fehlen hinten oft die Kästen.

## Schritt 1: Schnitte, fehlende Aufschläge, Fehlalarme (nur Python)

**Regel** (`serves.after_cuts`, `stance`, `_who_serves`, `stance_halves`):
- Nur in Videos, die zwischen den Punkten geschnitten sind (wie bisher: ab 5 Stücken, in 60 % kommt kurz nach dem Schnitt ein Aufschlag). Ist in weniger als der Hälfte der Stücke jemand zu sehen, rechnet alles wie vorher.
- Je Stück und Möglichkeit (vorn/hinten, Einstand/Vorteil) zählen: Standort beider Spieler vom Schnitt bis kurz vor dem üblichen Aufschlag, gefundene oder unsichere Aufschläge, wer danach zuerst schlägt, und schwach die Reihenfolge der Punkte. Gilt ab 90 %.
- Die Hälfte eines gemessenen Aufschlags ändert nur der Standort selbst, nie die Reihenfolge allein: Es kann ein Punkt fehlen.
- Fehlt der Aufschlag: erst eine unsichere Stelle, dann ein Schlag, dann ein späterer Aufschlag, vor dem beide noch wartend stehen. Zuletzt wird er aus dem Return **erschlossen** (`Serve.inferred`): kein Tempo, kein In/Out. Ohne einen Schlag im Stück entsteht kein Punkt.
- Ein weiterer „Aufschlag“ im selben Stück fällt weg, wenn beide davor nicht an ihrem Platz standen. Nicht in Stücken ab 35 s: Dort fehlen vielleicht Schnitte (Halle 5 min verlor so zwei Punkte).
- `stance_halves` berichtigt die Hälfte auch in ungeschnittenen Videos. An unseren ändert das nichts.

| Video | Punkte vorher | nachher | Aufschläge vorher | nachher | erschlossen | Ball vorher | nachher | deutlich vorher | nachher | Spielstand vorher | nachher | sicher vorher | nachher |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Sand 24 min | 104 von 130, 4 zu viel | 128, 1 zu viel | 110 von 131, 10 falsch | 124, 3 falsch, 4 ungenau | 14 | 60 von 104 | 76 von 128 | 30 von 46 | 37 von 53 | 58 von 104 | 74 von 128 | 18 von 24 | 26 von 34 |
| Sand 17 min | 86 von 86, 1 zu viel | gleich | – | – | 0 | 73 von 86 | gleich | 50 von 51 | gleich | 78 von 86 | gleich | 49 von 49 | gleich |
| Halle NTRP | 103 von 105, 1 zu viel | 104, 0 zu viel | – | – | 1 | 75 von 103 | 75 von 104 | 46 von 56 | 48 von 59 | 79 von 103 | 80 von 104 | 38 von 41 | 39 von 45 |
| Hartplatz | 35 von 36, 1 zu viel | 36, 1 zu viel | – | – | 1 | 30 von 35 | 31 von 36 | 18 von 22 | 18 von 22 | 26 von 35 | 27 von 36 | 18 von 22 | 18 von 21 |
| ganzes Match, 5 min, 9 min | 106 von 107, 18 von 18, 17 von 17 | gleich | – | gleich | 0 | 89, 15, 15 | gleich | – | gleich | 96, 17, 16 | gleich | – | gleich |

„Vorher“ ist hier die Python-Vorlage mit dem Stand von 0.33.1. Sie stimmt mit dem Kern überein, nur Halle NTRP hat dort 57 statt 56 „deutliche“. „Ungenau“: richtiger Aufschlag, Zeit mehr als 0,6 s daneben (höchstens 1,3 s).

**Geprüft:**
- **Im Bild:** Alle neuen Stellen im neuen Sandvideo sind echte Aufschläge bis auf 452,9 s (Schmetterball, der Aufschlag war bei 449,8 s). 20 übersehene stehen jetzt mit genauer Zeit in den Prüfdaten. Der erschlossene in Halle NTRP (863,9 s) ist ein echter 1. Aufschlag bei 865,1 s, der am Hartplatz (336,5 s) einer bei rund 337,0 s.
- **Ausgelassenes Match:** 16 Schwellen 59-mal zufällig verstellt, die meisten um bis zu 40 %, die beste Wahl an drei Matches bestimmt, am vierten gemessen: Sand 24 min im Mittel 126,2 von 130 (1,9 zu viel), Sand 17 min 86, Halle NTRP 103, Hartplatz 36. Schlechteste Fassung überhaupt: 122, 86, 102, 35. Die Regel selbst entstand mit Blick auf alle vier, ein ehrlicher Test ist das also nicht.
- **Punkte künstlich entfernt** (15 oder 30 %, leer gelassen oder ganz herausgeschnitten): Von den gefundenen übrigen Punkten stimmt die Hälfte bei fast allen (Sand 24 min 99,7 von 100), in leeren Stücken entsteht kein Punkt.

**Verworfen:** Stellen im Ballwechsel in jedem Stück am Standort aussortieren (kostet Punkte, wo Schnitte unbemerkt bleiben). Erschlossene Aufschläge vor einem gemessenen späteren (in Halle NTRP war es dort mehrmals nur Auftippen).

**Noch offen:** Punkte 116 und 128 (Sand 24 min), 31 (Halle NTRP), 86 (ganzes Match).

## Schritt 2: Punktende und Gewinner

**Regel** (`points.judge_rally`, `judge_all`, `Tail`; `Gewinnersuche.beurteile`, `beurteileAlle`, `Nachlauf`):
- **Nachlauf:** In Videos, die nach jedem Punkt geschnitten sind, kommt der Schnitt fast immer gleich lange nach dem Ende (bei sicher richtigen Punkten meist 1,7 bis 4,5 s). Wie lange üblich ist, zeigen die deutlichen Punkte des Videos selbst. Ein mögliches Ende, das dazu nicht passt, zählt kaum noch.
- **Fehlender Schlag:** Vergeht vom letzten Schlag bis zum Schnitt mehr als das 1,65-Fache des Üblichen, fehlt wohl noch einer. Dann ist offen, wer gewonnen hat.
- **Zweifelhafte Schläge** zählen zu 30 % als echt.
- Diese drei Regeln gelten nur, wenn nach mindestens drei von vier Punkten ein Schnitt folgt. Eigene Aufnahmen und Halle 5 min (56 %) betrifft das nicht.
- **Netz:** Folgt auf einen vermeintlichen Netzball noch ein Schlag, war es meist keiner (`AFTER_NET` 0,1 statt 0,35). Das gilt in allen Videos.

**Schlussmessung: Kern der App, Messdaten vom S23, ohne Angaben des Nutzers** (0.33.1 → jetzt; r/f = richtig/falsch)

| Video | Punkte | zu viel | erschlossen | Ball | deutlich r/f | mit Spielstand | sicher r/f |
|---|---|---|---|---|---|---|---|
| Sand 24 min | 104 → 128 von 130 | 4 → 1 | 14 | 60 von 104 → 76 von 128 | 30/16 → 39/12 | 58 → 76 | 18/6 → 30/7 |
| Sand 17 min | 86 → 86 von 86 | 1 → 1 | 0 | 73 → 76 von 86 | 50/1 → 50/0 | 78 → 78 | 49/0 → 49/0 |
| Halle NTRP | 103 → 104 von 105 | 1 → 0 | 1 | 75 von 103 → 80 von 104 | 46/11 → 53/5 | 79 → 85 | 38/3 → 50/3 |
| Hartplatz | 35 → 36 von 36 | 1 → 1 | 1 | 30 von 35 → 30 von 36 | 18/4 → 15/3 | 26 → 27 | 18/4 → 15/1 |
| ganzes Match | 106 → 106 von 107 | 1 → 1 | 0 | 89 → 92 von 106 | 57/4 → 59/3 | 96 → 96 | 52/5 → 53/5 |
| Halle 5 min | 18 → 18 von 18 | 0 → 0 | 0 | 15 → 15 von 17 | 12/0 → 12/0 | 17 → 17 | 9/0 → 9/0 |
| Halle 9 min | 17 → 17 von 17 | 0 → 0 | 0 | 15 → 16 von 17 | 13/1 → 13/1 | 16 → 16 | 11/0 → 12/0 |
| **zusammen** | 469 → 495 von 499 | 8 → 4 | 16 | 357 von 468 → 385 von 494 | 226/37 → 241/24 | 370 → 395 | 195/18 → 218/16 |

Aufschläge, wo alle markiert sind: Sand 24 min 110 → 124 von 131, Fehlalarme 10 → 3, dazu 4 mit ungenauer Zeit; Halle 5 min 27 von 27 und Halle 9 min 20 von 21 mit 1 Fehlalarm unverändert.

**Paarweise** (nur Punkte, die vorher und nachher gefunden werden; f→r = von falsch zu richtig gekippt):

| Video | gemeinsame Punkte | Ball | f→r | r→f | Spielstand | f→r | r→f | neue Punkte: Ball / Spielstand richtig |
|---|---|---|---|---|---|---|---|---|
| Sand 24 min | 104 | 60 → 61 | 9 | 8 | 58 → 63 | 15 | 10 | 15 / 13 von 24 |
| Sand 17 min | 86 | 73 → 76 | 4 | 1 | 78 → 78 | 3 | 3 | – |
| Halle NTRP | 103 | 75 → 79 | 9 | 5 | 79 → 84 | 9 | 4 | 1 / 1 von 1 |
| Hartplatz | 35 | 30 → 29 | 0 | 1 | 26 → 26 | 1 | 1 | 1 / 1 von 1 |
| ganzes Match | 106 | 89 → 92 | 3 | 0 | 96 → 96 | 0 | 0 | – |
| Halle 5 min | 17 | 15 → 15 | 0 | 0 | 17 → 17 | 0 | 0 | – |
| Halle 9 min | 17 | 15 → 16 | 1 | 0 | 16 → 16 | 0 | 0 | – |
| **zusammen** | 468 | 357 → 368 | 26 | 15 | 370 → 380 | 28 | 18 | 17 / 15 von 26 |

Kein vorher gefundener Punkt geht verloren.

Am neuen Sandvideo ist die Gewinnerregel an denselben Punkten also kaum besser, der Zuwachs dort sind die neu gefundenen Punkte.

**Eigene Aufnahmen:** Im ganzen Match bleiben mit Spielstand dieselben 10 Gewinner falsch, 5 davon „sicher“ (28, 30, 45, 46, 80). Die Regel zu Schlägen nach dem Punktende hilft dort nicht: Bei 28, 45, 46 und 80 hält die App den letzten erkannten Ball zu Unrecht für einen Fehler, danach kommt kein Schlag mehr; bei 30 ist sie aus dem Ball unsicher, und der Spielstand entscheidet falsch.

**Kern gegen Python:** An sechs Videos gleich (Zeiten, Seiten, Hälften, Wahrscheinlichkeiten, Gewinner). In Halle NTRP weicht Punkt 72 ab (0,67 gegen 0,40), dort liegt ein Schlag bei 856,2 s auf der Kippe. Das war schon mit 0.33.1 so (0,39 gegen 0,19). Es verschiebt den gelernten Nachlauf und damit andere Punkte um höchstens 0,013; mit Spielstand haben deshalb 4 Punkte einen anderen Gewinner.

**Ausgelassenes Match** (fünf Werte 599-mal verstellt, die acht besten an den übrigen Matches, am ausgelassenen gemessen; Vergleich ist Schritt 1, damit nur die Gewinnerregel zählt):

| ausgelassen | Ball vorher | Ball | deutlich falsch vorher | jetzt |
|---|---|---|---|---|
| Sand 24 min | 76 | 75,4 | 16 | 13,5 |
| Sand 17 min | 73 | 74,5 | 1 | 0,5 |
| Halle NTRP | 75 | 81,5 | 11 | 4,8 |
| Hartplatz | 31 | 28,2 | 4 | 3,0 |
| eigene Halle (74, 5, 9 min) | 119 | 122 | 5 | 4 |

Der Gewinn aus der Gewinnerregel ist also vor allem weniger Falsches. Am neuen Sandvideo kommen die zusätzlichen richtigen Gewinner aus den neu gefundenen Punkten.

**Verworfen:**
- Fehleranteile, Rückschlagquote usw. neu anpassen: hilft den fremden Videos, kostet das ganze Match 2 bis 3 Gewinner.
- Gewinner je Video dämpfen, wenn sie schlecht zum Spielstand passen: Der Beleg ist zu dünn. Mit den alten Regeln hätte es auch Halle NTRP getroffen, am Sandvideo blieb von 36 „sicheren“ einer.
- „Der Ball irrt mindestens zu 5 %“ im Spielstand: 2 falsche „sichere“ weniger, dreht aber klare Punkte um, statt einen fehlenden anzunehmen (Kern-Test dazu).
- Anteil fehlender Schläge je Video ohne Wahrheit lernen: läuft immer an den Anschlag.

**Nebenwirkung:** Am neuen Sandvideo gehören jetzt 376 statt 261 Schläge zu Ballwechseln. Die App sieht dort bei mehr Schlägen die Körperhaltung nach, das kostet am S23 geschätzt rund 13 s. Fünf Schläge liegen neu hinter dem Punktende, ihre Schlagart fehlt dann (131 statt 135 richtig, 42 falsch wie vorher, nur aus vorhandenen Messdaten gerechnet).

## Alte Auswertungen und Angaben des Nutzers

- **Neu rechnen nötig:** `FORMAT` muss steigen (macht die Koordination). Öffnen genügt, neue Ballsuche nicht. Messdaten ohne Spielerkästen rechnen bei den Aufschlägen wie bisher.
- **Angaben bleiben** (Kern-Test „Angaben bleiben erhalten, wenn eine neue Auswertung Punkte dazufindet“): bestätigte und geänderte Punkte, Namen, Sätze, Winner, 2. Aufschlag, Highlights, von Hand nachgetragene Punkte. „Zählt nicht“ an einem Fehlalarm, den es nicht mehr gibt, wird gegenstandslos.
- **Neu in `Punktetafel.rette`:** Findet die neue Auswertung bis 4 s neben einer Angabe einen Punkt, zu dem der Nutzer noch nichts gesagt hat, wandert die Angabe dorthin (nächste zuerst). Vorher passte sie nur bis 1,5 s und bei gleicher Aufschlagseite; ein ungefähr nachgetragener oder an der falschen Seite bestätigter Punkt stand sonst doppelt da. Weiter weg Nachgetragenes bleibt als eigener Punkt stehen.
- **Nachgestellt an den sieben Videos** (alle gefundenen Punkte bestätigt, fehlende bis 3 s ungenau nachgetragen): In den drei eigenen Aufnahmen und Sand 17 min bleibt alles, wie es war. Am neuen Sandvideo stehen vier Punkte doppelt (10, 47, 81, 127), alle schon vor der neuen Auswertung; vorher waren es sieben. Gewinner stimmen dort bei 125 statt 122 von 130. In Halle NTRP stimmt einer weniger (46), weil die Probe den richtigen Aufschlag vorher als „zählt nicht“ markiert hatte. Am Hartplatz bleiben alle 36 Gewinner; der 2. Aufschlag von Punkt 30 hängt dort am nächsten Punkt.
- **Ausnahme:** War ein Punkt mit dem nächsten zusammengezogen, hängt die Angabe an der Zeit des ersten Aufschlags. Nach dem Trennen gilt sie für den ersten der beiden, auch wenn der Nutzer den zweiten meinte; der zweite zeigt einen neuen Vorschlag. Am neuen Sandvideo kann das die fünf Paare 8/9, 10/11, 17/18, 47/48 und 81/82 betreffen.

## Erschlossene Aufschläge in der App

- **Kein Tempo** (0, die Marke zeigt „–“), nie unter den schnellsten Aufschlägen. Bei keinem der 16 zählt ein Aufschlagort.
- **In Punkteliste, Karte und Export nicht gekennzeichnet**, nur im Bericht der App steht eine Zeile dazu.
- **In der Statistik zählt der Punkt als „1. Aufschlag im Feld“**, wie jeder Punkt mit nur einem erkannten Aufschlag. Am neuen Sandvideo war es bei 6 von 14 laut Tafel der zweite. Das ist kein neues Problem: Von 44 Punkten mit 2. Aufschlag erkennt die App dort 2 (0.33.1: 6 von 37, meist zufällig), weil der Fehlaufschlag herausgeschnitten ist. Die Quote des 1. Aufschlags ist an geschnittenen Videos also zu hoch.
- **Vorschlag:** ein Feld „erschlossen“ in `Punktvorschlag` und `Ergebnis.kt`, damit die Liste es zeigt und die Statistik solche Punkte bei der Quote auslässt.

## Gruppen falscher „sicherer“ Gewinner

- **Halle NTRP 49, 50, 51:** Das Spiel ist falsch gezählt, der Auslöser ist aber der Ball. Er gibt alle drei zu Unrecht an hinten (0,09, 0,17, 0,17). Mit dem richtigen Punkt 52 sind das vier in Folge, für die App ein Spiel zu null; in Wahrheit steht es 15:40. Dass sie die Grenze zwei Punkte zu früh setzt, fällt nicht auf: Danach wechseln die Spieler die Seiten, es schlägt also wieder dieselbe Seite auf, und auch die Hälften passen zu beiden Zählungen.
- **Ganzes Match 45, 46:** Kein falsch gezähltes Spiel. Bei Einstand sind beide aus dem Ball falsch und genau vertauscht, danach steht es wieder 40:40. Diesen Fehler kann der Spielstand nicht bemerken.
- **Mögliche Abhilfe, nicht gebaut:** „Sicher“ strenger vergeben, wenn der Spielstand nur wiederholt, was der Ball sagt.

## Nächste Schritte

1. Ehrlicher Test an einem neuen Video mit Spielstand, vorher nichts mehr einstellen.
2. Zeit erschlossener Aufschläge: bis 1,3 s daneben, der Schlagton könnte helfen.
3. Gewinner: Am neuen Sandvideo stimmen aus dem Ball nur 76 von 128. Oft fehlt der letzte Schlag in der Ballspur, etwa Volleys am Netz.

## Für `UEBERGABE.md` und `README.md` (macht die Koordination)

**Zeile für `UEBERGABE.md`:** „Punkte und Gewinner (Strang 4): Aufschlagseite und Hälfte kommen vom Standort der Spieler, an geschnittenen Videos ergänzt die App fehlende Aufschläge (`Aufschlag.erschlossen`), und der Schnitt nach dem Punkt hilft beim Gewinner; 495 statt 469 von 499 Punkten, 395 statt 370 Gewinner mit Spielstand, alles Entwicklungsdaten, Einzelheiten in `strang_4.md`.“

**Zeile für `README.md`:** „An geschnittenen Videos findet die App mehr Punkte und verwechselt seltener, wer aufschlägt; Aufschläge, die nicht zu sehen sind, ergänzt sie ohne Tempo.“

Außerdem:

- Regeln und Tabelle „Schlussmessung“ oben, dazu „Alle sieben Videos sind Entwicklungsdaten“.
- Neue Werkzeuge: `punkte_alle.py` (alle Videos in einer Tabelle), `eval_app.py` liest jetzt auch die Hallenvideos. Neue Prüfdaten: `hartplatz_7min_punkte.json`, 20 ergänzte Aufschläge in `sand_24min_punkte.json`.
- Der Bericht der App nennt erschlossene Aufschläge in einer eigenen Zeile. In der Punkteliste sind sie nicht gekennzeichnet; im Kern steht es in `Aufschlag.erschlossen`.

## Läufe wiederholen

Daten aus dem Release-Entwurf (nur lesen), Abruf siehe [UEBERGABE.md](UEBERGABE.md), „Testdaten“. Datenordner außerhalb des Repos:

| Pfad | Inhalt | Nummer im Entwurf |
|---|---|---|
| `paket/*.txt` | `Messdaten-Paket.zip`, entpackt | 945647462 |
| `sand24/messdaten.txt`, `sand24/spieler.csv` | Messdaten des neuen Sandvideos, entpackt | 945687706 |

```bash
pip install numpy scipy opencv-python-headless pytest
cd python
python tools/prototyp/punkte_alle.py $DATEN --python $ZIEL     # Python-Vorlage; ohne Zwischenspeicher über 20 min
tools/prototyp/messlauf.sh --baue                              # braucht ANDROID_HOME (android-35, build-tools 34)
python tools/prototyp/punkte_alle.py $DATEN --kern $ZIEL       # Kern der App, rund 80 s
python tools/prototyp/punkte_alle.py --nur $VORHER $NACHHER -v # vergleichen
```
