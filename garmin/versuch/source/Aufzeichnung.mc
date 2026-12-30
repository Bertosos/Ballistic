import Toybox.Activity;
import Toybox.ActivityRecording;
import Toybox.Application;
import Toybox.Lang;
import Toybox.Position;
import Toybox.Sensor;
import Toybox.System;

// Zeichnet Tennis auf, damit es wie gewohnt in Garmin Connect erscheint, möglichst mit
// demselben Umfang wie Garmins eigene Tennis-Aktivität. Kalorien, Herzfrequenzbereiche und
// Trainingseffekt rechnet die Uhr selbst; ob alles ankommt, zeigt der Versuch.
class Aufzeichnung {
    // Weg und Strecke. Aus, bis der Nutzer es einschaltet: So verlangt es Garmin.
    var gps;
    private var sitzung = null;
    // Spielzeit dieses Matches aus früheren Aufzeichnungen. Beendet die Uhr die App, beginnt danach eine
    // neue, die wieder bei null zählt.
    private var vorherMs = 0;

    function initialize() {
        gps = Application.Storage.getValue("gps") == true;
        var alt = Application.Storage.getValue("vorherMs");
        vorherMs = alt == null ? 0 : alt;
    }

    function schalteGps() {
        gps = !gps;
        Application.Storage.setValue("gps", gps);
    }

    function gibtEs() {
        return sitzung != null;
    }

    function beginne() {
        if (sitzung == null) {
            Sensor.setEnabledSensors([Sensor.SENSOR_HEARTRATE]);
            if (gps) {
                Position.enableLocationEvents(Position.LOCATION_CONTINUOUS, method(:ort));
            }
            sitzung = ActivityRecording.createSession({
                :name => "Tennis",
                :sport => Activity.SPORT_TENNIS,
                :subSport => Activity.SUB_SPORT_GENERIC
            });
        }
        return sitzung.start();
    }

    // So lange läuft das Match schon, Pausen nicht mitgezählt.
    function dauerMs() {
        var w = werte();
        return vorherMs + (sitzung == null || w == null || w.timerTime == null ? 0 : w.timerTime);
    }

    // Vor dem Speichern aufrufen, danach ist die Zeit der Uhr weg.
    function merkeZeit() {
        setzeZeit(dauerMs());
    }

    function vergissZeit() {
        setzeZeit(0);
    }

    private function setzeZeit(ms) {
        vorherMs = ms;
        try {
            Application.Storage.setValue("vorherMs", ms);
        } catch (e) {
            System.println("Zeit nicht gespeichert");
        }
    }

    // Die Uhr schreibt den Ort selbst mit, sie verlangt nur einen Empfänger.
    function ort(info as Position.Info) as Void {
    }

    function pausiere() {
        if (sitzung != null && sitzung.isRecording()) {
            sitzung.stop();
        }
    }

    function speichere() {
        return schliesse(true);
    }

    function verwirf() {
        return schliesse(false);
    }

    private function schliesse(behalten) {
        if (sitzung == null) {
            return false;
        }
        pausiere();
        var gut = behalten ? sitzung.save() : sitzung.discard();
        sitzung = null;
        // Beendet die Uhr die App, ist sie nicht mehr vorn und darf das vielleicht nicht. Dann schaltet
        // die Uhr selbst ab.
        try {
            Sensor.setEnabledSensors([]);
            Position.enableLocationEvents(Position.LOCATION_DISABLE, method(:ort));
        } catch (e) {
            System.println("Sensoren nicht abgeschaltet");
        }
        return gut;
    }

    // Puls, Kalorien, Zeit und mehr, wie die Uhr sie gerade kennt. Einzelne Werte können fehlen.
    function werte() {
        return Activity.getActivityInfo();
    }
}
