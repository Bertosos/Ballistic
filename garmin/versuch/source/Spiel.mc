import Toybox.Application;
import Toybox.Attention;
import Toybox.Lang;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

module Zustand {
    const BEREIT = 0;
    const LAEUFT = 1;
    const PAUSE = 2;
    // Die Uhr hat die App mitten im Spiel beendet.
    const UNTERBROCHEN = 3;
}

// Hält alles zusammen: was ein Knopf gerade bedeutet und was dabei geschieht.
class Spiel {
    var zustand = Zustand.BEREIT;
    var protokoll;
    var eingaben;
    var aufzeichnung;
    var handy;
    var fern;
    // Vibrieren darf die App nur vorn. Das weiß sie erst, wenn sie gezeichnet wird.
    var vorn = false;
    // Zeigt die Hauptseite gerade die Werte (Puls, Kalorien, ...) statt der Punkte?
    var zeigtWerte = false;
    // Das Video lief, als die Pause begann: Mit „Weiter“ geht es wieder los. Gespeichert, denn die Uhr
    // kann die App in der Pause beenden.
    var videoWartet = false;
    private var startFolgt = false;
    // Nach dem Spiel soll auch das Video aus sein. So oft versucht es die Uhr noch, wenn das nicht gleich
    // klappt; 0: erledigt.
    private var stoppVersuche = 0;
    // Wann zuletzt „Highlight“ gewählt wurde, in Millisekunden seit dem Start der Uhr.
    private var highlightUm = null;
    private var takt;

    function initialize() {
        protokoll = new Protokoll();
        eingaben = new Eingaben();
        aufzeichnung = new Aufzeichnung();
        fern = new Fernbedienung(protokoll);
        handy = new Handy(eingaben, protokoll, fern);
        takt = new Timer.Timer();
        videoWartet = Application.Storage.getValue("videoWartet") == true;
    }

    function beginne() {
        if (Application.Storage.getValue("laeuft") == true) {
            zustand = Zustand.UNTERBROCHEN;
        }
        protokoll.schreibe("App gestartet, Fassung " + FASSUNG);
        // Hier keinen Touchscreen einstellen: Das geht erst im Vordergrund, vorher stürzt die App ab
        // (so geschehen auf der 7S am 30.12.2026). Er ist auch ohne das an.
        handy.beginne();
        takt.start(method(:jedeSekunde), 1000, true);
    }

    function jedeSekunde() as Void {
        fern.pruefe();
        if (startFolgt && !fern.stoppt()) {
            startFolgt = false;
            handy.befiehl(Befehl.START);
        }
        pruefeVideoende();
        handy.schaueNach();
        if (vorn && fern.vibration != 0) {
            vibriereMeldung(fern.vibration == 1);
            fern.vibration = 0;
        }
        WatchUi.requestUpdate();
    }

    function starteVideo() {
        stoppVersuche = 0;
        merkeVideo(false);
        if (fern.stoppt()) {
            // Ein Start ginge jetzt unter: Das Handy hielte das alte Video noch für das neue.
            startFolgt = true;
        } else {
            handy.befiehl(Befehl.START);
        }
    }

    private function merkeVideo(wartet) {
        if (videoWartet != wartet) {
            videoWartet = wartet;
            Application.Storage.setValue("videoWartet", wartet);
        }
    }

    function stoppeVideo() {
        handy.befiehl(Befehl.STOPP);
    }

    // Das Spiel ist aus: Niemand soll daran denken müssen, auch noch das Video zu stoppen. Vor der Eingabe
    // „Ende“ aufrufen, dann geht der Stopp als Erstes hinaus.
    private function beendeVideo() {
        merkeVideo(false);
        startFolgt = false;
        stoppVersuche = 3;
        if (fern.sollLaufen()) {
            stoppeVideo();
        }
    }

    // Läuft jede Sekunde. War das Handy weg oder blieb die Antwort aus, kommt der Stopp noch einmal.
    // Erledigt ist es erst, wenn das Handy das Ende des Spiels kennt und dabei kein Video gemeldet hat.
    private function pruefeVideoende() {
        if (stoppVersuche == 0 || fern.wartet() || !handy.verbunden()) {
            return;
        }
        if (fern.stand != Video.AUS) {
            stoppVersuche--;
            stoppeVideo();
        } else if (eingaben.anzahlOffen() == 0) {
            stoppVersuche = 0;
        }
    }

    // Schlösse man die App jetzt, käme der Stopp vielleicht nie an.
    private function videoNochAn() {
        return stoppVersuche > 0 && (fern.stoppt() || fern.stand != Video.AUS);
    }

    // true: Die Uhr fragt erst nach.
    function fragtVorSchliessen() {
        if (videoNochAn()) {
            frage(self, "Video noch an. Schließen?", :schliesse);
            return true;
        }
        return false;
    }

    function schliesse() {
        System.exit();
    }

    // Ohne das hier bliebe eine Aufzeichnung ohne App zurück und die Uhr könnte hängen.
    function hoereAuf() {
        takt.stop();
        if (aufzeichnung.gibtEs()) {
            schreibeWerte();
            aufzeichnung.merkeZeit();
            var gut = aufzeichnung.speichere();
            protokoll.schreibe(gut ? "beendet, gespeichert" : "beendet, NICHT gespeichert");
        } else {
            protokoll.schreibe("beendet");
        }
        protokoll.sichere();
    }

    function blaettere() {
        zeigtWerte = !zeigtWerte && zustand != Zustand.BEREIT;
        WatchUi.requestUpdate();
    }

    // false: Die Uhr soll den Knopf selbst behandeln, also die App schließen.
    function druecke(taste) {
        if (zustand == Zustand.LAEUFT) {
            var art = null;
            if (taste == WatchUi.KEY_UP) {
                art = Art.PUNKT_ICH;
            } else if (taste == WatchUi.KEY_DOWN) {
                art = Art.PUNKT_GEGNER;
            } else if (taste == WatchUi.KEY_ENTER) {
                art = Art.FEHLER;
            } else if (taste == WatchUi.KEY_ESC) {
                art = Art.ZURUECK;
            }
            if (art != null && eingaben.passt(art)) {
                notiere(art);
            }
            return true;
        }
        if (taste == WatchUi.KEY_ENTER) {
            if (zustand == Zustand.BEREIT) {
                frageAufschlag(self);
            } else {
                weiter();
            }
            return true;
        }
        return !(zustand == Zustand.BEREIT && taste == WatchUi.KEY_ESC) || fragtVorSchliessen();
    }

    function starte(ichSchlageAuf) {
        stoppVersuche = 0;
        aufzeichnung.vergissZeit();
        nimmAuf(ichSchlageAuf ? Art.START_ICH : Art.START_GEGNER);
    }

    function weiter() {
        nimmAuf(Art.WEITER);
        if (videoWartet) {
            starteVideo();
        }
    }

    private function nimmAuf(art) {
        if (!aufzeichnung.beginne()) {
            protokoll.schreibe("Aufzeichnung startet nicht");
        }
        wechsle(Zustand.LAEUFT, art);
    }

    // Wie bei Garmins Aktivitäten: Die Aufzeichnung hält an, gespeichert wird noch nichts. Das Video
    // hält mit an.
    function pausiere() {
        aufzeichnung.pausiere();
        wechsle(Zustand.PAUSE, Art.PAUSE);
        if (startFolgt) {
            startFolgt = false;
            merkeVideo(true);
        } else if (fern.sollLaufen()) {
            merkeVideo(true);
            stoppeVideo();
        }
    }

    function speichere() {
        beendeVideo();
        // Nach einer Unterbrechung ist schon gespeichert.
        if (aufzeichnung.gibtEs()) {
            schreibeWerte();
            protokoll.schreibe(aufzeichnung.speichere() ? "gespeichert" : "NICHT gespeichert");
        }
        wechsle(Zustand.BEREIT, Art.ENDE);
    }

    // Zum Vergleich mit dem, was Garmin Connect danach zeigt.
    private function schreibeWerte() {
        var w = aufzeichnung.werte();
        if (w == null) {
            return;
        }
        protokoll.schreibe("Puls Mittel " + oder(w.averageHeartRate) + ", max " + oder(w.maxHeartRate));
        protokoll.schreibe(oder(w.calories) + " kcal, Effekt " + (w.trainingEffect == null ? "-" : w.trainingEffect.format("%.1f")));
        protokoll.schreibe("Strecke " + (w.elapsedDistance == null ? "-" : w.elapsedDistance.toNumber().toString()) + " m");
    }

    private function oder(wert) {
        return wert == null ? "-" : wert.toString();
    }

    function verwirf() {
        beendeVideo();
        aufzeichnung.verwirf();
        wechsle(Zustand.BEREIT, Art.VERWORFEN);
    }

    function loescheAlles() {
        eingaben.loesche();
        protokoll.loesche();
        WatchUi.requestUpdate();
    }

    // Der Zeitpunkt genügt: Das Handy sucht dazu im Video den letzten Ballwechsel davor.
    function merkeHighlight() {
        highlightUm = System.getTimer();
        notiere(Art.HIGHLIGHT);
    }

    // So lange steht die Bestätigung da.
    function zeigtHighlight() {
        return highlightUm != null && System.getTimer() - highlightUm < 5000;
    }

    private function wechsle(neu, art) {
        zustand = neu;
        Application.Storage.setValue("laeuft", neu != Zustand.BEREIT);
        notiere(art);
    }

    private function notiere(art) {
        eingaben.notiere(art);
        // Nach jeder Eingabe den neuen Stand zeigen.
        zeigtWerte = false;
        var punkt = art == Art.PUNKT_ICH || art == Art.PUNKT_GEGNER || art == Art.FEHLER;
        vibriere(art, punkt && eingaben.zaehler.seitenwechsel());
        protokoll.schreibe(Art.name(art));
        if (punkt || art == Art.ZURUECK) {
            protokoll.schreibe(eingaben.zaehler.kurz() + "  (" + eingaben.dauerMs + " ms)");
        }
        protokoll.sichere();
        handy.schaueNach();
        WatchUi.requestUpdate();
    }

    private function vibriere(art, seitenwechsel) {
        if (!(Attention has :vibrate)) {
            return;
        }
        var folge = muster(art);
        if (seitenwechsel) {
            // Nach dem Punkt noch einmal lang
            folge.add(new Attention.VibeProfile(0, 300));
            folge.add(new Attention.VibeProfile(75, 500));
        }
        Attention.vibrate(folge);
    }

    // Jede Eingabe fühlt sich anders an, damit man nicht hinsehen muss. Höchstens acht Abschnitte.
    private function muster(art) {
        var an = new Attention.VibeProfile(75, 120);
        var aus = new Attention.VibeProfile(0, 100);
        if (art == Art.PUNKT_ICH) {
            return [an];
        } else if (art == Art.PUNKT_GEGNER) {
            return [an, aus, an];
        } else if (art == Art.ZURUECK) {
            return [an, aus, an, aus, an];
        } else if (art == Art.HIGHLIGHT) {
            return [an, aus, an, aus, an, aus, an];
        }
        return [new Attention.VibeProfile(75, 500)];
    }

    // Meldungen vom Handy, anders als jede Eingabe: gut lang und kurz, schlecht dreimal lang.
    private function vibriereMeldung(gut) {
        if (!(Attention has :vibrate)) {
            return;
        }
        var lang = new Attention.VibeProfile(75, 500);
        var aus = new Attention.VibeProfile(0, 150);
        var muster = [lang, aus, new Attention.VibeProfile(75, 120)];
        if (!gut) {
            muster = [lang, aus, lang, aus, lang];
        }
        Attention.vibrate(muster);
    }
}
