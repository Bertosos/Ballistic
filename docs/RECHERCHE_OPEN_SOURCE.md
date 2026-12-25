# Recherche: Open-Source-Projekte als Grundstein (Stand 19.12.2026)

Frage: Gibt es Open-Source-Projekte, auf denen Ballistic aufbauen kann – vor allem für
**Ballerkennung**, **Linienerkennung** und **Geschwindigkeit**?

**Neuer Stand vom 24.12.2026 mit eigenen Messungen: [Nachtrag am Ende](#nachtrag-24122026-tennistracker-zacks-court-und-weitere).** Dort steht auch, was sich an der
Kurzantwort geändert hat: Für das iPhone gibt es inzwischen eine offene App mit demselben Ziel.

Kurzantwort: **Eine fertige Handy-App, die wir übernehmen könnten, gibt es nicht.** Alle Projekte
sind Desktop-/Python-Pipelines, die meisten für TV-Bilder. Unser Kern (3D-Bahn-Fit mit Luftwiderstand
und Magnus, Zählung, Statistik) ist auf Augenhöhe. Es gibt aber **einige Bausteine und Ideen, die
sich lohnen** – vor allem bessere, sauber lizenzierte Ballmodelle und Antworten auf genau die
Probleme, die wir mit den Fremdvideos hatten (hintere Platzhälfte, Schlag vs. Aufsprung).

Lizenzen und Aktivität wurden direkt an den Repos geprüft (LICENSE-Datei, letzter Commit erreichbar).
„Keine Lizenz“ heißt rechtlich: alle Rechte beim Autor – Ideen nachbauen ja, Code kopieren nein.

## 1. Ballerkennung

| Projekt | Lizenz | Was es bringt | Bewertung für uns |
|---|---|---|---|
| [nttcom/WASB-SBDT](https://github.com/nttcom/WASB-SBDT) (BMVC 2023) | **MIT** | Stärkster offener Ballerkenner im Vergleich über 5 Sportarten, eigene **Tennis-Gewichte**; enthält auch nachgebaute TrackNetV2/MonoTrack zum fairen Vergleich. Tennis: F1 ≈ 95,6 laut Benchmark-Liste. | **Top-Kandidat** als Ersatz/Ergänzung zu unserem TrackNet. Gewichte liegen auf Google Drive. |
| [TrackNetV4/TrackNetV4](https://github.com/TrackNetV4/TrackNetV4) (ICASSP 2025) | **MIT** | TrackNet + „Motion Attention“ (Bewegungskarten aus Bilddifferenzen) → besser bei kleinen, schnellen Bällen. Tennis-Gewichte vorhanden. **TensorFlow/Keras** → einfache Umwandlung nach TFLite/LiteRT fürs Handy. | Zweiter Kandidat, besonders wegen Android-Weg. |
| [OrcustD/RacketVision](https://github.com/OrcustD/RacketVision) (2025) | **MIT** | TrackNetV3 auf **Tennis** trainiert, dazu **Schlägerhaltung** (Racket-Pose) und Bahnvorhersage. Daten + Gewichte auf Hugging Face. | Interessant für Schlag-Erkennung und Vorhand/Rückhand. |
| [qaz812345/TrackNetV3](https://github.com/qaz812345/TrackNetV3) | MIT | Hintergrund-Median als Zusatzeingang, Bahn-Reparatur bei Verdeckung. **Nur Badminton-Gewichte.** | Idee (Hintergrundbild + Lückenfüllung) übernehmen, Modell nicht. |
| TrackNetV5 ([Paper 2512.02789](https://arxiv.org/abs/2512.02789)) | – | F1 0,986 auf TrackNetV2-Daten. | **Kein Code veröffentlicht** gefunden. Beobachten. |
| [yastrebksv/TrackNet](https://github.com/yastrebksv/TrackNet) | **keine** | Das Modell, das wir gerade im Prototyp nutzen (`model_best.pt`). | Für private Tests ok – **vor einer Veröffentlichung der App ersetzen** (WASB/TrackNetV4 oder eigenes Training). |

**Handy (on-device):** Kein reifes Open-Source-Android-Projekt gefunden. Ein offener PR in
`KR1901/tennis-video-intelligence` wandelt TrackNet nach ONNX – genau das haben wir schon.
Wichtigster Messwert dazu kommt aus Teniq-1 (unten): eine verkleinerte TrackNet-Variante läuft
auf dem Apple-Neural-Engine mit **4,6 ms für 3 Bilder** bei kaum schlechterer Trefferquote
(F1 0,69 statt 0,73). Das ist ein guter Hinweis, dass „TrackNet-Lite“ auch auf der S23-NPU
zwischen den Punkten locker reicht.

## 2. Linien-/Platzerkennung

| Projekt | Lizenz | Was es bringt | Bewertung |
|---|---|---|---|
| [Gary-Lin08/Teniq-1](https://github.com/Gary-Lin08/Teniq-1) | **Apache-2.0** | Geometrischer Platz-Fitter ohne KI + optionales Keypoint-Modell; 228/228 Clips kalibriert, Median **2,15 px**. Funktioniert auch mit Handy-/Stativ-Bildern. | Unser klassischer Fitter liegt mit 2–5 px schon nah dran. Code darf übernommen werden. |
| [yastrebksv/TennisCourtDetector](https://github.com/yastrebksv/TennisCourtDetector) | keine | 14 Platzpunkte per Heatmap-Netz + Nachschärfen über Linienschnitt + Homographie; Median 1,83 px. | Nur TV-Perspektive, keine Lizenz → nicht nötig. |
| [gchlebus/tennis-court-detection](https://github.com/gchlebus/tennis-court-detection) | BSD-3 | Klassische Linienerkennung (C++). | Referenz, falls unser Fitter bei eigenen Videos hakt. |

**Fazit Linien:** Hier brauchen wir nichts Neues. Zwei Ideen lohnen sich:
- Bei fester Kamera den Platz nur alle ~10 Bilder suchen und den **Median** nehmen (CourtSight:
  entfernt ~37 cm Zittern pro Bild).
- **Netzoberkante** als zusätzliche 3D-Punkte in die Kalibrierung aufnehmen (xingcw) – liefert
  Höheninformation, die eine reine Bodenhomographie nicht hat.

## 3. Geschwindigkeit, Aufsprung, In/Out – komplette Pipelines

| Projekt | Lizenz | Ähnlichkeit zu Ballistic | Was wir lernen können |
|---|---|---|---|
| [Gary-Lin08/Teniq-1](https://github.com/Gary-Lin08/Teniq-1) | **Apache-2.0** | Sehr hoch: Platz, Ball, Spieler, Schlag/Aufsprung, 3D-Flug-Fit mit Schwerkraft + Luftwiderstand, Linienentscheid, Tempo mit Fehlerbereich, Vorhand/Rückhand über Pose. | **Bester Code-Spender.** Prinzip „lieber Wert zurückhalten als raten“ (nur 3 von 12 Schlägen auf Amateurvideos bekamen ein Tempo). Ereignis-Netz (Schlag/Aufsprung aus der Ballspur), RANSAC-Zuordnung von Flugbögen, Trainingsanleitung für eigene Modelle. **Gewichte noch nicht veröffentlicht** (Lizenzfrage des TrackNet-Datensatzes). |
| [xingcw/tennis-tracking](https://github.com/xingcw/tennis-tracking) | keine | **Fast unser Aufbau:** ein Handy hinter der eigenen Grundlinie, Stativ, 240 fps, 3D-Fit (Schwerkraft als Maßstab, Luftwiderstand, Magnus, RK4), Kalman-Tracking. Bisher nur synthetisch getestet. | Ideen (nachbauen, nicht kopieren): **Bilddifferenz mit langem Abstand (12 Bilder)** – findet Bälle, die auf die Kamera zufliegen und sich pro Bild < 1 px bewegen; **Schlaggeräusch** im Ton für den genauen Treffzeitpunkt (mit Schall-Laufzeit korrigiert) und um verdeckte Schläge zu finden; Zeitstempel je Bild aus dem Video statt fester fps. |
| [GuillemEsteve38/CourtSight](https://github.com/GuillemEsteve38/CourtSight) | keine | Feste Kamera, Ball + Aufsprung, In/Out mit Sicherheit, Tempo mit Fehlerband, Zählung mit Bestätigung durch den Menschen. | Erklärt genau unser Problem mit der hinteren Hälfte: dort entsprechen **13 px = 5,5 m** → Fehler über die **Jacobi-Matrix der Homographie** je Punkt abschätzen und als Unsicherheit ausweisen. Aufsprung-Erkennung per CatBoost auf der Ballspur. |
| [ArtLabss/tennis-tracking](https://github.com/ArtLabss/tennis-tracking) | Unlicense (gemeinfrei) | Bekanntester Klassiker (~730 Sterne), TV-Perspektive. | Veraltet; nichts, was wir nicht schon besser haben. |
| [Usmankalera-dev/tennis-analyzer](https://github.com/Usmankalera-dev/tennis-analyzer), [abdullahtarek/tennis_analysis](https://github.com/abdullahtarek/tennis_analysis) | MIT bzw. keine | Lern-/Demo-Pipelines (YOLO + TrackNet + Platzpunkte). | Kein Mehrwert. |

## 4. Testdaten und Schlagart

- [David-dsv/tennis-bounce-hit-benchmark](https://github.com/David-dsv/tennis-bounce-hit-benchmark)
  (CC-BY-4.0/MIT): bildgenau markierte Aufsprünge und Schläge aus einer Kamera → zum **Messen unserer
  Aufsprung/Schlag-Erkennung**, solange eigene Videos fehlen.
- RacketVision-Datensatz (Tennis-Videos mit Ball- und Schlägermarkierung) – Hugging Face.
- Vorhand/Rückhand mit MediaPipe: mehrere Arbeiten (z. B. MediaPipe + kleiner Transformer/LSTM),
  aber **kein bestätigter offener Code**. Teniq-1 macht es regelbasiert über Pose (10/13 richtig,
  0 falsch, 3 zurückgehalten) – das ist die beste offene Vorlage.

## 5. Empfehlung

1. **Basis behalten.** Kein Projekt ersetzt unsere Architektur (Handy, 120 fps, Auswertung zwischen
   den Punkten, Kotlin-Port).
2. **Ballmodell austauschen/vergleichen:** WASB-Tennis-Gewichte (MIT) gegen unser jetziges TrackNet
   auf den drei Fremdvideos laufen lassen, danach TrackNetV4. Nebeneffekt: sauber lizenziert.
3. **Teniq-1 (Apache-2.0) als Code-Spender** für: Flugbogen-Zuordnung (RANSAC), Schlag/Aufsprung-Netz,
   „Wert zurückhalten“-Logik, Trainingsanleitung für eigene Videos.
4. **Drei Ideen selbst nachbauen:** Unsicherheit je Punkt aus der Homographie (CourtSight),
   Langzeit-Bilddifferenz + Schlaggeräusch + Netzoberkante in der Kalibrierung (xingcw).
5. Aufsprung/Schlag-Erkennung am **bounce-hit-benchmark** messen.

## Hinweise zur Umsetzung

- Gewichte von WASB, TrackNetV3 und TennisCourtDetector liegen auf **Google Drive**, RacketVision
  auf **Hugging Face** – beides ist aus der Cloud-Umgebung nicht erreichbar. Weg wie bei
  `model_best.pt`: am PC herunterladen und in den Release-Entwurf „Testvideo-1“ hochladen.
- Modelle, die auf dem TrackNet-Tennisdatensatz trainiert sind, können dessen Nutzungsbedingungen
  erben (deshalb hält Teniq-1 seine Gewichte zurück). Für private Nutzung unkritisch, vor einer
  Veröffentlichung im Play Store prüfen – notfalls auf eigenen Videos nachtrainieren.
- Nicht prüfbar: `realtydev/OpenCourtVision` und `MangoScott/courttally` (in Suchergebnissen
  genannt, Repos aber nicht erreichbar).

## Quellen

- Sammlung: [Spherely/awesome-tennis-ai](https://github.com/Spherely/awesome-tennis-ai)
- Papers: [WASB 2311.05237](https://arxiv.org/abs/2311.05237), [TrackNetV4 2409.14543](https://arxiv.org/abs/2409.14543),
  [RacketVision 2511.17045](https://arxiv.org/abs/2511.17045), [TrackNetV5 2512.02789](https://arxiv.org/abs/2512.02789)
- Repos: siehe Links in den Tabellen.

---

# Nachtrag 24.12.2026: TennisTracker, zacks-court und weitere

Anlass: Hinweis des Nutzers auf TennisTracker. Rund 60 Repos geklont, von den meisten nur die Beschreibung gelesen; bei TennisTracker, zacks-court und SEKME auch Code oder Messprotokolle. Zahlen fremder Projekte
stammen aus deren Unterlagen und sind nicht nachgeprüft. „Gemessen“ heißt: hier nachgerechnet, mit `python/tools/prototyp/studie_ton.py` und `studie_pose.py`.

## Ergebnis

1. **TennisTracker hilft uns kaum.** Nur die Idee, Schläge am Ton zu erkennen, ist brauchbar.
2. **[zacks-court](https://github.com/claude89757/zacks-court) (MIT) ist das nächste Vorbild:** eine iPhone-App mit demselben Aufbau, die alles auf dem Handy rechnet, samt offenem Protokoll aller Versuche, auch der gescheiterten.
3. **Der größte Gewinn für uns ist der Schlagton als Uhr**, danach eine Körperhaltung (Pose) rund um die Schläge.

## TennisTracker im Code

[anshkamkhalia/TennisTracker](https://github.com/anshkamkhalia/TennisTracker), MIT, Web-Oberfläche mit Python-Server.

| Beschreibung | Im Code |
|---|---|
| Geschwindigkeit | Bildstrecke über 1 s mal ein fester Maßstab, ohne Perspektive und Flugbahn. Die Formel vertauscht x und y (im Kommentar selbst als falsch bezeichnet), und Werte darüber werden durch eine **Zufallszahl** aus 105 bis 125 mph ersetzt (`api/app.py`) |
| 3D-Analyse | nur das Skelett des Spielers, nicht der Ball |
| Kamerawinkel flexibel | Tempo und Platzkarte gibt es nur in der Fernsehperspektive, nicht hinter der Grundlinie |
| Schlagklassifizierung | laut README in der veröffentlichten Fassung defekt |
| Treffer am Ton | feste Lautstärkeschwelle, 150 ms Sperre. Idee gut, Umsetzung grob |

## Was die anderen Projekte Neues bringen

| Projekt | Lizenz | Für uns wichtig |
|---|---|---|
| zacks-court | **MIT** | Aufschlag am gehobenen Schlagarm samt Trefferzeit; Platz ohne Antippen gefunden (`scripts/speed-fullvideo/court_auto.py`, ohne KI-Modell); Vergleich mit einer kommerziellen App, dem Aufbau der Exporte nach wohl SwingVision |
| [SEKME](https://github.com/omeeragtoprak/sekme) | AGPL, nur Ideen | Höhe des Aufschlag-Treffpunkts am Bild messen und im 3D-Fit festhalten: Abweichung zum Radar 10,6 → 5,7 % (89 Aufschläge). Bei 25 bis 30 fps den fernen Treffer dort suchen, wo sich ankommende Gerade und abfliegende Kurve treffen (+3,3 Punkte Trefferquote) |
| [tennis-bounce-hit-benchmark](https://github.com/David-dsv/tennis-bounce-hit-benchmark) | CC BY 4.0 / MIT | 345 markierte Ereignisse mit Ballspur, Spielerkästen und Körperpunkten, ohne Video nutzbar: unabhängiger Prüfsatz |
| [rallycut](https://github.com/skirberg/rallycut), [OpenCourtVision](https://github.com/itushw/OpenCourtVision) | AGPL / MIT | Ein Schlag zählt erst, wenn Ton **und** Handgelenk-Tempo zusammenpassen |
| [Seam](https://github.com/swuits/seam-tennis) | MIT | Zählen per Sprache, auch auf Android |
| Teniq-1, CourtSight, xingcw | wie oben | nichts Neues; Teniq-1 hat seine Gewichte weiter nicht veröffentlicht |

Eine offene **Android**-App mit automatischer Auswertung habe ich weiterhin nicht gefunden (`hanyanggg/tennis-analyzer-android` verlangt Antippen des Balls Bild für Bild).

## Gemessen: Schlagton

9-min-Hallenvideo, 21 von Hand markierte Aufschläge, lautester Anstieg zwischen 1,5 und 6 kHz:

| | Ton nach Bild | Streuung (MAD) | höchstens 50 ms daneben |
|---|---|---|---|
| vorn | +94 ms | 12 ms | 13 von 14 |
| hinten | +170 ms | 14 ms | 7 von 7 |

- Der Unterschied von 76 ms passt zur Schall-Laufzeit über den Platz (69 ms). Ein Bild dauert bei 30 fps 33 ms, der Ton ist also **genauer als das Bild**, die Markierungsfehler schon eingerechnet.
- **5-min-Video (SwingVision-Export):** Versatz bei allen 27 Aufschlägen zwischen 120 und 254 ms, scheinbar wachsend. Das lag vor allem an der Handmarkierung (±2 Bilder): Gegen die genaue Trefferzeit genügt auch dort **ein fester Versatz**, siehe
  „Schlagton im Rechenkern“ unten.
- **Als Filter gegen Scheinschläge reicht er nicht:** echte Schläge gegen „keiner“ AUC 0,65 im 9-min-Video und 0,44 im 5-min-Video (0,5 = Raten). Oft ist in der Nähe ein anderer Schlag oder Aufsprung zu hören.
- Nicht geprüft: Grundschläge (ihre Zeiten sind nicht bildgenau markiert), leise Aufsprünge, Nachbarplätze, 120-fps-Aufnahmen.

## Schlagton im Rechenkern (24. und 25.12.2026, in der App ab v0.20.0)

`ballistic/sound.py`, benutzt von `analyze_segments(..., sound=...)`: Die Trefferzeit der Aufschläge kommt aus dem Ton, daraus Flugzeit und Tempo. Den Versatz zwischen Ton und Bild findet das Programm je Video selbst; passt er nicht zu
mindestens 4 Aufschlägen, bleibt der Ton außen vor. In der App: `Schlagton.kt` (Rechenkern) und `Tonspur.kt` (Ton lesen).

**Gemessen ohne das Ballmodell WASB:** Die Ballspuren von 38 markierten Aufschlägen stammen aus einfacher Bilddifferenz in voller Auflösung, die Referenz aus dem Schnitt von Ballwurf und Flug (35 genaue Zeiten in
`pruefdaten/halle_treffer_genau.json`, davon 7 vorn). Wie oft in der App wirklich Bilder fehlen, sagt das nicht.

| | 9 min | 5 min (SwingVision-Export) |
|---|---|---|
| Versatz mit den genauen Zeiten | 112 ms (12 von 13 passen) | 122 ms (18 von 22) |
| Streuung des Tons (MAD) | vorn 3, hinten 7 ms | hinten 12 ms |
| Versatz mit den Zeiten des Aufschlag-Fits, bis zu 6 Bilder fehlen | 86 bis 102 ms | 86 bis 114 ms |
| falscher Ton (um 7 bis 245 s verschoben) ergibt einen Versatz | 0 von 120 | 0 von 120 |

Fehler des Aufschlagtempos gegen die Rechnung mit der genauen Trefferzeit, Median (in Klammern: 90 % liegen darunter), km/h:

| Bilder, die nach dem Treffen fehlen (je Aufschlag zufällig) | 9 min hinten: Bild → Ton | 9 min vorn | 5 min hinten |
|---|---|---|---|
| keins | 2 (5) → 2 (4) | 2 (6) → 1 (2) | 2 (10) → 2 (7) |
| 0 bis 3 | 2 (11) → 1 (3) | 2 (7) → 3 (4) | 7 (23) → 2 (6) |
| 0 bis 6 | 3 (25) → 1 (3) | 5 (13) → 5 (6) | **12 (30) → 2 (6)** |

- Der Ton hilft vor allem gegen grobe Ausreißer und wenn der Ball erst verspätet erkannt wird. Ist er vom Treffen an zu sehen, ändert sich im Mittel wenig.
- Der gefundene Versatz ist im Mittel 10 bis 16 ms zu klein, weil Treffer im Bild eher zu spät erscheinen. Das macht rund 2 % beim Tempo aus, vorn hebt es den Gewinn im Mittel auf.
- **Es bleibt ein Vergleich mit der eigenen Rechnung, keine Radarmessung.** Aufsprung und Treffpunkt sind in beiden Fällen dieselben.

**An echten Messdaten vom S23** (App 0.19.1 mit WASB, 25.12.2026; ohne Ton rechnen Python und App bei jedem Aufschlag dasselbe Tempo aus). 34 Aufschläge mit genauer Trefferzeit und Tempo, Fehler gegen die Rechnung mit der genauen Zeit:

| | Bild: Median (90 %) | Ton: Median (90 %) | im Mittel zu schnell: Bild → Ton |
|---|---|---|---|
| hinten (27) | 6 (11) km/h | 3 (9) km/h | +3 → −2 |
| vorn (7) | 8 (13) km/h | 1 (4) km/h | +5 → +2 |

- Nur die 31, deren Tempo die App anzeigt: hinten 6 → 3, vorn 8 → 1 km/h, größter Fehler 13 → 12. 19 werden um mehr als 1 km/h besser, 4 schlechter. **Im 9-min-Video bringt der Ton hinten kaum etwas** (6 Aufschläge, Median 7 → 6): Dort hört er die Treffer 14 bis 55 ms zu früh.
- Gefundener Versatz 116 ms (18 von 21 Aufschlägen) und 130 ms (15 von 27). Kotlin findet auf denselben Daten dieselben Werte.
- **Aufschläge ohne Tempo werden es nicht weniger** (3 und 6, ohne den Fehlalarm): Es fehlt der Aufsprung oder er liegt unglaubhaft weit hinten. Nur bei einem war auch das Treffen nicht zu sehen (`unterwegs`).
- Die 38 angezeigten Tempi sinken im Mittel um 4 km/h (−19 bis +9), weil die App den Treffer im Bild oft zu spät sieht. Gegen SwingVision wird der Abstand damit größer, nicht kleiner.
- **Zeit der Ballspur ist nicht die echte Zeit:** Sie zählt Bildnummer durch mittlere Bildrate. Fehlt dem Video ein Bild, läuft sie bis zu 35 ms davon (9 min: 5 Lücken, 5 min: eine). Die Knalle werden deshalb über die Zeitstempel der Bilder umgerechnet
  (`Sound.on_frames`). Die Tabellen oben sind noch ohne diese Umrechnung entstanden.
- Offen: Vorn liegt der Knall in beiden Videos rund 30 bis 40 ms weiter hinter der genauen Zeit als hinten, auch nach Abzug der Schalllaufzeit (im 5-min-Video nur ein Aufschlag). Ob das am Ton oder an den genauen Zeiten liegt, ist nicht klar. Ganz fest ist der
  Versatz auch nicht: Am Anfang des 5-min-Exports liegen zwei Aufschläge 36 und 61 ms daneben.
- **Punkte:** Gewinner bleiben 16 von 16 (5 min) und 15 von 17 (9 min) richtig, Winner oder Fehler 12 → 13 von 16. Als sicher gemeldet werden im 5-min-Video 9 statt 12 (alle richtig), bei einem Punkt kippt der Vorschlag aus dem Ball allein.

**An echten App-Ergebnissen** (Export der App aus dem ganzen Match, 24 gemeldete Aufschläge; die Tempo-Tafel springt in dem Bild um, in dem die App den Treffer sieht):
- **14 von 24 ohne Tempo**, 7 geschätzt, 3 gemessen. Fehlt es, weil der Treffpunkt nicht zu sehen war (`Aufschlag.unterwegs`), kann der Ton helfen; fehlt der Aufsprung, nicht. Wie sich das verteilt, steht nur in den Messdaten.
- 21 der 24 haben einen klaren Knall. Die App liegt dort 72 ms zu früh bis 52 ms zu spät (Median des Betrags 24 ms), 7 mehr als ein Bild daneben. Der Versatz ist an sechs Einzelbildfolgen gegengeprüft (dort 80 bis 108 ms, gefunden 76).
- **Kein Knall, kein Aufschlag:** Die 3 übrigen Meldungen sind Fehlalarme (Bilder angesehen), ebenso der bekannte Fehlalarm bei 507,1 s im 9-min-Video. Umgekehrt haben alle 48 markierten Aufschläge einen Knall. An zufälligen Zeitpunkten knallt es in 9 bis 16 %.
  Erst 4 Fehlalarme, darum noch nicht eingebaut. Draußen (Wind, Nachbarplätze) ungeprüft.

## Gemessen: Körperhaltung

Acht fremde Videos aus dem Benchmark, Körperpunkte von YOLOv8-pose. Kleine Zahlen, Schwellen zum Teil an denselben Daten gewählt.

- **Aufschlag** (Handgelenk mindestens 0,8 Rumpflängen über der Schulter, ohne Kenntnis der Trefferzeit): vorn 9 von 10, Zeitfehler im Median 17 ms; hinten 9 von 14, 50 ms. Sechs andere Ereignisse in 281 s. Wichtig ist der **letzte** Gipfel, der erste ist der Wurfarm.
- **Scheinschläge:** Handgelenk-Tempo trennt Schläge von anderen Zeitpunkten mit AUC 0,82 (vorn) und 0,84 (hinten). Wer 90 % der echten Schläge behält, verwirft 56 bis 58 % der übrigen Zeitpunkte. Bei uns ist rund ein Drittel der gemeldeten Schläge keiner.
- **Unsere Vorhand/Rückhand-Regel auf fremden Videos:** 83 richtig, 22 falsch, 20 offen. Das ist schlechter als in der Halle (27 / 3 / 17). Spieler unter 80 Pixel Höhe: 22 / 11 / 11, darüber 60 / 10 / 8. Die Schlaghand ist im Benchmark nicht angegeben, ein Linkshänder zählt dort als falsch.
- **Pose für Vorhand/Rückhand** ist allein nicht besser (84 / 24 / 17). Als Ersatz in den offenen Fällen: 14 weitere richtig, 5 falsch.

## Empfehlung

1. **Schlagton als Trefferzeit**, zuerst beim Aufschlag (in der App ab v0.20.0, siehe oben).
   Danach die geschätzten Trefferzeiten vorn, von denen alle drei Fehler bei Vorhand/Rückhand kamen.
2. **Pose nur rund um vermutete Schläge** (nicht in jedem Bild): Aufschlag bestätigen, Scheinschläge abwerten, Treffpunkthöhe für den Aufschlag-Fit liefern (Idee von SEKME). Modell mit freier Lizenz nehmen (RTMPose oder MediaPipe,
   Apache-2.0), nicht YOLO (AGPL). Rechenzeit am S23 zuerst messen.
3. **Platz automatisch finden** und nur noch bestätigen lassen: `court_auto.py` als Startwert für unsere Kalibrierung. **An unseren Videos noch nicht ausprobiert.**
4. **Vorhand/Rückhand bei kleinen Spielern zurückhalten** (unter etwa 80 Pixel), vorher an den eigenen Prüfdaten gegenprüfen: In der Halle war hinten nichts falsch.
5. **Ballmitte prüfen:** Laut SEKME liegt WASB rund 0,5 Pixel zu tief (bei 720p), weil die Trainingsdaten versetzt sind. Bei 1,30 m Kamerahöhe wären das an der hinteren Grundlinie rund 40 cm, bei 3 m rund 15 cm (gerechnet, 7 m dahinter, Brennweite 1400 px).
   Unser `verfeinere` rückt die Mitte zurecht, gibt bei unruhigem Hintergrund aber den Rohwert weiter. Offen ist, wie oft das vorkommt.

**Vergleich mit SwingVision:** zacks-court fand, dass die Vergleichs-App die Strecke vom Schlag bis zum ersten Aufsprung misst und Treffer teils 0,2 bis 0,4 s zu spät setzt; das Aufschlagtempo ist dann zu hoch. Das könnte einen Teil unserer
23 bis 43 km/h Unterschied beim Aufschlag erklären. Nachprüfen lässt es sich nur an einem Export mit SwingVisions Tempoanzeige; die drei Aufschläge von damals liegen nicht mehr vor.

## Das können wir uns sparen

Von anderen gemessen und verworfen:
- Ballmodell nachtrainieren: Obergrenze bei zacks-court nur 3 bis 4 zusätzliche Linienentscheide je Prüfhälfte.
- Vordere Platzhälfte zweifach vergrößert noch einmal durchs Ballnetz schicken: Das Modell erkennt dort nur etwa die Hälfte der Bälle wieder.
- Unbewegte Ballkandidaten vorab löschen: kein Gewinn, kostet Aufschläge (der Ball in der Hand).
- Eigenes Personen- oder Pose-Netz trainieren: bei SEKME deutlich schlechter als das fertige Modell.
