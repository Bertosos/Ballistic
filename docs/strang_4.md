# Strang 4: Punkte und Gewinner – Stand 26.12.2026

Zweig `claude/punkte`, ab Hauptbranch 4262876 (App 0.33.1). Auftrag und Regeln: [PARALLEL.md](PARALLEL.md).

## Stand

- **Fertig:** Messwerkzeug für alle sieben Videos, Prüfdaten zum Hartplatz, Ausgangswerte, Ursachen.
- **In Arbeit (Python, nicht gemessen):** Aufschlagseite und Hälfte je Stück zwischen zwei Schnitten aus Standort, Ball und Punktfolge (`serves.after_cuts`, `stands`).
- **Offen:** Gewinner, Übertragung nach Kotlin. Für den Standort braucht es dort `Messdaten.kt` und `Schlaege.kt`; bei der Koordination angefragt.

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
- **(d) 16 falsche „deutliche“ Gewinner:** Bei 12 folgt nach dem angeblichen Ende noch mindestens ein Schlag. In den vier geschnittenen Videos stimmt „deutlich“ mit zwei oder mehr Schlägen danach 21-mal und ist 17-mal falsch, sonst 124 zu 15.

## Befunde

- **Schnitte:** In Sand 24, Sand 17 und Halle NTRP beginnt nach einem Schnitt fast immer ein neuer Punkt, am Hartplatz liegt er auch mal zwischen 1. und 2. Aufschlag. Ein Aufschlag folgt aber überall, meist 1,6 bis 2,6 s danach (Sandvideos).
- **Standort:** Kurz nach dem Schnitt steht der Aufschläger meist 0,3 bis 2,3 m neben der Mitte, der Rückschläger 2,6 bis 4,3 m, beide auf der Seite der Hälfte. Am Hartplatz fehlen hinten oft die Kästen.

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
