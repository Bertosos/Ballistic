import Toybox.Application;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;
import Toybox.Time.Gregorian;

// Was zuletzt geschah, zum Ablesen auf der Uhr. Übersteht auch ein Ende der App.
class Protokoll {
    const PLATZ = 60;

    var zeilen;

    function initialize() {
        var alt = Application.Storage.getValue("protokoll");
        zeilen = alt == null ? [] : alt;
    }

    function schreibe(text) {
        var t = Gregorian.info(Time.now(), Time.FORMAT_SHORT);
        var zeile = Lang.format("$1$:$2$ $3$", [t.min.format("%02d"), t.sec.format("%02d"), text]);
        System.println(zeile);
        zeilen.add(zeile);
        if (zeilen.size() > PLATZ) {
            zeilen = zeilen.slice(zeilen.size() - PLATZ, null);
        }
    }

    function sichere() {
        try {
            Application.Storage.setValue("protokoll", zeilen);
        } catch (e) {
            System.println("Protokoll nicht gespeichert");
        }
    }

    function loesche() {
        zeilen = [];
        sichere();
    }
}
