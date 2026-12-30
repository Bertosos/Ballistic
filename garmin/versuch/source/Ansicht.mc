import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

const MITTIG = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;

// Hauptseite. Die Maße gelten für 240 x 240, andere Uhren stehen nicht im Manifest.
class Ansicht extends WatchUi.View {
    private var spiel;

    function initialize(spiel) {
        View.initialize();
        self.spiel = spiel;
    }

    function onUpdate(dc) {
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_BLACK);
        dc.clear();
        if (spiel.zustand == Zustand.BEREIT) {
            zeichneBereit(dc);
        } else if (spiel.zeigtWerte) {
            zeichneWerte(dc, spiel.aufzeichnung.werte());
            return;
        } else {
            zeichneSpiel(dc);
        }
        schreibe(dc, 210, Graphics.FONT_XTINY, Graphics.COLOR_LT_GRAY, handytext());
    }

    private function schreibe(dc, y, schrift, farbe, text) {
        dc.setColor(farbe, Graphics.COLOR_TRANSPARENT);
        dc.drawText(120, y, schrift, text, MITTIG);
    }

    private function zeichneBereit(dc) {
        schreibe(dc, 50, Graphics.FONT_SMALL, Graphics.COLOR_WHITE, "Ballistic Versuch");
        schreibe(dc, 95, Graphics.FONT_TINY, Graphics.COLOR_GREEN, "rechts oben: Start");
        schreibe(dc, 125, Graphics.FONT_XTINY, Graphics.COLOR_LT_GRAY, "links Mitte lang: Menü");
        schreibe(dc, 165, Graphics.FONT_XTINY, Graphics.COLOR_LT_GRAY, spiel.eingaben.liste.size() + " Eingaben gespeichert");
    }

    private function zeichneSpiel(dc) {
        var e = spiel.eingaben;
        if (spiel.zustand == Zustand.LAEUFT) {
            schreibe(dc, 40, Graphics.FONT_TINY, Graphics.COLOR_GREEN, dauerUndPuls(spiel.aufzeichnung.werte()));
        } else {
            var kopf = spiel.zustand == Zustand.PAUSE ? "Pause" : "Unterbrochen";
            schreibe(dc, 40, Graphics.FONT_TINY, Graphics.COLOR_YELLOW, kopf);
        }
        schreibeUhrzeit(dc);
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(70, 64, Graphics.FONT_XTINY, "Ich", MITTIG);
        dc.drawText(170, 64, Graphics.FONT_XTINY, "Gegner", MITTIG);
        dc.drawLine(120, 60, 120, 142);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(70, 108, Graphics.FONT_NUMBER_MEDIUM, e.ich.toString(), MITTIG);
        dc.drawText(170, 108, Graphics.FONT_NUMBER_MEDIUM, e.gegner.toString(), MITTIG);
        schreibe(dc, 160, Graphics.FONT_TINY, Graphics.COLOR_WHITE, "Fehler " + e.fehler + kalorien(spiel.aufzeichnung.werte()));
        if (spiel.zustand == Zustand.LAEUFT) {
            schreibe(dc, 185, Graphics.FONT_XTINY, Graphics.COLOR_LT_GRAY, "zuletzt: " + Art.name(e.letzte));
        } else {
            schreibe(dc, 185, Graphics.FONT_XTINY, Graphics.COLOR_YELLOW, "rechts oben: weiter");
        }
    }

    // Zweite Seite: was Garmins Tennis-Aktivität auch zeigt.
    private function zeichneWerte(dc, w) {
        schreibeUhrzeit(dc);
        if (w == null) {
            return;
        }
        schreibe(dc, 42, Graphics.FONT_TINY, Graphics.COLOR_GREEN, dauer(w));
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(120, 86, Graphics.FONT_NUMBER_MEDIUM, oder(w.currentHeartRate), MITTIG);
        schreibe(dc, 126, Graphics.FONT_XTINY, Graphics.COLOR_LT_GRAY,
            "Puls   Mittel " + oder(w.averageHeartRate) + "   max " + oder(w.maxHeartRate));
        schreibe(dc, 154, Graphics.FONT_TINY, Graphics.COLOR_WHITE,
            oder(w.calories) + " kcal   " + (w.elapsedDistance == null ? "--" : (w.elapsedDistance / 1000.0).format("%.2f")) + " km");
        schreibe(dc, 184, Graphics.FONT_XTINY, Graphics.COLOR_LT_GRAY,
            "Trainingseffekt " + (w.trainingEffect == null ? "--" : w.trainingEffect.format("%.1f")));
    }

    private function schreibeUhrzeit(dc) {
        var jetzt = System.getClockTime();
        schreibe(dc, 16, Graphics.FONT_XTINY, Graphics.COLOR_LT_GRAY, zeit(jetzt.hour, jetzt.min));
    }

    private function oder(wert) {
        return wert == null ? "--" : wert.toString();
    }

    private function dauer(w) {
        var s = w.timerTime == null ? 0 : w.timerTime / 1000;
        if (s >= 3600) {
            return (s / 3600) + ":" + (s / 60 % 60).format("%02d") + ":" + (s % 60).format("%02d");
        }
        return zeit(s / 60, s % 60);
    }

    private function dauerUndPuls(w) {
        if (w == null) {
            return "";
        }
        return dauer(w) + "  " + oder(w.currentHeartRate) + " bpm";
    }

    private function kalorien(w) {
        return w == null || w.calories == null ? "" : "  " + w.calories + " kcal";
    }

    private function zeit(links, rechts) {
        return Lang.format("$1$:$2$", [links.format("%d"), rechts.format("%02d")]);
    }

    private function handytext() {
        if (spiel.eingaben.speicherVoll) {
            return "Speicher voll!";
        }
        if (!spiel.handy.verbunden()) {
            return "Handy fehlt";
        }
        var offen = spiel.eingaben.anzahlOffen();
        return offen == 0 ? "Handy hat alles" : "Handy: " + offen + " offen";
    }
}

// Die letzten Ereignisse, neueste oben.
class Protokollseite extends WatchUi.View {
    const JE_SEITE = 7;

    private var protokoll;
    private var ab = 0;

    function initialize(protokoll) {
        View.initialize();
        self.protokoll = protokoll;
    }

    function blaettere(richtung) {
        var neu = ab + richtung * JE_SEITE;
        if (neu >= 0 && neu < protokoll.zeilen.size()) {
            ab = neu;
            WatchUi.requestUpdate();
        }
    }

    function onUpdate(dc) {
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_BLACK);
        dc.clear();
        var n = protokoll.zeilen.size();
        for (var i = 0; i < JE_SEITE && ab + i < n; i++) {
            dc.drawText(120, 42 + i * 26, Graphics.FONT_XTINY, protokoll.zeilen[n - 1 - ab - i], MITTIG);
        }
    }
}

class Protokolltasten extends WatchUi.BehaviorDelegate {
    private var seite;

    function initialize(seite) {
        BehaviorDelegate.initialize();
        self.seite = seite;
    }

    function onNextPage() {
        seite.blaettere(1);
        return true;
    }

    function onPreviousPage() {
        seite.blaettere(-1);
        return true;
    }
}
