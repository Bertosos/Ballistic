# Strang 3 (Oberfläche): Übergabe, Stand 26.12.2026

Zweig `claude/oberflaeche`, ab Hauptbranch 7920173 (App 0.31.1). Auftrag und Regeln: [PARALLEL.md](PARALLEL.md). Nur auf diesen Zweig pushen, kein Pull Request, kein Merge. Der Nutzer liest den Chat nicht: Fragen und Berichte gehen an die Koordination.

## Entscheidungen des Nutzers

- Gewählt ist Entwurf **A „Schaltpult“**, wörtlich: „A Schaltpult schaut gut aus“. Bilder: `docs/entwuerfe/a_*.jpg`, Übersicht `a_00_uebersicht.jpg`, Maße in `a_schaltpult.html` (1 CSS-Pixel = 1 dp).
- „extra große buttons brauche ich nicht“: keine großen Namensflächen aus B.
- „größeres Tempo und minimap auch nicht“: Tempo, Minikarte und Spielstand **im Bild bleiben so groß wie heute**, im Player und in gespeicherten Videos. Die Entwürfe zeigen sie größer, das gilt nicht mehr. `Einblendung.kt` ist deshalb unverändert.
- Offen: der Matchbogen aus B. Nicht bauen.

## Vorgaben der Koordination

- Reihenfolge: Bausteine, dann Player mit Punkteliste (erster Meilenstein), dann die übrigen Fenster einzeln. Nach jedem Fenster muss die App bauen und ganz benutzbar sein.
- Tippflächen: Ziel 48 × 48 dp, mindestens 40 dp in jeder Richtung. Lieber eine Zeile mehr. Im ersten Bericht zeigen, wie das im Player gelöst ist.
- Keine Funktion fällt weg. Im Gerätetest Schritte an neue Knöpfe anpassen, aber keine Prüfung streichen oder lockern.
- Systemschrift 130 %: nichts abgeschnitten oder unerreichbar.
- Aus dem Entwurf gehört dazu: Vorschaubild und Spielstand in der Videoliste (nicht auf dem Hauptthread erzeugen), große Uhr bei der Aufnahme, Prozentzahl und Balken beim Auswerten, eigene Form je Schlagart, IN mit Haken, OUT mit Kreuz.
- `FORMAT`, `versionCode`, `versionName`, `UEBERGABE.md`, `README.md` nicht anfassen. Alte Auswertungen und Angaben bleiben lesbar.
- Schritt B in eigene Commits, getrennt von `docs/entwuerfe/`.
- Erster Meilenstein: Commit und Lauf-Nummer mit grünem Gerätetest an die Koordination, sie zeigt dem Nutzer die Fotos. Danach ohne zu warten mit Start, Einpassen und Auswerten weitermachen.

**Stellen, an denen andere Stränge arbeiten**
- Strang 1: `VideoActivity.fuehreAus` und die beiden Funktionen direkt darüber (`werteVideoAus`, `setzeFort`) bleiben an ihrem Ort und unverändert, auch Formatierung und Signatur. Der Fortschritt kommt weiter als `fortschritt(text, prozent)`; Prozentzahl und Balken auf der Empfängerseite bauen. `ModelBench` und „KI-Test starten“: Aussehen ja, Ablauf nein.
- Strang 2: das Fragezeichen hinter der Schlagart in `Einblendung.kt` (`if (m.rechts == null) "?"`), der Erklärsatz „Vorhand oder Rückhand erkennt die App daran, …“ in `Statistikfenster.kt`, `haltung()` in `Geraetetest.kt`, Speichern und Laden der Körperhaltung in `Ergebnis.kt`. Inhaltlich so lassen; wer sie verschiebt, nimmt sie unverändert mit und meldet, wohin. Eine eigene Form je Schlagart braucht Platz für ein „?“. `Haltungssuche` und `Messdaten.kt` nicht ändern.

## Stand

**Fertig:** Schritt A (`docs/entwuerfe/`, Commits 9ecc4ee, ea97848, b33031c).

**Halb fertig, Schritt B:** Die Grundlage übersetzt, ist aber **nicht auf einem Gerät oder Emulator gelaufen**, und kein Foto davon wurde angesehen.

| Datei | Inhalt | benutzt? |
|---|---|---|
| `Bausteine.kt` | Farben, Schrift, Knöpfe, Reihen (neu geschrieben) | ja: Statistik, Export, Vorschau, Filter, Highlights und Animation holen sich ihre Teile von hier und sehen schon anders aus |
| `Blatt.kt` | `Blatt` (Frage am rechten Rand), `Leiste` und `Bereich` (Bereiche links) | noch nirgends |
| `Zifferntafel.kt` | Spielstand auf Platten; `Plattenansicht` für die Zeilen der Punkteliste | noch nirgends |
| `Zeichnen.kt` | dazu `Schlagzeichen` (Form je Schlagart) und `zeichneUrteil` (Haken, Kreuz, Raute) | noch nirgends |
| `res/values/thema.xml` | Themen `Schaltpult`, `.Voll`, `.Frage`, `.Blatt` | noch nicht im Manifest eingetragen |
| `res/font/`, `assets/LIZENZ_SCHRIFT.txt` | Barlow Condensed 500, 600, 700 mit OFL | über `Bausteine` |
| `res/drawable/sym_*.xml`, `kasten*.xml` | 43 Zeichen aus dem Entwurf, Kästchen zum Abhaken | Kästchen über `haken()`, das noch niemand aufruft |

**Bis zum Umbau unschön:** Statistik, Export, Filter und Highlights mischen das neue Grün mit dem alten Blau, denn sie benutzen noch `Anzeigetafel.BLAU/SCHWARZ/GRAU/STRICH` als Fensterfarben. In der Zeichenklasse `Anzeigetafel` selbst diese Farben **nicht** ändern: Sie steckt im gespeicherten Video.

**Fehlt ganz:** Player, Punkteliste und ihre Dialoge, Anzeige, Tempo, Start, Aufnahme, Technik, Einpassen, Auswerten, Fortsetzen, Animation, Wer ist wer, Spielernamen, Statistik mit Karten und `Statistikbild`, Export mit Vorschau und Highlights, Speichern, Bericht, alle kurzen Rückfragen.

## Regeln der Bausteine

- **Farben nur aus `Bausteine`**, fürs Thema stehen dieselben in `thema.xml`. Flächen von hinten nach vorn: `TIEF`, `GRUND`, `FLAECHE`, `HOCH`. Linien: `RAND` um Knöpfe, `FEIN` zwischen Bereichen. Schrift: `HELL`, Nebensachen `GRAU`. `GELB` heißt „gilt“ oder „als Nächstes“, Schrift darauf `AUF_GELB`. `GRUEN` bestätigt, `ROT` hinter weißer Schrift. Kontrast im Entwurf: Text 16,8 : 1, Nebentext auf `HOCH` 7,6 : 1.
- **Schrift** Barlow Condensed: Titel 21 bis 24 sp fett, Knöpfe 17 sp, Text 16 bis 17 sp, Überschriften über Reihen 15 sp, nichts unter 14 sp außer bei `passendeSchrift()`. `ZIFFERN` macht alle Ziffern gleich breit. Zeichen wie ✓ ★ ▶ ⋮ ⇄ fehlen in der Schrift: immer die Bilder `sym_*` nehmen.
- **Maße:** Knopf 48 dp (`KNOPF`), wo es eng ist 44 (`KNOPF_ENG`), Ecken 5 dp, Abstand zwischen Knöpfen 4 bis 6 dp.
- **`Knopf`** ist ein `Button` mit Bild und Text zusammen in der Mitte. Zeichen stehen nie im Text, damit Vorlesen und Gerätetest den reinen Text sehen. `isSelected` heißt gewählt (gelb). `untereinander`: Bild über dem Text. Arten (`Art`): `FLACH` normal, `LINIE` Nebensache, `HAUPT` nächster Schritt, `RUFT` gelber Rand (es gibt einen knappen Ball), `ERKANNT` heller Rand (Vorschlag der App), `IN_REIHE`, `NACKT`, `LEISTE`.
- **`passendeSchrift()`** verkleinert statt abzuschneiden, wirkt aber nur bei fester Breite, nicht bei `WRAP_CONTENT`.
- `auswahl()` genau einer, `mehrfach()` beliebig viele, `haken()` zum Abhaken, `karte()` Überschrift mit Reihe, `zeichenknopf()` nur ein Bild mit Namen zum Vorlesen. Die Kinder einer Reihe sind die Knöpfe selbst (der Code greift mit `getChildAt` darauf zu).
- **`Blatt`** ersetzt `AlertDialog`: rechts, volle Höhe, 304 dp breit, das Video bleibt daneben zu sehen. `breit = null`: ganze Breite, Knöpfe oben neben dem Titel (für Spielernamen, unten säße die Tastatur, und für Wer ist wer). `Blatt.frage(…)` für kurze Rückfragen.

## Plan für Player und Punkteliste

Nutzbar sind im Emulator rund 690 × 360 dp: links das Kameraloch, rechts drei Android-Tasten. Der Gerätetest läuft mit Schriftgröße 1,15 wie auf dem S23.

- Von links nach rechts: `Leiste` 66 dp (Zurück, Punkte, Statistik, Export, Bericht), Video mit Knöpfen (Rest, rund 368 dp), Punkteliste 256 dp über die ganze Höhe. „Punkte“ blendet die Liste wie heute ein und aus.
- Unter dem Video: Zeitzeile 44 dp. Dann 7 Knöpfe zu 48 × 50 dp: voriger Aufsprung, −1 s, −1, Abspielen, +1, +1 s, nächster Aufsprung. Dann 5 Knöpfe, Bild über dem Wort, 50 dp hoch, der schmalste („1×“) 48 dp breit: Highlight, Lupe, Animation, Tempo, Anzeige.
- Ist die Liste zu, müssen beide Reihen nebeneinander stehen. Sonst wächst das Video nicht, und genau das prüft der Gerätetest.
- Uhr zweizeilig („46:30,2“, darunter „Bild 139511/167705“), sonst bleibt dem Balken zu wenig Platz.
- Kopf der Liste: Zahl der Punkte, Filter, Prüfen, ⋮, jeder mindestens 44 dp breit.
- Offener Punkt: Die fünf schmalen Knöpfe aus dem Entwurf (30 bis 33 dp) werden zwei Zeilen: „ganz“, „Ende“, „Clip“ und darunter „Highlight“, „zählt nicht“. Dazu Gewinner mit ⇄ dazwischen (44 dp) und Winner/Fehler, alles 44 dp hoch. Mit zweizeiligem Text sind das rund 300 dp, neben dem Kopf bleiben 310: Der Gerätetest verlangt, dass alles aufs Mal zu sehen ist.
- Fragen aus dem Menü ⋮, Anfangsstand, fehlender Punkt, neuer Satz, Tauschen und Anzeige als `Blatt`, Tempo als kleine Auswahl über seinem Knopf.
- Statistik, Export, Filter und Bericht bleiben eigene Fenster (`Dialog`) mit derselben `Leiste` links. So greifen `a.statistik` und `a.exportwahl` im Gerätetest weiter.

## Wo die App vom Entwurf abweichen muss

- Tempo, Minikarte und Spielstand im Bild: Größe wie heute (siehe oben).
- Die schmalen Knöpfe des Entwurfs, siehe Plan.
- Form je Schlagart und die Zeichen am IN/OUT-Schild: In den Karten der Statistik ist das klar. **Im Videobild ist es offen:** Der Nutzer hat nur zur Größe etwas gesagt. Vorschlag: vorerst nicht, sonst sehen Player und gespeichertes Video verschieden aus. Bei der Koordination nachfragen.
- „So ging Satz 1 aus“ steht im Entwurf im selben Fenster wie „Neuer Satz“. In der App hängt davon noch die Frage ab, zu welchem Satz die Punkte davor gehören (`pruefeSatzDavor`); die darf nicht verloren gehen.
- Eine Live-Ansicht der Kamera gibt es nicht, auch der Entwurf zeigt keine.

## Gerätetest anpassen

`Geraetetest.kt` ist noch unverändert. Er sucht Knöpfe am Text und tippt echt darauf. Mit dem Umbau ändert sich:
- Knöpfe mit nur einem Bild (heute ⏮ ⏭ ▶ ⋮ ⇄ ☆) am Namen finden (`contentDescription`). Die Helfer `mitte` und `tippe` sollten beides können, Name vor Text, denn „Highlight“ gibt es dann in der Liste und unter dem Video.
- Haken im Text („✓ Ben (vorn)“) entfallen: stattdessen Text und `isSelected` prüfen, damit die Prüfung gleich streng bleibt. Ebenso „★/☆ Highlight“, „1 ★“ in der Punkteliste und „✎“.
- `player()` und andere erkennen das Ende am Text „▶“: künftig am Namen „Abspielen“ oder „Anhalten“.
- Die Uhr wird mit „0:01,0  Bild 61/“ geprüft, bei zwei Zeilen steht dort ein Umbruch.
- `klicke` rollt nur in einer `ListView`; ein `Blatt` hat eine `ScrollView`.
- `felder` in `durchgehen()` füllt zwei Textfelder (`NumberPicker`); mit − und + stattdessen tippen.
- `lupePasst` sucht den Ball an gelben Bildpunkten im Player. Alles Gelbe, das dort neu eingeblendet wird, stört.
- Neu dazu: ein Durchgang mit Schriftgröße 1,3 (`settings put system font_scale 1.3` über `uiAutomation.executeShellCommand`, danach zurück), der alle Knöpfe von Player und Punkteliste auf Sichtbarkeit und 40 dp Mindestgröße prüft und Fotos macht.

## Bauen und Fotos

- SDK je Sitzung laden (rund 2 min): Command-line Tools von `https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip` nach `/opt/android-sdk/cmdline-tools/latest`, dann `sdkmanager "platforms;android-35" "build-tools;34.0.0" "platform-tools" "ndk;27.2.12479018"`.
- In `android/`: `ANDROID_HOME=/opt/android-sdk gradle :app:assembleDebug :app:assembleDebugAndroidTest` (rund 2 min).
- In der Cloud gibt es kein `/dev/kvm`, also keinen Emulator. Der Gerätetest läuft in GitHub Actions („Android-Apps“) bei jedem Push, der `android/` ändert.
- Fotos stehen im Log des Jobs `geraetetest` als `FOTO foto_<name>.jpg <base64>`: `gh api repos/bertosos/ballistic/actions/runs/<Lauf>/jobs`, dann `gh api repos/bertosos/ballistic/actions/jobs/<Job>/logs` und die Zeilen mit `FOTO (foto_\S+) (\S+)` entschlüsseln.
- Idee, noch nicht probiert: Fenster schneller ansehen mit Robolectric wie im Modul `ballistic` (`qualifiers = "w780dp-h360dp-land-xxhdpi"`), auch mit Schrift 1,3. Video und Animation gehen dort nicht.
- Entwürfe neu fotografieren: `node docs/entwuerfe/fotografieren.js a`.

## Nächste Schritte

1. Lauf zum Zwischenstand ansehen: Läuft der Gerätetest noch durch, und sind Statistik, Export und Filter mit den neuen Bausteinen benutzbar? Was klemmt, zuerst beheben.
2. Themen im Manifest eintragen, Dialoge auf `R.style.Schaltpult_Voll` umstellen, Fensterfarben aus `Anzeigetafel.*` durch `Bausteine` ersetzen.
3. Player und Punkteliste nach dem Plan umbauen, Gerätetest anpassen, Durchgang mit Schrift 1,3 ergänzen. Erster Meilenstein.
4. Start, Aufnahme und Technik, Einpassen, Auswerten und Fortsetzen; danach Wer ist wer, Animation, Statistik mit `Statistikbild`, Export mit Vorschau, Speichern, Bericht. Je Fenster ein Commit.
5. Zum Schluss: unbenutzte Zeichen und alte Bausteine löschen, Abschlussbericht mit dem, was in `UEBERGABE.md` und `README.md` gehört. Alte Auswertungen müssen nach heutigem Stand nicht neu gerechnet werden.
