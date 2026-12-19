# Recherche: Open-Source-Projekte als Grundstein (Stand 19.12.2026)

Frage: Gibt es Open-Source-Projekte, auf denen Ballistic aufbauen kann – vor allem für
**Ballerkennung**, **Linienerkennung** und **Geschwindigkeit**?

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
