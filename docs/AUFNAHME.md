# Testvideos aufnehmen (Galaxy S23)

Ziel: realistische Videos, mit denen Balldetektor und Auswertung entwickelt
werden. Die Zahlen hinter den Empfehlungen stehen in [MACHBARKEIT.md](MACHBARKEIT.md).

## Aufstellung

- **Mittig hinter einer Grundlinie**, so hoch wie möglich (Zaun, Stange, hohes
  Stativ). 3 m ist gut, 4 m+ deutlich besser für die ferne Grundlinie.
- **Abstand:** mit der Hauptkamera (1x) mindestens ~8 m hinter der Grundlinie,
  damit die nahen Ecken im Bild sind. Wenn das nicht geht: 0.6x (Ultraweit),
  aber dann ist der Ball hinten nur ~2 px groß.
- **Querformat**, Handy gerade ausrichten, alle Linien inkl. ferner Grundlinie
  im Bild, oben etwas Luft für hohe Bälle.
- Handy **fixieren**. Rutscht oder kippt es ein wenig in der Halterung, gleicht
  die App das aus (ab v0.5.4). Das **Stativ nicht versetzen**: Solche Abschnitte
  werden nicht ausgewertet. Wenn es sein muss, danach die **Lauter-Taste** drücken;
  dann beginnt eine neue Datei, die du einzeln einpasst.

Prüfen: `python tools/setup_check.py --height <m> --behind <m>` zeigt, ob alle
Linien sichtbar sind und wie genau welche Stelle wird.

## Kamera-Einstellungen

Mit der **Ballistic-Test-App** aufnehmen (nicht mit der Samsung-Kamera-App):
Seite **„Aufnehmen“**, Belichtung **„−2 EV“**, dann **„Aufnahme starten“**.
Das ergibt 1080p mit 120 fps und bei Tageslicht ~1/1100 s Belichtung – genau
das Format, das die App auswertet. Die Videos landen in der Galerie
unter *Movies/Ballistic*.

- Wirkt das Bild zu dunkel (Wolken, Abend): „−1 EV“ verwenden.
- **Ton** läuft ab v0.4.0 mit (Mikrofon-Berechtigung beim ersten Start erlauben). Er hilft später bei der Trefferzeit.
- **Teile statt einer Riesendatei:** Alle 5 Minuten beginnt ohne Lücke eine neue, durchnummerierte Datei. Mit der
  **Lauter-Taste** (oder einem Bluetooth-Auslöser) geht das sofort, z. B. nach jedem Spiel. Nach einem Absturz fehlt
  höchstens der letzte Teil. Unter 2 GB freiem Speicher hört die Aufnahme von selbst auf.
- Bildstabilisierung und Zoom sind in diesem Modus automatisch aus bzw. 1x.

### Speicher (ab 0.44.1-uhr4)

| Wahl | Bilder je Sekunde | Datenrate | je Stunde | Match von 2 Stunden |
|---|---|---|---|---|
| **120** | 118,5 | 30 MBit/s | 14 GB | 27 GB |
| **60** | gut 59 | 18 MBit/s | 8 GB | 16 GB |
| **60 klein** | gut 59 | 10 MBit/s | 5 GB | 9 GB |

- Gespart wird mit **HEVC**: Es braucht für dasselbe Bild etwa halb so viel wie das frühere H.264 (60 MBit/s, 27 GB je Stunde). Kann ein Handy
  HEVC nicht mit 120 Bildern, bleibt es bei H.264 mit der doppelten Datenrate; die Vorhersage auf der Seite rechnet das ein.
- **60 Bilder:** Die Kamera läuft trotzdem mit 120, denn 60 bietet das S23 fremden Apps nicht an. Android lässt vor dem Encoder jedes zweite Bild
  weg (`KEY_MAX_FPS_TO_ENCODER`). Der Ball fliegt dann zwischen zwei Bildern doppelt so weit.
- **Noch nicht gemessen:** ob die kleineren Dateien die Ballerkennung verschlechtern. Dafür dieselbe Übungseinheit mit jeder Wahl ein paar Minuten
  aufnehmen und auswerten.

### Bildschirm aus (ab 0.44.1-uhr4)

- 20 s nach dem letzten Tippen wird es schwarz, mit kleiner grauer Schrift (Zeit, Teil, Spielstand der Uhr), die jede Minute wandert. Danach geht der
  Bildschirm nach der Zeit aus, die am Handy eingestellt ist. Die Seitentaste geht auch.
- Geprüft im Emulator mit einer normalen Kamera (30 Bilder): Sie lief bei ausgeschaltetem Bildschirm und erzwungenem Ruhezustand weiter und ließ
  sich nach 65 s neu starten. **Das beweist den Dienst nicht:** In der Gegenprobe lieferte die Kamera auch ohne ihn Bilder (178 in 6 s), vermutlich
  weil Android eine App unter Test wie eine offene behandelt. Am S23 ging es zu Hause nach dem Bericht des Nutzers
  (31.12.2026); ein ganzes Spiel steht noch aus.
- `Aufnahmedienst` (Vordergrunddienst mit Kamera und Mikrofon) hält beides verfügbar. Er muss beginnen, solange die App zu sehen ist.
- Haken **„Bildschirm darf ausgehen“** weg: Er bleibt an und wird nur schwarz. Das braucht, wer die **Lauter-Taste** oder einen Bluetooth-Auslöser
  verwendet, denn bei ausgeschaltetem Bildschirm kommt der Tastendruck nicht an. Der Hinweis auf die Taste steht deshalb nur dann da.
- Nimmt Android die Kamera weg oder kommt 5 s kein Bild, endet die Aufnahme mit einer Meldung im Protokoll; die Uhr zeigt dann „Video ist aus!“.

## Was aufnehmen

1. **Ruhiges Bild ohne Spieler (5 s)** – für die Kalibrierung.
2. **Aufschläge** von beiden Seiten, Deuce und Ad, ein paar bewusst ins Aus.
3. **Ballwechsel** mit Topspin, Slice, Netzangriff/Volley.
4. **Knappe Bälle** an Grund- und Seitenlinie; notiere dir möglichst, was
   wirklich in/out war (Abdruck auf Sand!).
5. Wenn vorhanden: Radar-Werte (Speed-Gun / Radar-App) zu einzelnen Aufschlägen
   notieren → Referenz für die Geschwindigkeit.

Ein Satz Training (15–20 min) reicht für den Anfang völlig.
