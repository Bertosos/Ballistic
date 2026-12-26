# Kamera hoch aufhängen und ohne Blick aufs Bild einrichten – Ideen, Stand 26.12.2026

Wunsch des Nutzers: Handy hoch aufhängen, dort sieht er das Kamerabild nicht. Die App soll melden, wenn die Linien gut erkannt werden und die Ausrichtung passt („Ding“). **Nur Ideen, nichts umgesetzt.**

## Warum höher

Fehler längs an der hinteren Grundlinie je Bildpunkt Ballfehler (`setup_check.py`, 6 m hinter der Grundlinie, Hauptkamera): 1,3 m hoch 50 cm, 3 m 22 cm, 4 m 16 cm, 5 m 13 cm, 6 m 11 cm.
Ab 4 m fehlen bei 6 m Abstand die vorderen Ecken im Bild, mit 8 m Abstand passt es bis 5 m Höhe.

## Bausteine

| Idee | Nutzen | Aufwand, Haken |
|---|---|---|
| **A Linien selbst finden** | Grundlage für alles andere; spart später das Einpassen von Hand | Suche fehlt noch, siehe Versuch. Feinanpassung und Prüfzahl (`Kalibrierung.passt`, Deckung ab 0,55) gibt es schon |
| **B Ton und Ansage** | „Ding“, wenn es passt, sonst „etwas nach links drehen“, „weiter nach unten“ | klein; Sprachausgabe von Android, keine neue Berechtigung nötig (am S23 prüfen) |
| **C Bildschirm als Ampel** | Der Bildschirm zeigt vom Platz weg: ganzflächig rot, gelb, grün mit großem Pfeil, von unten hinter der Kamera lesbar | klein; hilft nicht, wenn das Handy an einer Wand hängt |
| **D Neigung vorab** | Winkel unten mit dem Lagesensor einstellen („12° nach unten“), dann hochziehen | klein; Schwenk nach links und rechts bleibt offen |
| **E Start ohne Hinlangen** | Bluetooth-Auslöser (Lauter-Taste gibt es schon für neue Teile) oder von selbst 10 s nach dem „Ding“ | klein |
| **F Testaufnahme** | einige Sekunden aufnehmen, auswerten, Ergebnis ansagen, Bild zum Nachsehen speichern | klein, sobald A steht; ohne A muss das Handy wieder herunter |
| **G Sprachbefehl** | „Prüfen“, „Start“ | mittel; Erkennung auf dem Gerät, bei Wind und 3 bis 5 m Abstand unsicher. Ein Auslöser ist zuverlässiger |
| **H Livebild auf zweitem Gerät** | am bequemsten | groß; braucht die Berechtigung INTERNET, die die App bewusst nicht hat |
| **I Wache beim Aufnehmen** | Ton, wenn das Handy abrutscht (Lagesensor) | klein, später |

## Vorschlag für den Ablauf

1. Unten „Einrichten“ antippen, Neigung einstellen (D), Handy aufhängen.
2. Die App sucht laufend die Linien und sagt an, was fehlt (B, C). Passt alles 3 s lang: „Ding“ und Ansage von Höhe und Genauigkeit.
3. Auslöser oder von selbst: Aufnahme beginnt (E). Die gefundene Lage wird mit dem Video gespeichert, das Einpassen entfällt oder ist nur noch ein Bestätigen.

„Passt“ heißt: Deckung ab 0,55, alle vier Grund- und Aufschlaglinien und beide Seitenlinien im Bild, Kamera gerade, 1 bis 8 m hoch.

## Versuch am PC (Skript nicht eingecheckt)

- **Verfahren:** Neigung, Rollwinkel und Brennweite kennt das Handy (hier nachgestellt: bekannte Werte plus Zufallsfehler, 0,6°, 0,3°, 2 %). 100000 zufällige Standorte bewerten, die besten verfeinern, dann `calibrate_from_lines`. Bewertung: Wie viel heller ist es unter den Linien als daneben? Standorte außerhalb 0,8 bis 8 m Höhe und 2,5 bis 16 m Abstand fallen weg.
- **Halle NTRP (2,4 m hoch, blauer Platz):** 8 von 8 Bildern richtig, Höhe und Abstand auf 2 cm und 10 cm wie von Hand eingepasst, Deckung 0,85 bis 0,91, auch mit Spieler im Bild. In einer früheren Fassung ohne Lagesensor 0 von 4.
- **Sand 24 min (3,5 m) und eigene Halle (1,3 m, blasse Linien):** 0 von 16. Es kam aber auch kein falsches „passt“. Ohne die Grenzen für Höhe und Abstand gab es falsche.
- **Die Feinanpassung ist nicht das Problem:** Von der bekannten Kamera aus rastet sie in allen drei Videos ein (Deckung 0,75 bis 0,88). Es fehlt die grobe Suche bei blassen Linien. Auf Sand trennt der Blaukanal besser als die Helligkeit.
- **Nächste Versuche:** mehrere Bilder mitteln (Spieler verschwinden), Blaukanal, Netz als Hilfe, der Platzfinder von Teniq-1 (Apache-2.0, siehe [RECHERCHE_OPEN_SOURCE.md](RECHERCHE_OPEN_SOURCE.md)), zuletzt ein kleines Netz für die Eckpunkte.
- **Notnagel:** Platz einmal von Hand einpassen und merken; beim nächsten Mal am selben Platz sucht die App nur in der Nähe.

## Was dafür fehlt

Bilder vom S23 aus der gewünschten Höhe, je Platz einige Sekunden Aufnahme, leer und mit Spielern. Alle bisherigen Videos sind höchstens 3,5 m hoch.
