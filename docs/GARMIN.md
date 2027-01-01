# Garmin-Uhr zu Ballistic – Übergabe für einen eigenen Chat

Stand 31.12.2026. **Fragen beantwortet, Angaben zur Uhr bei Garmin nachgelesen, Versuchs-App für die Uhr geschrieben (Stufe 0).** Der Nutzer hat Ablauf und Knöpfen zugestimmt. Am 30.12. am PC des Nutzers gebaut (SDK 9.3.1) und aufgespielt. **Sie läuft auf der echten Uhr**, siehe „Ergebnis vom 30.12.“ bei Stufe 0. Die Uhr ist die 7S ohne „Pro“ (006-B3905-00), Firmware 28.08, Connect IQ 6.0.4. Absturzberichte: `GARMIN/APPS/LOGS/CIQ_LOG.yml` auf der Uhr, mit Datei und Zeile. **Die Testseite in der Kamera-App gibt es** (0.44.1-uhr1), und **die echte Uhr überträgt an sie** (30.12.2026, siehe „Ergebnis der Übertragung“). **Stufe 3 ist eingebaut** (0.44.1-uhr2): Punkte der Uhr in die Punkteliste übernehmen. **Stufe 2 ist eingebaut** (0.44.1-uhr3, dazu die Uhr-App neu aufspielen): Aufnahme von der Uhr aus steuern und ein Kamerabild holen; **läuft an der echten Uhr** (31.12.2026, siehe „Ergebnis der Stufe 2“). **Neu in 0.44.1-uhr4** (nur die Kamera-App, die Uhr-App bleibt): Aufnehmen bei ausgeschaltetem Bildschirm, kleinere Dateien, Wahl 120 oder 60 Bilder ([AUFNAHME.md](AUFNAHME.md)); nach dem Bericht des Nutzers geht das am S23 zu Hause. **Neu in 0.44.1-uhr5** (dazu die Uhr-App neu aufspielen): Die Pause hält auch das Video an, und Netzroller werden nicht mehr als 2. Aufschlag gezählt; an der echten Uhr noch nicht ausprobiert. **0.44.1-uhr6** (nur die Kamera-App): alle Teile eines Spiels zusammen auswerten. **0.44.1-uhr7** (nur die Kamera-App): jedes Kamerabild als eigene Benachrichtigung. **Uhr-App Fassung 6:** Speichern stoppt auch das Video. **0.44.1-uhr8** (nur die Kamera-App): fragt nach dem Auswerten, ob die Punkte der Uhr übernommen werden sollen. Als Nächstes: das, dann ein echtes Spiel mit Video und Uhr zugleich.

## Für den neuen Chat

1. Mit dem Nutzer Deutsch sprechen, kurz und ohne Fachsprache. Zuerst diese Datei lesen, dann den Anfang von [UEBERGABE.md](UEBERGABE.md) (Ziel, Entscheidungen, „Was es gibt“).
2. **Zweig:** Alles zur Uhr liegt auf `claude/exciting-shannon-l4uwa6` (Stand 30.12.2026), dort weitermachen. Zum Rest der App: Solange 0.44.1 nicht im Hauptbranch `claude/clever-bell-tx5c81` ist, liegt der neueste Stand auf `claude/relaxed-brown-79lf9d`. In den Hauptbranch erst nach dem Ja des Nutzers.
3. Die Fragen sind beantwortet (unten). Die Versuchs-App liegt in `garmin/versuch`, Anleitung und Testliste in [ANLEITUNG.md](../garmin/ANLEITUNG.md). Sie läuft auf der Uhr. Die Testseite in der Kamera-App läuft mit ihr zusammen.
4. Das Repo ist öffentlich: keinen Garmin-Entwicklerschlüssel, keine Zugangsdaten, keine echten Namen einchecken.

## Was der Nutzer möchte

- Die Uhr (**Garmin fēnix 7S Sapphire Solar**) zum Steuern verwenden, den **Spielstand anzeigen** und **eingeben**.
- Vorbild SwingVision mit der Apple Watch: Bei einem knappen Ball meldet die Uhr live, ob er **in oder out** war. **Für später**, nicht am Anfang.

## Kurzfassung

| Wunsch | Geht das? | Woran es hängt |
|---|---|---|
| Spielstand anzeigen und zählen | wahrscheinlich gut | eigene Uhr-App; Verbindung am echten Gerät prüfen |
| Aufnahme starten, stoppen, Highlight merken | wahrscheinlich gut | eingebaut, ab 0.44.1-uhr4 auch bei ausgeschaltetem Bildschirm |
| „Letzten Ball prüfen“ auf Knopfdruck | denkbar, Antwort eher nach 10 s als sofort (geschätzt) | Auswerten während der Aufnahme ist nie gemessen, Linien müssen vorher eingepasst sein |
| Uhr vibriert von selbst bei jedem Aus | vorerst nicht | Rechenzeit, Wärme, Genauigkeit hinten |

**Der größte Nutzen ist nicht der Live-Ruf, sondern die Eingabe:** Die Auswertung bestimmt den Gewinner eines Punktes nur in rund 80 % der Fälle richtig (sieben Testvideos). Tippt der Spieler den Gewinner an der Uhr an, stimmen Spielstand, Breakbälle, Statistik und Highlights, ohne dass er nachher die Punkteliste berichtigt.

## Was über die Uhr bekannt ist

Garmins Entwicklerseiten und Forum sind seit dem 29.12.2026 in der Umgebung „Standard“ freigegeben. „Garmin“ heißt: dort im Original gelesen. „Forum“ heißt: Berichte von Nutzern, an unserer Uhr nicht geprüft.

| Punkt | Stand | Quelle |
|---|---|---|
| Gerät | Kennung `fenix7s`, rund, 240 × 240, 64 Farben, Touch, Connect IQ API 5.2. Die 7S Pro heißt `fenix7spro` und hat dieselben Eckdaten; für beide zu bauen kostet fast nichts. Erkennbar ist die Pro an der eingebauten LED-Leuchte | Garmin; Leuchte: Testberichte |
| Speicher je App | Uhr-App 768 KB, Datenfeld 256 KB; gespeicherte Werte je 32 KB | Garmin |
| Knöpfe | `up`, `down`, `enter` (Start), `esc` (zurück), dazu `menu`. Der Lichtknopf ist nicht dabei. `menu` ist vermutlich „oben lang“, am Gerät prüfen | Garmin |
| Tennis aufzeichnen | `ActivityRecording.createSession` mit `Activity.SPORT_TENNIS` (8, ab API 3.2). Nur Uhr-Apps dürfen aufzeichnen; landet in Garmin Connect | Garmin |
| Neben Garmins Tennis-Aktivität laufen | **Als normale App nach den Berichten nicht.** Garmin beschreibt nur den Start aus der Übersichtsliste („Glance“) während einer Aktivität, dann beendet die Uhr die App nach einer Weile | Garmin, Forum |
| Datenfeld in Garmins Aktivität | Darf ab API 5.0 auch im Vordergrund funken. Bekommt aber keine Knöpfe, höchstens Antippen, und das ging in einem Bericht auf der fēnix 7X nicht (Forerunner 955: ja) | Garmin, Forum |
| **App verlassen** | Geht man auf der fēnix 7 aus einer Uhr-App zum Zifferblatt, wird sie beendet und die Aufzeichnung gespeichert. Garmin führt den Fehler als „Acknowledged“ (Epix 2, fēnix 7) | Forum |
| Uhr ablegen | Auf Forerunner 265 und 970 beendet das eine aufzeichnende App; ohne Aufräumen in `onStop` hing die 265 bis zum Neustart. Für die fēnix 7S nichts gefunden | Forum |
| Trainingswerte (Trainingseffekt, Belastung) | widersprüchlich, ob sie bei fremden Apps erscheinen. In Stufe 0 mit einer normalen Aufzeichnung vergleichen | Forum |
| Touchscreen | lässt sich für die App abschalten (`WatchUi.configureTouchEvents`), gegen Schweiß und Ärmel. Wir lassen ihn an, aber nur Wischen nach oben und unten blättert zur Seite mit den Werten; Punkte gibt es allein mit den Knöpfen. Die Einstellung geht **erst im Vordergrund**: in `onStart` stürzt die App ab (7S des Nutzers, 30.12.2026), deshalb rufen wir sie nicht auf. Nach rechts wischen melden manche Uhren als „zurück“, das fängt `Tasten.onKey` ab | Garmin |
| Vibration | `Attention.vibrate`. Einstellungen der Uhr gehen wohl vor | Forum |
| Nachrichten | Briefkasten: Was für die App ankommt, wartet, bis sie es abholt. In Gegenrichtung muss die Uhr selbst merken, was noch nicht bestätigt ist | Garmin |
| Übertragungszeit | 2 bis 3 s in einem alten Bericht (fēnix 6X Pro). Für die fēnix 7S nichts gefunden | Forum |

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

**Grundsatz:** Die Uhr zählt und merkt sich alles selbst. Die Verbindung zum Handy muss nur irgendwann einmal klappen, spätestens nach dem Match. Damit hängt der größte Nutzen (Stufe 3) nicht an einer stabilen Funkverbindung.

**Stufe 0 – kleiner Versuch auf der echten Uhr. Entscheidet, ob es weitergeht.**
Winzige Uhr-App und eine Testseite in der Kamera-App. Zu Hause prüfen: Kommen alle vier Knöpfe an, auch schnell hintereinander? Vibriert sie? Landet die Aufzeichnung als Tennis in Garmin Connect, und fehlt etwas gegenüber sonst? Was passiert beim Wechsel zum Zifferblatt und beim Ablegen? Kommen die Eingaben am Handy an, auch nach einer Unterbrechung, und wie weit gehen die Uhrzeiten auseinander?
Laufzeit, Abbrüche und Reichweite (Handy bis zu 30 m weg, filmt mit 120 Bildern/s) beim nächsten Spielen nebenbei mitschreiben. Das zählt erst für Stufe 2.

**Stand:** Uhr-App fertig zum Ausprobieren (`garmin/versuch`): **echter Tennis-Spielstand** (Wunsch des Nutzers vom 30.12.2026, `Zaehler.mc`; Aufschläger wird vor dem Start gefragt, links steht immer der Nutzer), vier Knöpfe, Menü, Vibration, Aufzeichnung, Weiterzählen nach einem Abbruch, Übertragung mit Bestätigung. Das Nachrichtenformat steht oben in `Handy.mc`. 

**Testseite in der Kamera-App** (30.12.2026): Technik → „Garmin-Uhr (Versuch)“. Zeigt, ob Garmin Connect und die Uhr da sind, den Stand und jede Eingabe mit Uhrzeit und Verzögerung; „Bericht teilen“ gibt alles als Text. Die Verbindung beginnt erst mit dem Öffnen des Fensters und bleibt dann auch während der Aufnahme.
- `Uhrpost.kt` nimmt an, speichert (`filesDir/uhr`) und bestätigt erst danach; `Uhrdienst.kt` hält die Verbindung und schreibt mit; `Garminfunk.kt` ist die einzige Datei, die Garmins Paket kennt; `Uhrfenster.kt` zeigt es an. Gezählt wird mit `:core`.
- Geprüft mit den Nachrichten der nachgemachten Uhr (`garmin/pruefen/nachrichten.js`: zwei Matches mit Funklöchern, Neustart und verlorenen Antworten): Jede Eingabe kommt genau einmal an, der Stand stimmt nach jeder. Garmins echtes Paket lief nur ohne Garmin Connect, dort kommt ein Hinweis.

**Ergebnis der Übertragung** (30.12.2026, S23 und fēnix 7S, zu Hause, Bericht des Nutzers):
- Garmin Connect gibt die Nachrichten der **selbst aufgespielten** App weiter. 118 Eingaben, keine fehlt, keine doppelt. Der Stand im Bericht stimmt mit den Eingaben überein (mit Zurück, Doppelfehlern, Einstand und Vorteil von Hand nachgezählt).
- **Nachholen:** Die 79 Eingaben der früheren Versuche kamen beim ersten Verbinden von selbst nach, 10 alle 2 s. Dabei liefen auf der Testseite alte Stände durch, während das neue Match schon begonnen hatte. Seitdem steht dort „Nachgeholt: Das ist der Stand von … Uhr“ (noch nicht am Handy des Nutzers).
- **Dauer:** einzelne Eingaben in höchstens 1 s, bei schnellem Drücken 2 bis 4 s, weil immer nur eine Nachricht unterwegs ist. Für die Auswertung zählt die Uhrzeit der Uhr, nicht die Ankunft.
- **Uhrzeiten:** Handy 1,6 s voraus, Übertragung und das Abschneiden auf ganze Sekunden eingerechnet.
- Noch offen: Bluetooth mitten im Match weg und wieder da, Reichweite auf dem Platz, Verhalten während einer Aufnahme.

- Vorher war das unklar. Im Forum gibt es [Berichte, dass nichts ankommt](https://forums.garmin.com/developer/connect-iq/i/bug-reports/phone-app-messages-communication-with-android-sdk-doesn-t-work), und andere, dass es geht.

**Wieder ausbauen** (Wunsch des Nutzers: muss leicht gehen): in `android/app/build.gradle.kts` den Block „Garmin-Uhr“, den Ordner `android/app/src/uhr`, die drei Zeilen mit `// Garmin-Uhr` in `VideoActivity.kt` und in `MainActivity.kt` alles mit „Garmin-Uhr“ löschen (`fuerDieUhr`, die einzelnen Zeilen mit `// Garmin-Uhr`, den Knopf samt Kommentar darüber), dazu in `Punkteliste.menue` den Eintrag „Punkte von der Garmin-Uhr“ und im `Geraetetest.kt` die Stellen mit „Garmin-Uhr“. Damit ist nichts mehr davon zu sehen, und alles übersetzt (ausprobiert). `standbild` in `FpsTest.kt` und `Rekorder` und `datei` in `Teilschreiber.kt` bleiben dann unbenutzt stehen und stören nicht. Ganz weg ist es, wenn auch die wenigen Zeilen zu `Angabe.uhr` verschwinden (`Uhrteil` in `Punktetafel.kt`; `uhr`, `alleAngaben` und `ersetze` in `Wertung.kt`; `uhr` in `Punkteliste.kt`): Dafür den Commit zu Stufe 3 zurücknehmen. Schon Übernommenes gilt danach als Angabe des Nutzers. In `garmin/pruefen` fallen dann `nachrichten.js` und sein Test weg. Die `versionCode` ist absichtlich gleich geblieben, so lässt sich am Handy die Fassung ohne Uhr einfach darüber installieren.

**Ergebnis vom 30.12.2026 auf der Uhr des Nutzers:**
- Gut: schnelles Drücken (8-mal, nichts verloren), langer Druck links Mitte nur Menü, Zählen, Vibration, Wischen, Uhr eine Minute ablegen.
- Langer Druck: rechts oben zählt nichts und beendet nichts. Links unten öffnet die Uhr ihren **Musikplayer**; geht man dort in die Bibliothek, will sie unsere App schließen. Den Nutzer stört das nicht, er hört beim Tennis keine Musik. Links oben das übliche Menü der Uhr.
- Unterbrechung: Die Einheit war sofort in Garmin Connect, der Stand blieb, rechts oben ging es weiter. Die **Zeit begann neu**; seitdem zählt `Aufzeichnung.dauerMs` sie zusammen (noch nicht wieder aufgespielt). In Garmin Connect bleiben es zwei Einheiten, Puls und Kalorien zählen je Einheit.
- Noch offen: 10 Minuten draußen aufzeichnen (auf den ersten Blick gut), Vergleich mit einer früheren Einheit, Ablesen in der Sonne.

Geprüft wird ohne Garmins Baukasten: `garmin/pruefen` übersetzt den Code nach JavaScript und spielt ihn auf einer nachgemachten Uhr durch (`npm install && npm test`), auch die Testspiele der Zähl-App (`golden_matches.json`); `node api.js` vergleicht alle benutzten Namen mit Garmins Seiten. Den Baukasten selbst nicht in die Cloud laden: Wer ihn lädt, nimmt Garmins Vertrag an, das macht der Nutzer an seinem PC.

**Stufe 1 – Zählen an der Uhr, auch ohne Handy.** Steckt schon in der Versuchs-App; offen sind die Erfahrungen von der echten Uhr.
Die Uhr zählt selbst, zeigt den Stand und speichert **jede Eingabe sofort** mit Uhrzeit, denn die App kann jederzeit beendet werden. Beim nächsten Start geht es mit demselben Stand weiter. Dazu zeichnet sie die Tennis-Aktivität auf, **im selben Umfang wie Garmins eigene** (Wunsch des Nutzers): Puls messen und anzeigen, Kalorien, Trainingseffekt und GPS (seine bisherigen Tennis-Einheiten haben eine Karte). `Activity.Info` gibt all das auf der fēnix 7S her; was in Garmin Connect fehlt, zeigt Stufe 0.

**Stufe 2 – Aufnahme steuern.**
**Eingebaut in 0.44.1-uhr3** (Wunsch des Nutzers: Das Handy hängt hoch). Offen: die Dauer.
Links Mitte lang → „Video starten“ und „Kamerabild“ (im Spiel steht „Pause“ darüber); läuft es, „Neuer Teil“ und „Video stoppen“ (mit Rückfrage). Unten in der Anzeige steht, was gerade ist.
- **„Video läuft“ steht erst da, wenn am Handy eine Datei wächst.** Gut vibriert lang und kurz, schlecht dreimal lang. Endet die Aufnahme, ohne dass die Uhr es wollte, steht 5 min lang „Video ist aus!“ da. Hitze und wenig Speicher (unter 5 GB) meldet sie auch.
- **Ein Befehl verfällt:** Das Handy führt ihn nur aus, solange er jünger als 12 s ist, und nur einmal. Nach 16 s sagt die Uhr „Keine Antwort“. So geht nie später von selbst etwas los.
- **Nur die Uhr fragt, das Handy antwortet.** In Garmins Forum bleiben Uhren hängen, wenn sich Nachrichten [kreuzen](https://forums.garmin.com/developer/connect-iq/i/bug-reports/instinct-2-watch-app-stops-drawing-and-stops-receiving-phone-messages-iq-when-phone-and-watch-messages-cross); streng abwechselnd liefen dort 57 min fehlerfrei. Während der Aufnahme fragt sie alle 30 s nach, ohne Aufnahme gar nicht. Zahlen und Texte stehen in `Fernbedienung.mc` und gleich benannt in `Fernbedienung.kt`.
- **Voraussetzung:** Die Kamera-App steht auf der Seite „Aufnehmen“. Ab 0.44.1-uhr4 darf der Bildschirm dabei aus sein: Der `Aufnahmedienst` beginnt, solange die Seite zu sehen ist (wenn der Nutzer die Uhr einmal verbunden hat), und wartet höchstens zwei Stunden auf einen Start. Wer mit Home hinausgeht, beendet das Warten, eine laufende Aufnahme nicht.
- **Kamerabild als Benachrichtigung** (Idee des Nutzers): Das Handy nimmt kurz auf, holt daraus ein Bild (gleicher Ausschnitt wie das Video) und schickt es als Benachrichtigung mit Bild. Uhren der fēnix-7-Reihe zeigen solche Bilder [laut Forum](https://forums.garmin.com/outdoor-recreation/outdoor-recreation/f/fenix-7-series/353316/added-the-ability-to-display-images-within-smart-notifications-android-only) an, sobald auch das Handy sie zeigt. Der Weg über die Uhr-App scheidet aus: Sie kann [keine fertigen Bilder annehmen](https://forums.garmin.com/developer/connect-iq/f/discussion/382118/no-solution-to-transfer-jpg-png-image-from-companion-app-to-the-watch-app), man müsste Punkt für Punkt zeichnen. Geht nur, solange kein Video läuft.
  **Nur das erste Bild erschien an der Uhr** (Bericht des Nutzers, 31.12.2026): Bis uhr6 nahm die App die vorige Benachrichtigung zurück und schickte die neue sofort unter derselben Nummer und mit demselben Text. Ab 0.44.1-uhr7 hat jedes Bild eine eigene Nummer und die Uhrzeit im Titel, und das vorige bleibt noch stehen. **An der Uhr bestätigt** (01.01.2027): Drei Bilder nacheinander kommen alle an.
- **Verbindung:** Hat der Nutzer die Uhr einmal verbunden, verbindet sich die App bei jedem Start von selbst, bis er „Trennen“ tippt. Auf der Seite „Aufnehmen“ steht, ob die Uhr da ist.

**Pause mit Video** (Wunsch des Nutzers, Uhr-App vom 31.12.2026):
- Menü → „Pause“ steht im Spiel ganz oben. Sie hält die Aufzeichnung an, ohne zu speichern, wie bei Garmins Aktivitäten. Lief das Video oder startete es gerade, stoppt es mit, und unten steht „Video wartet“. „Weiter“ (auch rechts oben) startet es wieder. Wer das Video selbst gestoppt hat, bei dem bleibt es aus.
- Jede Pause ergibt eine neue Videodatei. Nach „Weiter“ dauert es ein paar Sekunden; „Video läuft“ abwarten.
- Geht es weiter, bevor das Handy die alte Datei abgeschlossen hat, wartet der Start (`Spiel.startFolgt`). Sonst hielte das Handy das alte Video für das neue.
- Dass das Video wartet, ist gespeichert (`videoWartet`) und übersteht ein Ende der App. **Grenze von Garmin:** Verlässt man die App in der Pause, ist sie beendet und die Einheit gespeichert. „Später fortsetzen“ gibt es für eigene Apps nicht.
- **Speichern und Verwerfen stoppen auch das Video** (Wunsch des Nutzers zum Speichern, Uhr-App ab Fassung 6). Klappt es nicht gleich, versucht es die Uhr noch dreimal, und sobald ein fehlendes Handy wieder da ist (`Spiel.pruefeVideoende`). Weiß die Uhr nach einem Neustart der App nichts vom Video, sagt es ihr die Antwort auf „Ende“. Solange das Video nicht aus ist, fragt sie vor dem Schließen nach. An der echten Uhr noch nicht ausprobiert.

**Ergebnis der Stufe 2 an der echten Uhr (31.12.2026, zu Hause):**
- Video starten, „Video läuft“, „Neuer Teil“ (danach „Teil 2“) und die Anzeige „Garmin-Uhr verbunden“ gehen.
- **Kamerabild kommt an**, es dauert etwas, reicht aber zum groben Ausrichten. Der Ausschnitt ist quasi derselbe wie im Video.
- Bluetooth am Handy aus: „Handy fehlt“. Wieder an, nach etwas Warten: „Handy hat alles“, und die Punkte sind nachgeholt.
- „Video starten“, während die Kamera-App nicht lief: nach einiger Zeit dreimal Vibrieren und die Meldung, dass es nicht ging.
- **Noch offen:** das Kamerabild mitten in einer Aufzeichnung, Reichweite auf dem Platz, ein ganzes Spiel mit Video und Uhr, die Pause mit Video.
- Aufnahme bei ausgeschaltetem Bildschirm (uhr4), mit Stoppen und Neustart von der Uhr: ging nach dem Bericht des Nutzers.

**Stufe 3 – Punkte der Uhr in der Auswertung verwenden.** Größter Nutzen. **Eingebaut in 0.44.1-uhr2**, bisher nur an nachgespielten Matches gemessen.
Punkteliste → drei Punkte → „Punkte von der Garmin-Uhr“. Das Blatt zeigt vorher, was dabei herauskommt; „Entfernen“ macht alles rückgängig.
- **Die App fragt von selbst** (Wunsch des Nutzers, ab 0.44.1-uhr8): Wurde während des Videos an der Uhr gezählt, steht nach dem Auswerten und beim Öffnen da, wie viele Punkte von wann bis wann, und ob sie übernommen werden sollen (`Uhrblatt.biete`). Passt nichts zusammen, sagt sie auch das. Andere Fragen (Namen, wer ist wer) kommen zuerst. Nach „Nein“ oder „OK“ erst wieder, wenn neu ausgewertet wurde oder von der Uhr noch etwas kam. Am S23 des Nutzers erscheint die Frage (01.01.2027); ob die übernommenen Punkte stimmen, steht noch aus.
- **Noch nicht gebaut**, dem Nutzer vorgeschlagen: eine Liste aller Eingaben der Uhr mit ihrer Stelle im Video. Er wollte erst den Hinweis.
- **Übernommen werden** Gewinner, 2. Aufschlag (wenn der Fehler gedrückt wurde), von wo aufgeschlagen und wann die Seite gewechselt wurde, dazu der Stand am Anfang des Videoteils. Was das Video zu viel erkannt hat, zählt nicht mehr; was es übersehen hat, kommt mit geschätzter Zeit und „?“ dazu.
- **Was der Nutzer in der Liste selbst angibt, geht immer vor** und bleibt auch beim Entfernen. Unsicheres hat ein „?“ und kommt mit „Prüfen“ an die Reihe; den Gewinner antippen bestätigt es.
- **Vergessen und nachgetragen** (Frage des Nutzers): Jeder Punkt wird dort eingeordnet, wo er mit allen anderen zusammen am besten passt (`Abgleich`: Zeit, Reihenfolge, Aufschlaghälfte, Aufschläger, Gewinner laut Ball). „Zurück“ und neu eingegeben: Was schon da war, behält seine Zeit (`Uhrpunkt.aus`).
- **Wann das Video begann** (`Videobeginn`): Dateiname (bei unseren Aufnahmen nur Teil 001), sonst der Eintrag in der Galerie, sonst die Zeit im Video. Mehrere Möglichkeiten werden probiert. Sind weniger als 70 % der Zuordnungen sicher, gilt das Match als unpassend. Schon 15 s daneben stören deutlich.

Gemessen (`AbgleichTest`, `UhrangabenTest`; Gewinner, Dauer und Pausen aus vier echten Matches, Vertippen, Vergessen und Fehler des Videos erfunden, je 32 Matches):

| Der Nutzer | Gewinner richtig | falsch ohne „?“ | vergessene Punkte richtig |
|---|---|---|---|
| vergisst nichts | 99,7 % | 0,03 % | – |
| trägt gleich nach, **älteren zuerst** | 98,8 % | 0,4 % | 92 % |
| geht zurück und gibt alles neu ein | 98,6 % | 0,3 % | 88 % |
| trägt gleich nach, neueren zuerst | 97,7 % | 0,5 % | 76 % |
| trägt erst Punkte später nach | 97,7 % | 0,4 % | 75 % |
| trägt nie nach | 97,4 % | 0,6 % | 77 % |

Ohne Uhr sind es in denselben Matches rund 75 % und 80 „?“ je Match statt 15. Diese Matches haben keine Farben der Kleidung, echte Videos sind ohne Uhr also besser. Empfehlung an den Nutzer: beim Nachtragen in der gespielten Reihenfolge drücken. „Neuerer zuerst“ stärker auszuschließen, half kaum (92 → 94 %) und schadete den anderen Gewohnheiten.

**Netzroller** (Frage des Nutzers, ab 0.44.1-uhr5): Das Video sieht zwei Aufschläge und hält den Punkt für einen 2. Aufschlag. An der Uhr drückt man **nichts**, denn es bleibt der 1. Zwei Hinweise verwendet die App:
- „Fehler“ gedrückt und innerhalb von 12 s zurückgenommen, also vor dem nächsten Aufschlag: sicher ein 1. Aufschlag (`Uhrpunkt.versuch`).
- Nichts gedrückt: Das heißt Netzroller oder vergessener Fehler. Hat der Nutzer in diesem Match bei mindestens 85 % der Punkte mit zwei Aufschlägen einen Fehler eingegeben, gilt der 1. (`Uhrangaben.glaubtFehlern`). Falsches lässt sich in der Punkteliste ändern.

- **Drei Aufschläge** (Netzroller, dann ein Fehler, dann der 2.): Mit „Fehler“ einmal gedrückt richtig der 2.; an nachgespielten Matches 84 von 84.

Gemessen mit 5 % Netzrollern (Annahme, auch vor Fehlern), 1. oder 2. Aufschlag richtig, vorher → jetzt: drückt der Nutzer jeden Fehler 96,0 → 96,9 %, 95 % davon unverändert 95,9 %, 90 % davon 95,6 → 95,5 %, 60 % davon unverändert. **Wer nichts drückt, dessen Netzroller erkennt die App also nur zum Teil** (61 von 157, wenn er sonst jeden Fehler eingibt). Die Grenze 0,75 aus uhr5 sah zuerst besser aus, schadete an schwereren Testmatches aber dem, der jeden zehnten Fehler vergisst.

**Noch offen:** ein echtes Spiel mit Video und Uhr zugleich. Danach die geschätzten Häufigkeiten in `Abgleich` anpassen.

**Highlight und Seitenwechsel** (vom Nutzer am 01.01.2027 ausgewählt, Uhr-App ab Fassung 7, Kamera-App ab 0.44.1-uhr9; an der echten Uhr noch nicht ausprobiert):
- **Highlight** steht im Menü gleich unter „Pause“, auch in der Pause und nach dem Matchball. Die Uhr schickt nur den Zeitpunkt (Art 11), am Spielstand ändert er nichts. Die Kamera-App gibt beim Übernehmen dem letzten Punkt den Stern, dessen Aufschlag mindestens 3 s davor war (`Uhrangaben.highlights`). Es zählt das Video und nicht der letzte Druck, denn man kann das Highlight vor oder nach dem Punkt wählen. An nachgespielten Matches 480 von 488 beim richtigen Punkt.
- „Entfernen“ nimmt nur die Sterne weg, die von der Uhr kamen (`Uhrteil.stern`).
- **Seitenwechsel:** `Zaehler.seitenwechsel`, nach ungeraden Spielen, am Satzende nur bei ungerader Zahl an Spielen, im Tiebreak nach je sechs Punkten. Stimmt an allen Testspielen der Zähl-App mit deren Regeln überein.

**Weitere Vorschläge vom 01.01.2027** (dem Nutzer genannt, nicht ausgewählt, nichts gebaut):
- **Warnung, wenn der Akku des Handys zur Neige geht:** Bisher meldet die Uhr nur Hitze und wenig Speicher.
- **Ausrichten mit Meldung an der Uhr:** Findet die App die Linien selbst ([EINRICHTEN.md](EINRICHTEN.md)), könnte die Uhr vibrieren, wenn es passt, statt dass man das Kamerabild deutet.

**Stufe 4 – „Letzten Ball prüfen“ auf Knopfdruck.** Vom Nutzer auf später gelegt.
Erst nach Stufe 0, nach einer Messung „auswerten während der Aufnahme“ und nach „Linien selbst finden“. Antwort: IN, OUT oder zu knapp, mit Abstand und Vibration.

**Automatisch bei jedem Aus vibrieren:** erst neu überlegen, wenn Stufe 4 schnell und verlässlich genug ist.

### Abkürzung zum Ausprobieren (Idee, nicht geprüft)
Garmin-Uhren können die Musik am Handy steuern. Gäbe sich Ballistic als Musikspieler aus (`MediaSession`), könnte die Uhr ganz ohne eigene App den Spielstand als Liedtitel zeigen, und „nächstes/voriges Lied“ wäre ein Punkt für den einen oder anderen. Umständlich zu bedienen, aber schnell gebaut. Damit ließe sich vorab sehen, ob das Zählen am Handgelenk im Spiel überhaupt Spaß macht.

### Bedienung, erster Entwurf
Im Spiel Knöpfe statt Touch (Schweiß, Bewegung). Die Bedeutung gibt es schon im Kern (`RemoteCommand`): Punkt Spieler 1, Punkt Spieler 2, Aufschlagfehler, rückgängig.

| Knopf | Kurz | Lang |
|---|---|---|
| links Mitte (oben) | Punkt für mich | Menü: Pause (mit Video), Video starten und stoppen, neuer Teil, Kamerabild, Speichern |
| links unten (unten) | Punkt für den Gegner | – |
| rechts oben (Start) | Aufschlagfehler; der zweite zählt von selbst als Doppelfehler | – |
| rechts unten (zurück) | letzte Eingabe zurücknehmen | – |

Links oben ist das Licht, das kann eine App nicht belegen. „Zurück“ darf die App nie schließen. Der Weg zum Zifferblatt beendet sie, daher möglichst abfangen; ob das bei allen Tasten geht, zeigt Stufe 0.
Anzeige: Punkte groß, darunter Spiele und Sätze, wer aufschlägt, 1. oder 2. Aufschlag. Vor dem Match nur eine Frage: Wer schlägt zuerst auf?

Jede Eingabe mit kurzer Vibration bestätigen, damit man nicht hinsehen muss.

## Wo es im Code andockt

| Was | Wo |
|---|---|
| Zählregeln mit Tiebreak und Rückgängig | `android/core`: `Scoring.kt` (`Match.apply`, `undo`, `replay`, `MatchAction.atMs` für die Uhrzeit). In Monkey C (Sprache der Uhr) neu zu schreiben; `CoreTest.kt` als Vorlage für die Prüfungen |
| Befehle eines Fernauslösers | `android/core`: `ClickDecoder.kt`, `RemoteCommand`; benutzt in `BallisticViewModel.remote` |
| Zwei getrennte Apps | Zähl-App `app.ballistic` (`android/ballistic/`) und Kamera-App `app.ballistic.probe` (`android/app/`). Vorschlag: Die Uhr spricht mit der Kamera-App, denn dort laufen Aufnahme und Auswertung |
| Aufnahme | `MainActivity.kt` (Knöpfe, Lauter-Taste beginnt einen neuen Teil), `FpsTest.kt`, `Teilschreiber.kt` |
| Angaben des Nutzers je Punkt | `Wertung.kt`: `setze` (Gewinner), `setzeAufschlag`, `setzeEnde`, `setzeFavorit` (Highlight). Die Punkte der Uhr sollten denselben Weg nehmen |
| Wann eine Aufnahme begann | im Dateinamen, sekundengenau (`ballistic_JJJJMMTT_HHMMSS_001.mp4`), für die weiteren Teile im Eintrag der Galerie; siehe `Videobeginn` |

Die Uhr-App hat einen eigenen Ordner: `garmin/`. Alles zur Uhr in der Kamera-App liegt in `android/app/src/uhr`; dabei soll es bleiben, solange es ein Versuch ist.

## Bauen und aufspielen

- Uhr-Apps schreibt man in **Monkey C** mit Garmins kostenlosem Connect IQ SDK. Die Gerätedateien lädt der SDK Manager, dafür braucht es ein Garmin-Konto (Garmin).
- Aufspielen ohne Store: `.prg` per USB in den Ordner `GARMIN/APPS` der Uhr kopieren (Garmin). Die fēnix 7 verbirgt die Datei danach. Entfernen geht deshalb nicht über den Ordner, sondern an der Uhr im Connect IQ Store unter „Installiert“ oder mit Garmin Express ([Forum](https://forums.garmin.com/developer/connect-iq/f/discussion/391547/where-do-the-app-prg-files-go-now-on-the-devices)).
- **Gebaut wird am PC des Nutzers** (Ja vom 29.12.2026; Visual Studio Code mit Garmins Erweiterung). Der SDK Manager verlangt die Anmeldung mit dem Garmin-Konto, darum nicht in der Cloud.
- Den Entwicklerschlüssel einmal erzeugen, sicher aufheben und nie einchecken. Passwörter gehören nicht in den Chat.

## Antworten des Nutzers (29.12.2026)

1. **Uhr:** fēnix 7S Sapphire Solar.
2. **Aufzeichnung:** Tennis wird heute mit der Uhr aufgezeichnet und soll weiter in Garmin Connect landen. Unsere App übernimmt das.
3. **Bauen am PC und Aufspielen per USB:** ja.
4. **Wichtigstes Ziel:** mitzählen, damit die Videoauswertung davon profitiert. „Letzten Ball prüfen“ kommt später.
5. **Eingaben:** nach jedem Punkt der Gewinner und dazu jeder Aufschlagfehler. Der Spielstand soll sichtbar sein, und es braucht ein „Zurück“ bei Vertippern.
6. **Arm:** nicht der Schlagarm.
7. **Zählweise:** zwei Gewinnsätze, mit Vorteil, Tiebreak bei 6:6. Das ist die Voreinstellung in `MatchConfig`.
8. **Ohne Handy zählen:** ja, nach einem Abbruch wird nachgereicht und über die Uhrzeit zugeordnet.
9. **Turniere:** nein, nur Hobby.
10. **Garmins Seiten freigeben:** ja, erledigt.

## Quellen

- Garmin: [Compatible Devices](https://developer.garmin.com/connect-iq/compatible-devices/), [Communications](https://developer.garmin.com/connect-iq/api-docs/Toybox/Communications.html), [ActivityRecording](https://developer.garmin.com/connect-iq/api-docs/Toybox/ActivityRecording.html), [Attention](https://developer.garmin.com/connect-iq/api-docs/Toybox/Attention.html), [App Types](https://developer.garmin.com/connect-iq/articles/connect-iq-basics/App_Types.html), [Mobile SDK für Android](https://developer.garmin.com/connect-iq/core-topics/mobile-sdk-for-android/), [erste App](https://developer.garmin.com/connect-iq/connect-iq-basics/your-first-app/)
- Forum: [Übertragung zu langsam](https://forums.garmin.com/developer/connect-iq/f/discussion/316906/sending-data-from-android-to-watch-is-too-slow), [BLE echt und simuliert](https://forums.garmin.com/developer/connect-iq/f/discussion/2449/ble-simulation-vs-actual-ble), [Nachrichten je Sekunde](https://forums.garmin.com/developer/connect-iq/f/discussion/162925/maximum-amount-of-messages-per-second-over-ble-connection), [gekreuzte Nachrichten, Instinct 2](https://forums.garmin.com/developer/connect-iq/i/bug-reports/instinct-2-watch-app-stops-drawing-and-stops-receiving-phone-messages-iq-when-phone-and-watch-messages-cross)
- Am 29.12.2026 gelesen: [Gerätedaten fēnix 7S](https://developer.garmin.com/connect-iq/device-reference/fenix7s/), [App-Ablauf und Start aus der Übersichtsliste](https://developer.garmin.com/connect-iq/core-topics/application-and-system-modules/), [Eingaben](https://developer.garmin.com/connect-iq/core-topics/input-handling/), [App neben einer Aktivität](https://forums.garmin.com/developer/connect-iq/f/discussion/283299/is-the-fenix-7-able-to-run-apps-while-recording-an-activity), [App endet beim Zifferblatt](https://forums.garmin.com/developer/connect-iq/i/bug-reports/bug-if-user-goes-to-watch-face-glance-carousel-from-activity-app-the-app-exits-session-is-saved-etc), [Uhr ablegen](https://forums.garmin.com/developer/connect-iq/i/bug-reports/app-terminated-on-wrist-off-during-an-activityrecording-session-leaves-the-session-orphaned-activity-list-blocked-watch-needs-a-reboot), [Antippen im Datenfeld](https://forums.garmin.com/developer/connect-iq/f/discussion/415427/ontap-support-for-recent-watches-works-in-simulator-not-on-real-devices)
- SwingVision: [App Store](https://apps.apple.com/us/app/swingvision-tennis-pickleball/id989461317), [Podcast mit dem Gründer](https://secondservepodcast.com/2025/10/16/ep-292-disputed-line-calls/); zum Vergleich [Line Umpire](https://apps.apple.com/sz/app/line-umpire/id1592978649)
