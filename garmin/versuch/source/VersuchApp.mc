import Toybox.Application;
import Toybox.Lang;
import Toybox.WatchUi;

// Steht auf der Uhr am Anfang und im Menü. Bei jeder Fassung, die auf die Uhr soll, um eins erhöhen.
const FASSUNG = "7";

// Kleiner Versuch auf der echten Uhr (docs/GARMIN.md, Stufe 0): Knöpfe, Vibration,
// Tennis-Aufzeichnung, Weiterzählen nach einem Abbruch und die Übertragung ans Handy.
class VersuchApp extends Application.AppBase {
    var spiel;

    function initialize() {
        AppBase.initialize();
    }

    function onStart(state) {
        spiel = new Spiel();
        spiel.beginne();
    }

    // Die fēnix 7 beendet die App auch von sich aus, etwa beim Wechsel zum Zifferblatt.
    function onStop(state) {
        spiel.hoereAuf();
    }

    function onActive(state) {
        spiel.vorn = true;
        spiel.protokoll.schreibe("App vorn");
    }

    function onInactive(state) {
        spiel.vorn = false;
        spiel.protokoll.schreibe("App im Hintergrund");
        spiel.protokoll.sichere();
    }

    function getInitialView() {
        return [new Ansicht(spiel), new Tasten(spiel)];
    }
}
