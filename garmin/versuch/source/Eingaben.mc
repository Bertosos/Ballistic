import Toybox.Application;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;

// Was eine Eingabe bedeutet. Die Zahlen gehen ans Handy, also nie umnummerieren.
module Art {
    // Start sagt gleich, wer zuerst aufschlägt.
    const START_ICH = 1;
    const PUNKT_ICH = 2;
    const PUNKT_GEGNER = 3;
    const FEHLER = 4;
    const ZURUECK = 5;
    const PAUSE = 6;
    const WEITER = 7;
    const ENDE = 8;
    const VERWORFEN = 9;
    const START_GEGNER = 10;
    // Der letzte Ballwechsel soll im Video einen Stern bekommen. Ändert nichts am Spielstand.
    const HIGHLIGHT = 11;

    function name(art) {
        switch (art) {
            case START_ICH: return "Start, ich schlage auf";
            case START_GEGNER: return "Start, Gegner schlägt auf";
            case PUNKT_ICH: return "Punkt ich";
            case PUNKT_GEGNER: return "Punkt Gegner";
            case FEHLER: return "Aufschlagfehler";
            case ZURUECK: return "Zurück";
            case PAUSE: return "Pause";
            case WEITER: return "Weiter";
            case ENDE: return "Ende";
            case VERWORFEN: return "Verworfen";
            case HIGHLIGHT: return "Highlight";
        }
        return "?";
    }
}

// Alle Eingaben in der Reihenfolge, in der sie kamen. Es wird nur angehängt, nie geändert:
// Auch „Zurück“ ist eine Eingabe. So reicht dem Handy eine einzige Nummer als Bestätigung.
class Eingaben {
    const PLATZ = 600;
    const SAETZE_ZUM_SIEG = 2;

    // je Eingabe [Nummer, Art, Uhrzeit in Sekunden seit 1970]
    var liste;
    // Bis zu dieser Nummer hat das Handy alles.
    var bestaetigt;
    // Unterscheidet neu aufgespielte Apps, deren Nummern wieder bei 1 beginnen.
    var kennung;
    var speicherVoll = false;
    // So lange dauerte das letzte Speichern.
    var dauerMs = 0;

    // Der Spielstand seit dem letzten Start.
    var zaehler;

    function initialize() {
        liste = lies("liste", []);
        bestaetigt = lies("bestaetigt", 0);
        kennung = lies("kennung", null);
        if (kennung == null) {
            kennung = Time.now().value();
            merke("kennung", kennung);
        }
        // Nach einem Neustart der App alles seit dem letzten Start noch einmal durchzählen.
        zaehler = new Zaehler(0, SAETZE_ZUM_SIEG);
        for (var i = letzterStart(); i < liste.size(); i++) {
            wendeAn(liste[i][1]);
        }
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
        wendeAn(art);
        // Alte Matches weichen, das laufende bleibt immer ganz: Sonst stimmte der Stand nicht mehr.
        if (liste.size() > PLATZ) {
            liste = liste.slice(letzterStart(), null);
        }
        var vorher = System.getTimer();
        merke("liste", liste);
        dauerMs = System.getTimer() - vorher;
    }

    // Nach dem Matchball zählt nichts mehr, und ohne Eingabe gibt es nichts zurückzunehmen.
    function passt(art) {
        return art == Art.ZURUECK ? zaehler.laesstSichZuruecknehmen() : zaehler.sieger() == -1;
    }

    private function letzterStart() {
        for (var i = liste.size() - 1; i > 0; i--) {
            if (liste[i][1] == Art.START_ICH || liste[i][1] == Art.START_GEGNER) {
                return i;
            }
        }
        return 0;
    }

    private function wendeAn(art) {
        if (art == Art.START_ICH || art == Art.START_GEGNER) {
            zaehler = new Zaehler(art == Art.START_ICH ? 0 : 1, SAETZE_ZUM_SIEG);
        } else if (art == Art.PUNKT_ICH) {
            zaehler.punkt(0);
        } else if (art == Art.PUNKT_GEGNER) {
            zaehler.punkt(1);
        } else if (art == Art.FEHLER) {
            zaehler.fehler();
        } else if (art == Art.ZURUECK) {
            zaehler.zurueck();
        }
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
        zaehler = new Zaehler(0, SAETZE_ZUM_SIEG);
    }
}
