// Spielt die Versuchs-App auf der nachgemachten Uhr durch: npm install && npm test
const test = require("node:test");
const assert = require("node:assert/strict");
const path = require("path");
const { lade } = require("./uebersetze");
const { neueUhr } = require("./uhr");

function uhrMitApp() {
  const uhr = neueUhr();
  uhr.werte = { timerTime: 754000, currentHeartRate: 142, averageHeartRate: 131, maxHeartRate: 168, calories: 312, trainingEffect: 2.44, elapsedDistance: 1234.6 };
  uhr.code = lade(path.join(__dirname, "../versuch/source"), uhr.sprache);
  uhr.starte(uhr.code.VersuchApp);
  return uhr;
}
const stand = (uhr) => { const e = uhr.app.spiel.eingaben; return [e.ich, e.gegner, e.fehler]; };
const arten = (uhr) => uhr.app.spiel.eingaben.liste.map((e) => e[1]);

test("Knöpfe zählen, zurück nimmt nur die letzte Eingabe zurück", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  for (const t of ["UP", "UP", "DOWN", "ENTER"]) uhr.druecke(t);
  assert.deepEqual(stand(uhr), [2, 1, 1]);
  uhr.druecke("ESC");
  uhr.druecke("ESC");
  assert.deepEqual(stand(uhr), [2, 0, 0]);
  for (let i = 0; i < 5; i++) uhr.druecke("ESC");
  assert.deepEqual(stand(uhr), [0, 0, 0]);
  assert.equal(uhr.beendet, false, "zurück darf die App im Spiel nie schließen");
  assert.equal(arten(uhr).filter((a) => a === 5).length, 4, "ohne Eingabe gibt es nichts zurückzunehmen");
});

test("Wischen blättert und verstellt keine Punkte", () => {
  const uhr = uhrMitApp();
  uhr.wische("UP");
  assert.ok(uhr.texte().includes("Ballistic Versuch"), "ohne Spiel gibt es nur eine Seite");
  uhr.druecke("ENTER");
  uhr.druecke("UP");
  uhr.wische("UP");
  assert.ok(uhr.texte().includes("312 kcal   1.23 km"), String(uhr.texte()));
  uhr.werte.elapsedDistance = 1234;
  assert.ok(uhr.texte().includes("312 kcal   1.23 km"), String(uhr.texte()));
  uhr.wische("DOWN");
  assert.ok(uhr.texte().includes("Gegner"));
  for (const r of ["RIGHT", "LEFT", "RIGHT"]) uhr.wische(r);
  assert.equal(uhr.ansichten[0][1].onTap({}), true);
  assert.deepEqual(stand(uhr), [1, 0, 0], "nach rechts wischen nimmt nichts zurück");
  uhr.wische("UP");
  uhr.druecke("DOWN");
  assert.deepEqual(stand(uhr), [1, 1, 0], "die Knöpfe zählen auch auf der zweiten Seite");
  assert.ok(uhr.texte().includes("Gegner"), "und zeigen danach den Stand");
  uhr.druecke("ESC");
  assert.deepEqual(stand(uhr), [1, 0, 0]);
  uhr.druecke("UP", 1000);
  uhr.waehle("Werte zeigen");
  assert.ok(uhr.texte().includes("Trainingseffekt 2.4"));
});

test("Jede Eingabe vibriert anders", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  uhr.vibriert.length = 0;
  for (const t of ["UP", "DOWN", "ENTER", "ESC"]) uhr.druecke(t);
  assert.equal(new Set(uhr.vibriert.map(String)).size, 4);
});

test("Pause, weiter und speichern über das Menü", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  uhr.druecke("UP");
  uhr.druecke("UP", 1000);
  assert.deepEqual(stand(uhr), [1, 0, 0], "lang drücken ist kein Punkt");
  uhr.waehle("Pause");
  assert.equal(uhr.aktivitaeten[0].laeuft, false);
  uhr.druecke("ESC"); // Pausenmenü zu
  uhr.druecke("UP");
  assert.deepEqual(stand(uhr), [1, 0, 0], "in der Pause zählt nichts");
  uhr.druecke("ENTER");
  assert.equal(uhr.aktivitaeten[0].laeuft, true);
  uhr.druecke("DOWN");
  uhr.druecke("UP", 1000);
  uhr.waehle("Pause");
  uhr.waehle("Speichern");
  assert.equal(uhr.aktivitaeten.length, 1);
  assert.deepEqual([uhr.aktivitaeten[0].ende, uhr.aktivitaeten[0].sport], ["gespeichert", 8]);
  assert.deepEqual(arten(uhr), [1, 2, 6, 7, 3, 6, 8]);
  assert.ok(uhr.ausgabe.some((z) => z.includes("312 kcal, Effekt 2.4")));
  uhr.druecke("ESC");
  assert.equal(uhr.beendet, true, "ohne Spiel schließt zurück die App");
});

test("Verwerfen fragt nach", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  uhr.druecke("UP", 1000);
  uhr.waehle("Verwerfen");
  uhr.antworte(false);
  assert.equal(uhr.aktivitaeten[0].laeuft, true);
  uhr.druecke("UP", 1000);
  uhr.waehle("Verwerfen");
  uhr.antworte(true);
  assert.equal(uhr.aktivitaeten[0].ende, "verworfen");
});

test("Beendet die Uhr die App, geht es mit demselben Stand weiter", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  for (const t of ["UP", "DOWN", "DOWN"]) uhr.druecke(t);
  uhr.beende();
  assert.equal(uhr.aktivitaeten[0].ende, "gespeichert");
  uhr.starte(uhr.code.VersuchApp);
  assert.ok(uhr.texte().includes("Unterbrochen"));
  uhr.druecke("ESC");
  assert.equal(uhr.beendet, false);
  uhr.druecke("ENTER");
  uhr.druecke("UP");
  assert.deepEqual(stand(uhr), [2, 2, 0]);
  assert.deepEqual(uhr.app.spiel.eingaben.liste.map((e) => e[0]), [1, 2, 3, 4, 5, 6]);
  assert.equal(uhr.aktivitaeten.length, 2);
});

test("Ohne Ende gestorben (Absturz): Eingaben sind trotzdem da", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  uhr.druecke("UP");
  uhr.starte(uhr.code.VersuchApp);
  assert.deepEqual(stand(uhr), [1, 0, 0]);
  uhr.druecke("UP", 1000);
  uhr.waehle("Speichern");
  assert.equal(uhr.app.spiel.zustand, 0);
});

// Ein Handy, das wie geplant antwortet und mitschreibt, was es bekommt.
function handy(uhr, liste) {
  const { n, hoerer } = uhr.gesendet[uhr.gesendet.length - 1];
  hoerer.onComplete();
  for (const e of n.paare.get("e")) if (!liste.some((x) => x[0] === e[0])) liste.push(e);
  uhr.ms += 1500;
  uhr.vomHandy({ ok: liste[liste.length - 1][0], ms: n.paare.get("ms"), s: uhr.sekunden + 2 });
}

test("Übertragung: nichts fehlt, nichts doppelt, auch nach Unterbrechung", () => {
  const uhr = uhrMitApp();
  const da = [];
  uhr.druecke("ENTER");
  assert.equal(uhr.gesendet.length, 1);
  handy(uhr, da);
  assert.equal(uhr.app.spiel.handy.laufzeitMs, 1500);
  assert.equal(uhr.app.spiel.handy.unterschiedS, 2);
  uhr.telefon = false;
  for (let i = 0; i < 25; i++) uhr.druecke(i % 3 ? "UP" : "DOWN");
  uhr.warte(30);
  assert.equal(uhr.gesendet.length, 1, "ohne Handy wird nicht gesendet");
  assert.ok(uhr.texte().includes("Handy fehlt"));
  uhr.telefon = true;
  uhr.warte(1);
  assert.equal(uhr.gesendet.length, 2);
  uhr.warte(5);
  assert.equal(uhr.gesendet.length, 2, "immer nur eine Nachricht unterwegs");
  uhr.warte(6);
  assert.equal(uhr.gesendet.length, 3, "ohne Antwort noch einmal");
  handy(uhr, da);
  handy(uhr, da);
  handy(uhr, da);
  assert.deepEqual(da.map((e) => e[0]), Array.from({ length: 26 }, (_, i) => i + 1));
  assert.deepEqual(da, uhr.app.spiel.eingaben.liste);
  assert.ok(uhr.texte().includes("Handy hat alles"));
  uhr.warte(200);
  assert.equal(uhr.gesendet.length, 5, "danach Ruhe");
});

test("Ohne Ballistic am Handy wird immer seltener gesendet", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  uhr.warte(600);
  assert.ok(uhr.gesendet.length <= 13, String(uhr.gesendet.length));
});

test("Unsinn vom Handy schadet nicht", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  for (const n of ["hallo", null, {}, { ok: "3" }, { ok: 99 }, { ok: -1 }]) uhr.vomHandy(n);
  assert.equal(uhr.app.spiel.eingaben.anzahlOffen(), 1);
  assert.equal(uhr.gesendet.length, 1, "falsche Antworten lösen kein Dauersenden aus");
  uhr.vomHandy({ ok: 1 });
  assert.equal(uhr.app.spiel.eingaben.anzahlOffen(), 0);
});

test("Voller Speicher wird gemeldet, gezählt wird weiter", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  uhr.speicherVoll = true;
  uhr.druecke("UP");
  assert.deepEqual(stand(uhr), [1, 0, 0]);
  assert.ok(uhr.texte().includes("Speicher voll!"));
});

test("Alles löschen, Nummern laufen weiter", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  uhr.druecke("UP");
  uhr.druecke("UP", 1000);
  uhr.waehle("Speichern");
  uhr.druecke("UP", 1000);
  uhr.waehle("Alles löschen");
  uhr.antworte(true);
  assert.equal(uhr.app.spiel.eingaben.liste.length, 0);
  uhr.druecke("ENTER");
  assert.equal(uhr.app.spiel.eingaben.liste[0][0], 4);
});

test("GPS lässt sich einschalten und bleibt gemerkt", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  assert.ok(!uhr.gps && uhr.pulsmesser);
  uhr.druecke("UP", 1000);
  uhr.waehle("Speichern");
  uhr.druecke("UP", 1000);
  uhr.waehle("GPS");
  uhr.druecke("ESC");
  uhr.beende();
  uhr.starte(uhr.code.VersuchApp);
  uhr.druecke("ENTER");
  assert.equal(uhr.gps, true);
});

test("Fehlende Messwerte und viele Eingaben", () => {
  const uhr = uhrMitApp();
  uhr.werte = { timerTime: null, currentHeartRate: null, averageHeartRate: null, maxHeartRate: null, calories: null, trainingEffect: null, elapsedDistance: null };
  uhr.druecke("ENTER");
  for (const w of [uhr.werte, null]) {
    uhr.werte = w;
    uhr.zeichne();
    uhr.wische("UP");
    uhr.zeichne();
    uhr.wische("UP");
  }
  for (let i = 0; i < 700; i++) uhr.druecke("UP");
  assert.equal(uhr.app.spiel.eingaben.liste.length, 600);
  uhr.druecke("UP", 1000);
  uhr.waehle("Protokoll");
  for (let i = 0; i < 12; i++) { uhr.zeichne(); uhr.druecke("DOWN"); }
  for (let i = 0; i < 12; i++) uhr.druecke("UP");
  assert.equal(uhr.zeichne().length, 7);
  uhr.druecke("ESC");
  uhr.druecke("UP", 1000);
  uhr.waehle("Speichern");
});
