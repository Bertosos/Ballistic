# Versuchs-App auf die Uhr bringen

Für die fēnix 7S. Dauert beim ersten Mal am längsten, weil Garmins Programme dazukommen; danach sind es nur noch Bauen und Kopieren.

An der Uhr wird nichts verstellt. Es kommt nur eine App dazu, die sich wieder entfernen lässt (siehe unten). **In den Ordnern der Uhr nichts anderes löschen oder verschieben.**

## 1. Einmal am PC einrichten

1. **SDK Manager:** Auf <https://developer.garmin.com/connect-iq/sdk/> „Accept & Download for Windows“ wählen. Damit nimmst du Garmins Bedingungen an. ZIP entpacken, Programm starten, mit deinem Garmin-Konto anmelden.
2. Im Reiter **SDK** das neueste laden und als aktives SDK wählen. Im Reiter **Devices** die **fēnix 7S** laden. Hat deine Uhr oben im Gehäuse eine LED-Leuchte, ist es die **fēnix 7S Pro**; dann diese.
3. **Java** ab Version 11, falls noch nicht da, zum Beispiel von <https://adoptium.net>.
4. **Visual Studio Code** von <https://code.visualstudio.com>, darin unter „Extensions“ die Erweiterung **Monkey C** von Garmin. Danach neu starten.
5. In Visual Studio Code `Strg+Umschalt+P`, „**Monkey C: Generate a Developer Key**“. Die Schlüsseldatei **außerhalb** des Projektordners speichern und aufheben. Nie weitergeben und nie einchecken. Nach dem Verschieben unter **File → Preferences → Settings** bei „Monkey C: Developer Key Path“ den neuen Pfad eintragen: bis zur **Datei**, nicht nur zum Ordner, und ohne Anführungszeichen.

## 2. Bauen

1. In Visual Studio Code „Ordner öffnen“ und **`garmin/versuch`** wählen, nicht den ganzen Projektordner. Steht oben „Restricted Mode“: „Manage“ → „Trust“, sonst fehlen die Befehle von Garmin.
2. `Strg+Umschalt+P`, „**Monkey C: Build for Device**“, die Uhr, einen Zielordner und „Debug“ wählen. Dort liegt danach eine Datei mit der Endung `.prg`. Zeilen mit „WARNING“ stören nicht, nur „ERROR“.
3. Kommt eine Fehlermeldung: den ganzen Text kopieren und in den Chat geben. Die App ist bisher nur mit einer nachgemachten Uhr geprüft, nicht mit Garmins eigenem Übersetzer.

**Bequemer:** Ist Schritt 1 erledigt, kann Claude am PC (Desktop-App, Projektordner) das Bauen übernehmen: „Bau garmin/versuch für die fenix7s“.

**Neue Fassung bauen:** die [ZIP-Datei](https://github.com/Bertosos/Ballistic/archive/refs/heads/claude/exciting-shannon-l4uwa6.zip) neu laden und entpacken, in Visual Studio Code den neuen Ordner `garmin/versuch` öffnen, dann wie oben. Der Schlüssel bleibt eingestellt. Der Name der `.prg` kommt vom geöffneten Ordner. Liegt im Zielordner noch eine alte `versuch.prg`, sie vorher löschen, sonst kopiert man leicht die falsche.

**Welche Fassung läuft?** Ab Fassung 5 steht es unten auf dem Startbildschirm der App und im Menü bei „Protokoll“. Davor gab es keine Nummer: Steht im laufenden Spiel „Pause“ im Menü ganz oben und „Video starten“ darunter, ist es Fassung 4, steht „Video starten“ ganz oben, ist sie älter.

## 3. Auf die Uhr kopieren

1. Uhr mit dem Ladekabel an den PC stecken. Sie erscheint im Explorer.
2. Die `.prg` in den Ordner **`GARMIN/APPS`** der Uhr kopieren, abstecken.
3. An der Uhr rechts oben drücken. „Ballistic Versuch“ steht in der Liste der Aktivitäten, vermutlich weit unten.

**Kommt beim Öffnen das IQ-Zeichen mit Rufzeichen**, ist die App abgestürzt. Der Uhr schadet das nicht. Dann vom Ordner `GARMIN/APPS/LOGS` der Uhr die Datei `CIQ_LOG` (`.yml` und `.bak`) auf den PC kopieren und den Text in den Chat geben.

Nach dem Abstecken **verschwindet die Datei aus dem Ordner**. Das ist bei der fēnix 7 normal: Die Uhr verschiebt sie an einen verborgenen Ort.

**Wieder entfernen**, laut Garmins Forum einer dieser zwei Wege (von uns noch nicht ausprobiert):

- **An der Uhr:** die App **Connect IQ Store** öffnen, „Installiert“, „Ballistic Versuch“ wählen, deinstallieren.
- **Am PC:** mit **Garmin Express**, dort bei den Apps der Uhr.

Die Handy-App von Connect IQ zeigt selbst aufgespielte Apps oft nicht an. Mit der App gehen auch die Punkte verloren, die noch in ihr stehen. Gespeicherte Einheiten bleiben in Garmin Connect.

## Knöpfe

| Knopf | Kurz | Lang |
|---|---|---|
| rechts oben | Start; im Spiel: Aufschlagfehler, der zweite zählt als Doppelfehler; in der Pause: weiter | |
| links Mitte | Punkt für dich | **Menü:** Pause, Highlight, Video, Kamerabild, Speichern, Verwerfen, Protokoll |
| links unten | Punkt für den Gegner | |
| rechts unten | letzte Eingabe zurück | |

**Blättern:** im Spiel nach oben oder unten **wischen**. Zweite Seite: Puls mit Mittel und Höchstwert, Kalorien, Strecke, Trainingseffekt. Punkte zählen nur die Knöpfe, sie gehen auf beiden Seiten; nach jeder Eingabe steht wieder der Spielstand da. Ohne Wischen: Menü → „Werte zeigen“.

**Spielstand:** Vor dem Start fragt die App, wer zuerst aufschlägt. Dann zählt sie wie im Tennis: 15, 30, 40, Vorteil, Spiele und Sätze, Tiebreak bei 6:6, zwei Gewinnsätze. **Links stehst immer du**, rechts der Gegner, auch wenn der Gegner aufschlägt. Der gelbe Ball zeigt, wer aufschlägt. Nach dem Matchball zählt nichts mehr; „zurück“ geht weiterhin, zum Speichern ins Menü.

**Netzaufschlag, der wiederholt wird:** nichts drücken, es bleibt der 1. Aufschlag. Hast du schon „Fehler“ gedrückt, nimm ihn mit rechts unten zurück. Für die Statistik im Video ist es sogar am sichersten, „Fehler“ zu drücken und gleich zurückzunehmen: Dann weiß die Kamera-App, dass wiederholt wurde. Wird der wiederholte Aufschlag ein Fehler, einmal „Fehler“ drücken wie sonst.

**Pause:** links Mitte lang, dann rechts oben; „Pause“ steht im Spiel ganz oben. Gespeichert wird noch nichts, rechts oben geht es weiter. Läuft das Video, hält es mit an („Video wartet“) und startet beim Weitermachen wieder; warte dann auf „Video läuft“. **In der Pause die App nicht verlassen**, sonst speichert die Uhr die Einheit. Punkte und Stand bleiben auch dann erhalten.

**Highlight** (ab Fassung 7): Nach einem schönen Ballwechsel links Mitte lang drücken, einmal nach unten, dann rechts oben. „Highlight gemerkt“ steht kurz da, und es vibriert viermal kurz. Übernimmst du später die Punkte der Uhr ins Video, hat dieser Punkt schon den Stern. Ob du zuerst den Punkt oder zuerst das Highlight eingibst, ist egal, nur vor dem nächsten Aufschlag sollte es sein. „Zurück“ nimmt ein Highlight nicht zurück; den Stern kannst du am Handy entfernen.

**Seitenwechsel** (ab Fassung 7): Wird gewechselt, vibriert es nach dem Punkt noch einmal lang, und „Seiten wechseln“ steht bis zur nächsten Eingabe da. Im Tiebreak nach je sechs Punkten.

**Speichern und Verwerfen stoppen auch das Video** (ab Fassung 6). Fehlt das Handy gerade oder antwortet es nicht, versucht es die Uhr weiter, solange die App offen ist. Auf „Video ist aus“ warten; schließt du die App vorher, fragt sie nach.

**Video am Handy:** links Mitte lang, dann „Video starten“. Läuft es, stehen dort „Neuer Teil“ und „Video stoppen“. Die Kamera-App muss offen sein und auf „Aufnehmen“ stehen. Ab 0.44.1-uhr4 darf der Bildschirm dabei ausgehen.

- „Video läuft“ und **lang-kurz** vibrieren: Das Handy nimmt wirklich auf. Danach steht unten „Video, Teil 1“.
- **Dreimal lang** vibrieren: Etwas stimmt nicht, unten steht was. Bei „Keine Antwort“ ist der Befehl verfallen, es geht später nichts von selbst los.
- „Kamerabild“ schickt ein Bild als Benachrichtigung auf die Uhr, solange kein Video läuft. Dafür in Garmin Connect bei den Benachrichtigungen der Uhr „Ballistic Kamera-Test“ erlauben, und an der Uhr Benachrichtigungen auch während einer Aktivität.

## Was wir herausfinden wollen

Bitte zu Hause durchgehen und kurz notieren. Vieles steht auch in der App unter **Menü → Protokoll** (neueste Zeile oben, links unten blättert), ein Foto davon genügt.

1. **Knöpfe:** 8-mal schnell hintereinander links Mitte. Steht es danach genau 2:0 in den Spielen? Zählt langes Drücken nur als Menü und nicht zusätzlich als Punkt?
2. **Vibration:** Spürst du einmal, zweimal, dreimal und lang auseinander?
3. **Lang drücken:** Was macht die Uhr, wenn du rechts oben, rechts unten und links unten lang drückst? Läuft die App danach weiter?
4. **Aufzeichnung:** 10 Minuten laufen lassen, dabei bewegen, dann Menü → Pause → Speichern. Kommt es als **Tennis** in Garmin Connect an? Mit einer früheren Einheit vergleichen: Puls, Pulsbereiche, Kalorien, Trainingseffekt, Strecke, Schweißverlust. **Was fehlt?**
5. **GPS:** Vor dem ersten Start einmal Menü → GPS auf „an“, die Uhr merkt es sich. Hat die Einheit danach eine Karte wie sonst?
6. **Abbruch:** Mitten im Spiel versuchen, zum Zifferblatt zu kommen. Danach die App neu öffnen: Steht der Stand noch da, und geht es rechts oben weiter?
7. **Uhr ablegen:** Im Spiel eine Minute vom Arm nehmen. Läuft die App weiter? Hängt danach die Liste der Aktivitäten, die Uhr neu starten (Licht-Knopf lange halten) und mir sagen.
8. **Wischen:** Blättert es zuverlässig, auch mit feuchten Fingern? Nimmt Wischen nach rechts wirklich nie einen Punkt zurück?
9. **Zählen:** Ein paar Spiele durchdrücken, auch über Einstand und Vorteil, mit Doppelfehlern und „zurück“. Stimmt der Stand immer, und ist er im Sonnenlicht gut zu lesen?
10. **Handy:** Dafür braucht es die Kamera-App ab 0.44.1-uhr1 und die App Garmin Connect. In der Kamera-App „Technik“ → „Garmin-Uhr (Versuch)“ öffnen, dann an der Uhr ein paar Punkte drücken.
    - Kommen sie an, und stimmt der Stand mit der Uhr überein? An der Uhr steht unten dann „Handy hat alles“.
    - Bluetooth am Handy aus, fünf Punkte drücken, wieder an: Kommen sie nach, und fehlt keine?
    - Am Ende „Bericht teilen“. An der Uhr steht im Protokoll hinter „bestätigt“ die Zeit für hin und zurück.
11. **Video und Kamerabild** (ab 0.44.1-uhr3): Kamera-App öffnen, auf „Aufnehmen“ gehen. Steht dort „Garmin-Uhr verbunden“?
    - Kamerabild: Kommt es an der Uhr an, wie lange dauert es, und erkennt man die Linien? Einmal vor dem Start und einmal in der Pause eines Spiels probieren.
    - Video starten, neuer Teil, stoppen: Stimmt es mit dem Handy überein? Stimmt der Ausschnitt des Videos mit dem Kamerabild überein?
    - Pause bei laufendem Video (ab der Uhr-App vom 31.12.2026): Stoppt es, und läuft es nach „Weiter“ wieder? Auch, wenn du gleich weitermachst?
    - Auf dem Platz: Wie weit weg geht es noch? Bleibt die Verbindung, während das Handy filmt?
