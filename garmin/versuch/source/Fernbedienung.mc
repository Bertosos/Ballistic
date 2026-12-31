import Toybox.Lang;
import Toybox.System;
import Toybox.Time;

// Was die Uhr vom Handy verlangt. Die Zahlen in dieser Datei gehen ans Handy und zurück, also nie
// umnummerieren.
module Befehl {
    const START = 1;
    const STOPP = 2;
    const TEIL = 3;
    const BILD = 4;
}

// Was mit der Aufnahme am Handy gerade ist.
module Video {
    const AUS = 0;
    const OEFFNET = 1;
    const LAEUFT = 2;
}

// Was aus einem Befehl wurde.
module Folge {
    const GUT = 1;
    const ZU_SPAET = 2;
    const NICHT_OFFEN = 3;
    const BESCHAEFTIGT = 4;
    const KEINE_KAMERA = 5;
    const KEINE_MITTEILUNG = 6;
    const KEIN_VIDEO = 7;

    // In die unterste Zeile der runden Anzeige passen etwa 17 Zeichen.
    function text(folge) {
        switch (folge) {
            case ZU_SPAET: return "Kam zu spät an";
            case NICHT_OFFEN: return "Handy-App öffnen";
            case BESCHAEFTIGT: return "Handy ist belegt";
            case KEINE_KAMERA: return "Kamera verboten";
            case KEINE_MITTEILUNG: return "Mitteilungen aus";
            case KEIN_VIDEO: return "Kein Video läuft";
        }
        return "Ging nicht";
    }
}

module Warnung {
    const KEINE = 0;
    const HITZE = 1;
    const SPEICHER = 2;
}

// Steuert die Aufnahme am Handy. Gesendet wird in Handy.mc, hier steht nur, was zu sagen ist und
// was das Handy zuletzt gemeldet hat. „Läuft“ gilt erst, wenn das Handy es sagt.
class Fernbedienung {
    // Das Handy nimmt einen Befehl nur an, solange er jünger als 12 s ist. Kommt bis hierhin keine
    // Antwort, geht die Aufnahme also auch später nicht mehr von selbst los.
    const VERFALL_MS = 16000;
    const ZIEL_MS = 20000;
    // So oft fragt die Uhr nach: solange sich etwas ändert, und während der Aufnahme.
    const OFT_MS = 2000;
    const SELTEN_MS = 30000;
    const STUMM_MS = 100000;
    const MELDUNG_MS = 10000;
    const MELDUNG_LANG_MS = 300000;

    private var protokoll;

    var stand = Video.AUS;
    private var teil = 0;
    private var warnung = Warnung.KEINE;
    private var gehoertSeit = 0;
    private var gefragtSeit = 0;

    // [Nummer, Art, Uhrzeit am Handy], bis das Handy darauf antwortet
    var befehl = null;
    private var befehlSeit = 0;
    private var letzteNummer = 0;
    // So soll es nach dem letzten Befehl werden.
    private var ziel = null;
    private var zielSeit = 0;

    private var gemeldet = null;
    private var gemeldetSeit = 0;
    private var gemeldetMs = 0;
    var schlecht = false;
    // 0 nichts, 1 gut, 2 schlecht. Spürbar macht es erst Spiel.jedeSekunde: Eine Antwort kann auch
    // kommen, wenn die App noch nicht vorn ist, und dann darf sie nicht vibrieren.
    var vibration = 0;

    function initialize(protokoll) {
        self.protokoll = protokoll;
    }

    // unterschiedS: Um so viele Sekunden geht das Handy vor, wenn das schon bekannt ist.
    function verlange(art, unterschiedS) {
        var jetzt = Time.now().value();
        letzteNummer = jetzt > letzteNummer ? jetzt : letzteNummer + 1;
        befehl = [letzteNummer, art, jetzt + (unterschiedS == null ? 0 : unterschiedS)];
        befehlSeit = System.getTimer();
        ziel = null;
        gemeldet = null;
        protokoll.schreibe(wartetext(art));
    }

    function melde(text, gut) {
        gemeldet = text;
        gemeldetSeit = System.getTimer();
        gemeldetMs = MELDUNG_MS;
        schlecht = !gut;
        vibration = gut ? 1 : 2;
        protokoll.schreibe(text);
    }

    // Läuft jede Sekunde.
    function pruefe() {
        if (befehl != null && System.getTimer() - befehlSeit >= VERFALL_MS) {
            befehl = null;
            melde("Keine Antwort", false);
        }
        if (ziel != null && System.getTimer() - zielSeit > ZIEL_MS) {
            melde(ziel == Video.LAEUFT ? "Video geht nicht" : "Video läuft noch", false);
            ziel = null;
        }
    }

    function willSenden() {
        var seit = System.getTimer() - gefragtSeit;
        if (ziel != null || stand == Video.OEFFNET) {
            return befehl != null || seit >= OFT_MS;
        }
        return befehl != null || (stand == Video.LAEUFT && seit >= SELTEN_MS);
    }

    function gefragt() {
        gefragtSeit = System.getTimer();
    }

    // d: eine Antwort vom Handy
    function nimm(d) {
        if (!(d["a"] instanceof Lang.Number)) {
            if (befehl != null) {
                befehl = null;
                melde("Handy-App zu alt", false);
            }
            return;
        }
        if (befehl != null && d["b"] instanceof Lang.Number && d["b"] == befehl[0]) {
            var art = befehl[1];
            befehl = null;
            folge(art, d["r"]);
        }
        nimmStand(d["a"], d["t"] instanceof Lang.Number ? d["t"] : 0, d["w"] instanceof Lang.Number ? d["w"] : 0);
    }

    private function folge(art, was) {
        if (was != Folge.GUT) {
            melde(Folge.text(was), false);
        } else if (art == Befehl.TEIL) {
            melde("Neuer Teil", true);
        } else if (art == Befehl.BILD) {
            melde("Bild kommt gleich", true);
        } else {
            ziel = art == Befehl.START ? Video.LAEUFT : Video.AUS;
            zielSeit = System.getTimer();
        }
    }

    private function nimmStand(neu, neuerTeil, neueWarnung) {
        var vorher = stand;
        stand = neu;
        teil = neuerTeil;
        gehoertSeit = System.getTimer();
        if (ziel != null) {
            if (stand == ziel) {
                ziel = null;
                melde(stand == Video.LAEUFT ? "Video läuft" : "Video ist aus", true);
            } else if (stand == Video.AUS) {
                ziel = null;
                melde("Video geht nicht", false);
            }
        } else if (vorher != Video.AUS && stand == Video.AUS) {
            // Das hat nicht die Uhr veranlasst, also lange zeigen.
            melde("Video ist aus!", false);
            gemeldetMs = MELDUNG_LANG_MS;
        }
        if (neueWarnung != warnung) {
            warnung = neueWarnung;
            if (warnung != Warnung.KEINE) {
                protokoll.schreibe(warntext());
                vibration = 2;
            }
        }
    }

    // Was gerade geschieht oder eben geschah; null: nichts.
    function meldung() {
        if (befehl != null) {
            return wartetext(befehl[1]);
        }
        if (ziel != null) {
            return ziel == Video.LAEUFT ? "Video startet" : "Video stoppt";
        }
        if (gemeldet != null && System.getTimer() - gemeldetSeit < gemeldetMs) {
            return gemeldet;
        }
        return null;
    }

    // Ein Stopp ist unterwegs, oder das Handy schließt die Datei noch ab.
    function stoppt() {
        return (befehl != null && befehl[1] == Befehl.STOPP) || ziel == Video.AUS;
    }

    // Läuft das Video oder ist es gerade am Starten?
    function sollLaufen() {
        if (stoppt()) {
            return false;
        }
        return stand != Video.AUS || ziel == Video.LAEUFT || (befehl != null && befehl[1] == Befehl.START);
    }

    function wartet() {
        return befehl != null || ziel != null;
    }

    // Wie es um die laufende Aufnahme steht; null: Es läuft keine.
    function zustand() {
        if (stand == Video.AUS) {
            return null;
        }
        if (stumm()) {
            return "Keine Antwort";
        }
        if (warnung != Warnung.KEINE) {
            return warntext();
        }
        return stand == Video.OEFFNET ? "Video startet" : "Video, Teil " + teil;
    }

    function gesund() {
        return !stumm() && warnung == Warnung.KEINE;
    }

    private function stumm() {
        return System.getTimer() - gehoertSeit > STUMM_MS;
    }

    private function warntext() {
        return warnung == Warnung.HITZE ? "Handy zu heiß!" : "Speicher knapp!";
    }

    private function wartetext(art) {
        switch (art) {
            case Befehl.START: return "Video startet";
            case Befehl.STOPP: return "Video stoppt";
            case Befehl.TEIL: return "Teil wechselt";
        }
        return "Bild wird geholt";
    }
}
