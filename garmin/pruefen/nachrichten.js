// Spielt auf der nachgemachten Uhr zwei Matches mit Funklöchern, einem Neustart und verlorenen Antworten und schreibt auf, was die Uhr
// ans Handy schickt. Damit prüft UhrTest.kt (android/app/src/uhr/test), dass beide Seiten dasselbe verstehen.
//   node nachrichten.js        schreibt die Datei neu
const fs = require("fs");
const path = require("path");
const { lade } = require("./uebersetze");
const { neueUhr } = require("./uhr");

const DATEI = path.join(__dirname, "../../android/app/src/uhr/test-daten/uhr_nachrichten.json");

function spiele(z = 20261237) {
  const zufall = () => ((z = (z * 1103515245 + 12345) % 2147483648) / 2147483648); // immer dasselbe
  const uhr = neueUhr();
  uhr.werte = null; // Puls und Kalorien braucht das Handy nicht
  uhr.code = lade(path.join(__dirname, "../versuch/source"), uhr.sprache);
  uhr.starte(uhr.code.VersuchApp);
  const post = [];
  const staende = [];
  let gelesen = 0;
  let letzte = 0;
  const liste = () => uhr.app.spiel.eingaben.liste;
  const merke = () => { while (staende.length < liste().length) staende.push(uhr.app.spiel.eingaben.zaehler.kurz()); };
  // Das Handy: Manche Nachricht geht verloren, manche Antwort auch.
  const handy = () => {
    for (; gelesen < uhr.gesendet.length; gelesen++) {
      const n = uhr.gesendet[gelesen].n.paare;
      if (zufall() < 0.1) continue;
      const e = n.get("e").map((x) => [...x]);
      uhr.ms += 1000; uhr.sekunden += 1;
      letzte = Math.max(letzte, e[e.length - 1][0]);
      post.push({ jetzt: 1000 * (uhr.sekunden + 3), v: n.get("v"), id: n.get("id"), e, s: n.get("s"), ms: n.get("ms"), ok: letzte });
      if (zufall() < 0.1) continue;
      uhr.vomHandy({ ok: letzte, ms: n.get("ms"), s: uhr.sekunden + 3 });
    }
  };
  const ruhe = (s) => { for (let i = 0; i < s; i++) { uhr.warte(1); handy(); } };
  for (const wer of ["Ich", "Gegner"]) {
    uhr.druecke("ENTER"); uhr.waehle(wer); merke();
    let k = 0;
    while (uhr.app.spiel.eingaben.zaehler.sieger() === -1) {
      const w = zufall();
      uhr.telefon = Math.floor(k / 25) % 3 !== 1; // jede dritte Strecke ohne Verbindung
      uhr.druecke(w < 0.05 ? "ESC" : w < 0.25 ? "ENTER" : w < (wer === "Ich" ? 0.63 : 0.6) ? "UP" : "DOWN"); merke();
      ruhe(3 + Math.floor(12 * zufall()));
      if (++k === 60) { uhr.beende(); uhr.starte(uhr.code.VersuchApp); uhr.druecke("ENTER"); merke(); }
    }
    uhr.druecke("UP", 1000); uhr.waehle("Speichern"); merke();
  }
  uhr.telefon = true;
  ruhe(300);
  if (uhr.app.spiel.eingaben.anzahlOffen()) throw new Error("nicht alles übertragen");
  // Was die Uhr für jeden Befehl zur Kamera schickt
  const befehle = ["Video starten", "Kamerabild", "Neuer Teil", "Video stoppen"].map((w) => {
    uhr.app.spiel.fern.stand = w === "Video starten" || w === "Kamerabild" ? 0 : 2;
    uhr.druecke("UP", 1000); uhr.waehle(w);
    if (w === "Video stoppen") uhr.antworte(true);
    const n = uhr.gesendet[uhr.gesendet.length - 1].n.paare;
    uhr.vomHandy({ ok: letzte, ms: n.get("ms"), s: uhr.sekunden, b: n.get("b")[0], r: 7, a: 0, t: 0, w: 0 });
    uhr.sekunden += 5;
    return { was: w, ...Object.fromEntries(n) };
  });
  return { post, eingaben: liste().map((e, i) => [...e, staende[i]]), befehle };
}

const text = () => { const d = spiele(); return `{"post":[\n${d.post.map((x) => JSON.stringify(x)).join(",\n")}\n],"eingaben":[\n${d.eingaben.map((x) => JSON.stringify(x)).join(",\n")}\n],"befehle":[\n${d.befehle.map((x) => JSON.stringify(x)).join(",\n")}\n]}\n`; };
module.exports = { DATEI, text, spiele };
if (require.main === module) { fs.writeFileSync(DATEI, text()); console.log(DATEI); }
