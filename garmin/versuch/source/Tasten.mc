import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

// Knöpfe der Hauptseite. Schreibt mit, wie lange gedrückt wurde: Das ist ein Teil des Versuchs.
class Tasten extends WatchUi.BehaviorDelegate {
    private var spiel;
    // Wann der Knopf hinunterging, und ob daraus noch keine Eingabe wurde. Getrennt, weil offen
    // ist, ob die Uhr erst das Loslassen meldet oder erst die Eingabe.
    private var unten = {};
    private var gedrueckt = {};
    // Meldet die Uhr, wann ein Knopf hinuntergeht?
    private var kenntDruck = false;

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
        unten[ereignis.getKey()] = System.getTimer();
        gedrueckt[ereignis.getKey()] = true;
        kenntDruck = true;
        return false;
    }

    function onKeyReleased(ereignis) {
        var seit = unten[ereignis.getKey()];
        if (seit != null && System.getTimer() - seit > 600) {
            spiel.protokoll.schreibe(name(ereignis.getKey()) + " lang " + (System.getTimer() - seit) + " ms");
        }
        return false;
    }

    // Wischen nach rechts kommt auf manchen Uhren als „zurück“ an und würde einen Punkt
    // zurücknehmen. Ein echter Knopf ging vorher hinunter.
    function onKey(ereignis) {
        var taste = ereignis.getKey();
        if (kenntDruck && gedrueckt[taste] == null) {
            spiel.protokoll.schreibe(name(taste) + " ohne Druck");
            return true;
        }
        gedrueckt[taste] = null;
        return spiel.druecke(taste);
    }

    function onSwipe(ereignis) {
        var richtung = ereignis.getDirection();
        if (richtung == WatchUi.SWIPE_UP || richtung == WatchUi.SWIPE_DOWN) {
            spiel.blaettere();
        }
        return true;
    }

    // Antippen und Festhalten bedeuten nichts.
    function onTap(ereignis) {
        return true;
    }

    function onHold(ereignis) {
        return true;
    }
}
