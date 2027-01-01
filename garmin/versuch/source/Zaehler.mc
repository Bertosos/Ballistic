import Toybox.Lang;

// Tennis zählen: mit Vorteil, Tiebreak bis 7 bei 6:6, auch im letzten Satz. Dieselben Regeln wie
// im Handy (android/core, Scoring.kt); garmin/pruefen spielt dessen Testspiele hier nach.
// Überall gilt: 0 = ich, 1 = Gegner.
class Zaehler {
    // Der Stand steht in einem einfachen Array: So ist er mit einem Befehl kopiert.
    const PUNKTE = 0;
    const SPIELE = 2;
    const SAETZE = 4;
    // Wer das laufende Spiel aufschlägt, im Tiebreak: wer ihn begonnen hat.
    const AUFSCHLAG = 6;
    const ZWEITER = 7;
    const TIEBREAK = 8;
    const SIEGER = 9;
    // Ab hier die Spiele der fertigen Sätze, je zwei Zahlen.
    const FERTIGE = 10;

    private var saetzeZumSieg;
    private var stand;
    // Die Stände vor jeder Eingabe, zum Zurücknehmen.
    private var vorher = [];

    function initialize(aufschlaeger, saetzeZumSieg) {
        self.saetzeZumSieg = saetzeZumSieg;
        stand = [0, 0, 0, 0, 0, 0, aufschlaeger, 0, 0, -1];
    }

    function punkt(wer) {
        if (sieger() != -1) {
            return false;
        }
        merke();
        zaehle(wer);
        return true;
    }

    // Beim zweiten Fehler geht der Punkt an den Rückschläger.
    function fehler() {
        if (sieger() != -1) {
            return false;
        }
        merke();
        if (stand[ZWEITER] == 0) {
            stand[ZWEITER] = 1;
        } else {
            zaehle(1 - aufschlaeger());
        }
        return true;
    }

    function laesstSichZuruecknehmen() {
        return vorher.size() > 0;
    }

    function zurueck() {
        if (vorher.size() > 0) {
            stand = vorher[vorher.size() - 1];
            vorher = vorher.slice(0, vorher.size() - 1);
        }
    }

    private function merke() {
        vorher.add(stand.slice(0, null));
    }

    private function zaehle(wer) {
        var meine = stand[PUNKTE + wer] + 1;
        var seine = stand[PUNKTE + 1 - wer];
        stand[PUNKTE + wer] = meine;
        stand[ZWEITER] = 0;
        if (meine >= (imTiebreak() ? 7 : 4) && meine - seine >= 2) {
            gewinneSpiel(wer);
        }
    }

    private function gewinneSpiel(wer) {
        var meine = stand[SPIELE + wer] + 1;
        var seine = stand[SPIELE + 1 - wer];
        var satz = imTiebreak() || (meine >= 6 && meine - seine >= 2);
        stand[SPIELE + wer] = meine;
        stand[PUNKTE] = 0;
        stand[PUNKTE + 1] = 0;
        // Auch nach dem Tiebreak: Wer dort zuerst rückschlug, schlägt jetzt auf.
        stand[AUFSCHLAG] = 1 - stand[AUFSCHLAG];
        stand[TIEBREAK] = meine == 6 && seine == 6 ? 1 : 0;
        if (satz) {
            stand.add(stand[SPIELE]);
            stand.add(stand[SPIELE + 1]);
            stand[SPIELE] = 0;
            stand[SPIELE + 1] = 0;
            stand[SAETZE + wer] += 1;
            if (stand[SAETZE + wer] == saetzeZumSieg) {
                stand[SIEGER] = wer;
            }
        }
    }

    function aufschlaeger() {
        if (!imTiebreak()) {
            return stand[AUFSCHLAG];
        }
        // Im Tiebreak: erst einer, dann immer zwei.
        var gespielt = stand[PUNKTE] + stand[PUNKTE + 1];
        return (gespielt + 1) / 2 % 2 == 0 ? stand[AUFSCHLAG] : 1 - stand[AUFSCHLAG];
    }

    function zweiterAufschlag() {
        return stand[ZWEITER] == 1;
    }

    function imTiebreak() {
        return stand[TIEBREAK] == 1;
    }

    // Wechseln die beiden jetzt die Seiten? Nach jedem ungeraden Spiel eines Satzes und im Tiebreak nach
    // je sechs Punkten. Ein Satz mit gerader Zahl an Spielen ändert nichts: Dann erst nach dem nächsten Spiel.
    // Ab dem ersten Aufschlag danach wieder nein.
    function seitenwechsel() {
        var gespielt = stand[PUNKTE] + stand[PUNKTE + 1];
        if (sieger() != -1 || zweiterAufschlag()) {
            return false;
        }
        if (imTiebreak()) {
            return gespielt > 0 && gespielt % 6 == 0;
        }
        var spiele = stand[SPIELE] + stand[SPIELE + 1];
        if (spiele == 0 && stand.size() > FERTIGE) {
            spiele = stand[stand.size() - 2] + stand[stand.size() - 1];
        }
        return gespielt == 0 && spiele % 2 == 1;
    }

    // -1, solange gespielt wird
    function sieger() {
        return stand[SIEGER];
    }

    function hatVorteil(wer) {
        var meine = stand[PUNKTE + wer];
        return !imTiebreak() && meine > 3 && meine > stand[PUNKTE + 1 - wer];
    }

    // 0, 15, 30, 40; im Tiebreak die Punkte selbst
    function punkte(wer) {
        var p = stand[PUNKTE + wer];
        if (imTiebreak()) {
            return p.toString();
        }
        var namen = ["0", "15", "30", "40"];
        return namen[p > 3 ? 3 : p];
    }

    function spiele(wer) {
        return stand[SPIELE + wer];
    }

    // Fertige Sätze, etwa „6:4  3:6“; leer im ersten Satz.
    function saetze() {
        var text = "";
        for (var i = FERTIGE; i < stand.size(); i += 2) {
            text += (i == FERTIGE ? "" : "  ") + stand[i] + ":" + stand[i + 1];
        }
        return text;
    }

    // Für das Protokoll, etwa „15:40, 1:3“
    function kurz() {
        if (sieger() != -1) {
            return saetze();
        }
        var links = hatVorteil(0) ? "V" : punkte(0);
        var rechts = hatVorteil(1) ? "V" : punkte(1);
        return links + ":" + rechts + ", " + spiele(0) + ":" + spiele(1);
    }
}
