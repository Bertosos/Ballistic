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
Auswahl **„Belichtung: −2 EV“**, dann **„● 120-fps-Video aufnehmen“**.
Das ergibt 1080p mit 120 fps und bei Tageslicht ~1/1100 s Belichtung – genau
das Format, das die spätere App auswertet. Die Videos landen in der Galerie
unter *Movies/Ballistic*.

- Wirkt das Bild zu dunkel (Wolken, Abend): „−1 EV“ verwenden.
- **Ton** läuft ab v0.4.0 mit (Mikrofon-Berechtigung beim ersten Start erlauben). Er hilft später bei der Trefferzeit.
- **Teile statt einer Riesendatei:** Alle 5 Minuten beginnt ohne Lücke eine neue, durchnummerierte Datei. Mit der
  **Lauter-Taste** (oder einem Bluetooth-Auslöser) geht das sofort, z. B. nach jedem Spiel. Nach einem Absturz fehlt
  höchstens der letzte Teil. Unter 2 GB freiem Speicher hört die Aufnahme von selbst auf.
- Bildstabilisierung und Zoom sind in diesem Modus automatisch aus bzw. 1x.
- Speicherbedarf: ~8 MB pro Sekunde (≈ 480 MB pro Minute).

## Was aufnehmen

1. **Ruhiges Bild ohne Spieler (5 s)** – für die Kalibrierung.
2. **Aufschläge** von beiden Seiten, Deuce und Ad, ein paar bewusst ins Aus.
3. **Ballwechsel** mit Topspin, Slice, Netzangriff/Volley.
4. **Knappe Bälle** an Grund- und Seitenlinie; notiere dir möglichst, was
   wirklich in/out war (Abdruck auf Sand!).
5. Wenn vorhanden: Radar-Werte (Speed-Gun / Radar-App) zu einzelnen Aufschlägen
   notieren → Referenz für die Geschwindigkeit.

Ein Satz Training (15–20 min) reicht für den Anfang völlig.
