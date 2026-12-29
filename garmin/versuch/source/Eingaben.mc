import Toybox.Application;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;

// Was eine Eingabe bedeutet. Die Zahlen gehen ans Handy, also nie umnummerieren.
module Art {
    const START = 1;
    const PUNKT_ICH = 2;
    const PUNKT_GEGNER = 3;
    const FEHLER = 4;
    const ZURUECK = 5;
    const PAUSE = 6;
    const WEITER = 7;
    const ENDE = 8;
    const VERWORFEN = 9;

    function name(art) {
        switch (art) {
            case START: return "Start";
            case PUNKT_ICH: return "Punkt ich";
            case PUNKT_GEGNER: return "Punkt Gegner";
            case FEHLER: return "Fehler";
            case ZURUECK: return "Zurück";
            case PAUSE: return "Pause";
            case WEITER: return "Weiter";
            case ENDE: return "Ende";
            case VERWORFEN: return "Verworfen";
        }
        return "?";
    }
}

// Alle Eingaben in der Reihenfolge, in der sie kamen. Es wird nur angehängt, nie geändert:
// Auch „Zurück“ ist eine Eingabe. So reicht dem Handy eine einzige Nummer als Bestätigung.
class Eingaben {
    const PLATZ = 600;

    // je Eingabe [Nummer, Art, Uhrzeit in Sekunden seit 1970]
    var liste;
    // Bis zu dieser Nummer hat das Handy alles.
    var bestaetigt;
    // Unterscheidet neu aufgespielte Apps, deren Nummern wieder bei 1 beginnen.
    var kennung;
    var speicherVoll = false;
    // So lange dauerte das letzte Speichern.
    var dauerMs = 0;

    var ich = 0;
    var gegner = 0;
    var fehler = 0;
    var letzte = null;
    private var zaehlende = [];

    function initialize() {
        liste = lies("liste", []);
        bestaetigt = lies("bestaetigt", 0);
        kennung = lies("kennung", null);
        if (kennung == null) {
            kennung = Time.now().value();
            merke("kennung", kennung);
        }
        zaehle();
    }

    private function lies(name, sonst) {
        var wert = Application.Storage.getValue(name);
        return wert == null ? sonst : wert;
    }

    private function merke(name, wert) {
        try {
            Application.Storage.setValue(name, wert);
            speicherVoll = false;
        } catch (e) {
            speicherVoll = true;
        }
    }

    function letzteNummer() {
        return liste.size() == 0 ? bestaetigt : liste[liste.size() - 1][0];
    }

    // Jede Eingabe wird sofort gespeichert, denn die Uhr kann die App jederzeit beenden.
    function notiere(art) {
        liste.add([letzteNummer() + 1, art, Time.now().value()]);
        if (liste.size() > PLATZ) {
            liste = liste.slice(liste.size() - PLATZ, null);
        }
        var vorher = System.getTimer();
        merke("liste", liste);
        dauerMs = System.getTimer() - vorher;
        zaehle();
    }

    function laesstSichZuruecknehmen() {
        return zaehlende.size() > 0;
    }

    // Zählt ab dem letzten Start neu durch.
    private function zaehle() {
        zaehlende = [];
        for (var i = 0; i < liste.size(); i++) {
            var art = liste[i][1];
            if (art == Art.START) {
                zaehlende = [];
            } else if (art == Art.PUNKT_ICH || art == Art.PUNKT_GEGNER || art == Art.FEHLER) {
                zaehlende.add(art);
            } else if (art == Art.ZURUECK && zaehlende.size() > 0) {
                zaehlende = zaehlende.slice(0, zaehlende.size() - 1);
            }
        }
        ich = 0;
        gegner = 0;
        fehler = 0;
        for (var i = 0; i < zaehlende.size(); i++) {
            if (zaehlende[i] == Art.PUNKT_ICH) {
                ich++;
            } else if (zaehlende[i] == Art.PUNKT_GEGNER) {
                gegner++;
            } else {
                fehler++;
            }
        }
        letzte = liste.size() == 0 ? null : liste[liste.size() - 1][1];
    }

    function anzahlOffen() {
        var n = 0;
        for (var i = liste.size() - 1; i >= 0 && liste[i][0] > bestaetigt; i--) {
            n++;
        }
        return n;
    }

    // Die ältesten Eingaben, die das Handy noch nicht bestätigt hat.
    function offene(hoechstens) {
        var beginn = liste.size() - anzahlOffen();
        var ende = beginn + hoechstens;
        if (ende > liste.size()) {
            ende = liste.size();
        }
        return liste.slice(beginn, ende);
    }

    // Ja, wenn das Handy damit mehr hat als vorher.
    function bestaetige(nummer) {
        if (nummer <= bestaetigt || nummer > letzteNummer()) {
            return false;
        }
        bestaetigt = nummer;
        merke("bestaetigt", bestaetigt);
        return true;
    }

    // Die Nummern laufen weiter, damit das Handy nichts verwechselt.
    function loesche() {
        bestaetigt = letzteNummer();
        liste = [];
        merke("bestaetigt", bestaetigt);
        merke("liste", liste);
        zaehle();
    }
}
