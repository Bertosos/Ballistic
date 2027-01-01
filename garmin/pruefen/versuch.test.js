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
const stand = (uhr) => uhr.app.spiel.eingaben.zaehler.kurz();
const starte = (uhr, wer = "Ich") => { uhr.druecke("ENTER"); uhr.waehle(wer); };
const spiele = (uhr, folge) => { for (const c of folge.replace(/ /g, "")) uhr.druecke({ i: "UP", g: "DOWN", f: "ENTER", z: "ESC" }[c]); };
const arten = (uhr) => uhr.app.spiel.eingaben.liste.map((e) => e[1]);

test("Der Stand zählt wie im Tennis", () => {
  const uhr = uhrMitApp();
  starte(uhr);
  const schritte = [["i", "15:0, 0:0"], ["g", "15:15, 0:0"], ["gg", "15:40, 0:0"], ["i", "30:40, 0:0"], ["i", "40:40, 0:0"], ["i", "V:40, 0:0"], ["g", "40:40, 0:0"],
    ["g", "40:V, 0:0"], ["g", "0:0, 0:1"], ["iiii", "0:0, 1:1"], ["gggg gggg", "0:0, 1:3"], ["i ggg", "15:40, 1:3"]];
  for (const [folge, soll] of schritte) {
    spiele(uhr, folge);
    assert.equal(stand(uhr), soll, folge);
  }
  const t = uhr.texte();
  for (const x of ["15", "40", "1 : 3", "1. Satz"]) assert.ok(t.includes(x), `${x} fehlt: ${t}`);
});

test("Vorteil, zweiter Aufschlag, Tiebreak und Matchende stehen in der Anzeige", () => {
  const uhr = uhrMitApp();
  starte(uhr, "Gegner");
  spiele(uhr, "iii ggg i");
  assert.ok(uhr.texte().includes("Vorteil"));
  spiele(uhr, "f");
  assert.ok(uhr.texte().includes("2. Aufschlag"));
  spiele(uhr, "i"); // 1:0
  const satz = (n) => (n === 0 ? "iiii" : "gggg");
  spiele(uhr, [1, 0, 1, 0, 1, 0, 1, 0, 1, 0, 1].map(satz).join(""));
  assert.equal(stand(uhr), "0:0, 6:6");
  assert.ok(uhr.texte().includes("Tiebreak"));
  spiele(uhr, "iiiiii gg");
  assert.equal(stand(uhr), "6:2, 6:6");
  spiele(uhr, "i");
  assert.ok(uhr.texte().includes("7:6"));
  spiele(uhr, "iiii".repeat(6));
  const t = uhr.texte();
  for (const x of ["Gewonnen", "7:6  6:0", "Menü: Speichern"]) assert.ok(t.includes(x), `${x} fehlt: ${t}`);
  const n = arten(uhr).length;
  spiele(uhr, "igf");
  assert.equal(arten(uhr).length, n, "nach dem Matchball zählt nichts mehr");
  spiele(uhr, "z");
  assert.equal(stand(uhr), "40:0, 5:0");
});

test("Doppelfehler geht an den Rückschläger, zurück nimmt nur die letzte Eingabe zurück", () => {
  const uhr = uhrMitApp();
  starte(uhr, "Ich");
  spiele(uhr, "ff");
  assert.equal(stand(uhr), "0:15, 0:0");
  spiele(uhr, "z");
  assert.equal(stand(uhr), "0:0, 0:0");
  assert.ok(uhr.texte().includes("2. Aufschlag"));
  spiele(uhr, "f ggg"); // Spiel Gegner, jetzt schlägt der Gegner auf
  spiele(uhr, "ff");
  assert.equal(stand(uhr), "15:0, 0:1");
  spiele(uhr, "zzz");
  assert.equal(stand(uhr), "0:40, 0:0", "auch über das Spielende zurück");
  spiele(uhr, "z".repeat(20));
  assert.equal(stand(uhr), "0:0, 0:0");
  assert.equal(uhr.beendet, false, "zurück darf die App im Spiel nie schließen");
  assert.equal(arten(uhr).filter((a) => a === 5).length, 8, "ohne Eingabe gibt es nichts zurückzunehmen");
});

// Dieselben Testspiele wie in Python und am Handy. Die Uhr kennt nur die Regeln des Nutzers; Spiele
// mit anderem letzten Satz werden deshalb bis dorthin verglichen.
test("Testspiele der Zähl-App: jeder Zwischenstand stimmt", () => {
  const spiele = require("../../android/core/src/test/resources/golden_matches.json");
  const { Zaehler } = uhrMitApp().code;
  let verglichen = 0;
  let ganze = 0;
  let wechsel = 0;
  for (const { config: c, steps } of spiele) {
    if (c.noAd || c.gamesPerSet !== 6) continue;
    const z = new Zaehler(c.firstServer, (c.bestOf + 1) / 2);
    const namen = [c.player1, c.player2];
    let vorn = c.firstServerSide === "near" ? c.firstServer : 1 - c.firstServer;
    for (const [k, s] of steps.entries()) {
      const fertige = s.state.split(" # ")[0].split(" | ")[0].split(" ").length - 1;
      if (c.finalSet !== "tiebreak" && fertige >= c.bestOf - 1) break;
      if (s.do === "undo") z.zurueck();
      else assert.equal(s.do === "fault" ? z.fehler() : z.punkt(s.winner), true);
      let ist = z.saetze().replace(/ {2}/g, " ").replace(/:/g, "-");
      if (z.sieger() === -1) {
        const v = [0, 1].find((w) => z.hatVorteil(w));
        const p = [z.punkte(0), z.punkte(1)].join("-");
        const text = v !== undefined ? "Vorteil " + namen[v] : p === "40-40" ? "Einstand" : p;
        ist += `${ist ? " " : ""}${z.spiele(0)}-${z.spiele(1)} | ${text} # ${z.aufschlaeger()}${z.zweiterAufschlag() ? 2 : 1}`;
      } else ist += " # -";
      assert.equal(ist, s.state.replace(/ # (-|\d\d).*/, " # $1"), `Eingabe ${k}`);
      // Hinter der Aufschlaghälfte steht, wer vorn ist. Nach „zurück“ zeigt die Uhr wieder, was davor da stand.
      const jetzt = Number(/ # \d\d\w (\d)/.exec(s.state)?.[1] ?? vorn);
      if (s.do !== "undo") assert.equal(z.seitenwechsel(), jetzt !== vorn, `Seitenwechsel nach Eingabe ${k}: ${s.state}`);
      if (s.do !== "undo" && jetzt !== vorn) wechsel++;
      vorn = jetzt;
      verglichen++;
      if (k === steps.length - 1) ganze++;
    }
  }
  assert.ok(verglichen > 1900 && ganze >= 4 && wechsel > 100, `${verglichen} Stände, ${ganze} ganze Matches, ${wechsel} Seitenwechsel`);
});

test("Die Uhr zeigt, welche Fassung läuft", () => {
  const uhr = uhrMitApp();
  const f = uhr.texte().find((t) => /^Fassung \d+$/.test(t));
  assert.ok(f, String(uhr.texte()));
  uhr.druecke("UP", 1000);
  assert.ok(uhr.ansichten.at(-1)[0].eintraege.some((x) => x.t === "Protokoll"));
  uhr.druecke("ESC");
  assert.ok(uhr.app.spiel.protokoll.zeilen.some((z) => z.endsWith(`App gestartet, ${f}`)));
});

test("Wischen blättert und verstellt keine Punkte", () => {
  const uhr = uhrMitApp();
  uhr.wische("UP");
  assert.ok(uhr.texte().includes("Ballistic Versuch"), "ohne Spiel gibt es nur eine Seite");
  starte(uhr);
  spiele(uhr, "i");
  uhr.wische("UP");
  assert.ok(uhr.texte().includes("312 kcal   1.23 km"), String(uhr.texte()));
  uhr.werte.elapsedDistance = 1234;
  assert.ok(uhr.texte().includes("312 kcal   1.23 km"), String(uhr.texte()));
  uhr.wische("DOWN");
  assert.ok(uhr.texte().includes("Gegner"));
  for (const r of ["RIGHT", "LEFT", "RIGHT"]) uhr.wische(r);
  assert.equal(uhr.ansichten[0][1].onTap({}), true);
  assert.equal(stand(uhr), "15:0, 0:0", "nach rechts wischen nimmt nichts zurück");
  uhr.wische("UP");
  spiele(uhr, "g");
  assert.equal(stand(uhr), "15:15, 0:0", "die Knöpfe zählen auch auf der zweiten Seite");
  assert.ok(uhr.texte().includes("Gegner"), "und zeigen danach den Stand");
  spiele(uhr, "z");
  assert.equal(stand(uhr), "15:0, 0:0");
  uhr.druecke("UP", 1000);
  uhr.waehle("Werte zeigen");
  assert.ok(uhr.texte().includes("Trainingseffekt 2.4"));
});

test("Jede Eingabe vibriert anders", () => {
  const uhr = uhrMitApp();
  starte(uhr);
  uhr.vibriert.length = 0;
  spiele(uhr, "igfz");
  uhr.druecke("UP", 1000);
  uhr.waehle("Highlight");
  assert.equal(new Set(uhr.vibriert.map(String)).size, 5);
});

test("Seitenwechsel: steht da und vibriert, bis wieder aufgeschlagen wird", () => {
  const uhr = uhrMitApp();
  const steht = () => uhr.texte().includes("Seiten wechseln");
  starte(uhr);
  assert.ok(!steht(), "nicht vor dem ersten Spiel");
  spiele(uhr, "iii");
  assert.ok(!steht());
  const n = uhr.vibriert.length;
  spiele(uhr, "i"); // 1:0
  assert.ok(steht());
  assert.equal(uhr.vibriert.length, n + 1, "eine Vibration, nicht zwei");
  assert.deepEqual(uhr.vibriert.at(-1), [120, 500], "erst der Punkt, dann lang");
  spiele(uhr, "f");
  assert.ok(!steht() && uhr.texte().includes("2. Aufschlag"));
  spiele(uhr, "z");
  assert.ok(steht(), "zurückgenommen: wieder wie vorher");
  spiele(uhr, "i");
  assert.ok(!steht());
  assert.deepEqual(uhr.vibriert.at(-1), [120]);
  spiele(uhr, "iii"); // 2:0
  assert.ok(!steht());
  spiele(uhr, "iiii iiii iiii iiii"); // 6:0, also gerade: erst nach dem nächsten Spiel
  assert.equal(stand(uhr), "0:0, 0:0");
  assert.ok(!steht());
  spiele(uhr, "iiii");
  assert.ok(steht());
  spiele(uhr, "iiii iiii iiii iiii iiii"); // Match
  assert.ok(uhr.texte().includes("Gewonnen") && !steht());
});

test("Seitenwechsel im Tiebreak nach je sechs Punkten und nach dem Satz", () => {
  const uhr = uhrMitApp();
  const steht = () => uhr.texte().includes("Seiten wechseln");
  starte(uhr);
  spiele(uhr, "iiii gggg ".repeat(6));
  assert.equal(stand(uhr), "0:0, 6:6");
  assert.ok(!steht() && uhr.texte().includes("Tiebreak"));
  spiele(uhr, "igigi");
  assert.ok(!steht());
  spiele(uhr, "g");
  assert.ok(steht(), "3:3");
  spiele(uhr, "i");
  assert.ok(!steht() && uhr.texte().includes("Tiebreak"));
  spiele(uhr, "iii"); // 7:3
  assert.equal(stand(uhr), "0:0, 0:0");
  assert.ok(steht(), "7:6 sind 13 Spiele");
});

test("Highlight: geht ans Handy und lässt den Stand, wie er ist", () => {
  const uhr = uhrMitApp();
  uhr.druecke("UP", 1000);
  assert.ok(!uhr.ansichten.at(-1)[0].eintraege.some((x) => x.t === "Highlight"), "ohne Spiel nicht");
  uhr.druecke("ESC");
  starte(uhr);
  spiele(uhr, "iif");
  uhr.vibriert.length = 0;
  uhr.druecke("UP", 1000);
  assert.deepEqual(uhr.ansichten.at(-1)[0].eintraege.slice(0, 2).map((x) => x.t), ["Pause", "Highlight"]);
  uhr.waehle("Highlight");
  assert.equal(uhr.vibriert.length, 1);
  assert.deepEqual(arten(uhr), [1, 2, 2, 4, 11]);
  assert.equal(stand(uhr), "30:0, 0:0");
  assert.ok(uhr.texte().includes("Highlight gemerkt"));
  uhr.warte(6);
  assert.ok(uhr.texte().includes("2. Aufschlag"), "nach ein paar Sekunden wieder wie vorher");
  spiele(uhr, "z");
  assert.ok(!uhr.texte().includes("2. Aufschlag"), "zurück nimmt die letzte Eingabe zurück, nicht das Highlight");
  uhr.beende();
  uhr.starte(uhr.code.VersuchApp);
  assert.equal(stand(uhr), "30:0, 0:0", "auch nach einem Neustart zählt es nicht als Punkt");
  uhr.druecke("ENTER");
  spiele(uhr, "iiii iiii ".repeat(6));
  assert.ok(uhr.texte().includes("Gewonnen"));
  uhr.druecke("UP", 1000);
  uhr.waehle("Pause");
  uhr.waehle("Highlight");
  assert.equal(arten(uhr).at(-1), 11, "auch nach dem Matchball und in der Pause");
  assert.equal(uhr.app.spiel.zustand, 2, "die Pause bleibt");
});

test("Ohne Antwort auf „Wer schlägt auf?“ beginnt nichts", () => {
  const uhr = uhrMitApp();
  uhr.druecke("ENTER");
  uhr.druecke("ESC");
  assert.equal(uhr.aktivitaeten.length, 0);
  assert.equal(uhr.beendet, false);
});

test("Pause, weiter und speichern über das Menü", () => {
  const uhr = uhrMitApp();
  starte(uhr);
  spiele(uhr, "i");
  uhr.druecke("UP", 1000);
  assert.equal(stand(uhr), "15:0, 0:0", "lang drücken ist kein Punkt");
  uhr.waehle("Pause");
  assert.equal(uhr.aktivitaeten[0].laeuft, false);
  uhr.druecke("ESC"); // Pausenmenü zu
  spiele(uhr, "i");
  assert.equal(stand(uhr), "15:0, 0:0", "in der Pause zählt nichts");
  uhr.druecke("ENTER");
  assert.equal(uhr.aktivitaeten[0].laeuft, true);
  spiele(uhr, "g");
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
  starte(uhr);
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
  starte(uhr, "Gegner");
  spiele(uhr, "iiii gggg i z ff f");
  const vorher = stand(uhr);
  uhr.beende();
  assert.equal(uhr.aktivitaeten[0].ende, "gespeichert");
  uhr.starte(uhr.code.VersuchApp);
  assert.ok(uhr.texte().includes("Unterbrochen"));
  assert.equal(stand(uhr), vorher);
  uhr.druecke("ESC");
  assert.equal(uhr.beendet, false);
  uhr.druecke("ENTER");
  assert.ok(uhr.texte().includes("2. Aufschlag"), "auch der erste Fehler ist noch da");
  spiele(uhr, "zzz z");
  assert.equal(stand(uhr), "0:40, 1:0", "zurück geht auch über den Neustart hinweg");
  assert.equal(uhr.aktivitaeten.length, 2);
  const nummern = uhr.app.spiel.eingaben.liste.map((e) => e[0]);
  assert.deepEqual(nummern, nummern.map((_, i) => i + 1));
});

test("Die Spielzeit läuft nach einer Unterbrechung weiter und beginnt beim nächsten Match neu", () => {
  const uhr = uhrMitApp();
  const zeigt = (t) => assert.ok(uhr.texte().some((x) => x.split(" ")[0] === t), `${t} fehlt: ${uhr.texte()}`);
  starte(uhr);
  zeigt("12:34");
  for (const [neu, soll] of [[60000, "13:34"], [3000000, "1:03:34"]]) {
    uhr.beende();
    uhr.starte(uhr.code.VersuchApp);
    uhr.wische("UP");
    zeigt(neu === 60000 ? "12:34" : "13:34"); // noch unterbrochen: die neue Aufzeichnung zählt noch nicht
    uhr.wische("UP");
    uhr.werte.timerTime = neu;
    uhr.druecke("ENTER");
    zeigt(soll);
  }
  uhr.druecke("UP", 1000);
  uhr.waehle("Speichern");
  uhr.werte.timerTime = 5000;
  starte(uhr);
  zeigt("0:05");
});

test("Ohne Ende gestorben (Absturz): Eingaben sind trotzdem da", () => {
  const uhr = uhrMitApp();
  starte(uhr);
  spiele(uhr, "i");
  uhr.starte(uhr.code.VersuchApp);
  assert.equal(stand(uhr), "15:0, 0:0");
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
  starte(uhr);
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

// ---- Video am Handy -------------------------------------------------------------------------------
// Ein Handy mit Kamera. Es antwortet nur, wenn man es lässt, und führt jeden Befehl höchstens einmal aus.
function kamerahandy(uhr) {
  const h = { video: 0, teil: 0, warnung: 0, folge: 1, letzter: 0, letzteFolge: 0, befehle: [], gelesen: uhr.gesendet.length, nr: 0, bilder: 0, startet: 1, schliesst: 0, zu: -1 };
  h.antworte = () => {
    assert.ok(uhr.gesendet.length - h.gelesen <= 1, "immer nur eine Nachricht unterwegs");
    for (; h.gelesen < uhr.gesendet.length; h.gelesen++) {
      const n = uhr.gesendet[h.gelesen].n.paare;
      for (const e of n.get("e")) h.nr = Math.max(h.nr, e[0]);
      const b = n.get("b");
      const a = { ok: h.nr, ms: n.get("ms"), s: uhr.sekunden };
      if (h.video === 1 && --h.startet < 0) { h.video = 2; h.teil = 1; }
      if (h.zu >= 0 && --h.zu < 0) { h.video = 0; h.startet = 1; } // die Datei ist abgeschlossen
      if (b && b[0] > h.letzter) {
        h.letzter = b[0];
        h.letzteFolge = h.folge;
        h.befehle.push(b[1]);
        if (h.folge === 1) [() => { if (!h.video) h.video = 1; }, () => { if (h.schliesst && h.video) h.zu = h.schliesst; else { h.video = 0; h.startet = 1; } }, () => { h.teil++; }, () => { h.bilder++; }][b[1] - 1]();
      }
      if (b) Object.assign(a, { b: b[0], r: h.letzteFolge });
      uhr.vomHandy({ ...a, a: h.video, t: h.teil, w: h.warnung });
    }
  };
  h.ruhe = (s) => { for (let i = 0; i < s; i++) { uhr.warte(1); h.antworte(); } };
  return h;
}
const menue = (uhr, ...was) => { uhr.druecke("UP", 1000); for (const w of was) uhr.waehle(w); };
const eintraege = (uhr) => { uhr.druecke("UP", 1000); const e = uhr.ansichten[uhr.ansichten.length - 1][0].eintraege.map((x) => x.t); uhr.druecke("ESC"); return e; };
const zeigt = (uhr, t) => assert.ok(uhr.texte().includes(t), `„${t}“ fehlt: ${uhr.texte()}`);
const GUT = [500, 120], SCHLECHT = [500, 500, 500];

test("Video starten, neuer Teil und stoppen, erst nach der Bestätigung", () => {
  const uhr = uhrMitApp();
  const h = kamerahandy(uhr);
  assert.deepEqual(eintraege(uhr).slice(0, 2), ["Video starten", "Kamerabild"]);
  menue(uhr, "Video starten");
  zeigt(uhr, "Video startet");
  h.antworte();
  zeigt(uhr, "Video startet");
  uhr.warte(1);
  assert.deepEqual(uhr.vibriert, [], "bestätigt ist noch nichts");
  h.ruhe(4);
  zeigt(uhr, "Video läuft");
  assert.deepEqual(uhr.vibriert, [GUT]);
  h.ruhe(12);
  zeigt(uhr, "Video, Teil 1");
  // Im Spiel geht es genauso, und die Punkte kommen weiter an
  starte(uhr); h.antworte();
  spiele(uhr, "ig"); h.antworte(); h.antworte();
  assert.equal(h.nr, 3);
  uhr.wische("UP");
  zeigt(uhr, "Video, Teil 1");
  uhr.vibriert.length = 0;
  menue(uhr, "Neuer Teil"); h.ruhe(1);
  zeigt(uhr, "Neuer Teil");
  h.ruhe(12);
  zeigt(uhr, "Video, Teil 2");
  assert.deepEqual(eintraege(uhr).slice(0, 4), ["Pause", "Highlight", "Neuer Teil", "Video stoppen"]);
  menue(uhr, "Video stoppen"); uhr.antworte(false); h.ruhe(3);
  assert.equal(h.video, 2, "erst nach der Rückfrage");
  menue(uhr, "Video stoppen"); uhr.antworte(true); h.ruhe(5);
  zeigt(uhr, "Video ist aus");
  assert.deepEqual(h.befehle, [1, 3, 2]);
  assert.deepEqual(uhr.vibriert, [GUT, GUT], "neuer Teil, gestoppt");
  const n = uhr.gesendet.length;
  h.ruhe(300);
  assert.equal(uhr.gesendet.length, n + (h.nr < uhr.app.spiel.eingaben.letzteNummer() ? 1 : 0), "ohne Video wird nicht nachgefragt");
  assert.deepEqual(eintraege(uhr).slice(0, 3), ["Pause", "Highlight", "Video starten"]);
});

// ---- Pause mit Video ------------------------------------------------------------------------------
function imSpielMitVideo() {
  const uhr = uhrMitApp();
  const h = kamerahandy(uhr);
  menue(uhr, "Video starten"); h.ruhe(6);
  starte(uhr); spiele(uhr, "i"); h.ruhe(15);
  zeigt(uhr, "Video, Teil 1");
  uhr.vibriert.length = 0;
  return { uhr, h };
}

test("Pause hält Aufzeichnung und Video an, weiter setzt beide fort", () => {
  const { uhr, h } = imSpielMitVideo();
  menue(uhr, "Pause");
  assert.equal(uhr.aktivitaeten[0].laeuft, false);
  assert.equal(uhr.aktivitaeten[0].ende, null, "nichts gespeichert");
  assert.deepEqual(uhr.ansichten.at(-1)[0].eintraege.map((x) => x.t), ["Weiter", "Speichern", "Highlight", "Video starten", "Werte zeigen", "Verwerfen", "Protokoll"], "kein Befehl, der den Stopp verdrängt");
  uhr.druecke("ESC"); h.ruhe(3);
  zeigt(uhr, "Video ist aus");
  h.ruhe(600);
  zeigt(uhr, "Pause"); zeigt(uhr, "Video wartet");
  assert.deepEqual(h.befehle, [1, 2]);
  uhr.druecke("ENTER");
  assert.equal(uhr.aktivitaeten[0].laeuft, true);
  h.ruhe(6);
  zeigt(uhr, "Video läuft");
  assert.deepEqual(h.befehle, [1, 2, 1]);
  assert.equal(uhr.aktivitaeten.length, 1, "dieselbe Einheit");
  assert.deepEqual(uhr.vibriert, [[500], GUT, [500], GUT], "Pause, gestoppt, weiter, läuft");
  spiele(uhr, "g"); assert.equal(stand(uhr), "15:15, 0:0");
});

test("Gleich wieder weiter: Der Start wartet, bis das alte Video zu ist", () => {
  for (const warte of [0, 1, 2, 3, 5]) {
    const { uhr, h } = imSpielMitVideo();
    h.schliesst = 3; // so viele Antworten lang ist die Datei noch offen
    menue(uhr, "Pause"); uhr.druecke("ESC"); h.ruhe(warte);
    uhr.druecke("ENTER"); h.ruhe(30);
    assert.deepEqual([h.befehle, h.video], [[1, 2, 1], 2], `nach ${warte} s`);
    zeigt(uhr, "Video, Teil 1");
    assert.ok(!uhr.vibriert.some((v) => String(v) === String(SCHLECHT)), `falscher Alarm nach ${warte} s`);
  }
  // Weiter und sofort noch einmal Pause: Danach ist es aus und wartet
  const { uhr, h } = imSpielMitVideo();
  h.schliesst = 3;
  menue(uhr, "Pause"); uhr.druecke("ESC"); h.ruhe(1);
  uhr.druecke("ENTER"); menue(uhr, "Pause"); uhr.druecke("ESC"); h.ruhe(30);
  assert.deepEqual([h.befehle, h.video], [[1, 2], 0]);
  zeigt(uhr, "Video wartet");
  uhr.druecke("ENTER"); h.ruhe(20);
  assert.equal(h.video, 2);
});

test("Pause ohne Video lässt das Handy in Ruhe, selbst gestopptes bleibt aus", () => {
  const { uhr, h } = imSpielMitVideo();
  menue(uhr, "Video stoppen"); uhr.antworte(true); h.ruhe(15);
  menue(uhr, "Pause"); uhr.druecke("ESC"); h.ruhe(15);
  uhr.druecke("ENTER"); h.ruhe(15);
  assert.deepEqual(h.befehle, [1, 2]);
  assert.ok(!uhr.texte().includes("Video wartet"));
});

test("Beendet die Uhr die App in der Pause, startet das Video trotzdem mit", () => {
  const { uhr, h } = imSpielMitVideo();
  menue(uhr, "Pause"); uhr.druecke("ESC"); h.ruhe(15);
  uhr.beende(); uhr.starte(uhr.code.VersuchApp);
  zeigt(uhr, "Unterbrochen"); zeigt(uhr, "Video wartet");
  h.gelesen = uhr.gesendet.length;
  uhr.druecke("ENTER"); h.ruhe(12);
  assert.equal(h.video, 2);
});

test("Nach dem Speichern oder Verwerfen wartet kein Video mehr", () => {
  for (const wie of ["Speichern", "Verwerfen"]) {
    const { uhr, h } = imSpielMitVideo();
    menue(uhr, "Pause"); uhr.waehle(wie);
    if (wie === "Verwerfen") uhr.antworte(true);
    h.ruhe(15);
    assert.equal(h.video, 0);
    starte(uhr); h.ruhe(15);
    assert.deepEqual(h.befehle, [1, 2], wie);
  }
});

test("Speichern und Verwerfen stoppen auch das laufende Video", () => {
  for (const wie of ["Speichern", "Verwerfen"]) {
    const { uhr, h } = imSpielMitVideo();
    uhr.druecke("UP", 1000);
    assert.equal(uhr.ansichten.at(-1)[0].eintraege.find((x) => x.t === "Speichern").u, "stoppt auch Video");
    uhr.waehle(wie);
    if (wie === "Verwerfen") { h.ruhe(2); assert.equal(h.video, 2, "erst nach der Rückfrage"); uhr.antworte(true); }
    h.ruhe(5);
    zeigt(uhr, "Ballistic Versuch"); zeigt(uhr, "Video ist aus");
    assert.deepEqual(h.befehle, [1, 2]);
    assert.ok(!uhr.vibriert.some((v) => String(v) === String(SCHLECHT)));
    h.ruhe(120);
    assert.deepEqual([h.befehle, h.nr], [[1, 2], uhr.app.spiel.eingaben.letzteNummer()], "einmal genügt, und alles ist drüben");
  }
});

test("Speichern ohne Video schickt keinen Stopp, auch ohne Handy bleibt es still", () => {
  const uhr = uhrMitApp();
  const h = kamerahandy(uhr);
  starte(uhr); spiele(uhr, "i"); h.ruhe(3);
  uhr.vibriert.length = 0;
  menue(uhr, "Speichern"); h.ruhe(60);
  assert.deepEqual([h.befehle, uhr.vibriert], [[], [[500]]]);
  uhr.telefon = false;
  starte(uhr); menue(uhr, "Speichern"); uhr.warte(60);
  assert.deepEqual(uhr.vibriert, [[500], [500], [500]]);
});

test("Fehlt beim Speichern das Handy, stoppt das Video, sobald es wieder da ist", () => {
  const { uhr, h } = imSpielMitVideo();
  uhr.telefon = false;
  menue(uhr, "Speichern"); uhr.warte(2);
  zeigt(uhr, "Handy fehlt");
  assert.deepEqual(uhr.vibriert, [[500], SCHLECHT]);
  uhr.warte(600);
  assert.equal(uhr.vibriert.length, 2, "nicht dauernd vibrieren");
  h.gelesen = uhr.gesendet.length; uhr.telefon = true;
  h.ruhe(10);
  assert.deepEqual([h.befehle, h.video], [[1, 2], 0]);
  assert.deepEqual(uhr.vibriert.at(-1), GUT);
});

test("Antwortet das Handy nicht, versucht es die Uhr noch dreimal", () => {
  const { uhr, h } = imSpielMitVideo();
  menue(uhr, "Speichern"); uhr.warte(25);
  h.gelesen = uhr.gesendet.length - 1;
  h.ruhe(20);
  assert.equal(h.video, 0);
  const b = imSpielMitVideo();
  menue(b.uhr, "Speichern"); b.uhr.warte(600);
  assert.equal(b.uhr.vibriert.filter((v) => String(v) === String(SCHLECHT)).length, 4);
  assert.equal(new Set(b.uhr.gesendet.map((m) => m.n.paare.get("b")?.[0]).filter(Boolean)).size, 5, "Start, Stopp und drei Wiederholungen");
});

test("Speichern, während das Video startet oder ein Start noch wartet", () => {
  for (const wie of ["startet", "wartet"]) {
    const uhr = uhrMitApp();
    const h = kamerahandy(uhr);
    starte(uhr); h.ruhe(2);
    menue(uhr, "Video starten");
    if (wie === "wartet") { h.schliesst = 3; h.ruhe(6); menue(uhr, "Pause"); uhr.druecke("ESC"); h.ruhe(1); uhr.druecke("ENTER"); }
    menue(uhr, "Speichern"); h.ruhe(60);
    assert.equal(h.video, 0, wie);
    if (wie === "wartet") assert.deepEqual(h.befehle, [1, 2], "der wartende Start verfällt");
  }
});

test("Nach einer Unterbrechung gespeichert: Das Video, von dem die Uhr nichts mehr weiß, geht auch aus", () => {
  const { uhr, h } = imSpielMitVideo();
  uhr.beende(); uhr.starte(uhr.code.VersuchApp);
  h.gelesen = uhr.gesendet.length;
  menue(uhr, "Speichern"); h.ruhe(20);
  assert.deepEqual([h.befehle, h.video], [[1, 2], 0]);
});

test("Ein neues Spiel oder Video bleibt vom Ende des alten verschont", () => {
  for (const spielAuch of [true, false]) {
    const { uhr, h } = imSpielMitVideo();
    h.schliesst = 3;
    menue(uhr, "Speichern"); h.ruhe(1);
    menue(uhr, "Video starten"); if (spielAuch) starte(uhr);
    h.ruhe(60);
    assert.deepEqual([h.befehle, h.video], [[1, 2, 1], 2]);
  }
});

test("Schließen fragt nach, solange das Video noch nicht aus ist", () => {
  const { uhr, h } = imSpielMitVideo();
  menue(uhr, "Speichern");
  const n = uhr.ansichten.length;
  uhr.druecke("ESC");
  assert.equal(uhr.ansichten.length, n + 1, "Rückfrage");
  uhr.antworte(false); h.ruhe(10);
  zeigt(uhr, "Ballistic Versuch");
  assert.equal(h.video, 0);
  assert.equal(uhr.app.spiel.druecke(5), false, "danach schließt die Uhr die App wie immer");
});

test("Pause ohne Verbindung sagt, dass das Video weiterläuft", () => {
  const { uhr, h } = imSpielMitVideo();
  uhr.telefon = false;
  menue(uhr, "Pause"); uhr.druecke("ESC"); uhr.warte(2);
  zeigt(uhr, "Handy fehlt");
  assert.deepEqual(uhr.vibriert, [[500], SCHLECHT]);
  uhr.telefon = true;
  uhr.druecke("ENTER"); h.gelesen = uhr.gesendet.length - 1; h.ruhe(15);
  assert.equal(h.video, 2);
  zeigt(uhr, "Video, Teil 1");
});

test("Pause, während das Video erst startet", () => {
  const uhr = uhrMitApp();
  const h = kamerahandy(uhr);
  starte(uhr); h.ruhe(2);
  menue(uhr, "Video starten"); menue(uhr, "Pause"); uhr.druecke("ESC"); h.ruhe(20);
  assert.equal(h.video, 0);
  zeigt(uhr, "Video wartet");
  uhr.druecke("ENTER"); h.ruhe(20);
  assert.equal(h.video, 2);
});

test("Kommt keine Antwort, verfällt der Befehl", () => {
  const uhr = uhrMitApp();
  const h = kamerahandy(uhr);
  menue(uhr, "Video starten");
  uhr.warte(15);
  zeigt(uhr, "Video startet");
  uhr.warte(2);
  zeigt(uhr, "Keine Antwort");
  assert.deepEqual(uhr.vibriert, [SCHLECHT]);
  const b = uhr.gesendet.map((x) => x.n.paare.get("b"));
  assert.ok(b.length >= 3 && b.length <= 4, `${b.length} Versuche`);
  assert.equal(new Set(b.map(String)).size, 1, "immer derselbe Befehl mit derselben Nummer und Zeit");
  uhr.warte(600);
  assert.equal(uhr.gesendet.length, b.length, "danach Ruhe");
  // Später noch einmal: neue Nummer
  h.gelesen = uhr.gesendet.length;
  menue(uhr, "Video starten"); h.ruhe(6);
  zeigt(uhr, "Video läuft");
  assert.ok(uhr.gesendet.at(-1).n.paare.get("b") === undefined && h.letzter > b[0][0]);
});

test("Die Antwort kommt erst nach dem Verfall: Gezeigt wird, was wirklich ist", () => {
  const uhr = uhrMitApp();
  const h = kamerahandy(uhr);
  menue(uhr, "Video starten");
  uhr.warte(20);
  h.gelesen = uhr.gesendet.length - 1;
  h.antworte();
  h.ruhe(35);
  zeigt(uhr, "Video, Teil 1");
  assert.equal(eintraege(uhr)[1], "Video stoppen");
});

test("Hört die Aufnahme von selbst auf, merkt man es", () => {
  const uhr = uhrMitApp();
  const h = kamerahandy(uhr);
  starte(uhr); h.antworte();
  menue(uhr, "Video starten"); h.ruhe(20);
  uhr.vibriert.length = 0;
  h.warnung = 1; h.ruhe(31);
  zeigt(uhr, "Handy zu heiß!");
  h.warnung = 2; h.ruhe(31);
  zeigt(uhr, "Speicher knapp!");
  h.ruhe(120);
  assert.deepEqual(uhr.vibriert, [SCHLECHT, SCHLECHT], "jede Warnung einmal");
  h.video = 0; h.warnung = 0; h.ruhe(31);
  zeigt(uhr, "Video ist aus!");
  assert.equal(uhr.vibriert.length, 3);
  h.ruhe(200);
  zeigt(uhr, "Video ist aus!");
  h.ruhe(120);
  zeigt(uhr, "Handy hat alles");
});

test("Zu weit weg: Die Aufnahme gilt als unbekannt, nicht als beendet", () => {
  const uhr = uhrMitApp();
  const h = kamerahandy(uhr);
  menue(uhr, "Video starten"); h.ruhe(20);
  uhr.vibriert.length = 0;
  uhr.telefon = false; uhr.warte(200);
  zeigt(uhr, "Handy fehlt");
  uhr.telefon = true; uhr.warte(20);
  zeigt(uhr, "Keine Antwort");
  h.gelesen = uhr.gesendet.length - 1;
  h.ruhe(70);
  zeigt(uhr, "Video, Teil 1");
  assert.deepEqual(uhr.vibriert, []);
  const vorher = uhr.gesendet.length;
  uhr.telefon = false;
  menue(uhr, "Neuer Teil"); uhr.warte(1);
  zeigt(uhr, "Handy fehlt");
  assert.deepEqual(uhr.vibriert, [SCHLECHT]);
  uhr.telefon = true; h.ruhe(40);
  assert.ok(uhr.gesendet.slice(vorher).every((x) => !x.n.paare.has("b")), "der Befehl kommt nicht nach");
});

test("Das Handy lehnt ab, ist zu alt oder kann die Kamera nicht öffnen", () => {
  const uhr = uhrMitApp();
  const h = kamerahandy(uhr);
  const texte = { 2: "Kam zu spät an", 3: "Handy-App öffnen", 4: "Handy ist belegt", 5: "Kamera verboten", 6: "Mitteilungen aus", 7: "Kein Video läuft" };
  for (const [f, t] of Object.entries(texte)) {
    h.folge = Number(f);
    menue(uhr, "Kamerabild"); h.ruhe(1);
    zeigt(uhr, t);
    assert.ok(t.length <= 17);
  }
  h.folge = 1;
  menue(uhr, "Kamerabild"); h.ruhe(1);
  zeigt(uhr, "Bild kommt gleich");
  assert.equal(h.bilder, 1);
  menue(uhr, "Video starten"); h.antworte(); h.video = 0; h.ruhe(3);
  zeigt(uhr, "Video geht nicht");
  menue(uhr, "Video starten"); uhr.vomHandy({ ok: 0, ms: 1, s: 1 });
  zeigt(uhr, "Handy-App zu alt");
});

test("Ein Befehl wartet, bis die Nachricht davor beantwortet ist", () => {
  const uhr = uhrMitApp();
  const h = kamerahandy(uhr);
  starte(uhr);
  assert.equal(uhr.gesendet.length, 1);
  menue(uhr, "Video starten");
  assert.equal(uhr.gesendet.length, 1);
  h.antworte();
  assert.equal(uhr.gesendet.length, 2);
  assert.equal(uhr.gesendet[1].n.paare.get("b")[1], 1);
  // Bleibt die Antwort aus, dauert es trotzdem nicht lang
  const zwei = uhrMitApp();
  starte(zwei); menue(zwei, "Video starten"); zwei.warte(4);
  assert.equal(zwei.gesendet.length, 2);
  assert.deepEqual(zwei.gesendet[1].n.paare.get("e").length, 1, "die Eingabe geht mit");
});

test("Wartet beim Start schon eine Nachricht, stürzt nichts ab", () => {
  const uhr = uhrMitApp();
  uhr.beende();
  uhr.wartend.push({ ok: 0, ms: 5, s: 5, a: 2, t: 3, w: 1 });
  uhr.starte(uhr.code.VersuchApp);
  uhr.zeichne();
  uhr.warte(1);
  zeigt(uhr, "Handy zu heiß!");
  assert.deepEqual(uhr.vibriert, [SCHLECHT]);
  uhr.app.onInactive(null);
  uhr.vorn = false;
  uhr.vomHandy({ ok: 0, ms: 5, s: 5, a: 0, t: 0, w: 0 });
  uhr.warte(2);
  assert.equal(uhr.vibriert.length, 1);
});

test("Ohne Ballistic am Handy wird immer seltener gesendet", () => {
  const uhr = uhrMitApp();
  starte(uhr);
  uhr.warte(600);
  assert.ok(uhr.gesendet.length <= 13, String(uhr.gesendet.length));
});

test("Unsinn vom Handy schadet nicht", () => {
  const uhr = uhrMitApp();
  starte(uhr);
  for (const n of ["hallo", null, {}, { ok: "3" }, { ok: 99 }, { ok: -1 }]) uhr.vomHandy(n);
  assert.equal(uhr.app.spiel.eingaben.anzahlOffen(), 1);
  assert.equal(uhr.gesendet.length, 1, "falsche Antworten lösen kein Dauersenden aus");
  uhr.vomHandy({ ok: 1 });
  assert.equal(uhr.app.spiel.eingaben.anzahlOffen(), 0);
});

test("Voller Speicher wird gemeldet, gezählt wird weiter", () => {
  const uhr = uhrMitApp();
  starte(uhr);
  uhr.speicherVoll = true;
  uhr.druecke("UP");
  assert.equal(stand(uhr), "15:0, 0:0");
  assert.ok(uhr.texte().includes("Speicher voll!"));
});

test("Alles löschen, Nummern laufen weiter", () => {
  const uhr = uhrMitApp();
  starte(uhr);
  uhr.druecke("UP");
  uhr.druecke("UP", 1000);
  uhr.waehle("Speichern");
  uhr.druecke("UP", 1000);
  uhr.waehle("Alles löschen");
  uhr.antworte(true);
  assert.equal(uhr.app.spiel.eingaben.liste.length, 0);
  starte(uhr);
  assert.equal(uhr.app.spiel.eingaben.liste[0][0], 4);
});

test("GPS lässt sich einschalten und bleibt gemerkt", () => {
  const uhr = uhrMitApp();
  starte(uhr);
  assert.ok(!uhr.gps && uhr.pulsmesser);
  uhr.druecke("UP", 1000);
  uhr.waehle("Speichern");
  uhr.druecke("UP", 1000);
  uhr.waehle("GPS");
  uhr.druecke("ESC");
  uhr.beende();
  uhr.starte(uhr.code.VersuchApp);
  starte(uhr);
  assert.equal(uhr.gps, true);
});

test("Fehlende Messwerte und viele Eingaben", () => {
  const uhr = uhrMitApp();
  uhr.werte = { timerTime: null, currentHeartRate: null, averageHeartRate: null, maxHeartRate: null, calories: null, trainingEffect: null, elapsedDistance: null };
  starte(uhr);
  for (const w of [uhr.werte, null]) {
    uhr.werte = w;
    uhr.zeichne();
    uhr.wische("UP");
    uhr.zeichne();
    uhr.wische("UP");
  }
  // Zwölf Matches hintereinander: Alte weichen, das laufende bleibt ganz.
  for (let m = 0; m < 12; m++) {
    spiele(uhr, "iiifgf".repeat(12));
    const soll = stand(uhr);
    if (m === 11) {
      uhr.starte(uhr.code.VersuchApp);
      assert.equal(stand(uhr), soll);
      uhr.druecke("ENTER");
      break;
    }
    uhr.druecke("UP", 1000);
    uhr.waehle("Speichern");
    starte(uhr);
  }
  assert.ok(uhr.app.spiel.eingaben.liste.length <= 600);
  uhr.druecke("UP", 1000);
  uhr.waehle("Protokoll");
  for (let i = 0; i < 12; i++) { uhr.zeichne(); uhr.druecke("DOWN"); }
  for (let i = 0; i < 12; i++) uhr.druecke("UP");
  assert.equal(uhr.zeichne().length, 7);
  uhr.druecke("ESC");
  uhr.druecke("UP", 1000);
  uhr.waehle("Speichern");
});

// Garmins Übersetzer lehnt sonst ab, was die Uhr selbst aufruft (so geschehen am 30.12.2026).
test("Rückrufe nennen ihre Typen", () => {
  const fs = require("fs");
  const ordner = require("path").join(__dirname, "../versuch/source");
  let gefunden = 0;
  for (const datei of fs.readdirSync(ordner)) {
    const text = fs.readFileSync(`${ordner}/${datei}`, "utf8");
    for (const [, name] of text.matchAll(/method\(:(\w+)\)/g)) {
      const kopf = text.match(new RegExp(`function ${name}\\(([^)]*)\\)(.*)\\{`));
      assert.ok(kopf, `${datei}: ${name} fehlt`);
      for (const p of kopf[1].split(",").filter((x) => x.trim())) assert.match(p, / as /, `${datei}: ${name}(${p})`);
      assert.match(kopf[2], /as Void/, `${datei}: ${name}`);
      gefunden++;
    }
  }
  assert.ok(gefunden >= 4);
});

test("Die Nachrichten für den Test am Handy sind auf dem Stand der App", () => {
  const { DATEI, text } = require("./nachrichten");
  assert.equal(require("fs").readFileSync(DATEI, "utf8"), text(), "node nachrichten.js schreibt sie neu");
});
