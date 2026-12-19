# Machbarkeits-Check des Ausgangsplans

Jede Aussage aus dem ursprünglichen Plan wurde geprüft – nachgerechnet mit dem
Code in `python/` (Kamera-Modell, Ballphysik, synthetische Ballwechsel) oder
anhand der Android-API-Dokumentation. Legende: ✅ stimmt · ⚠️ stimmt nur
teilweise / mit Einschränkung · ❌ falsch · ❓ nur am Gerät klärbar.

## Kurzfassung

| # | Aussage im Plan | Urteil | Korrektur / Ergänzung |
|---|---|---|---|
| 1 | Samsung drosselt Drittanbieter-Apps auf 30 fps | ✅ (gemessen) | Auf dem S23 bestätigt: normaler Bildstrom max. **30 fps**, auch mit manueller Frame-Dauer. Dafür gibt es **120 fps als Aufnahme** (High-Speed, 1080p) – allerdings nur mit Automatik-Belichtung. Siehe „Messung am S23“ unten. |
| 2 | 180 km/h = 50 m/s, 1,67 m / 83 cm pro Frame bei 30 / 60 fps | ✅ | |
| 3 | Kurze Belichtung (1/1000 s) erzwingen | ✅ | Wichtig. Bei 180 km/h bleiben 5 cm Unschärfe. Geht nur mit `MANUAL_SENSOR` und **nicht** im 120-fps-Modus. In praller Sonne wählt die Automatik oft selbst 1/2000 s; in der Halle wird 1/1000 s verrauscht. |
| 4 | In/Out-Toleranz 5–15 cm | ⚠️ | Gilt nur für die **nahe** Hälfte. An der fernen Grundlinie ist der Längsfehler ~22 cm **pro Pixel** Detektionsfehler (Kamera 3 m hoch, 6 m hinter der Grundlinie, 1080p). Quer (Seitenlinien) bleibt es bei 2–4 cm. Siehe Tabelle unten. |
| 5 | Kamera am Zaun hinter der Grundlinie | ⚠️ | Mit der Hauptkamera (≈70°) sind bei 6 m Abstand die nahen Doppel-Ecken nicht im Bild. Entweder ≥ 8 m Abstand oder Ultraweitwinkel (halbiert aber die Auflösung). |
| 6 | Homographie aus 4 Linienkreuzungen | ✅ | Plus: Aus der Homographie lässt sich die **komplette Kamera** (Brennweite, Position, Höhe) berechnen → echte 3D-Rechnung möglich (umgesetzt, `camera.py`). |
| 7 | Pixel → Platz über Homographie | ⚠️ | Gilt nur für Punkte **am Boden**. Der Ballmittelpunkt ist beim Aufsprung 3,3 cm hoch – naiv projiziert landet er an der fernen Grundlinie **34 cm zu weit hinten**. Korrektur: Rückprojektion auf Höhe = Ballradius (umgesetzt). |
| 8 | TrackNet / TrackNetV2 als Balldetektor | ⚠️ | Richtig gewählt, existiert (V1–V3). Trainiert aber auf TV-Perspektive; für die Zaun-Perspektive braucht es Nachtraining mit einigen tausend eigenen markierten Frames. Echtzeit auf der NPU ist plausibel, aber unbewiesen. |
| 9 | Aufsprung = Knick in der Bahn (+ Audio) | ⚠️ | Allein zu unzuverlässig, vor allem hinten (dort ist der Knick nur wenige Pixel). Besser: physikalischer 3D-Fit, der den Aufsprung als Anker nutzt (umgesetzt, s. u.). Audio: Schall braucht auf 20 m ~60 ms = 3–4 Frames, muss korrigiert werden. |
| 10 | Geschwindigkeit per Wurfparabel mit g | ❌ | Ohne Luftwiderstand **17 % zu niedrig** (180 km/h → 149 km/h). Ein Ball hat am Aufsprung nur noch ~70 % seines Tempos. Mit Luftwiderstand-Modell: 1–5 % Fehler in den Tests. |
| 11 | MediaPipe Pose für beide Spieler | ⚠️ | Nah: gut. Fern: Spieler ist bei 1080p nur ~80 px groß → Pose unzuverlässig, Vorhand/Rückhand des fernen Spielers schwer. Besser Personen-Detektor + Ausschnitt, oder 4K. |
| 12 | Topspin/Slice indirekt erkennen | ✅ | Zusätzlich zur Handgelenk-Bahn: Der Magnus-Effekt ist in der Flugkurve messbar. Im Test werden Topspin/flach/Slice aus der Ballbahn allein korrekt erkannt. |
| 13 | Zählung als Zustandsmaschine | ✅ | Umgesetzt inkl. Tiebreak-Aufschlagfolge, Match-Tiebreak, No-Ad und **Seitenwechseln** (wichtig: die Kamera steht fest, die Spieler wechseln). Vollautomatik wird Fehler machen (Netzroller, Let, Fußfehler) → Vorschlag + 1-Klick-Korrektur (Undo ist eingebaut). |
| 14 | Ringpuffer mit MediaCodec für Highlights | ✅ | Gut machbar. Keyframe-Intervall 1 s, sonst kann der Clip nicht sauber am Punktbeginn starten. 1080p60 ≈ 30 MBit/s → 45 s ≈ 170 MB. |
| 15 | Auslöser per Zuruf (Picovoice) | ⚠️ | Porcupine braucht einen AccessKey (Konto, kostenlos für privat). Auf 20 m im Wind unsicher – der Plan sagt das selbst. Empfehlung: **Bluetooth-Fernauslöser** zuerst (sendet „Lauter“-Taste, trivial abzufangen), Sprache später. |
| 16 | LiteRT + QNN-Delegate auf der NPU | ✅ | Namen/Technik stimmen (LiteRT = umbenanntes TensorFlow Lite). Erst CPU/GPU, NPU-Optimierung zuletzt. |
| 17 | Erst Python-Prototyp, dann Android | ✅ | So umgesetzt. |
| 18 | ATP-Statistik | ⚠️ | Alles berechenbar, **außer** Winner vs. Unforced vs. Forced Error – das entscheiden auch bei der ATP Menschen. → Manuell markieren oder später heuristisch. |

## Messung am S23 (Kamera-Test-App v0.1, Kamera 0, drinnen)

| Test | Ergebnis |
|---|---|
| A: Analyse-Strom, 60 fps angefordert | **30,0 fps**, kein 60-fps-Bereich angeboten, 0 Aussetzer |
| B: Analyse + 1080p-Aufnahme, 1/1000 s manuell | 30,0 fps beide Ströme, 0 Aussetzer, **1/1000 s und ISO 800 werden übernommen** |
| C: High-Speed 1080p @ 120 fps | 105,6 fps im Video (65 Lücken in 10 s, median 8,5 ms), Belichtung automatisch 1/120 s |
| Temperatur | nach allen Tests „normal“ |

**Nachmessung v0.2.1 (drinnen, Kamera 0):**

| Test | Video-fps | Lücken in 10 s | Belichtung | ISO |
|---|---|---|---|---|
| A2: 60 fps + 1/1000 s ohne Aufnahme | 30,0 | 0 | 1/1000 s | 800 |
| C: 120 fps, Automatik | 103,2 | 77 | 1/120 s | 5029 |
| D: 120 fps, −2 EV | 113,8 | 24 | 1/120 s | 125 |
| E: 240 fps, Automatik | 182,5 | 144 | 1/250 s | 1491 |
| Aufnahme 120 fps (2,5 s) | 118,5 | 0 | 1/120 s | 391 |

- Die Lücken entstehen in der **Kamera**, nicht im Encoder (gleiche Anzahl in beiden Zeitstempel-Reihen), und sind bei wenig Licht häufiger.
- Der Sensor läuft genau mit 118,5 fps (Frame-Dauer 8,44 ms), nicht mit 120.
- −2 EV senkt drinnen nur die Verstärkung (ISO 5029 → 125), nicht die Belichtungszeit. Kürzere Zeiten wählt die Automatik erst, wenn der ISO-Wert am unteren Ende ist (helles Tageslicht) → Außentest nötig.
- Die Kamera-Metadaten kommen im High-Speed-Modus nur für jedes zweite Bild (daher „~55 fps Sensor“), das ist kein echter Bildverlust.

**Außentest v0.2.1 (Tageslicht, Kamera 0):**

| Test | Video-fps | Lücken in 10 s | Belichtung | ISO |
|---|---|---|---|---|
| D: 120 fps, −2 EV | **117,8** | 12 (1 %) | **1/1108 s** | 50 |
| E: 240 fps, Automatik | 179,4 | 152 (~25 %) | 1/348 s | 50 |

→ **Festgelegt: 1080p, 120 fps, −2 EV.** Bei Tageslicht ergibt das ~1/1100 s
(Ball verschmiert bei 180 km/h nur ~4,5 cm) und kaum Lücken. 240 fps verliert
auch draußen ein Viertel der Bilder und ist damit vorerst keine Option.

**Fähigkeiten laut Kamera-Treiber (SM-S911B, Android 16):**

| Kamera | Bildwinkel | normaler Strom | High-Speed (nur Aufnahme) | kürzeste Belichtung |
|---|---|---|---|---|
| 0 Haupt (logisch) | 74° | max. 30 fps (alle Größen) | 1080p/720p **120 und 240 fps** | 1/20000 s |
| 5 Haupt (physisch) | 74° | max. 30 fps | 1080p/720p 120 und 240 fps | 1/42000 s |
| 2 Ultraweit | 104° | max. 30 fps | 1080p/720p 120 fps | 1/20000 s |
| 6 Tele 3x | 29° | max. 30 fps | – | 1/30000 s |

Hardware-Encoder schaffen 1080p mit 240 fps und 4K mit 120 fps (H.264 und HEVC).

**Folgerung:**
- Live-Analyse mit 60 fps ist auf dem S23 für Drittanbieter-Apps **nicht** möglich (keine Kamera bietet mehr als 30 fps im normalen Strom).
- **240 fps in 1080p** sind als Aufnahme freigegeben: 21 cm Ballweg pro Bild bei 180 km/h.
- Die beste Option ist **„120 fps aufnehmen, zwischen den Punkten auswerten“**:
  doppelt so viele Bilder wie 60 fps, 42 cm statt 83 cm Ballweg pro Bild bei 180 km/h.
- Offen: 1/120 s Belichtung (drinnen) verschmiert den Ball auf ~40 cm → draußen
  in der Sonne und mit Belichtungskorrektur (−1/−2 EV) nachmessen (Test D in v0.2).
- Offen: Die 65 Lücken – Kamera oder Encoder? v0.2 misst beide getrennt.
- Rückfallebene: 30 fps live mit 1/1000 s funktioniert stabil.

## Rechnung zur In/Out-Genauigkeit

Erzeugt mit `python tools/setup_check.py --compare` (1 px Detektionsfehler, Kamera mittig):

| Aufstellung | alle Linien sichtbar | ferne GL längs | ferne GL quer | nahe GL längs | Ball an ferner GL |
|---|---|---|---|---|---|
| Stativ 1,5 m, 6 m hinter GL, Hauptkamera | nein (2 fehlen) | 43 cm | 2.2 cm | 1.8 cm | 3.1 px |
| Zaun 3 m, 6 m hinter GL, Hauptkamera | nein (2 fehlen) | 22 cm | 2.2 cm | 1.0 cm | 3.1 px |
| Zaun 3 m, 6 m hinter GL, Ultraweit | ja | 40 cm | 4.1 cm | 1.8 cm | 1.7 px |
| Zaun 3 m, 8 m hinter GL, Hauptkamera | ja | 25 cm | 2.3 cm | 1.7 cm | 2.9 px |
| Zaun 4,5 m (Stange), 6 m, Hauptkamera | nein (4 fehlen)* | 15 cm | 2.2 cm | 0.8 cm | 3.1 px |
| Zaun 3 m, 6 m hinter GL, Hauptkamera 4K | nein (2 fehlen) | 11 cm | 1.1 cm | 0.5 cm | 6.1 px |

\* nur weil die Kamera im Tool fest auf denselben Punkt zielt; steiler nach unten geneigt passt es.

**Was das heißt:**
- Seitenlinien-Entscheidungen („wide“) sind überall gut.
- Grundlinien-Entscheidungen auf der fernen Seite sind die Schwachstelle.
  Hebel in dieser Reihenfolge: **höher** (jeder Meter hilft stark), **4K**,
  zweites Handy auf der anderen Seite.
- Der Detektionsfehler wird durch den Bahn-Fit (viele Frames) kleiner als 1 px,
  die Zahlen sind daher eher eine obere Grenze.

## Ergebnisse auf synthetischen Ballwechseln

`python tools/demo_synthetic.py` – simulierte Ballwechsel (mit Luftwiderstand
und Spin), projiziert in eine Kamera 3,5 m hoch / 7 m hinter der Grundlinie,
60 fps, 1 px Rauschen, 3 % Aussetzer, Fehldetektionen:

| | echt | erkannt |
|---|---|---|
| Aufschlag | 175 km/h, flach | 177 km/h, flach |
| Return | 105 km/h, Topspin | 106 km/h, Topspin |
| Vorhand | 120 km/h, Topspin | 121 km/h, Topspin |
| Slice | 80 km/h, Slice | 79 km/h, Slice |
| Aufsprungpunkte | – | 0–8 cm Abweichung |
| Aufschlag 20 cm lang | Fehler | Fehler (−28 cm gemessen*) |
| Ball 29 cm seitlich aus | Punkt Gegner | Punkt Gegner |
| Ass außen | 190 km/h | 191 km/h, Ass |

\* Abstand der Ballmitte zur Linie, die Linie gehört zum Feld.

**Wichtig:** Das sind ideale Bedingungen (perfekte Kalibrierung, keine
Verdeckung, keine Linsenverzeichnung). Sie zeigen, dass die *Mathematik* trägt.
Wie gut es mit echten Videos wird, hängt vom Balldetektor ab – das ist der
nächste Schritt.

## Was der Plan nicht erwähnt

- **Seitenwechsel:** Die Kamera steht fest; nach jedem ungeraden Spiel stehen
  die Spieler auf der anderen Seite. Die Zählung muss das wissen, sonst wird der
  falsche Spieler ausgewertet. (umgesetzt)
- **Volleys / Netzbälle** brauchen eigene Erkennung (Schlag ohne Aufsprung,
  Ball stoppt am Netz). Noch offen.
- **Linsenverzeichnung:** Beim Ultraweitwinkel deutlich; die Homographie
  braucht dann vorher eine Entzerrung (OpenCV `undistort`), sonst stimmen die
  Linien am Rand nicht.
- **Rolling Shutter:** Die S23-Sensoren lesen zeilenweise aus (~10–20 ms je
  Bild). Bei schnellen Bällen nah an der Kamera verschiebt das die Position
  einige Pixel – später als Korrektur einplanen.
