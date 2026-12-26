# Strang 1 (Tempo) – Übergabe vom 26.12.2026

Zweig `claude/performance`, ausgehend von 7920173 (App 0.31.1). Auftrag und Regeln: [PARALLEL.md](PARALLEL.md).

## Abschluss (26.12.2026)

**Strang 1 ist auf Wunsch des Nutzers beendet**, weil keine großen Fortschritte mehr zu erwarten sind.

- **0.34.0 (e367b5f) ist nicht ausgeliefert und wird nicht übernommen.** Die App rechnet weiter auf dem bisherigen Weg: jedes Fenster im ganzen Bild, Lücken wie bisher. Der Code von 0.34.0 steht nur auf diesem Zweig.
- **Warum:** 0.34.0 senkt die Netzzeit am neuen Sandvideo (24 min) geschätzt von 767 auf 485 s, die ganze Auswertung damit von 948 auf rund 670 s. Dort kippen aber 2 Gewinner aus dem Ball und 4 mit Spielstand, alle von richtig zu falsch. Aufschläge und Punkte bleiben gleich.
- **Bester verlustfreier Kandidat: `rand48beid`** (nicht eingebaut). Der kleine Ausschnitt gilt nur, wenn alle Bälle mindestens 48 Netzpunkte von seinem Rand liegen und der Ball davor und danach zu sehen war; sonst sieht das Netz alles an.

| Video | `rand48beid`, echt gerechnet | Netzzeit am S23, geschätzt |
|---|---|---|
| neues Sandvideo, 24 min | kein Aufschlag, Punkt oder Gewinner anders, Schlagarten gleich; 3 Schläge weg, 2 neu | 767 → 631 s (82 %), rund 14 % der Gesamtzeit |
| Halle 5 min | nicht gerechnet | 73 % |
| Hartplatz | nicht gerechnet | 68 % |
| Halle 9 min | nicht gerechnet | 76 % |
| Halle 21 min | nicht gerechnet | 90 % |
| Sand 17 min | nicht gerechnet | 80 % |

  Die Regel ist am neuen Sandvideo mitentstanden, ein ehrlicher Test ist das also nicht. Die geschätzten Zeiten der fünf anderen Videos stammen aus der genäherten Rechnung.
- **Was am S23 gemessen ist:** nur die Zeiten je Durchlauf (Messlauf unten), nie eine ganze Auswertung mit kleineren Bildern. Der Messlauf selbst („KI-Test starten“) ist in der ausgelieferten App.

**Wer hier weitermachen will, braucht:**
1. Die Netzausgaben, sie lagen nur im Container: `alle_fenster.py` für jedes Video neu rechnen, zusammen gut 2 Stunden (Anleitung unter „Läufe wiederholen“).
2. `REGEL=rand48beid streifenlauf.py <Video>` für die fünf übrigen Videos, dann `REGEL=rand48beid echt.py`, den Kern mit `Messlauf.kt` und `wechsel.py`. Genäherte Ergebnisse genügen nicht, sie waren zweimal zu gut.
3. Besteht die Regel, sie in `windows.py` und `Fensterwahl.kt` übernehmen (dort steht noch die Regel von 0.34.0) und `referenz.txt` neu erzeugen.
4. Ein neues Video als ehrlichen Test. Alle sechs vorhandenen sind Entwicklungsdaten.
5. Eine ganze Auswertung am S23 mit `bericht.txt`; erst sie zeigt die echte Ersparnis.

Nicht verfolgt: zwei Durchläufe überlappend rechnen. Am S23 im ganzen Bild 12,6 statt rund 14,2 ms je Durchlauf, gleicher Ball.

## Verlauf und Belege seit der Übernahme (26.12.2026)

„Neu“ meint hier 0.34.0.

- **Weg von 0.34.0:** erster Durchgang im Bildstreifen mit 192 Zeilen, wenn der Platz hineinpasst, sonst im ganzen Bild; in Lücken die alte Regel (Ball höchstens 0,33 s davor oder danach), gerechnet im kleinen Ausschnitt.
  Passen nicht alle Bälle aus der Nähe (nächster davor und danach, dazu 0,1 s ringsum) in den Ausschnitt, rechnet das Netz den ganzen Streifen.
  Die Abschnitte „Messwerte“, „Offene Punkte“ und „Nächste Schritte“ weiter unten beschreiben noch die verworfenen Regeln.
- **Messlauf am S23** (26.12.2026, App 0.33.0, kühl, ms je Durchlauf): ganzes Bild 14,6 am Anfang und 13,8 am Ende, 224 Zeilen 13,6, 192 Zeilen 12,0, kleiner Ausschnitt 3,0, beide im Wechsel 7,0. Gleicher Ball wie am PC jeweils 12 von 12.
  8 Bit: 192 Zeilen 4,7, Ausschnitt 1,8, aber nur 10 von 12 Bällen, deshalb nicht eingebaut. Zwei Durchläufe überlappend: ganzes Bild 12,6, Streifen und Ausschnitt 5,7; nicht eingebaut. Chip-Einstellungen bringen nichts.
  Die Zeit folgt also nicht der Fläche: Der Gewinn kommt aus dem Ausschnitt. Der Streifen mit 224 Zeilen ist deshalb wieder raus. Eine neue Bildgröße lädt beim ersten Mal 7,1 s (192 Zeilen) und 2,2 s (Ausschnitt).
- **Ergebnis gegen heute, echt gerechnet** (`streifenlauf.py`, `echt.py`; Entwicklungsdaten, am PC; Netzzeit mit den gemessenen Zeiten hochgerechnet):

| Video | Durchläufe heute → neu | davon klein | Netzzeit am S23, geschätzt | Aufschläge, Punkte, Gewinner, Schlagarten | Schläge, Aufsprünge |
|---|---|---|---|---|---|
| Halle 5 min | 5309 → 5297 | 2271 | 75 → 43 s | alle wie heute | alle wie heute |
| Hartplatz | 15184 → 15154 | 6601 | 216 → 122 s | alle wie heute | alle wie heute |
| Halle 9 min | 9189 → 9157 | 3400 | 130 → 79 s | alle wie heute | alle wie heute |
| Halle 21 min | 20867 → 20841 | 7093 | 296 → 217 s | alle wie heute | 4 von 486 Schlägen weg, 1 neu |
| Sand 17 min | 31331 → 31226 | 11817 | 445 → 311 s | alle wie heute | 3 von 469 Schlägen weg, 1 neu, 1 Aufsprung mehr |

  Mit dem Kern der Koordination ebenso: Hartplatz 35/7/64, Sand 116/9/17, vorher wie nachher.
  Gesamtzeit am S23, nur geschätzt: Sand 17 min 604 → etwa 470 s.
  Halle 21 min mit dem Kern der Koordination (f61a0d9) gegen die Schlagart-Wahrheit: 146 richtig / 28 falsch / 27 offen, vorher wie nachher, kein markierter Schlag fehlt; vermeintliche Schläge, bei denen niemand schlägt, werden 20 statt 23 benannt.
- **Ehrlicher Vergleich am neuen Sandvideo** (24 min, 50 Bilder/s; nicht zum Einstellen benutzt, Fensterwahl vorher festgelegt; Kern f61a0d9, ohne Angaben des Nutzers, mit `spieler.csv`):

| | heute (S23) | neu | heute, ganz am PC | neu, ganz am PC |
|---|---|---|---|---|
| bestätigte Aufschläge gefunden | 110/110 | 110/110 | 107 | 107 |
| Punkte gefunden, zu viel | 104/130, 4 | 104/130, 4 | 109, 3 | 109, 2 |
| Gewinner nur aus dem Ball | 60/104 | **58**/104 | 64/109 | **61**/109 |
| Gewinner mit Spielstand | 58/104 | **54**/104 | 63/109 | **56**/109 |
| davon als sicher gemeldet | 18/24 | 18/24 | 20/26 | 18/23 |
| Schlagart richtig / falsch / offen / nicht gefunden | 135/42/63/0 | 133/41/66/0 | 118/37/67/18 | 117/37/69/17 |

  Durchläufe 53985 → 53518, davon 24561 klein; Netzzeit am S23 geschätzt 767 → 485 s (63 %).
  - **Aufschläge und Punkte: gleich. Gewinner: in beiden Vergleichen etwas schlechter.** Vom Ball her kippen 2 Gewinner (Punkte 21 und 105), beide von richtig zu falsch, mit Spielstand 4. Als sicher gemeldet war keiner der vier.
  - Zur Einordnung: Dasselbe heutige Verfahren, nur am PC statt am S23 gerechnet, ändert 11 Gewinner aus dem Ball und 19 mit Spielstand. Die Änderung ist also kleiner als die übliche Schwankung, ein kleiner echter Verlust ist damit aber nicht ausgeschlossen.
  - Ursache: Im kleinen Ausschnitt findet das Netz nur, was dort liegt. Einen Fleck anderswo, der vorher noch nicht bekannt war, entdeckt es nicht mehr. Bei Punkt 105 fehlen so 7 Treffer unten im Bild.
  - Idee, nicht umgesetzt: Findet der Ausschnitt den fehlenden Ball nicht, dasselbe Fenster noch einmal ganz ansehen. Das kostet Zeit und müsste an den fünf Entwicklungsvideos eingestellt werden. Dieses Video taugt dafür nicht mehr als ehrlicher Test.
- **e367b5f (0.34.0) ist nicht ausgeliefert.** Entscheidung der Koordination: „Gleiche Qualität“ ist nicht belegt, weil alle gekippten Gewinner von richtig zu falsch gehen. Das neue Sandvideo zählt ab jetzt zu den Entwicklungsdaten; der ehrliche Abschluss braucht ein neues Video.
  Maßstab: Aufschläge, Punkte und sicher gemeldete Gewinner wie heute, bei den übrigen Gewinnern etwa gleich viele Wechsel in beide Richtungen.
- **Suche nach einer besseren Regel** (`varianten.py`, `wechsel.py`; abgebrochen, nichts eingebaut):
  - Findet der Ausschnitt nichts, noch einmal ganz ansehen: 88 bis 102 % der heutigen Netzzeit, spart also fast nichts, weil die meisten Lückenfenster ohnehin nichts finden.
  - Nur der Streifen, ohne Ausschnitt: 85 % bei drei Videos, sonst rund 100 %.
  - Ausschnitt nur, wenn der Ball davor und danach zu sehen war: 66 bis 88 %. Genähert kippt an sechs Videos kein Gewinner, **echt gerechnet** am neuen Sandvideo aber 1 aus dem Ball und 2 mit Spielstand, alle von richtig zu falsch.
  - Die Näherung (`genaehert.py`) ist also zu optimistisch: Auch im Ausschnitt selbst rechnet das Netz etwas anders als im ganzen Bild. Fassungen immer echt nachrechnen: `REGEL=<Name> streifenlauf.py <Video>`, dauert mit vorab gerechneten Fenstern nur Minuten.
  - **Ursache:** Nahe am Rand des Ausschnitts fehlt dem Netz die Umgebung (`rand.py`, neues Sandvideo): ab 48 Netzpunkten Abstand 14309 von 14312 Treffern wie im ganzen Bild, bei 32 bis 48 noch 97,6 %, bei 16 bis 32 nur gut 80 %. Die Regel von 0.34.0 lässt 20 zu.
  - **Kandidat `rand48beid`:** alle Bälle 48 Punkte vom Rand, und der Ball davor und danach zu sehen. Echt gerechnet am neuen Sandvideo kein Aufschlag, Punkt oder Gewinner anders, Schlagarten gleich, 3 Schläge weg und 2 neu; Netzzeit geschätzt 767 → 631 s. Nur der Abstand (`rand48`, 526 s) reicht nicht: 1 Gewinner aus dem Ball und 2 mit Spielstand von richtig zu falsch.
    Die übrigen fünf Videos und `rand48kurz` (einseitig nur bis 0,1 s nach dem letzten Ball) sind nicht zu Ende gerechnet.
- **Verworfen, weil dabei etwas verloren ging:**
  - *Stichprobe in Pausen (jedes 2. Fenster):* spart weitere 0 bis 12 Prozentpunkte (am meisten bei Halle 9 min, ungeschnitten), verliert in Halle 21 min den Punkt 32 und in Halle 5 min zwei Schläge.
  - *Ausschnitt immer um den nächstgelegenen Ball:* 3 Prozentpunkte weniger Fläche, verliert auf Sand den Aufschlag bei 8,4 s. Am Rand lag ein zweiter Ball, der Ausschnitt richtete sich nach ihm.
- **Schwankung ohne Änderung am Verfahren** (jedes Bild dreimal statt wie heute): Halle 21 min 6 Aufschläge weg, 4 neu, 54 Schläge anders; Sand 2 weg, 2 neu, 32 Schläge anders; Hartplatz 1 neu, 13 Schläge anders.
- **`Netzdatei` ist mit echten Modelldateien geprüft** (`netzdatei_pruefen.py`, 16 und 8 Bit, dazu eine Datei aus `quantize_wasb.py`): lädt in ONNX Runtime in allen Größen, Gewichte unverändert, gleicher Ball 44 von 44 (43 von 43), Original unangetastet.
- **Messlauf:** Eine gescheiterte Fassung bekommt eine Zeile mit dem Grund. Beendet ein Treiberfehler die App, geht es beim nächsten Start dahinter weiter (`Messreihe` im Kern, 4 Tests). Nach 4 min kommt nur noch die Kontrollmessung. Prüfsumme über die Dateien des Nutzers vorher und nachher.
- **Chip-Angaben belegt:** `qc_schema.py` aus dem Paket `executorch` 1.7.0 (Qualcomm-Teil): SM8550 = 43, Bauart V73, 8 MB.
- **Haltungsvarianten nicht im Messlauf:** Das Gelenknetz ist eine TFLite-Datei mit Kommazahlen. Für den KI-Chip bräuchte es eine neu gebaute und geeichte ONNX-Datei, dazu Dateien von Strang 2. Kommazahlen auf dem Chip bringen das S23 zum Absturz.
- **Gerätetest:** Der Lauf zu 8f52613 riss mitten in einem Foto ab (Verbindung zum Emulator), bevor er zu den beiden Prüfungen kam, die dann bei b027a16 scheiterten: „läuft im Hintergrund weiter“ und „Abgebrochene Auswertung geht dort weiter“.
  Ursache war die Fensterwahl, nicht der Test: Sie hielt bei 60 Bildern/s 55 Bilder zurück, nach einem Abbruch an Bild 44 ging es deshalb von vorn los. Jetzt sind es wieder so viele wie vor dem Umbau (30, bei 50 Bildern/s 26), damit ist auch der Speicherbedarf wieder der alte.
  An Halle 5 min und Hartplatz ändert das kein Ereignis (4709 → 4627 und 15100 → 15030 Fenster).

**Ab hier: Übergabe der Vorgängersitzung.** Sie beschreibt den Stand vor der Übernahme mit der verworfenen Lückenregel und Stichprobe; was dort „fertig“, „halb fertig“ oder „nächster Schritt“ heißt, ist überholt. Weiter gültig sind „Läufe wiederholen“ und „Umgebung“.

## Befund in Kürze

- Der KI-Chip bremst vor allem wegen der **Nachschau in Lücken** der Ballspur, nicht wegen der Pausen. Neues Sandvideo (24 min, `bericht.txt` aus 0.30.0): 53974 Durchläufe, einmal über alles wären rund 23600.
- Im 5-min-Video bringt nur etwa jeder achte Lücken-Durchlauf etwas für die Ballspur (276 von 2309).
- **Kleiner Ausschnitt für Lücken:** Ein Bildstück von 192 × 144 Netzpunkten um die erwartete Stelle liefert fast dasselbe wie das ganze Bild, bei 19 % der Fläche: im Ausschnitt 1075 von 1076 Treffern (5 min) und 5297 von 5333 (Hartplatz).
  Das gilt nur, wenn er auf Achterschritten liegt, weil das Netz dreimal halbiert. Ohne Raster waren es 895 von 1076.
- **Bildstreifen für den ersten Durchgang:** 192 oder 224 statt 288 Zeilen, Lage aus der Kamera berechnet. Darin liegen 99,3 bis 99,8 % der Ballspur.
- **8 Bit** ist besser als gedacht: 383 von 391 Treffern wie das Original (98 %, vier Videos). An Ereignissen (Aufschläge, Punkte) ist es **nicht** geprüft.

## Was damals fertig war

Geprüft am 26.12.2026 im Container: 108 Kern-Tests und 228 Python-Tests grün, `referenz.txt` neu erzeugt, `:app:assembleDebug` baut, `androidTest` übersetzt. Gerätetest (CI) nicht abgewartet, auf dem S23 nie gelaufen.

| Teil | Datei | Stand |
|---|---|---|
| Fensterwahl: Stichprobe in Pausen, Lücken nur bei bewegtem Ball, Ort des Ausschnitts | `python/ballistic/windows.py`, Kern `Fensterwahl.kt` | fertig, Python und Kotlin gleich (`fenster` in `referenz.txt`), **Regel verliert Punkte** |
| Bildstreifen aus der Kamera | `windows.strip`, `Streifen` in `Auswerter.kt` | fertig (`streifen` in `referenz.txt`) |
| Netz in mehreren Bildgrößen: `Ballnetz.fuer(breite, hoehe)` | `Auswerter.kt`, App `Modell.kt` | fertig, am Handy nie gelaufen |
| Modelldatei für andere Größen umschreiben, der Nutzer braucht **keine neue ZIP-Datei** | Kern `Netzdatei.kt` | Test mit nachgebautem Gerüst; mit der echten Datei und ONNX Runtime **nicht** geprüft |
| Fortsetzen nach Abbruch | `Zwischenstand.FASSUNG` 6 → 7 | fertig. Der Test verlangt wieder höchstens 25 Bilder Rückstand |
| Messlauf „KI-Test starten“ mit 13 Fassungen | App `ModelBench.kt` | baut, nie gelaufen |

**Messlauf:** heute (16 Bit, ganzes Bild), 224 und 192 Zeilen, kleiner Ausschnitt, dasselbe in 8 Bit, zwei Durchläufe überlappend (zwei Sitzungen), drei Einstellungen des Chips (`vtcm_mb` 8, `soc_model` 43 mit `htp_arch` 73, `rpc_control_latency` 100), am Ende noch einmal heute.
Je Fassung ms, Ladezeit, gleicher Ball wie am PC, Wärme. Geschätzt 5 min beim ersten Mal. Die 8-Bit-Zeilen nutzen die Datei, die der Nutzer schon hat. Dass 43 die Nummer des S23-Chips ist, stammt aus dem Gedächtnis, nicht aus einer Quelle.

## Was damals halb fertig war

- **`VideoActivity.fuehreAus`:** noch nicht geändert. `gemessen = Ballnetz { … }` verdeckt `fuer`, deshalb rechnet die App bisher weiter ganze Bilder; nur die Fensterwahl wirkt. Die Koordination hat erlaubt: Zeitmessung, Aufruf des `Auswerter` und Berichtszeile zum Netz, sonst nichts in der Datei. Im Bericht je Netzgröße Anzahl und ms (`Auswerter.fensterzahl`, `kleinzahl` gibt es schon).
- **Haltung im Messlauf:** Strang 2 will alle Schläge mit 3 Bildern ansehen (seine Schätzung für 17 min Sand: rund 1270 statt 350 Netzläufe, etwa 100 s). Gewünscht sind Varianten im selben Messlauf: Lesen und Netz nebeneinander, Haltungsnetz auf dem KI-Chip, 8 Bit. **Noch nichts davon begonnen.** `Haltungssuche`, `Gelenknetz` und `Messdaten.kt` gehören Strang 2.
- **Speicher:** Vorrat wieder wie vor dem Umbau, siehe oben. Neu dazu kommen nur zwei weitere Sitzungen des Netzes; am Gerät nicht geprüft.

## Messwerte

Alles **am PC gerechnet** und alles **Entwicklungsdaten**. Vorgehen: jedes Netzfenster einmal echt gerechnet (Original mit Kommazahlen, OpenVINO bf16), dann die Fensterwahl nachgespielt. In die Messdaten vom S23 kommt nur, was sich gegenüber dem heutigen Verfahren ändert; Bewegung, Spieler, Schnitte und Ton bleiben die vom S23.
Kontrolle: Das heutige Verfahren kommt am PC auf 5309 Durchläufe (S23: 5338) und auf 31331 (S23: 31561).

**Durchläufe, Ersparnis getrennt**

| Video | geschnitten? | heute | davon erster Durchgang | gespart in Lücken | gespart in Pausen | neu |
|---|---|---|---|---|---|---|
| Halle 5 min | ja | 5309 | 3000 | 856 (16 %) | 702 (13 %) | 3751 (−29 %) |
| Halle 9 min | nein | 9189 | 5735 | 1812 (20 %) | 2131 (23 %) | 5246 (−43 %) |
| Sand 17 min | ja | 31331 | 17618 | 2835 (9 %) | 353 (1 %) | 28143 (−10 %) |
| Halle 21 min | ja | 20867 | 12936 | 3215 (15 %) | 1258 (6 %) | 16394 (−21 %) |
| Hartplatz | ja | 15184 | 7842 | 1848 (12 %) | 170 (1 %) | 13166 (−13 %) |

**Ergebnis je Variante.** „Lücken“ = nur die neue Lückenregel, „neu“ = dazu die Stichprobe, „neu + klein“ = dazu Streifen und Ausschnitt. „einmal“ und „dreimal“ (jedes Bild ein- oder dreimal) zeigen, wie stark das Ergebnis ohnehin schwankt.
Gewinner nur aus dem Ball; Schlagart richtig / falsch / offen / Schlag nicht gefunden.

| Video | | heute | Lücken | neu | neu + klein | einmal | dreimal |
|---|---|---|---|---|---|---|---|
| Halle 5 min | Aufschläge | 27/27 | 27/27 | 27/27 | 27/27 | 26/27 | 27/27 |
| | Punkte, Gewinner | 17/17, 15 | 17, 15 | 17, 15 | 17, 15 | 17, 14 | 17, 15 |
| | Schlagart | 25/1/21/0 | 25/1/21/0 | 25/1/20/**1** | 25/1/20/**1** | 26/0/20/1 | 26/1/20/0 |
| Halle 9 min | Aufschläge | 20/21, 1 falsch | gleich | gleich | gleich | gleich | gleich |
| | Gewinner | 14 | **13** | **13** | **13** | 11 | 14 |
| | Schlagart | 34/1/7/0 | 34/1/7/0 | 34/1/7/0 | 34/1/7/0 | 28/2/8/4 | 34/0/7/1 |
| Sand 17 min | Punkte, zu viel | 86/86, 1 | **85**, 0 | **85**, 0 | **85**, 0 | 86, 0 | 86, 1 |
| | Gewinner | 73 | 73 | 73 | 73 | 69 | 74 |
| | Schlagart | 116/9/17/1 | 114/9/19/1 | 114/9/19/1 | 114/9/19/1 | 108/7/22/6 | 115/8/17/3 |
| Halle 21 min | Punkte, zu viel | 103/105, 1 | **99**, 4 | **99**, 4 | **99**, 4 | 99, 4 | 102, 2 |
| | Gewinner | 75 | **68** | **69** | **69** | 64 | 72 |
| Hartplatz (nur gegen heute, keine Wahrheit benutzt) | Aufschläge, Punkte | 47, 36 | gleich | gleich | gleich | 46, 33 gleich | 47, 36 gleich |

- „Neu + klein“ ist bei Halle 5 min und Hartplatz mit echt gerechneten Ausschnitten gemessen. Der Streifen ist überall **genähert** (Treffer außerhalb weggelassen, nicht neu gerechnet), der Ausschnitt bei den drei anderen Videos ebenso (dort Treffer des ganzen Bildes).
- Auf Halle 9 min zählt mein Abgleich 15 von 17 Punkten, weil er über die Zeit des ersten Aufschlags zuordnet; das ist bei allen Varianten gleich.
- **8 Bit:** 383 von 391 Treffern an rund 190 Fenstern (Halle 5 min 59/60, Hartplatz 106/106, Sand 114/118, Halle 21 min 104/107), Bau mit 24 Eichfenstern aus denselben vier Videos. In einer kleineren Stichprobe (32 Fenster) 88 von 94, 16 Bit 93 von 94. Das sind neu gebaute Dateien, nicht die auf dem Handy des Nutzers.
- **Nicht gemessen:** ganzes Match (74 min), neues Sandvideo (24 min), Schlagarten auf Hartplatz und Halle 21 min (Wahrheit auf `claude/schlagarten`, nur lesen).

## Damals offene Punkte (überholt)

1. **Der Schlag in Halle 5 min:** Bild 3699 (123,3 s, hinten). Er geht nicht verloren, sondern rutscht auf 123,7 s, und der Aufsprung bei 124,3 s fehlt. Schuld ist die Stichprobe, nicht die Lückenregel: Mit jedem 2. statt jedem 3. Fenster (`every` 2) ist er da. Zu prüfen: `every` 2, oder größerer `AROUND_S`.
2. **Der Punkt auf Sand:** Aufschlag bei 8,35 s, hinten. Er fehlt schon allein mit der neuen Lückenregel. „Einmal“ und „dreimal“ finden ihn, er hängt also an einzelnen Treffern.
3. **Halle 21 min:** Es fehlen zusätzlich die Punkte 32, 84, 85 und 87, ebenfalls schon durch die Lückenregel. Auch „dreimal“ verliert einen Punkt, ein Teil ist also Schwankung.

## Damals nächste Schritte (überholt)

1. **Alte Lückenregel behalten, aber im kleinen Ausschnitt rechnen.** So geht kaum ein Treffer verloren, und die Fläche sinkt fast genauso. Gerechnet, nicht gemessen (erster Durchgang im Streifen, alle heutigen Lücken zu 19 %): Halle 5 min 46 %, 9 min 49 %, Sand 52 %, Halle 21 min 55 %, Hartplatz 44 % der heutigen Netzfläche.
   Mit der neuen Regel wären es 35, 30, 50, 49 und 41 %, der Rest an Ersparnis ist den Verlust an Punkten nicht wert. `_where` muss dann auch Lücken abdecken, bei denen der letzte Ball bis 0,33 s her ist.
2. Danach die Stichprobe mit `every` 2 dazunehmen; sie hilft vor allem bei ungeschnittenen Videos.
3. Streifen und Ausschnitt an allen Videos echt rechnen (`streifenlauf.py`, noch nie gelaufen), dann erst das neue Sandvideo zum Vergleich: Alle 110 bestätigten Aufschläge müssen bleiben. Dafür `Messlauf.kt` und `eval_app.py` der Koordination nehmen (`claude/relaxed-brown-79lf9d`, 88b8830).
4. `Netzdatei` mit einer echten Modelldatei prüfen: umschreiben, in ONNX Runtime laden, mit dem Ausschnitt des ganzen Bildes vergleichen.
5. `fuehreAus` anpassen, Haltungsvarianten in den Messlauf, dann APK aus der CI an die Koordination.
6. 8 Bit erst an Ereignissen prüfen, wenn der Messlauf zeigt, dass die Zeit noch gebraucht wird. Sobald das Netz unter etwa 5 ms je Bild kostet, bremst die Bewegungserkennung (4,9 ms je Bild im neuen Sandvideo).

## Verworfen

- **Glatte kurze Lücken auslassen** (Ball fliegt ohne Knick weiter): spart 4 bis 5 %, verschiebt auf dem Hartplatz aber 13 statt 6 Schläge.
- **Jedes Bild ohne Ball nur einmal nachsehen** (`TRIES` 1): 5 bis 6 % weniger Durchläufe, dafür auf dem Hartplatz ein Punkt an falscher Stelle und 17 statt 6 verschobene Schläge.
- **Lückenfenster auslassen, wo die Bewegungserkennung schon einen Fleck auf der Bahn hat:** nur noch 37 % statt 63 % des Gewinns der Lücken (5 min).
- **Nur einmal über alles:** verliert Aufschläge, Punkte und Gewinner (Tabelle).
- **8 Bit mit Perzentil-Eichung:** braucht über 9 GB Speicher, abgebrochen. Letzte Schicht in Kommazahlen statt 8 Bit: kein Gewinn (382 statt 383).

## Läufe wiederholen

Skripte in `python/tools/prototyp/tempo/` (Forschungsstand, knapp geschrieben). Die Netzausgaben lagen nur im alten Container und sind weg; alles neu zu rechnen dauert mit vier Kernen rund 1¾ Stunden.

```bash
pip install opencv-python-headless scipy onnx openvino && opt_in_out --opt_out   # OpenVINO meldet sonst Nutzungsdaten
export BALLISTIC_DATEN=/home/user/daten   # Ordner: videos, paket, modelle, fenster, var, basis
```
- `paket/`: Inhalt von `Messdaten-Paket.zip`. `modelle/wasb.onnx`: `load_legacy_pt.py` und `build_onnx_wasb.py`, siehe [README](../python/tools/prototyp/README.md).
- `videos/<Name>.mp4` aus dem Release-Entwurf, Nummern der Dateien: `halle_5min` 926291474, `halle_9min` 928264633, `hartplatz` 942446026, `sand_17min` 943197055, `halle_21min` 944412480, `sand_neu` (neues Sandvideo, 24 min) 945513001. Dessen Messdaten liegen als eigene ZIP im Entwurf (945687706) und kommen nach `paket/sand_neu.txt`.

| Schritt | Befehl |
|---|---|
| Verkleinern in C übersetzen | `gcc -O3 -march=native -shared -fPIC -o $BALLISTIC_DATEN/ein.so ein.c -lm` |
| jedes Fenster rechnen, rund 45 ms je Bild | `alle_fenster.py $BALLISTIC_DATEN/videos/hartplatz.mp4 $BALLISTIC_DATEN/fenster/hartplatz.pkl 1920 1080 59.9409924308706` |
| Fensterwahl nachspielen, Messdaten je Variante schreiben | `strom.py <Name>` (Varianten in `VAR`) |
| Fensterwahl von heute mit Streifen und Ausschnitt nachspielen, genähert, Sekunden | `genaehert.py <Name>` |
| ganzer neuer Ablauf, echt gerechnet, rund 30 ms je Bild; danach in Messdaten schreiben | `streifenlauf.py <Name>`, `echt.py <Name>` |
| kleine Ausschnitte echt rechnen | `klein.py <Name> 192 144` |
| Kern über Messdaten | `kernlauf.sh <Dateien>`; für den Vergleich vorher einmal über `basis/<Name>.txt` (Verweise auf `paket/`) |
| Tabelle | `zeige.py '*' <Name>` |
| 8-Bit-Fassungen | `proben.py`, `baue.py`, `acht.py` |

Bildrate immer so übergeben, wie sie in der Zeile `video` der Messdaten steht. `streifenlauf.py` rechnet den ganzen neuen Ablauf Bild für Bild und braucht keine vorab gerechneten Fenster.

**Umgebung:** `onnxruntime.ai` ist gesperrt. Die Optionen des Chips stehen in `libonnxruntime.so` aus dem AAR 1.22.0 (`strings`). OpenVINO rechnet die 8-Bit-Fassung richtig, die 16-Bit-Fassung **falsch**; dafür ONNX Runtime nehmen.

## Falls 0.34.0 doch einmal zusammengeführt wird

- `Zwischenstand.FASSUNG` ist 7: Halb fertige Auswertungen älterer Fassungen lassen sich nicht fortsetzen. `Ergebnis.FORMAT` muss nicht steigen, gespeicherte Auswertungen bleiben gültig.
- „Gründlich“ rechnet weiter jedes Bild dreimal und ganz.
