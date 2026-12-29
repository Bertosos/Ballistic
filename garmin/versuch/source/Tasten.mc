import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

// Knöpfe der Hauptseite. Schreibt mit, wie lange gedrückt wurde: Das ist ein Teil des Versuchs.
class Tasten extends WatchUi.BehaviorDelegate {
    private var spiel;
    private var gedrueckt = {};

    function initialize(spiel) {
        BehaviorDelegate.initialize();
        self.spiel = spiel;
    }

    static function name(taste) {
        switch (taste) {
            case WatchUi.KEY_UP: return "oben";
            case WatchUi.KEY_DOWN: return "unten";
            case WatchUi.KEY_ENTER: return "Start";
            case WatchUi.KEY_ESC: return "zurück";
            case WatchUi.KEY_MENU: return "Menü";
            case WatchUi.KEY_LIGHT: return "Licht";
        }
        return "Taste " + taste;
    }

    function onMenu() {
        spiel.protokoll.schreibe("Menü geöffnet");
        oeffneMenue(spiel);
        return true;
    }

    function onKeyPressed(ereignis) {
        gedrueckt[ereignis.getKey()] = System.getTimer();
        return false;
    }

    function onKeyReleased(ereignis) {
        var seit = gedrueckt[ereignis.getKey()];
        if (seit != null && System.getTimer() - seit > 600) {
            spiel.protokoll.schreibe(name(ereignis.getKey()) + " lang " + (System.getTimer() - seit) + " ms");
        }
        return false;
    }

    function onKey(ereignis) {
        return spiel.druecke(ereignis.getKey());
    }
}
