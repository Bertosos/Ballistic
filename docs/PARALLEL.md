# Drei Arbeitsstränge gleichzeitig – Stand 26.12.2026 (ab App 0.31.1)

**Alle vier Stränge sind beendet** (26.12.2026, Wunsch des Nutzers), ihre Sitzungen archiviert. Strang 2 und 3 sind im Hauptbranch, Strang 4 kommt mit v0.35.0, Strang 1 ist nicht übernommen. Neue Arbeit wieder in einem Chat; diese Datei bleibt für Messwerte und Wiedereinstieg.

Auftrag des Nutzers: Auswertung am S23 schneller machen, Vorhand/Rückhand/Volley besser erkennen, Oberfläche modern und dunkel. Alles Übrige steht in [UEBERGABE.md](UEBERGABE.md).

## Aufbau

- **Ein Chat koordiniert**, nur dort spricht der Nutzer. Er programmiert möglichst nicht selbst, sondern verteilt, prüft, führt zusammen, baut die APK und berichtet auf Deutsch.
- **Drei Sitzungen arbeiten**, jede auf eigener Cloud-Maschine und eigenem Zweig, alle vom Hauptbranch aus. Eigene Maschinen, weil Bauen, Tests und Videoauswertung vier Kerne füllen und Zeitmessungen nebeneinander wertlos wären.

| Strang | Zweig | gehört ihm |
|---|---|---|
| 1 Tempo | `claude/performance` | Kern: `Auswerter`, `Bild`, `Kamerabewegung`, `Verknuepfung`, `Nativ`, `Zwischenstand`, `pixel.c`; App: `Modell`, `ModelBench`, `Dekoder`, `Arbeitsdienst`, `Bremsen` |
| 2 Schlagarten | `claude/schlagarten` | `strokes.py`, `schlagart.py`, `studie_pose.py`, Kern: `Schlagart`, `Haltung`; App: `Haltungssuche`, `Gelenknetz`; Prüfdaten zur Schlagart |
| 3 Oberfläche | `claude/oberflaeche` | alle Fenster und Zeichner der Kamera-App, `Bausteine`, Themen, `Geraetetest` (Knöpfe und Fotos) |

**Regeln für alle drei**
- Nur auf den eigenen Zweig pushen. Kein Pull Request, kein Merge.
- Nicht anfassen, das macht nur die Koordination: `versionCode`, `versionName`, `FORMAT` in `Ergebnis.kt`, `UEBERGABE.md`, `README.md`. Stattdessen steht im Abschlussbericht, was dort hineingehört und ob alte Auswertungen neu gerechnet werden müssen.
- Braucht ein Strang eine Datei eines anderen, fragt er vorher bei der Koordination.
- `referenz.txt` wird erzeugt, nicht von Hand zusammengeführt: nach jedem Merge `python tools/kern_referenz.py`.
- Bericht an die Koordination nach jedem Meilenstein: was fertig ist, Zahlen vorher/nachher, was offen ist, welche Entscheidung der Nutzer treffen muss. Fragen an den Nutzer laufen nur über die Koordination.

**Zusammenführen:** Strang für Strang, nie alle auf einmal. Der Zweig holt zuerst den Hauptbranch, dann alle Tests, dann Gerätetest, dann APK an den Nutzer. Auf den Hauptbranch erst nach seinem Ja. Nach jedem Merge holen sich die anderen Zweige den neuen Stand.

## Strang 1: Auswertung am S23 schneller, Ergebnis gleich gut

**Beendet am 26.12.2026 auf Wunsch des Nutzers, nichts davon übernommen.** Die Auswertung rechnet wie in v0.31.1, nur der KI-Test ist in der App. **`claude/performance` nicht mergen:** Dort steht 0.34.0 (nie ausgeliefert), das am neuen Sandvideo 4 von 104 Gewinnern verlor.
Der beste Weg ohne Verlust sparte dort geschätzt nur 14 % der Gesamtzeit und ist an keinem anderen Video gerechnet. Messwerte und Wiedereinstieg: `docs/strang_1.md` auf `claude/performance`. Das neue Sandvideo ist als ehrlicher Test verbraucht. Der ursprüngliche Auftrag:

- **Heute:** 1057 s Video in 604 s, 87 Bilder/s (v0.24.1, 1080p50). Davon KI-Chip 448 s (31561 Durchläufe zu 14,2 ms), Körperhaltung 46 s, Ton 22 s. Neuester Wert (0.30.0, Sandvideo, 1080p50): 1415 s Video in 948 s, 75 Bilder/s; KI-Chip 53974 Durchläufe zu 14,4 ms, also 777 s; Körperhaltung 52 s, Ton 15,5 s; Wärme „mäßig“ 41 % und „stark“ 10 % der Zeit, höchstens 44 °C. Bremse ist also der KI-Chip, nicht der Prozessor.
- **Zuerst prüfen:** weniger Durchläufe, wo sich zwischen den Punkten niemand bewegt; Netz mit 8 statt 16 Bit oder kleinerem Ausschnitt; Durchläufe überlappend an den Chip geben.
- **Maßstab:** Aufschläge, Punkte, Gewinner und Schlagarten an allen Prüfdaten nicht schlechter. Kein Aufschlag darf verloren gehen.
- **Am Handy messen kann nur der Nutzer.** Deshalb die Varianten in einen kurzen Messlauf in der App packen (wie `ModelBench`), damit ein Durchgang von wenigen Minuten alle vergleicht.
- Schon verworfen: Ton als Zeitsparer (`UEBERGABE.md`, offener Punkt 11).

## Strang 2: Vorhand, Rückhand, Volley

- **Heute:** Sand 143 Schläge: 124 richtig, 8 falsch, 11 offen. Halle 89 Schläge: ohne Körperhaltung 60 / 3 / 26. Volley 10 von 11, eine Falschmeldung, aber an den Lerndaten gemessen.
- **Zuerst ehrlich messen:** Im Hallenvideo NTRP 4.0 und im Hartplatzvideo sind Schlagarten noch nicht markiert. Erst an Bildern markieren, ohne das Ergebnis der App zu kennen, dann die heutige Fassung messen, dann verbessern. Ein Video bleibt bis zum Schluss unberührt.
- **Ideen:** Haltung für alle Schläge und bei Widerspruch „offen“ (Sand 120 / 4 / 19, kostet aber Zeit am S23, mit Strang 1 abstimmen); Schmetterball als eigene Art, er zählt heute als Vorhand oder Rückhand; Volley auch, wenn der Aufsprung eines kurzen Balls übersehen wurde.
- **Maßstab:** weniger falsche, nicht nur weniger offene. Beide Zahlen immer zusammen nennen.

## Strang 3: Moderne, dunkle Oberfläche

- **Schritt A, nur Entwürfe:** drei deutlich verschiedene Vorschläge, dunkel. Je Vorschlag Bilder **aller** Menüs in Handygröße: Start, Aufnahme, Einpassen, Auswerten, Player mit Tafel und Minikarte, Knappe Bälle, Punkteliste mit Dialogen, Wer ist wer, Statistik mit Karten, Export mit Vorschau und Highlights, Bericht. Die Entwürfe dürfen HTML sein und werden mit Chromium fotografiert; dazu schreiben, dass es Entwürfe sind.
- **Vorlage:** die Fotos des letzten Gerätetests. Sie stehen im Log des Jobs „geraetetest“ als Zeilen `FOTO foto_<name>.jpg <base64>`.
- **Dann wartet Strang 3 auf die Wahl des Nutzers.** Mischen ist erlaubt („Farben von A, Player von B“).
- **Schritt B, umsetzen:** zuerst Farben, Schrift und Bausteine an einer Stelle, dann Fenster für Fenster. Keine Funktion darf wegfallen, der Gerätetest läuft weiter alles durch.
- Auf dem Platz in der Sonne muss alles lesbar bleiben: hoher Kontrast, große Tippflächen. Vorhand, Rückhand, IN und OUT nie nur über die Farbe unterscheiden. Keine fremden Marken nachbauen. In Bildern und Tests nur erfundene Namen.

## Strang 4: Punkte und Gewinner

Vom Nutzer am 26.12.2026 beschlossen und am selben Tag gestartet, ab dem Hauptbranch mit 0.33.1. Zweig: `claude/punkte`. Regeln, Modell und Aufwand wie bei den anderen.

- **Gehört ihm:** `serves.py`, `points.py`, `players.py`, `sound.py`; Kern `Aufschlaege`, `Gewinner`, `Spielstand`, `Punktetafel`, `Kleidung`, `Schlagton`; Prüfdaten zu Punkten und Aufschlägen.
- **Heute** (0.31.1, neues Sandvideo, ehrlicher Test): Punkte 104 von 130, 4 zu viel; Aufschläge 110 von 131, 10 Fehlalarme; Gewinner nur aus dem Ball 60 von 104, „deutlich“ 30 von 46.
- **Zuerst prüfen:** (a) Sechs Punkte sind über einen Schnitt hinweg mit dem nächsten zusammengezogen, obwohl beide Aufschläge erkannt sind. (b) Bei 20 Punkten fehlt der Aufschlag, meist nach einem Schnitt. (c) Fehlalarme, bei denen der Rückschläger oder ein Schlag im Ballwechsel als Aufschlag gilt. (d) Warum „deutliche“ Gewinner so oft falsch sind: Lieber unsicher melden als falsch.
- **Maßstab:** an keinem der sieben Videos weniger Punkte oder richtige Gewinner als vorher; gemessen mit `Messlauf` und `eval_app.py`.
- **Ehrlicher Test:** Das neue Sandvideo ist für Punkte und Gewinner verbraucht, sobald dieser Strang daran lernt. Für die Schlussmessung braucht es ein weiteres Video mit eingeblendeter Punktetafel samt Messdaten vom S23.

## Entscheidungen des Nutzers (26.12.2026)

- **Oberfläche:** Entwurf A „Schaltpult“, ohne die großen Namensflächen aus B. Tempo und Minikarte im Bild bleiben so groß wie heute, ebenso der Spielstand (so gab es die Koordination weiter). Der Matchbogen kommt vorerst nicht.
- **Schlagarten:** Die bessere Erkennung ist 1 bis 2 Minuten mehr Rechenzeit je 17 Minuten Video wert.
- **Aufwand:** alle Stränge laufen mit „high“, auch Strang 4. Der Aufwand lässt sich nur beim Anlegen einer Sitzung festlegen, deshalb haben am 26.12.2026 neue Sitzungen übernommen. Ihr Stand steht auf den Zweigen in `docs/strang_1.md`, `strang_2.md` und `strang_3.md`; beim Zusammenführen kommt das Wichtige nach `UEBERGABE.md`.

## Daten

- Videos und Gewichte: Release-Entwurf „Testvideo“, Abruf siehe `UEBERGABE.md`, „Testdaten“.
- Liegt dort `Messdaten-Paket.zip`, enthält es die fertigen Messdaten aller sechs Videos (5 min, 9 min, ganzes Match, Sand 17 min, NTRP 4.0, Hartplatz). Ohne das Paket muss das Ballnetz in der Cloud neu laufen, rund 0,15 s je Bild, also Stunden.
- **Das neue Sandvideo ist da** (AmateurTennis.tv Open, seit dem 26.12.2026 im Entwurf, dazu die Messdaten als ZIP): 23,6 min, 50 Bilder/s, geschnitten, mit eingeblendeter Punktetafel, 130 gespielte Punkte (die App meldet 108), ausgewertet mit 0.30.0. Ausgangswerte von 0.31.1: `UEBERGABE.md`, „Ehrlicher Test von v0.31.1“.
  - Es ist der **ehrliche Test**: zuerst Aufschläge, Punkte, Gewinner und Schlagarten mit der unveränderten Fassung 0.31.1 messen und aufschreiben, erst danach daran lernen. Die Erkennung ist dieselbe wie in 0.31.0. Bisher ist daran nur geprüft, wer vorn steht (`UEBERGABE.md`, v0.31.1).
  - Strang 2 markiert die Schlagarten darin, ohne das Ergebnis der App zu kennen. Strang 1 nimmt den Bericht daraus als Ausgangswert.
  - Beim Start trotzdem im Entwurf nachsehen: Vielleicht liegen inzwischen neuere Messdaten dort, mit bestätigten Gewinnern.
- Das Repo ist öffentlich: keine Videos, Messdaten, Gewichte oder echten Namen einchecken.
