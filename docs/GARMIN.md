# Garmin-Uhr zu Ballistic – Übergabe für einen eigenen Chat

Stand 29.12.2026. **Nur Ideen und Recherche, nichts umgesetzt.** Der Nutzer will das Thema in einem eigenen Chat durcharbeiten.

## Für den neuen Chat

1. Mit dem Nutzer Deutsch sprechen, kurz und ohne Fachsprache. Zuerst diese Datei lesen, dann den Anfang von [UEBERGABE.md](UEBERGABE.md) (Ziel, Entscheidungen, „Was es gibt“).
2. **Zweig:** Solange 0.44.1 nicht im Hauptbranch `claude/clever-bell-tx5c81` ist, liegt der neueste Stand auf `claude/relaxed-brown-79lf9d`. Von dort einen eigenen Zweig beginnen. In den Hauptbranch erst nach dem Ja des Nutzers.
3. Zuerst die offenen Fragen unten klären und einen Ablauf vorschlagen, dann der kleine Versuch (Stufe 0). Erst danach eine richtige Uhr-App.
4. Das Repo ist öffentlich: keinen Garmin-Entwicklerschlüssel, keine Zugangsdaten, keine echten Namen einchecken.

## Was der Nutzer möchte

- Die Uhr (**Garmin fēnix 7S**) zum Steuern verwenden, den **Spielstand anzeigen** und **eingeben**.
- Vorbild SwingVision mit der Apple Watch: Bei einem knappen Ball meldet die Uhr live, ob er **in oder out** war.

## Kurzfassung

| Wunsch | Geht das? | Woran es hängt |
|---|---|---|
| Spielstand anzeigen und zählen | wahrscheinlich gut | eigene Uhr-App; Verbindung am echten Gerät prüfen |
| Aufnahme starten, stoppen, Highlight merken | wahrscheinlich gut | wie oben; Aufnahme läuft heute nur bei offener App |
| „Letzten Ball prüfen“ auf Knopfdruck | denkbar, Antwort eher nach 10 s als sofort (geschätzt) | Auswerten während der Aufnahme ist nie gemessen, Linien müssen vorher eingepasst sein |
| Uhr vibriert von selbst bei jedem Aus | vorerst nicht | Rechenzeit, Wärme, Genauigkeit hinten |

**Der größte Nutzen ist nicht der Live-Ruf, sondern die Eingabe:** Die Auswertung bestimmt den Gewinner eines Punktes nur in rund 80 % der Fälle richtig (sieben Testvideos). Tippt der Spieler den Gewinner an der Uhr an, stimmen Spielstand, Breakbälle, Statistik und Highlights, ohne dass er nachher die Punkteliste berichtigt.

## Was über die Uhr bekannt ist

Garmins Entwicklerseiten sind in der Cloud-Umgebung gesperrt (`developer.garmin.com`, `forums.garmin.com`). Was unten mit „Suche“ steht, stammt aus Suchergebnissen und ist nicht an der Originalseite geprüft.

| Punkt | Stand | Quelle |
|---|---|---|
| Bildschirm fēnix 7S | rund, 240 × 240, Connect IQ API 5.2 | Suche: Garmin „Compatible Devices“ |
| Speicher je App | Uhr-App 768 KB, Datenfeld 256 KB | Suche: Garmin-Forum, für die fēnix-7-Reihe, nicht eigens für die 7S |
| Tennis-Aktivität aufzeichnen | `ActivityRecording` mit `Activity.SPORT_TENNIS` (Wert 8) | Suche: API-Doku; ab welcher API, ist dort widersprüchlich |
| Vibration | `Attention.vibrate`, bis zu 8 Abschnitte je Muster. **Einstellungen der Uhr gehen vor:** Sind Vibration oder Töne dort aus, bleibt die App stumm | Suche: API-Doku, Forum |
| Datenfeld in der normalen Tennis-Aktivität | eher nicht: Laut Forum darf es nur im Hintergrund funken, höchstens alle 5 Minuten. Die Doku nennt Datenfelder bei `Communications` trotzdem | Suche, widersprüchlich |
| Übertragungszeit | alte Berichte: 1 bis 2 s, auf einer Vivoactive 6 s. Mehr als eine Nachricht je Sekunde ging teils verloren. Für die fēnix 7S nichts gefunden | Suche: Forum |
| Zuverlässigkeit | Berichte über Uhren, die nach gekreuzten Nachrichten nichts mehr empfangen, während das Handy „gesendet“ meldet (Instinct 2) | Suche: Forum |
| Knöpfe | fünf Knöpfe und Touch; welche davon eine App belegen darf, ist zu prüfen | allgemeines Wissen |

**Am Handy** (Paket `com.garmin.connectiq:ciq-companion-app-sdk:2.4.0` von Maven Central, am 29.12.2026 selbst angesehen):
- Das Manifest verlangt **keine Internet-Berechtigung**. Unsere Regel „kein Internet“ bliebe also erhalten; der CI-Build prüft das ohnehin (`android.yml`).
- Es braucht die App **Garmin Connect** auf dem Handy, alles läuft über deren Dienst. Fehlt sie, bietet das Paket die Installation an.
- Vorhanden sind `sendMessage`, `registerForAppEvents`, `openApplication` (fragt auf der Uhr nach) und `getDeviceStatus`. Zu große Nachrichten lehnt es ab (`FAILURE_MESSAGE_TOO_LARGE`), die Grenze steht nicht dabei.
- Es gilt Garmins eigene SDK-Lizenz: als Abhängigkeit einbinden, nichts davon ins Repo kopieren.
- Eine aufgezeichnete Aktivität lädt Garmin Connect wie jede andere zu Garmin hoch. Das dem Nutzer sagen.

**Fertige Uhr-Apps** wie „Tennis Go“ oder „Tennis Studio“ zählen Punkte, sprechen aber nicht mit Ballistic. Sie taugen als Anschauung für die Bedienung.

## Was über „in oder out“ bekannt ist

- **SwingVision:** Laut App Store kann man an der Apple Watch Linienentscheidungen anfechten und sieht eine Zeitlupe. Der Gründer empfiehlt automatische Live-Rufe in einem Podcast nur für lockere Spiele; die Uhr dient zum Nachprüfen. Eine Vibration bei Aus ließ sich für SwingVision nicht belegen, eine andere App (Line Umpire) wirbt damit.
- **Bei uns geht live nicht einfach so:** Bei 120 Bildern/s gibt die Kamera des S23 ihre Bilder nur an den Videoencoder, nicht an die App (`CameraConstrainedHighSpeedCaptureSession`). Der Weg mit 30 Bildern/s live wäre stabil, ist aber deutlich ungenauer.
- **Möglicher Umweg (Idee, nicht ausprobiert):** Die fertig komprimierten Bilder laufen durch unseren Code (`FpsTest.CountingEncoder` → `Teilschreiber.bild`), mit einem Schlüsselbild je Sekunde. Die letzten 10 bis 15 s könnten zusätzlich im Speicher bleiben (60 MBit/s, also rund 110 MB für 15 s) und auf Knopfdruck sofort dekodiert und ausgewertet werden.
- **Rechenzeit:** Das S23 schaffte 102 Bilder/s, ohne nebenbei aufzunehmen. 5 s bei 120 Bildern/s wären also rund 6 s, dazu Laden und Übertragung. Mit laufender Aufnahme und warmem Handy eher mehr. **Nie gemessen.**
- **Genauigkeit:** Ein Bildpunkt Fehler macht an der hinteren Grundlinie 50 cm bei 1,3 m Kamerahöhe, 22 cm bei 3 m und 13 cm bei 5 m ([EINRICHTEN.md](EINRICHTEN.md)). Vorn ist es viel genauer. Die Uhr müsste deshalb auch „zu knapp“ sagen dürfen, wie die App heute.
- **Voraussetzung:** Die Platzlinien müssen vor dem Spiel eingepasst sein. Heute geschieht das nach der Aufnahme von Hand. „Linien selbst finden“ ([EINRICHTEN.md](EINRICHTEN.md)) gehört also vor diese Stufe.

## Vorschlag: Stufen

**Stufe 0 – kleiner Versuch auf der echten Uhr. Entscheidet, ob es weitergeht.**
Winzige Uhr-App und eine Testseite in der Kamera-App: Knopf an der Uhr → Handy bestätigt → Uhr vibriert und zeigt die Laufzeit. Gemessen wird 60 min lang auf dem Platz, während die Uhr eine Tennis-Aktivität aufzeichnet und das Handy mit 120 Bildern/s filmt: Laufzeit, verlorene Nachrichten, Abbrüche, Akku der Uhr, Bildlücken am Handy. Entfernung mitmessen, das Handy hängt bis zu 30 m weit weg.

**Stufe 1 – Zählen an der Uhr, auch ohne Handy.**
Die Uhr zählt selbst und merkt sich jeden Punkt mit Uhrzeit. Reißt die Verbindung ab, geht nichts verloren; übertragen wird, sobald sie wieder da ist, spätestens nach dem Match. Dazu zeichnet die App die Tennis-Aktivität auf, denn zwei Aktivitäten gleichzeitig gehen vermutlich nicht.

**Stufe 2 – Aufnahme steuern.**
Start, Stopp, neuer Teil, „Highlight merken“. Die Uhr zeigt: läuft, Dauer, Warnung bei Hitze oder wenig Speicher.

**Stufe 3 – Punkte der Uhr in der Auswertung verwenden.** Größter Nutzen.
Jeden Punkt der Uhr über die Zeit dem erkannten Ballwechsel zuordnen und als Angabe des Nutzers eintragen. Vorher prüfen: Uhrzeit von Uhr und Handy abgleichen, vergessene und doppelte Eingaben, Eingaben erst beim nächsten Aufschlag.

**Stufe 4 – „Letzten Ball prüfen“ auf Knopfdruck.**
Erst nach Stufe 0, nach einer Messung „auswerten während der Aufnahme“ und nach „Linien selbst finden“. Antwort: IN, OUT oder zu knapp, mit Abstand und Vibration.

**Automatisch bei jedem Aus vibrieren:** erst neu überlegen, wenn Stufe 4 schnell und verlässlich genug ist.

### Abkürzung zum Ausprobieren (Idee, nicht geprüft)
Garmin-Uhren können die Musik am Handy steuern. Gäbe sich Ballistic als Musikspieler aus (`MediaSession`), könnte die Uhr ganz ohne eigene App den Spielstand als Liedtitel zeigen, und „nächstes/voriges Lied“ wäre ein Punkt für den einen oder anderen. Umständlich zu bedienen, aber schnell gebaut. Damit ließe sich vorab sehen, ob das Zählen am Handgelenk im Spiel überhaupt Spaß macht.

### Bedienung, erster Entwurf
Im Spiel Knöpfe statt Touch (Schweiß, Bewegung). Die Bedeutung gibt es schon im Kern (`RemoteCommand`): Punkt Spieler 1, Punkt Spieler 2, Aufschlagfehler, rückgängig.

| Knopf | Kurz | Lang |
|---|---|---|
| oben | Punkt für mich | – |
| unten | Punkt für den Gegner | – |
| Start | Aufschlagfehler | Menü: Aufnahme, Match beenden |
| zurück | rückgängig | – |

Offen ist, wohin „Highlight“ und „Ball prüfen“ kommen. Jede Eingabe mit kurzer Vibration bestätigen, damit man nicht hinsehen muss.

## Wo es im Code andockt

| Was | Wo |
|---|---|
| Zählregeln mit Tiebreak und Rückgängig | `android/core`: `Scoring.kt` (`Match.apply`, `undo`, `replay`, `MatchAction.atMs` für die Uhrzeit). In Monkey C (Sprache der Uhr) neu zu schreiben; `CoreTest.kt` als Vorlage für die Prüfungen |
| Befehle eines Fernauslösers | `android/core`: `ClickDecoder.kt`, `RemoteCommand`; benutzt in `BallisticViewModel.remote` |
| Zwei getrennte Apps | Zähl-App `app.ballistic` (`android/ballistic/`) und Kamera-App `app.ballistic.probe` (`android/app/`). Vorschlag: Die Uhr spricht mit der Kamera-App, denn dort laufen Aufnahme und Auswertung |
| Aufnahme | `MainActivity.kt` (Knöpfe, Lauter-Taste beginnt einen neuen Teil), `FpsTest.kt`, `Teilschreiber.kt` |
| Angaben des Nutzers je Punkt | `Wertung.kt`: `setze` (Gewinner), `setzeAufschlag`, `setzeEnde`, `setzeFavorit` (Highlight). Die Punkte der Uhr sollten denselben Weg nehmen |
| Wann eine Aufnahme begann | bisher nur im Dateinamen, sekundengenau (`ballistic_JJJJMMTT_HHMMSS_001.mp4`). Für Stufe 3 genauer festhalten |

Die Uhr-App bekäme einen eigenen Ordner, etwa `garmin/`.

## Bauen und aufspielen

- Uhr-Apps schreibt man in **Monkey C** mit Garmins kostenlosem Connect IQ SDK. Die Gerätedateien lädt der SDK Manager, dafür braucht es ein Garmin-Konto (Suche).
- Aufspielen ohne Store: `.prg` per USB in den Ordner `GARMIN/APPS` der Uhr kopieren (Suche: Garmins Anleitung).
- **In der Cloud geht das heute nicht:** `developer.garmin.com` ist gesperrt, und die Gerätedateien brauchen eine Anmeldung. Zwei Wege: am PC des Nutzers bauen (Visual Studio Code mit Garmins Erweiterung), oder die Adresse in der Umgebung freigeben und klären, ob der Bau ohne Anmeldung geht.
- Den Entwicklerschlüssel einmal erzeugen, sicher aufheben und nie einchecken. Passwörter gehören nicht in den Chat.

## Offene Fragen an den Nutzer

1. Ist es die **fēnix 7S oder die 7S Pro**? Hier schrieb der Nutzer 7S, in [PLAN.md](PLAN.md) steht 7S Pro. Es sind verschiedene Geräte im SDK.
2. Zeichnest du Tennis heute mit der Uhr auf, und soll das weiter in Garmin Connect erscheinen?
3. Was ist wichtiger: mitzählen oder „Ball prüfen“? Vorschlag: mitzählen.
4. Zählst du auch für den Gegner, und würdest du nach **jedem** Punkt drücken?
5. Hast du einen PC, an dem du die Uhr per USB anschließen und Garmins Programm installieren kannst?
6. Trägst du die Uhr am Schlagarm? (Bedienung und Erschütterung)
7. Spielst du Turniere oder Mannschaft? Dann vorher prüfen, ob Uhr und Hinweise dort erlaubt sind.

## Quellen (über Suche gefunden, vor dem Bauen im Original lesen)

- Garmin: [Compatible Devices](https://developer.garmin.com/connect-iq/compatible-devices/), [Communications](https://developer.garmin.com/connect-iq/api-docs/Toybox/Communications.html), [ActivityRecording](https://developer.garmin.com/connect-iq/api-docs/Toybox/ActivityRecording.html), [Attention](https://developer.garmin.com/connect-iq/api-docs/Toybox/Attention.html), [App Types](https://developer.garmin.com/connect-iq/articles/connect-iq-basics/App_Types.html), [Mobile SDK für Android](https://developer.garmin.com/connect-iq/core-topics/mobile-sdk-for-android/), [erste App](https://developer.garmin.com/connect-iq/connect-iq-basics/your-first-app/)
- Forum: [Übertragung zu langsam](https://forums.garmin.com/developer/connect-iq/f/discussion/316906/sending-data-from-android-to-watch-is-too-slow), [BLE echt und simuliert](https://forums.garmin.com/developer/connect-iq/f/discussion/2449/ble-simulation-vs-actual-ble), [Nachrichten je Sekunde](https://forums.garmin.com/developer/connect-iq/f/discussion/162925/maximum-amount-of-messages-per-second-over-ble-connection), [gekreuzte Nachrichten, Instinct 2](https://forums.garmin.com/developer/connect-iq/i/bug-reports/instinct-2-watch-app-stops-drawing-and-stops-receiving-phone-messages-iq-when-phone-and-watch-messages-cross)
- SwingVision: [App Store](https://apps.apple.com/us/app/swingvision-tennis-pickleball/id989461317), [Podcast mit dem Gründer](https://secondservepodcast.com/2025/10/16/ep-292-disputed-line-calls/); zum Vergleich [Line Umpire](https://apps.apple.com/sz/app/line-umpire/id1592978649)
