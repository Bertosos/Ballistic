// Eine nachgemachte Uhr: gerade so viel von Garmins Toybox, wie unsere App benutzt. Unbekannte
// Namen sind Fehler, wie auf der echten Uhr. Was die echte Uhr anders macht, zeigt erst sie selbst.
class Uhrfehler extends Error {}

const ROH = Symbol("ohne initialize");

class Objekt {
  constructor() {}
  initialize() {}
  method(symbol) { return methode(this, symbol); }
}

class Woerterbuch {
  constructor(paare) { this.paare = new Map(paare); }
  hasKey(k) { return this.paare.has(k); }
}

function methode(objekt, symbol) {
  const name = Symbol.keyFor(symbol);
  if (typeof objekt[name] !== "function") throw new Uhrfehler("Symbol nicht gefunden: " + name);
  return { invoke: (...p) => objekt[name](...p) };
}

function neueUhr() {
  // Der Speicher überlebt ein Ende der App, alles andere nicht.
  const uhr = {
    speicher: new Map(), ms: 1000, sekunden: 1798560000, telefon: true, speicherVoll: false,
    gesendet: [], wartend: [], vibriert: [], ausgabe: [], ansichten: [], aktivitaeten: [], beendet: false,
  };
  const sprache = { Objekt, Woerterbuch, ROH, methode };

  const kopie = (w) => (Array.isArray(w) ? w.map(kopie) : w);
  const text = (w) => (w === true ? "true" : String(w));
  sprache.hol = (o, n) => {
    if (o === null || o === undefined) throw new Uhrfehler(`${n} von null`);
    if (!(n in Object(o))) throw new Uhrfehler("Symbol nicht gefunden: " + n);
    return o[n];
  };
  sprache.ruf = (o, n, p) => {
    if (o === null || o === undefined) throw new Uhrfehler(`${n}() von null`);
    if (Array.isArray(o)) {
      if (n === "size") return o.length;
      if (n === "add") return o.push(p[0]), o;
      if (n === "slice") return o.slice(p[0], p[1] === null ? undefined : p[1]);
      throw new Uhrfehler("Array." + n);
    }
    if (typeof o === "number") {
      if (n === "toString") return text(o);
      if (n === "toNumber") return Math.trunc(o);
      if (n === "format") {
        const f = /^%(0?)(\d*)(?:\.(\d+))?([df])$/.exec(p[0]);
        if (!f || (f[4] === "d" && !Number.isInteger(o))) throw new Uhrfehler(`format ${p[0]} für ${o}`);
        return (f[4] === "d" ? String(o) : o.toFixed(f[3] || 6)).padStart(Number(f[2] || 0), f[1] || " ");
      }
      throw new Uhrfehler("Number." + n);
    }
    if (typeof o === "string") {
      if (n === "equals") return o === p[0];
      throw new Uhrfehler("String." + n);
    }
    return sprache.hol(o, n).apply(o, p);
  };
  sprache.stelle = (o, k) => {
    if (Array.isArray(o)) {
      if (!Number.isInteger(k) || k < 0 || k >= o.length) throw new Uhrfehler(`Array: ${k} von ${o.length}`);
      return o[k];
    }
    if (!(o instanceof Woerterbuch)) throw new Uhrfehler("kein Array und kein Dictionary");
    return o.paare.has(k) ? o.paare.get(k) : null;
  };
  sprache.fach = (o, k) => ({ set wert(w) { Array.isArray(o) ? (sprache.stelle(o, k), (o[k] = w)) : o.paare.set(k, w); } });
  sprache.ja = (w) => {
    if (typeof w !== "boolean") throw new Uhrfehler("kein Ja oder Nein: " + String(w));
    return w;
  };
  sprache.plus = (x, y) => {
    if (x === null || y === null || x === undefined || y === undefined) throw new Uhrfehler("+ mit null");
    return typeof x === "string" || typeof y === "string" ? text(x) + text(y) : x + y;
  };
  sprache.zahlen = (x, y, f) => {
    if (typeof x !== "number" || typeof y !== "number") throw new Uhrfehler(`gerechnet mit ${x} und ${y}`);
    return f(x, y);
  };
  sprache.geteilt = (x, y) => sprache.zahlen(x, y, () => (Number.isInteger(x) && Number.isInteger(y) ? Math.trunc(x / y) : x / y));
  sprache.hat = (o, s) => Symbol.keyFor(s) in o;
  sprache.ist = (w, art) => ({ "Lang.Number": Number.isInteger(w), "Lang.Dictionary": w instanceof Woerterbuch })[art];
  sprache.nurUhrfehler = (e) => { if (!(e instanceof Uhrfehler)) throw e; };
  sprache.falscheZahl = (n, soll, ist) => { throw new Uhrfehler(`${n}: ${ist} statt ${soll} Parameter`); };

  // Manches erlaubt die Uhr nur, solange die App vorn ist: nicht in onStart und nicht in onStop.
  const nurVorn = (n) => { if (!uhr.vorn) throw new Uhrfehler(n + ": App ist nicht im Vordergrund"); };
  const oben = () => uhr.ansichten[uhr.ansichten.length - 1];
  const namen = (...n) => Object.fromEntries(n.map((x, i) => [x, i]));
  const wert = (o, n) => o.paare.get(Symbol.for(n));

  class Menu2 extends Objekt {
    initialize(o) { this.titel = wert(o, "title"); this.eintraege = []; }
    constructor(o) { super(); if (o !== ROH) this.initialize(o); }
    addItem(e) { this.eintraege.push(e); }
  }
  class MenuItem extends Objekt {
    constructor(t, u, id, o) { super(); if (arguments.length !== 4) throw new Uhrfehler("MenuItem"); Object.assign(this, { t, u, id }); }
    getId() { return this.id; }
    setSubLabel(u) { this.u = u; }
  }
  class Tastenempfaenger extends Objekt {
    onMenu() { return false; } onBack() { return false; } onNextPage() { return false; } onPreviousPage() { return false; }
    onSelect() { return false; } onKey() { return false; } onKeyPressed() { return false; } onKeyReleased() { return false; }
    onSwipe() { return false; } onTap() { return false; } onHold() { return false; }
  }

  sprache.module = {
    Application: {
      AppBase: class extends Objekt {},
      Storage: {
        getValue: (k) => (uhr.speicher.has(k) ? kopie(uhr.speicher.get(k)) : null),
        setValue: (k, w) => { if (uhr.speicherVoll) throw new Uhrfehler("Speicher voll"); uhr.speicher.set(k, kopie(w)); },
      },
    },
    Activity: { SPORT_TENNIS: 8, SUB_SPORT_GENERIC: 0, getActivityInfo: () => uhr.werte },
    ActivityRecording: {
      createSession: (o) => {
        const s = {
          sport: wert(o, "sport"), name: wert(o, "name"), laeuft: false, ende: null,
          start() { s.laeuft = true; return true; }, stop() { s.laeuft = false; return true; }, isRecording: () => s.laeuft,
          save() { if (s.laeuft) throw new Uhrfehler("save ohne stop"); s.ende = "gespeichert"; return true; },
          discard() { if (s.laeuft) throw new Uhrfehler("discard ohne stop"); s.ende = "verworfen"; return true; },
        };
        uhr.aktivitaeten.push(s);
        return s;
      },
    },
    Attention: {
      VibeProfile: class { constructor(staerke, dauer) { Object.assign(this, { staerke, dauer }); } },
      vibrate: (m) => { nurVorn("vibrate"); if (m.length > 8) throw new Uhrfehler("zu viele Abschnitte"); uhr.vibriert.push(m.filter((x) => x.staerke > 0).map((x) => x.dauer)); },
    },
    Communications: {
      ConnectionListener: class extends Objekt {},
      // Was schon wartet, kommt sofort an, also noch in onStart.
      registerForPhoneAppMessages: (m) => { uhr.empfaenger = m; for (const o of uhr.wartend.splice(0)) uhr.vomHandy(o); },
      transmit: (n, o, hoerer) => { uhr.gesendet.push({ n, hoerer }); },
    },
    Graphics: {
      ...namen("COLOR_BLACK", "COLOR_WHITE", "COLOR_LT_GRAY", "COLOR_GREEN", "COLOR_YELLOW", "COLOR_TRANSPARENT"),
      ...namen("FONT_XTINY", "FONT_TINY", "FONT_SMALL", "FONT_NUMBER_MEDIUM", "FONT_MEDIUM", "FONT_LARGE"), TEXT_JUSTIFY_CENTER: 1, TEXT_JUSTIFY_VCENTER: 4,
    },
    Lang: { format: (f, w) => f.replace(/\$(\d+)\$/g, (_, i) => text(w[i - 1])) },
    Position: { LOCATION_CONTINUOUS: 1, LOCATION_DISABLE: 2, enableLocationEvents: (art) => { uhr.gps = art === 1; } },
    Sensor: { SENSOR_HEARTRATE: 0, setEnabledSensors: (s) => { nurVorn("setEnabledSensors"); uhr.pulsmesser = s.length > 0; return s; } },
    System: {
      getTimer: () => uhr.ms, println: (t) => uhr.ausgabe.push(t), exit: () => { uhr.beendet = true; },
      getDeviceSettings: () => ({ phoneConnected: uhr.telefon }), getClockTime: () => ({ hour: 9, min: 5, sec: 7 }),
    },
    Time: {
      now: () => ({ value: () => uhr.sekunden }), FORMAT_SHORT: 0,
    },
    Gregorian: { info: () => ({ hour: 9, min: 5, sec: 7 }) },
    Timer: { Timer: class { start(m, ms, immer) { uhr.takt = m; } stop() { uhr.takt = null; } } },
    WatchUi: {
      KEY_LIGHT: 1, KEY_ENTER: 4, KEY_ESC: 5, KEY_MENU: 7, KEY_DOWN: 8, KEY_UP: 13,
      SWIPE_UP: 0, SWIPE_RIGHT: 1, SWIPE_DOWN: 2, SWIPE_LEFT: 3, SLIDE_IMMEDIATE: 0, SLIDE_UP: 3, CONFIRM_NO: 0, CONFIRM_YES: 1,
      View: class extends Objekt {}, BehaviorDelegate: Tastenempfaenger, Menu2InputDelegate: class extends Objekt {},
      ConfirmationDelegate: class extends Objekt {}, Confirmation: class { constructor(t) { this.t = t; } }, Menu2, MenuItem,
      pushView: (v, d) => { uhr.ansichten.push([v, d]); }, popView: () => { uhr.ansichten.pop(); },
      requestUpdate: () => {}, configureTouchEvents: (o) => { nurVorn("configureTouchEvents"); uhr.touch = wert(o, "enabled"); return true; },
    },
  };
  uhr.sprache = sprache;

  // --- Bedienung von außen ---
  uhr.starte = (App) => { uhr.ansichten = []; uhr.beendet = false; uhr.vorn = false; uhr.app = new App(); uhr.app.onStart(null); uhr.ansichten.push(uhr.app.getInitialView()); uhr.vorn = true; uhr.app.onActive(null); };
  uhr.beende = () => { uhr.vorn = false; uhr.app.onInactive(null); uhr.app.onStop(null); uhr.beendet = true; };
  uhr.warte = (s) => { for (let i = 0; i < s; i++) { uhr.ms += 1000; uhr.sekunden += 1; if (uhr.takt) uhr.takt.invoke(); } };
  uhr.druecke = (taste, dauer = 80) => {
    const k = sprache.module.WatchUi["KEY_" + taste];
    const d = oben()[1];
    const e = { getKey: () => k };
    if (oben()[0] instanceof Menu2) { if (taste === "ESC") uhr.ansichten.pop(); return; }
    d.onKeyPressed(e);
    uhr.ms += dauer;
    let gut;
    if (taste === "UP" && dauer >= 800) gut = d.onMenu();
    else gut = (taste === "DOWN" && d.onNextPage()) || (taste === "UP" && d.onPreviousPage()) || (taste === "ESC" && d.onBack()) || d.onKey(e);
    d.onKeyReleased(e);
    if (!gut && taste === "ESC") { uhr.ansichten.pop(); if (uhr.ansichten.length === 0) uhr.beende(); }
  };
  // Nach rechts wischen meldet manche Uhr als „zurück“, ohne dass ein Knopf hinunterging.
  uhr.wische = (richtung) => {
    const d = oben()[1];
    if (richtung === "RIGHT") return d.onBack() || d.onKey({ getKey: () => 5 });
    return (richtung === "UP" && d.onNextPage()) || (richtung === "DOWN" && d.onPreviousPage()) || d.onSwipe({ getDirection: () => sprache.module.WatchUi["SWIPE_" + richtung] });
  };
  uhr.waehle = (titel) => {
    const [m, d] = oben();
    const e = m.eintraege.find((x) => x.t === titel);
    if (!e) throw new Error(`kein „${titel}“, nur ${m.eintraege.map((x) => x.t)}`);
    d.onSelect(e);
  };
  uhr.antworte = (ja) => { const [, d] = uhr.ansichten.pop(); d.onResponse(ja ? 1 : 0); };
  uhr.vomHandy = (o) => { uhr.empfaenger.invoke({ data: o && typeof o === "object" ? new Woerterbuch(Object.entries(o)) : o }); };
  uhr.zeichne = () => {
    const bild = [];
    let farbe = null;
    const dc = {
      setColor: (f) => { farbe = f; }, clear: () => { bild.length = 0; },
      drawText: (x, y, schrift, t, lage) => { if (typeof t !== "string") throw new Uhrfehler("drawText: " + t); bild.push({ x, y, schrift, t, farbe }); },
      fillCircle: (x, y, r) => bild.push({ x, y, r, farbe }),
      drawLine: (x1, y1, x2, y2) => bild.push({ x1, y1, x2, y2, farbe }),
    };
    oben()[0].onUpdate(dc);
    return bild;
  };
  uhr.texte = () => uhr.zeichne().filter((b) => b.t !== undefined).map((b) => b.t);
  return uhr;
}

module.exports = { neueUhr, Woerterbuch };
