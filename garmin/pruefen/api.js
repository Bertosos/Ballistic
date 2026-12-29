// Gibt es alles, was wir von Garmin benutzen, wirklich, und auf der fēnix 7S? Liest dazu Garmins
// Seiten: node api.js   (braucht developer.garmin.com)
const fs = require("fs");
const path = require("path");
const { parsers } = require("@markw65/prettier-plugin-monkeyc");
const { execFileSync } = require("child_process");

const ordner = path.join(__dirname, "../versuch/source");
const benutzt = new Map();
const kette = (n) => (n.type === "MemberExpression" && !n.computed ? kette(n.object) + "." + n.property.name : n.type === "Identifier" ? n.name : "?");
for (const d of fs.readdirSync(ordner)) {
  const baum = parsers.monkeyc.parse(fs.readFileSync(path.join(ordner, d), "utf8"), null, { filepath: d });
  const module = new Map(baum.body.filter((k) => k.type === "ImportModule").map((k) => [kette(k.id).split(".").pop(), kette(k.id)]));
  const geh = (n) => {
    if (Array.isArray(n)) return n.forEach(geh);
    if (!n || typeof n !== "object") return;
    if (n.type === "MemberExpression" && !n.computed) {
      const [erstes, ...rest] = kette(n).split(".");
      if (module.has(erstes)) { benutzt.set([module.get(erstes), ...rest].join("."), d); return; }
    }
    Object.values(n).forEach(geh);
  };
  geh(baum.body.filter((k) => k.type !== "ImportModule"));
}
const seiten = new Map();
const hole = (modul) => {
  if (!seiten.has(modul)) {
    const url = `https://developer.garmin.com/connect-iq/api-docs/${modul.replace(/\./g, "/")}.html`;
    seiten.set(modul, execFileSync("curl", ["-sSfL", "-m", "30", "-A", "Mozilla/5.0", url], { encoding: "utf8", maxBuffer: 1e8 }));
  }
  return seiten.get(modul);
};
// Gegenprobe: Das hier gibt es auf der fēnix 7S nicht. Meldet der Prüfer es nicht, taugt er nichts.
benutzt.set("Toybox.WatchUi.BehaviorDelegate.onActionMenu", "Gegenprobe");
let schlecht = 0;
let gegenprobe = false;
for (const [voll, datei] of [...benutzt].sort()) {
  const teile = voll.split(".");
  const letztes = teile.pop();
  const s = hole(teile.join("."));
  const da = new RegExp(`(^|[^A-Za-z_])${letztes}([^A-Za-z_]|$)`, "m").test(s.replace(/<[^>]+>/g, " "));
  // Ohne Geräteliste gilt eine Funktion für alle Uhren.
  const teil = s.split('<div class="method_details').find((t) => t.includes(`id="${letztes}-instance_function"`)) || "";
  const geraete = [...teil.matchAll(/<li>([^<]*)<\/li>/g)].map((m) => m[1].trim());
  const geraet = teil.includes("Supported Devices") && !geraete.includes("fēnix® 7S") ? " NICHT AUF DER FENIX 7S" : "";
  if (datei === "Gegenprobe") { gegenprobe = geraet !== ""; continue; }
  if (!da || geraet) schlecht++;
  console.log((da ? "ok   " : "FEHLT") + geraet, voll, `(${datei})`);
}
console.log(`${benutzt.size - 1} Namen, ${schlecht} schlecht, Gegenprobe ${gegenprobe ? "erkannt" : "NICHT erkannt"}`);
process.exit(schlecht || !gegenprobe ? 1 : 0);
