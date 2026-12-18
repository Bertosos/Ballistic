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
- Handy **fixieren** – keine Bewegung während der Aufnahme (Kalibrierung gilt
  für das ganze Video).

Prüfen: `python tools/setup_check.py --height <m> --behind <m>` zeigt, ob alle
Linien sichtbar sind und wie genau welche Stelle wird.

## Kamera-Einstellungen (Samsung Kamera-App → „Pro-Video“)

- **1080p, 60 fps** (falls 4K60 angeboten wird: zusätzlich ein Video in 4K60)
- **Verschlusszeit 1/1000 s** (bei Sonne ruhig 1/2000 s), ISO automatisch
- Fokus: manuell auf die Platzmitte, oder automatisch und dann sperren
- Bildstabilisierung **aus** (sie verschiebt das Bild leicht → Kalibrierung driftet)
- Zoom 1x

Zusätzlich hilfreich: ein kurzes Video im **Zeitlupe-Modus (120/240 fps)** von
ein paar Aufschlägen – zum Vergleich der Geschwindigkeitsmessung.

## Was aufnehmen

1. **Ruhiges Bild ohne Spieler (5 s)** – für die Kalibrierung.
2. **Aufschläge** von beiden Seiten, Deuce und Ad, ein paar bewusst ins Aus.
3. **Ballwechsel** mit Topspin, Slice, Netzangriff/Volley.
4. **Knappe Bälle** an Grund- und Seitenlinie; notiere dir möglichst, was
   wirklich in/out war (Abdruck auf Sand!).
5. Wenn vorhanden: Radar-Werte (Speed-Gun / Radar-App) zu einzelnen Aufschlägen
   notieren → Referenz für die Geschwindigkeit.

Ein Satz Training (15–20 min) reicht für den Anfang völlig.
