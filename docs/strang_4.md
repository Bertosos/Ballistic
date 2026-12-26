# Strang 4: Punkte und Gewinner – Stand 26.12.2026

Zweig `claude/punkte`, ab Hauptbranch 4262876 (App 0.33.1). Auftrag und Regeln: [PARALLEL.md](PARALLEL.md).

## Stand

- **Fertig in Python:** Aufschlagseite und Hälfte je Stück zwischen zwei Schnitten aus Standort, Ball und Reihenfolge. Zahlen unter „Schritt 1“.
- **In Arbeit:** Gewinner (d).
- **Offen:** Übertragung nach Kotlin (`Aufschlaege`, dazu `Messdaten.kt` und `Schlaege.kt`, von der Koordination freigegeben: nur Standort durchreichen, Format der Messdaten bleibt).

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
- **Im Bild:** Alle neuen Stellen im neuen Sandvideo sind echte Aufschläge bis auf 452,9 s (Schmetterball, der Aufschlag war bei 449,8 s). 20 übersehene stehen jetzt mit genauer Zeit in den Prüfdaten. Der erschlossene in Halle NTRP (863,9 s) ist ein echter 1. Aufschlag bei 865,1 s.
- **Ausgelassenes Match:** 16 Schwellen 59-mal zufällig verstellt, die meisten um bis zu 40 %, die beste Wahl an drei Matches bestimmt, am vierten gemessen: Sand 24 min im Mittel 126,2 von 130 (1,9 zu viel), Sand 17 min 86, Halle NTRP 103, Hartplatz 36. Schlechteste Fassung überhaupt: 122, 86, 102, 35. Die Regel selbst entstand mit Blick auf alle vier, ein ehrlicher Test ist das also nicht.
- **Punkte künstlich entfernt** (15 oder 30 %, leer gelassen oder ganz herausgeschnitten): Von den gefundenen übrigen Punkten stimmt die Hälfte bei fast allen (Sand 24 min 99,7 von 100), in leeren Stücken entsteht kein Punkt.

**Verworfen:** Stellen im Ballwechsel in jedem Stück am Standort aussortieren (kostet Punkte, wo Schnitte unbemerkt bleiben). Erschlossene Aufschläge vor einem gemessenen späteren (in Halle NTRP war es dort mehrmals nur Auftippen).

**Noch offen:** Punkte 116 und 128 (Sand 24 min), 31 (Halle NTRP), 86 (ganzes Match).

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
