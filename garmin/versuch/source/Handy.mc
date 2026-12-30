import Toybox.Communications;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;

// Schickt die Eingaben ans Handy, bis es sie bestätigt. Immer nur eine Nachricht auf einmal:
// Im Forum wird von Uhren berichtet, die nach gekreuzten Nachrichten nichts mehr empfangen.
//
// Uhr -> Handy: { "v" => 1, "id" => Kennung, "e" => [[Nummer, Art, Sekunden], ...],
//                 "s" => Uhrzeit der Uhr, "ms" => Laufzeit der Uhr }
// Handy -> Uhr: { "ok" => letzte Nummer, die es hat, "ms" => derselbe Wert zurück,
//                 "s" => Uhrzeit des Handys }
class Handy {
    const JE_NACHRICHT = 10;
    const WARTEN_MS = 10000;
    const WARTEN_HOECHSTENS_MS = 60000;

    private var eingaben;
    private var protokoll;
    private var unterwegsSeit = null;
    private var warten = 10000;

    // Hin und zurück, zuletzt gemessen.
    var laufzeitMs = null;
    // Um so viele Sekunden geht das Handy vor.
    var unterschiedS = null;

    function initialize(eingaben, protokoll) {
        self.eingaben = eingaben;
        self.protokoll = protokoll;
    }

    function beginne() {
        Communications.registerForPhoneAppMessages(method(:empfange));
    }

    function verbunden() {
        return System.getDeviceSettings().phoneConnected;
    }

    // Läuft jede Sekunde und nach jeder Eingabe.
    function schaueNach() {
        if (unterwegsSeit != null) {
            if (System.getTimer() - unterwegsSeit < warten) {
                return;
            }
            // Keine Antwort: noch einmal, aber immer seltener.
            unterwegsSeit = null;
            warten = warten * 2 > WARTEN_HOECHSTENS_MS ? WARTEN_HOECHSTENS_MS : warten * 2;
        }
        if (eingaben.anzahlOffen() == 0 || !verbunden()) {
            return;
        }
        unterwegsSeit = System.getTimer();
        Communications.transmit({
            "v" => 1,
            "id" => eingaben.kennung,
            "e" => eingaben.offene(JE_NACHRICHT),
            "s" => Time.now().value(),
            "ms" => unterwegsSeit
        }, null, new Zustellung(self));
    }

    // Garmin Connect hat die Nachricht. Ob Ballistic sie hat, sagt erst die Antwort.
    function zugestellt(gut) {
        var dauer = unterwegsSeit == null ? 0 : System.getTimer() - unterwegsSeit;
        protokoll.schreibe((gut ? "gesendet " : "Sendefehler ") + dauer + " ms");
    }

    // Garmins Übersetzer verlangt hier genau diese Typen.
    function empfange(nachricht as Communications.PhoneAppMessage) as Void {
        verarbeite(nachricht.data);
    }

    private function verarbeite(d) {
        if (!(d instanceof Lang.Dictionary) || !(d["ok"] instanceof Lang.Number)) {
            protokoll.schreibe("unbekannte Nachricht");
            return;
        }
        if (d["ms"] instanceof Lang.Number) {
            laufzeitMs = System.getTimer() - d["ms"];
        }
        if (d["s"] instanceof Lang.Number) {
            unterschiedS = d["s"] - Time.now().value();
        }
        if (!eingaben.bestaetige(d["ok"])) {
            // Nichts Neues: nicht gleich wieder senden, sonst schaukelt es sich auf.
            protokoll.schreibe("Antwort ohne Neues: " + d["ok"]);
            return;
        }
        protokoll.schreibe("bestätigt bis " + d["ok"] + (laufzeitMs == null ? "" : ", " + laufzeitMs + " ms"));
        unterwegsSeit = null;
        warten = WARTEN_MS;
        schaueNach();
    }
}

class Zustellung extends Communications.ConnectionListener {
    private var handy;

    function initialize(handy) {
        ConnectionListener.initialize();
        self.handy = handy;
    }

    function onComplete() {
        handy.zugestellt(true);
    }

    function onError() {
        handy.zugestellt(false);
    }
}
