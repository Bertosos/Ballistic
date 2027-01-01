import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

function oeffneMenue(spiel) {
    var menue = new WatchUi.Menu2({ :title => "Versuch" });
    // Ganz oben, was man im Spiel am häufigsten braucht: links Mitte lang, dann rechts oben.
    if (spiel.zustand == Zustand.LAEUFT) {
        menue.addItem(new WatchUi.MenuItem("Pause", spiel.fern.sollLaufen() ? "Video auch" : null, :pause, null));
        menue.addItem(highlight());
    } else if (spiel.zustand != Zustand.BEREIT) {
        menue.addItem(new WatchUi.MenuItem("Weiter", spiel.videoWartet ? "Video auch" : null, :weiter, null));
        menue.addItem(new WatchUi.MenuItem("Speichern", spiel.fern.sollLaufen() ? "stoppt auch Video" : "und beenden", :speichern, null));
        menue.addItem(highlight());
    }
    if (spiel.fern.stand == Video.AUS || spiel.fern.stoppt()) {
        menue.addItem(new WatchUi.MenuItem("Video starten", "am Handy", :videoStart, null));
        // Ein anderer Befehl würde einen Stopp verdrängen, der noch unterwegs ist.
        if (!spiel.fern.stoppt()) {
            menue.addItem(new WatchUi.MenuItem("Kamerabild", "als Benachrichtigung", :bild, null));
        }
    } else {
        menue.addItem(new WatchUi.MenuItem("Neuer Teil", "Video läuft", :teil, null));
        menue.addItem(new WatchUi.MenuItem("Video stoppen", null, :videoStopp, null));
    }
    if (spiel.zustand == Zustand.BEREIT) {
        menue.addItem(new WatchUi.MenuItem("Start", "Tennis aufzeichnen", :start, null));
    } else {
        if (spiel.zustand == Zustand.LAEUFT) {
            menue.addItem(new WatchUi.MenuItem("Speichern", spiel.fern.sollLaufen() ? "stoppt auch Video" : "und beenden", :speichern, null));
        }
        menue.addItem(new WatchUi.MenuItem(spiel.zeigtWerte ? "Punkte zeigen" : "Werte zeigen", "oder wischen", :blaettern, null));
    }
    // Nach einer Unterbrechung ist die Aufzeichnung schon gespeichert, da gibt es nichts zu verwerfen.
    if (spiel.aufzeichnung.gibtEs()) {
        menue.addItem(new WatchUi.MenuItem("Verwerfen", null, :verwerfen, null));
    }
    if (spiel.zustand == Zustand.BEREIT) {
        menue.addItem(new WatchUi.MenuItem("GPS", gpsText(spiel), :gps, null));
    }
    menue.addItem(new WatchUi.MenuItem("Protokoll", "Fassung " + FASSUNG, :protokoll, null));
    if (spiel.zustand == Zustand.BEREIT) {
        menue.addItem(new WatchUi.MenuItem("Alles löschen", "Eingaben und Protokoll", :loeschen, null));
        menue.addItem(new WatchUi.MenuItem("App schließen", null, :schliessen, null));
    }
    WatchUi.pushView(menue, new MenueTasten(spiel), WatchUi.SLIDE_UP);
}

// Auch noch in der Pause: Oft fällt es einem erst nach dem Matchball ein.
function highlight() {
    return new WatchUi.MenuItem("Highlight", "letzter Ballwechsel", :highlight, null);
}

// Ohne diese Antwort wüsste die Uhr nicht, wem ein Doppelfehler gehört.
function frageAufschlag(spiel) {
    var menue = new WatchUi.Menu2({ :title => "Wer schlägt auf?" });
    menue.addItem(new WatchUi.MenuItem("Ich", null, :ich, null));
    menue.addItem(new WatchUi.MenuItem("Gegner", null, :gegner, null));
    WatchUi.pushView(menue, new AufschlagTasten(spiel), WatchUi.SLIDE_UP);
}

class AufschlagTasten extends WatchUi.Menu2InputDelegate {
    private var spiel;

    function initialize(spiel) {
        Menu2InputDelegate.initialize();
        self.spiel = spiel;
    }

    function onSelect(eintrag) {
        WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
        spiel.starte(eintrag.getId() == :ich);
    }
}

function gpsText(spiel) {
    return spiel.aufzeichnung.gps ? "an" : "aus";
}

class MenueTasten extends WatchUi.Menu2InputDelegate {
    private var spiel;

    function initialize(spiel) {
        Menu2InputDelegate.initialize();
        self.spiel = spiel;
    }

    function onSelect(eintrag) {
        var was = eintrag.getId();
        if (was == :gps) {
            spiel.aufzeichnung.schalteGps();
            eintrag.setSubLabel(gpsText(spiel));
            return;
        }
        WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
        if (was == :videoStart) {
            spiel.starteVideo();
        } else if (was == :videoStopp) {
            frage(spiel, "Video stoppen?", :stoppeVideo);
        } else if (was == :teil) {
            spiel.handy.befiehl(Befehl.TEIL);
        } else if (was == :bild) {
            spiel.handy.befiehl(Befehl.BILD);
        } else if (was == :pause) {
            spiel.pausiere();
            // Gleich weiter ins Pausenmenü: Dort steht das Speichern.
            oeffneMenue(spiel);
        } else if (was == :highlight) {
            spiel.merkeHighlight();
        } else if (was == :start) {
            frageAufschlag(spiel);
        } else if (was == :weiter) {
            spiel.weiter();
        } else if (was == :blaettern) {
            spiel.blaettere();
        } else if (was == :speichern) {
            spiel.speichere();
        } else if (was == :verwerfen) {
            frage(spiel, "Aufzeichnung verwerfen?", :verwirf);
        } else if (was == :loeschen) {
            frage(spiel, "Alles löschen?", :loescheAlles);
        } else if (was == :protokoll) {
            var seite = new Protokollseite(spiel.protokoll);
            WatchUi.pushView(seite, new Protokolltasten(seite), WatchUi.SLIDE_UP);
        } else if (was == :schliessen) {
            if (!spiel.fragtVorSchliessen()) {
                spiel.schliesse();
            }
        }
    }
}

function frage(spiel, text, tu) {
    WatchUi.pushView(new WatchUi.Confirmation(text), new Antwort(spiel.method(tu)), WatchUi.SLIDE_IMMEDIATE);
}

class Antwort extends WatchUi.ConfirmationDelegate {
    private var beiJa;

    function initialize(beiJa) {
        ConfirmationDelegate.initialize();
        self.beiJa = beiJa;
    }

    function onResponse(antwort) {
        if (antwort == WatchUi.CONFIRM_YES) {
            beiJa.invoke();
        }
        return true;
    }
}
