# Strang 3 (Oberfläche): Übergabe, Stand 26.12.2026

Zweig `claude/oberflaeche`, ab Hauptbranch 7920173 (App 0.31.1). Auftrag und Regeln: [PARALLEL.md](PARALLEL.md). Nur auf diesen Zweig pushen, kein Pull Request, kein Merge. Der Nutzer liest den Chat nicht: Fragen und Berichte gehen an die Koordination.

## Entscheidungen des Nutzers

- Gewählt ist Entwurf **A „Schaltpult“**, wörtlich: „A Schaltpult schaut gut aus“. Bilder (nur auf dem Zweig `claude/oberflaeche`): `docs/entwuerfe/a_*.jpg`, Übersicht `a_00_uebersicht.jpg`, Maße in `a_schaltpult.html` (1 CSS-Pixel = 1 dp).
- „extra große buttons brauche ich nicht“: keine großen Namensflächen aus B.
- „größeres Tempo und minimap auch nicht“: Tempo, Minikarte und Spielstand **im Bild bleiben so groß wie heute**, im Player und in gespeicherten Videos. Die Entwürfe zeigen sie größer, das gilt nicht mehr. `Einblendung.kt` ist deshalb unverändert.
- Matchbogen aus B: vorerst weglassen.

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

**Alle Fenster sind umgebaut, der Gerätetest ist grün** (823fd64, Lauf 51972364164, alle 25 Prüfungen). Der Nutzer hat das Aussehen freigegeben: „Oberfläche passt so“. Nichts mehr daran ändern.

| Datei | Inhalt |
|---|---|
| `Bausteine.kt` | Farben, Schrift, Knöpfe, Reihen, `Zaehler` (− Zahl +) |
| `Blatt.kt` | `Blatt` (Frage am rechten Rand), `Leiste` (Bereiche links), `Bereichsfenster` (Fenster über dem Player mit Leiste) |
| `Fortschritt.kt` | `Platten` (Zahl oder Uhr auf Platten), `Prozentbalken`, `Fortschritt` (ganzer Bildschirm beim Rechnen) |
| `Videoliste.kt` | Name, Spielstand, Länge und Vorschaubild je Auswertung, im privaten Speicher gemerkt (`files/uebersicht`) |
| `Zifferntafel.kt` | Spielstand auf Platten in der Punkteliste. Im Videobild bleibt `Anzeigetafel` |
| `Zeichnen.kt` | `Schlagzeichen` (Form je Schlagart) und `zeichneUrteil` (Haken, Kreuz, Raute), auch im Videobild |
| `Berichtfenster.kt` | Bericht mit Tabelle der Punkte, Teilen, Messdaten, Neu auswerten |
| `src/test/…/Fensterbilder.kt` | baut die Fenster am PC, prüft die Knöpfe und legt Bilder ab, siehe „Bauen und Fotos“ |

**Entschieden von der Koordination:** Matchbogen weglassen. Form je Schlagart und Haken/Kreuz auch ins Videobild, Größe wie bisher (eigener Commit 20c3976). Auf der Minikarte im Player ist der letzte Ball gut, ältere sind knapp zu unterscheiden, im gespeicherten Video alle.

## Regeln der Bausteine

- **Farben nur aus `Bausteine`**, fürs Thema stehen dieselben in `thema.xml`. Flächen von hinten nach vorn: `TIEF`, `GRUND`, `FLAECHE`, `HOCH`. Linien: `RAND` um Knöpfe, `FEIN` zwischen Bereichen. Schrift: `HELL`, Nebensachen `GRAU`. `GELB` heißt „gilt“ oder „als Nächstes“, Schrift darauf `AUF_GELB`. `GRUEN` bestätigt, `ROT` hinter weißer Schrift. Kontrast im Entwurf: Text 16,8 : 1, Nebentext auf `HOCH` 7,6 : 1.
- **Schrift** Barlow Condensed: Titel 21 bis 24 sp fett, Knöpfe 17 sp, Text 16 bis 17 sp, Überschriften über Reihen 15 sp, nichts unter 14 sp außer bei `passendeSchrift()`. `ZIFFERN` macht alle Ziffern gleich breit. Zeichen wie ✓ ★ ▶ ⋮ ⇄ fehlen in der Schrift: immer die Bilder `sym_*` nehmen.
- **Maße:** Knopf 48 dp (`KNOPF`), wo es eng ist 44 (`KNOPF_ENG`), Ecken 5 dp, Abstand zwischen Knöpfen 4 bis 6 dp.
- **`Knopf`** ist ein `Button` mit Bild und Text zusammen in der Mitte. Zeichen stehen nie im Text, damit Vorlesen und Gerätetest den reinen Text sehen. `isSelected` heißt gewählt (gelb). `untereinander`: Bild über dem Text. Arten (`Art`): `FLACH` normal, `LINIE` Nebensache, `HAUPT` nächster Schritt, `RUFT` gelber Rand (es gibt einen knappen Ball), `ERKANNT` heller Rand (Vorschlag der App), `IN_REIHE`, `NACKT`, `LEISTE`.
- **`passendeSchrift()`** verkleinert statt abzuschneiden, wirkt aber nur bei fester Breite, nicht bei `WRAP_CONTENT`.
- `auswahl()` genau einer, `mehrfach()` beliebig viele, `haken()` zum Abhaken, `karte()` Überschrift mit Reihe, `zeichenknopf()` nur ein Bild mit Namen zum Vorlesen. Die Kinder einer Reihe sind die Knöpfe selbst (der Code greift mit `getChildAt` darauf zu).
- **`Blatt`** ersetzt `AlertDialog`: rechts, volle Höhe, 304 dp breit, das Video bleibt daneben zu sehen. `breit = null`: ganze Breite, Knöpfe oben neben dem Titel (für Spielernamen, unten säße die Tastatur, und für Wer ist wer). `Blatt.frage(…)` für kurze Rückfragen.

## Wie es gelöst ist

- **Player:** `Leiste` 66 dp, Video mit Knöpfen, Punkteliste 256 dp. Unter dem Video die Zeitzeile, dann 7 und 5 Knöpfe (rund 48 × 50 dp). Ist die Liste zu, stehen beide Reihen nebeneinander, und das Video wird höher (`ordne()` in `zeigePlayer`).
- **Offener Punkt:** vier Reihen zu 44 dp: Gewinner mit ⇄, Winner/Fehler, ganz/Ende/Clip, Highlight/zählt nicht.
- **Fragen** zur Punkteliste, Anfangsstand, Einblendungen, Rückfragen: `Blatt` rechts. Spielernamen und Wer ist wer: `Blatt` über die ganze Breite, Knöpfe oben. Tempo: kleine Auswahl über dem Knopf.
- **Statistik, Export, Bericht:** `Bereichsfenster`. Über die Leiste geht es direkt von einem zum anderen (`gehe()` in `zeigePlayer`). Filter und knapper Ball haben keine Leiste, sondern „Abbrechen“ und „Schließen“.
- **Start:** drei Seiten (Videos, Aufnehmen, Technik). Die Videoliste liest nebenbei.
- `VideoActivity`: `werteVideoAus`, `setzeFort`, `fuehreAus` sind unverändert.

## Abweichungen vom Entwurf

- Tempo, Minikarte und Spielstand im Bild: Größe wie bisher.
- Schmale Knöpfe des Entwurfs auf mehr Reihen verteilt; Sekunden vorher und nachher im Export untereinander.
- „So ging Satz 1 aus“ kommt als eigene Frage nach „Neuer Satz“, weil davon `pruefeSatzDavor` abhängt.
- Eine Live-Ansicht der Kamera gibt es nicht.

## Gerätetest

- Knöpfe werden am Namen gefunden (`contentDescription`, sonst Text): `finde`, `mitte`, `tippe`. Ob etwas gewählt ist, prüft `gilt` an `isSelected` (früher Haken und Sterne im Text).
- Neu: „Player und Punkteliste mit Systemschrift 130 %“ prüft jeden Knopf von Player, Punkteliste, Statistik und Export auf 40 dp, Sichtbarkeit und ganzen Text.
- `tippe()` wartet, bis die Oberfläche ruht. Die Knöpfe leuchten beim Antippen nach, deshalb muss, wer beim Abspielen mitliest, schon vor dem Antippen anfangen.

## Bauen und Fotos

- SDK je Sitzung laden (rund 2 min): Command-line Tools von `https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip` nach `/opt/android-sdk/cmdline-tools/latest`, dann `sdkmanager "platforms;android-35" "build-tools;34.0.0" "platform-tools" "ndk;27.2.12479018"`.
- In `android/`: `ANDROID_HOME=/opt/android-sdk gradle :app:assembleDebug :app:assembleDebugAndroidTest` (rund 2 min).
- In der Cloud gibt es kein `/dev/kvm`, also keinen Emulator. Der Gerätetest läuft in GitHub Actions („Android-Apps“) bei jedem Push, der `android/` ändert.
- Fotos stehen im Log des Jobs `geraetetest` als `FOTO foto_<name>.jpg <base64>`: `gh api repos/bertosos/ballistic/actions/runs/<Lauf>/jobs`, dann `gh api repos/bertosos/ballistic/actions/jobs/<Job>/logs` und die Zeilen mit `FOTO (foto_\S+) (\S+)` entschlüsseln.
- Schneller am PC: `gradle :app:testDebugUnitTest` (rund 40 s) baut die Fenster mit Robolectric, prüft Knöpfe (40 dp, nichts abgeschnitten) bei Schrift 1,15 und 1,3 und legt Bilder nach `android/app/build/outputs/fensterbilder/`. Video und System-Leisten fehlen dort. In GitHub Actions läuft das im Job „build“ mit.
- Entwürfe neu fotografieren: `node docs/entwuerfe/fotografieren.js a`.

## Wechsel zwischen den Bereichen (0.33.1)

- Der Player (`gehe` in `zeigePlayer`) öffnet das neue `Bereichsfenster`, danach räumt `deckt` auf: Ist das neue gezeichnet, geht das alte zu und im Player gilt wieder „Punkte“. Geht das neue vorher zu, wird zuerst aufgeräumt, so bleibt nie ein Fenster darunter liegen.
- Der Stil `Schaltpult.Fenster` hat keine Fensteranimation.
- Prüfung „Wechsel zwischen den Bereichen ohne Flackern“: zählt Bilder der App ohne fertig gezeichnetes Fenster über dem Player und sucht in einer Bildschirmaufnahme (`screenrecord`) nach gelbem „Punkte“. Commit 33c1ff3 hat die Prüfung noch ohne Behebung.

## Statusleiste über dem Player

Öffnet man den Player gleich nach dem Umstellen der Schriftgröße, führt Android die Statusleiste manchmal als ausgeblendet und zeichnet sie trotzdem weiter (in 3 von 5 Läufen vor der Behebung). `hide` allein wirkt dann nicht, `show` und gleich `hide` schon. Das macht `Statusleiste.kt`, nur nach einer solchen Umstellung. Der Gerätetest misst nach jedem Wechsel (`nichtsDarueber`). Im grünen Lauf trat der Fehler bei der ersten Messung gar nicht auf: Dass die Behebung greift, zeigt bisher nur der Versuch im Lauf 51970389038.

## Noch nicht geprüft

- Am S23 selbst: Lesbarkeit in der Sonne, Formen auf der Minikarte, Tippen mit dem Finger.
- Eine echte Aufnahme mit 120 Bildern je Sekunde. Die Seite „Aufnehmen“ prüft der Gerätetest mit nachgemachter Kamera (`MainActivity.Rekorder`).

## Nächste Schritte

1. Die Koordination führt zusammen und baut die APK. Den neuen Hauptbranch erst holen, wenn sie es sagt, danach Gerätetest und wieder melden.
2. `werteVideoAus`, `setzeFort`, `fuehreAus`, `Ergebnis.kt` und der Erklärsatz zu Vorhand und Rückhand sind unverändert.
3. Ist „Aufnahme in zwei Teilen mit Ton“ einmal rot, weder Test noch Aufnahme ändern, sondern die Lauf-Nummer an die Koordination melden.
