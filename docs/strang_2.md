# Strang 2, Schlagarten: Übergabe – Stand 26.12.2026

Zweig `claude/schlagarten`, ausgehend von 7920173 (App 0.31.1). Auftrag und Regeln: [PARALLEL.md](PARALLEL.md).

## In Kürze

- **Neue Regel:** Vorhand oder Rückhand entscheidet zuerst die **Drehung der Schultern beim Ausholen**, der Ball hilft nur noch. Entwicklungsdaten, 539 Schläge aus fünf Videos: 489 richtig, 6 falsch, 44 offen statt 384 / 49 / 106.
- **Fertig und geprüft:** Python (`strokes.py`) und Kotlin-Kern, 107 Kern-Tests grün (Commit 4379d20).
- **Nicht fertig:** die App. `:app` baut nicht, es fehlen zwei Stellen in `Ergebnis.kt`. Am S23 ist nichts gelaufen.
- **Ehrlicher Schlusstest am neuen Sandvideo steht aus.** Die neue Regel ist dort noch nie gelaufen.

## Was baut und was nicht

| Teil | Stand |
|---|---|
| Python `strokes.py`, Tests | fertig, `pytest tests/test_strokes.py` grün. Die übrigen Python-Tests liefen nach der Änderung nicht, außer `test_messdaten.py` |
| Kern (`Haltung`, `Schlagart`, `Messdaten`) | fertig, alle 107 Tests grün mit 4379d20 |
| Kern, schnellerer `Koerper.ausschnitt` | danach geändert. Nur die Tests zu Schlagart, Ausschnitt und Volley liefen (grün), nicht alle 107 |
| `Gelenknetz.kt`, `Haltungssuche.kt` | umgeschrieben, übersetzen ohne Fehler, sind aber **nie gelaufen** |
| `Ergebnis.kt` | Zeile 101 und 275 benutzen noch die Hände: die einzigen Übersetzungsfehler |
| `Geraetetest.kt`, `haltung()` | prüft noch die Hände und ruft `netz.haende` auf, übersetzt also nicht |

## Wie die Regel arbeitet

1. **Schulterdrehung:** Tiefe der rechten minus Tiefe der linken Schulter aus dem Gelenknetz, in Körperhöhen, Median aus drei Bildern 12, 9 und 6 Dreißigstelsekunden vor dem Treffer (0,4 / 0,3 / 0,2 s). Beim Rechtshänder geht zur Vorhand die rechte Schulter nach hinten.
2. Ab 0,15 Körperhöhen entscheidet sie allein. Darunter muss der Ball dazu passen, sonst bleibt der Schlag offen. Ist niemand zu erkennen, entscheidet der Ball allein wie bisher.
3. **Kein Spielerkasten:** Der Spieler wird neben dem Ball gesucht, seine Größe folgt aus der Kamera (`ball_box`, `Look`; Kotlin `Koerper.amBall`, `Blick.sieh`). Die Bewegungserkennung von Strang 1 bleibt unverändert.
4. **Volley:** höchstens 1,8 s Flug statt 2,0. Neu zählt es als Aufsprung, wenn der Ball fällt und im Bild tiefer ist als die Füße des hinteren Spielers (`fell_below_feet`, `unterDenFuessen`).

**Warum die alte Regel so oft falsch lag:** Nach Augenschein war der Ball bei den meisten der 22 allein aus dem Ball falschen im NTRP-Video zur gemeldeten Trefferzeit schon wieder unterwegs, vor allem vorn. Je Ursache gezählt ist das **nicht**, danach hatte die Koordination gefragt.

## Messwerte

**Vorhand/Rückhand, richtig / falsch / offen.** „Neu“ ist die ganze Kette: Kotlin-Kern wählt die Bilder, das Gelenknetz sieht sie am PC an (nach `Look` in Python), der Kotlin-Kern entscheidet. `Blick.sieh` in Kotlin ist dabei nicht gelaufen, nur in den Tests.

| Video | 0.31.1 | neu |
|---|---|---|
| Sand 17 min (143) | 123 / 9 / 11 | 138 / 0 / 5 |
| Halle 5 min (47) | 32 / 4 / 11 | 38 / 1 / 8 |
| Halle 9 min (42) | 39 / 1 / 2 | 41 / 0 / 1 |
| NTRP 4.0 (201) | 149 / 27 / 25 | 189 / 4 / 8 |
| Hartplatz (106) | 41 / 8 / 57 | 83 / 1 / 22 |
| zusammen (539) | 384 / 49 / 106 | **489 / 6 / 44** |

- Die Spalte 0.31.1 ist mit dem Gelenknetz am PC gerechnet. Mit der Haltung vom S23: NTRP 146 / 28 / 27. Sand 17 min: dokumentiert 124 / 8 / 11, allein aus den Messdaten 116 / 9 / 17 (gemessen von der Koordination), weil dort die Haltung bei 24 Schlägen fehlt.
- NTRP und Hartplatz waren für **0.31.1** ein ehrlicher Test, für die neue Regel sind sie Entwicklungsdaten.
- **Linkshänder** (nur in Sand 17 min): 71 / 0 / 2, Rechtshänder dort 67 / 0 / 3.
- **Die sechs falschen:** NTRP 610,7 / 628,2 / 994,4 / 1024,1 s, Hartplatz 47,5 s, Halle 5 min 256,3 s, alle vorn. Dreimal war die Drehung deutlich und falsch, dreimal niemand zu erkennen und der Ball falsch.
- **Drehung deutlich:** 470 von 473 richtig. Niemand erkannt, nur Ball: 10 richtig, 3 falsch.

**Niemand schlägt** (94 Fälle „keiner“): 44 trotzdem benannt statt 41. Von 4 Aufschlägen, die als Schlag gemeldet sind, werden 4 benannt statt 0. Hier ist die neue Regel etwas schlechter.

**Volley:** 22 von 24 erkannt wie bisher, 11 statt 17 zu viel.

| Video | erkannt | zu viel neu |
|---|---|---|
| Sand 17 min | 3 von 3 | 3 (470,8 / 888,0 / 899,3 s) |
| Halle 5 min | 8 von 9 | 0 |
| Halle 9 min | 2 von 2 | 1 |
| NTRP 4.0 | 7 von 8 | 3 |
| Hartplatz | 2 von 2 | 4 |

Bei Sand 899,3 s kommt wirklich ein Schmetterball, aber erst 1,0 s später.

## Wie Zeitfenster, Schwelle und Volleyregel gewählt wurden

**Alles an denselben fünf Videos zugleich. Kein Video war dabei ausgelassen.** Die Tabelle oben ist deshalb optimistisch, wie sehr, ist nicht gemessen.

- **Merkmal:** 42 Größen aus dem Gelenknetz einzeln verglichen (Hände, Ellbogen, Schultern in sechs Zeitfenstern). Die Schulterdrehung trennte bis 0,13 s vor dem Treffer mit 0,98 bis 1,00 (AUC) am besten, die bisher benutzte Hand mit 0,85 bis 0,94.
- **Zeitfenster:** acht Fenster von 0,47 bis 0,07 s vor dem Treffer verglichen (`fenster.py`). Bis 0,13 s davor kaum ein Unterschied (AUC je Video 0,974 bis 1,000), näher am Treffer im NTRP-Video schlechter. Drei Bilder statt fünf oder neun nur wegen der Rechenzeit.
- **Reihenfolge der Bilder:** Vorwärts wie im Video statt rückwärts vom Treffer kostet etwas (486 / 7 / 46 statt 491 / 8 / 40), hält die App aber einfach.
- **Schwelle** (Studie in Python mit Suche am Ball, „niemand erkannt: Ball“):

  | Schwelle | Sand 17 | Halle 5 | Halle 9 | NTRP | Hartplatz | alle |
  |---|---|---|---|---|---|---|
  | 0,10 | 137 / 2 / 4 | 40 / 0 / 7 | 40 / 0 / 2 | 189 / 4 / 8 | 85 / 2 / 19 | 491 / 8 / 40 |
  | **0,15** | 137 / 1 / 5 | 38 / 0 / 9 | 40 / 0 / 2 | 188 / 4 / 9 | 83 / 2 / 21 | 486 / 7 / 46 |
  | 0,20 | 137 / 1 / 5 | 37 / 0 / 10 | 39 / 0 / 3 | 187 / 4 / 10 | 80 / 2 / 24 | 480 / 7 / 52 |

- **Volleyregel:** Der längste echte Volley flog 1,76 s, die Grenze 1,8 liegt also knapp darüber und ist an nur 24 Volleys gewählt. Das ist die schwächste Stelle. `GEFALLEN` 0,3 ist geschätzt.

## Verworfen oder zurückgestellt

- **Ball und Haltung müssen übereinstimmen, sonst offen:** 414 / 10 / 115 statt 442 / 10 / 87 (neun Bilder, Schwelle 0,2, ohne Suche am Ball). Mehr offene, nicht weniger falsche.
- **Niemand erkannt, dann offen statt Ball:** 476 / 5 / 58. Zwei falsche weniger, dafür zehn richtige weniger.
- **Suche am Ball nur hinten:** 484 / 8 / 47, bringt nichts.
- **Aufsprung an der Umkehr der Ballbahn im Bild:** entfernte keine zusätzliche Falschmeldung.
- **Ball beim Treffer in Bodennähe ist kein Volley:** Sparte zwei Falschmeldungen, kostete aber einen echten Volley.
- **Schmetterball als eigene Art:** acht Beispiele, Trefferzeit oft 0,5 bis 1,0 s daneben, hohe Rückhandvolleys und Aufschläge liegen ähnlich hoch. Braucht außerdem neue Anzeigen in Strang 3. Koordination einverstanden.
- **Nicht untersucht:** zweihändige Rückhand, Slice und Rückhand-Return getrennt; ob die Haltung zeigt, dass niemand ausholt.

## Prüfdaten und ihre Schwächen

Neu sind `sand_24min`, `halle_21min` und `hartplatz_7min_schlagart.json`, dazu Volleys in `sand_17min_schlagart.json`. In den drei neuen Dateien steht jeder Schlag, den 0.31.1 im Ballwechsel meldet, blind markiert und vor dem Messen committet.

- **Unscharfe Trennung im Hallen- und Hartplatzvideo:** Verlässt der Spieler kurz vor dem Treffer das Bild, zählte beim Markieren die Ausholbewegung. Genau die nutzt auch die neue Regel, diese Schläge prüfen sie also nicht unabhängig. Sie sind nicht einzeln gekennzeichnet.
- **Volleys** nur unter den gemeldeten Schlägen gesucht. Was der Kern gar nicht meldet, fehlt. Darum hatte die Koordination gebeten.
- **Volleys in Sand 17 min sind nicht blind:** angesehen nur die zehn Fälle nah am Netz ohne erkannten Aufsprung. Übersehene Volleys fielen dort nicht auf.
- `versatz_s` ist geschätzt.

## Neues Sandvideo: was schon gemessen ist

- **Gemessen, von der Koordination:** 0.31.1 mit 135 / 42 / 63 (vorn 88 / 20 / 13, hinten 47 / 22 / 50), 10 von 15 „keiner“ benannt, Volley 3 von 4 und 1 zu viel.
- **Nicht gemessen:** die neue Regel. Weder Kern noch Gelenknetz liefen in dieser Sitzung mit ihr auf diesem Video. Vom Kern gab es nur die blinde Ausgabe ohne Schlagart.
- **Bekannt ist trotzdem etwas:** Beim Markieren wurden alle 261 Schläge angesehen, darunter auch, bei welchen die Trefferzeit danebenliegt. Einzelne falsche Schläge der App sind nicht bekannt. Zum Wählen der Regel wurde das Video nicht benutzt.
- **Für den Schlusstest:** erst alles festlegen, dann einmal messen. Bis dahin auch die einzelnen falschen Schläge nicht ansehen.

## Rechenzeit

- **Umfang, Sand 17 min:** 382 Schläge angesehen statt 76, 1283 Netzläufe statt 346.
- **Lesen bremst, nicht das Netz.** Das Video hat nur alle 5,4 s ein Schlüsselbild. Mit der alten Sprungregel (ab 0,7 s Abstand springen) wären 54689 Bilder zu lesen, mehr als das Video hat; wird nur gesprungen, wenn ein Schlüsselbild dazwischenliegt, sind es 34356. Eigene Aufnahmen mit häufigen Schlüsselbildern sind viel günstiger. Simuliert aus den Schlüsselbildern.
- **Neu in `Haltungssuche`:** dieses klügere Springen, und das Netz läuft neben dem Lesen. `Dekoder` ist unverändert.
- **Ausschnitt** am PC 1,7 statt 6,5 ms bei 300 Pixeln Körperhöhe, 1,7 statt 2,7 ms bei 60 Pixeln. Mittlere Abweichung der Farben unter 0,001.
- **Am S23 geschätzt, nicht gemessen:** 1,5 bis 2,5 Minuten statt 46 bis 52 s bei diesem Video, mit den Änderungen vielleicht 1,5. Der Nutzer hat 1 bis 2 Minuten mehr freigegeben (26.12.2026).

## Nächste Schritte

1. **Alte Auswertungen ohne Video** (Auflage der Koordination, in 4379d20 **verletzt**): Die alte Zeile `haltung` wird beim Lesen übersprungen, und die Hände gehen verloren. Verlangt ist:
   - `haltung` und das JSON-Feld `haende` weiter lesen und schreiben, solange es keine Schulterdrehung gibt.
   - Ohne lesbares Video gilt genau die Regel von 0.31.1.
   - „Nicht angesehen“ und „niemand erkannt“ unterscheiden.
   - Test: Alte Messdaten ergeben dieselben Schlagarten wie 0.31.1 (NTRP 146 / 28 / 27, Sand 17 min 116 / 9 / 17).
   - Der Kern-Test `Schläge im Ballwechsel werden angesehen, und nur einmal` prüft heute das Gegenteil und muss mit.
2. **Ein Video auslassen:** Fenster, Schwelle und Volleyregel an den übrigen wählen, am ausgelassenen messen. Halle 5 und 9 min sind dasselbe Match und zählen als eins.
3. **App, je nur die genannten Stellen** (freigegeben, in einem eigenen Commit): `Ergebnis.kt` Speichern und Laden, neues Feld neben `haende`, `FORMAT` nicht anfassen; `Einblendung.kt` eine Zeile, die Entscheidung „unsicher“ kommt in den Kern zu `Schlagart`; `Statistikfenster.kt` ein Satz; `Geraetetest.kt` nur `haltung()`, mindestens so streng wie heute. Unsicher heißt: Drehung unter der Schwelle und nur vom Ball gestützt, nur aus den Händen, oder nur aus dem Ball ohne erkannte Haltung.
4. **`kernlauf/` auflösen:** `Messlauf.kt` der Koordination (Zweig `claude/relaxed-brown-79lf9d`, Commit 88b8830) tut fast dasselbe. Dort ergänzen, was `haltung.py` braucht: die Liste `blicke` und das Einlesen der gesehenen Drehungen.
5. Alle Kern- und Python-Tests, App bauen, Gerätetest, dann einmal der Schlusstest.
6. **Für `UEBERGABE.md` und `README.md`** (macht die Koordination): neue Regel, Tabelle oben, Rechenzeit. Alte Auswertungen brauchen keine neue Ballsuche, nur die Haltung wird einmal neu angesehen, wenn das Video da ist.

## Läufe wiederholen

Videos, Messdaten und Gewichte liegen im Release-Entwurf, Abruf siehe `UEBERGABE.md`, „Testdaten“. Datenordner außerhalb des Repos, sein Pfad steht in `BALLISTIC_DATEN`:

| Pfad im Datenordner | Inhalt | Nummer der Datei im Entwurf |
|---|---|---|
| `daten/paket/x/*.txt` | `Messdaten-Paket.zip`, entpackt | 945647462 |
| `daten/lk/v.mp4` | Sand 17 min | 943197055 |
| `daten/ntrp/v.mp4` | Halle NTRP 4.0 | 944412480 |
| `daten/d1/v.mp4` | Hartplatz 7 min | 942446026 |
| `daten/h5/v.mp4`, `daten/h9/v.mp4` | Halle 5 und 9 min | 926291474, 928264633 |
| `modell/gelenke.tflite` | Gelenknetz, Quelle und Prüfsumme in `android/app/build.gradle.kts` | – |
| `neu/`, `dev/`, `aus/`, `sdk/` | leer anlegen, für Ergebnisse | – |

```bash
pip install numpy opencv-python-headless ai-edge-litert scikit-learn pytest      # dazu ffmpeg
export BALLISTIC_DATEN=/pfad/zum/datenordner
cd python/tools/prototyp
(cd kernlauf && gradle installDist)
nohup bash studie_schlagart/kette.sh > $BALLISTIC_DATEN/neu/kette.txt &           # Tabelle oben; 5 bis 10 min auf 4 Kernen
OHNE=1 bash studie_schlagart/kette.sh                                            # nur neu entscheiden, unter 1 min
bash studie_schlagart/android_sdk.sh                                             # Android-SDK, danach ANDROID_HOME=$BALLISTIC_DATEN/sdk
```

`studie_schlagart/` sind die Skripte dieser Sitzung, wenig aufgeräumt:
- **Markieren:** `probe.py`, `bogen.py`, `lupe.py`, `flug.py`, `schreibe.py`. Blinde Ausgabe mit `lauf … --blind`; `probe.py` erwartet noch das Format aus `Lauf_0311.kt.txt`.
- **Studie zur Regel:** Eingang ist `dev/<Video>.json` aus `Lauf_0311.kt.txt`, das nur mit dem Kern von 7920173 übersetzt (statt `kernlauf/src/Lauf.kt` einsetzen und den Pfad zum Kern in `build.gradle.kts` auf einen Arbeitsbaum dieses Stands richten). Dann `alle_haltungen.sh`, `suche_am_ball.py` je Video, danach `fenster.py`, `fenster_regeln.py`, `wahl.py`, `kopf.py`, `offen.py`, `fehler.py`.
- **Volley:** `vregel.py`, `volley.py`.
- Vom Datenordner dieser Sitzung ist nichts erhalten, das Gelenknetz muss für die Studie neu laufen (grob 10 min).
