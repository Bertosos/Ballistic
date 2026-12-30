// Übersetzt den Teil von Monkey C, den unsere Uhr-App benutzt, nach JavaScript, damit sie sich
// ohne Garmins Baukasten ausprobieren lässt. Kein Ersatz für den echten Übersetzer: Unbekanntes
// bricht hier mit einem Fehler ab, statt still durchzugehen.
const fs = require("fs");
const path = require("path");
const { parsers } = require("@markw65/prettier-plugin-monkeyc");

const RECHNEN = { "+": "plus", "/": "geteilt" };

function lade(ordner, toybox) {
  const dateien = fs.readdirSync(ordner).filter((d) => d.endsWith(".mc")).sort();
  const baeume = dateien.map((d) => {
    const pfad = path.join(ordner, d);
    return parsers.monkeyc.parse(fs.readFileSync(pfad, "utf8"), null, { filepath: pfad });
  });

  // Erst alle Namen sammeln: Klassen, ihre Mitglieder und was davon privat ist.
  const klassen = new Map();
  const oben = new Set();
  const privat = new Map();
  const offen = new Set();
  for (const baum of baeume) {
    for (const k of baum.body) {
      if (k.type === "ClassDeclaration") {
        const mitglieder = new Map();
        for (const { item } of k.body.body) {
          const istPrivat = (item.attrs?.access || []).includes("private");
          const statisch = (item.attrs?.access || []).includes("static");
          for (const n of item.type === "FunctionDeclaration" ? [name(item.id)] : item.declarations.map((d) => name(d.id))) {
            mitglieder.set(n, { statisch });
            if (istPrivat) privat.set(n, [...(privat.get(n) || []), k.id.name]);
            else offen.add(n);
          }
        }
        klassen.set(k.id.name, mitglieder);
        oben.add(k.id.name);
      } else if (k.type === "ModuleDeclaration" || k.type === "FunctionDeclaration") {
        oben.add(k.id.name);
      } else if (k.type === "VariableDeclaration") {
        k.declarations.forEach((d) => oben.add(name(d.id)));
      }
    }
  }

  const teile = { klasse: [], rest: [] };
  dateien.forEach((datei, i) => {
    const module = new Set(["Rez"]);
    for (const k of baeume[i].body) {
      if (k.type === "ImportModule") module.add(kette(k.id).split(".").pop());
    }
    for (const k of baeume[i].body) {
      if (k.type === "ImportModule") continue;
      const text = erklaere(k, { datei, module, lokal: new Set(), klasse: null, modul: null });
      teile[k.type === "ClassDeclaration" ? "klasse" : "rest"].push(text);
    }
  });
  const quelle = `"use strict";const {${Object.keys(toybox.module).join(",")}} = L.module;\n` +
    teile.klasse.join("\n") + "\n" + teile.rest.join("\n") + `\nreturn {${[...oben].join(",")}};`;
  return new Function("L", quelle)(toybox);

  function name(id) {
    return id.type === "BinaryExpression" ? id.left.name : id.name;
  }
  function kette(n) {
    return n.type === "MemberExpression" ? kette(n.object) + "." + kette(n.property) : n.name;
  }
  function fehler(n, u, text) {
    throw new Error(`${u.datei}:${n.loc?.start?.line ?? "?"}: ${text}`);
  }

  function erklaere(k, u) {
    switch (k.type) {
      case "ClassDeclaration": {
        const uk = { ...u, klasse: k.id.name };
        const mutter = k.superClass ? `L.hol(${kette(k.superClass.object)}, "${k.superClass.property.name}")` : "L.Objekt";
        if (k.superClass && !u.module.has(kette(k.superClass.object))) fehler(k, u, "nicht importiert: " + kette(k.superClass));
        const felder = [];
        const methoden = [];
        for (const { item } of k.body.body) {
          if (item.type === "FunctionDeclaration") {
            const statisch = klassen.get(k.id.name).get(name(item.id)).statisch ? "static " : "";
            methoden.push(statisch + name(item.id) + funktion(item, uk));
          } else {
            for (const d of item.declarations) felder.push(`this.${name(d.id)} = ${d.init ? a(d.init, uk) : "null"};`);
          }
        }
        // Wie in Monkey C: erst die Felder, dann initialize().
        return `class ${k.id.name} extends ${mutter} { constructor(...p) { super(L.ROH); ${felder.join(" ")} if (p[0] !== L.ROH) this.initialize(...p); }\n${methoden.join("\n")} }`;
      }
      case "ModuleDeclaration": {
        const eigene = new Set();
        const inhalt = k.body.body.map((e) => e.item || e);
        inhalt.forEach((e) => (e.type === "FunctionDeclaration" ? eigene.add(name(e.id)) : e.declarations.forEach((d) => eigene.add(name(d.id)))));
        const um = { ...u, lokal: new Set([...u.lokal, ...eigene]) };
        return `const ${k.id.name} = (() => { ${inhalt.map((e) => erklaere(e, um)).join(" ")} return {${[...eigene].join(",")}}; })();`;
      }
      case "FunctionDeclaration":
        return `function ${name(k.id)}${funktion(k, u)}`;
      case "VariableDeclaration":
        return k.declarations.map((d) => `${k.kind === "const" ? "const" : "let"} ${name(d.id)} = ${d.init ? a(d.init, u) : "null"};`).join(" ");
    }
    return fehler(k, u, "unbekannt: " + k.type);
  }

  function funktion(f, u) {
    const p = f.params.map(name);
    const uf = { ...u, lokal: new Set([...u.lokal, ...p]) };
    // Falsche Zahl an Parametern fällt sonst erst auf der Uhr auf.
    return `(${p.join(", ")}) { if (arguments.length !== ${p.length}) L.falscheZahl("${name(f.id)}", ${p.length}, arguments.length); ${block(f.body, uf)} }`;
  }

  function block(b, u) {
    const ub = { ...u, lokal: new Set(u.lokal) };
    return b.body.map((s) => anweisung(s, ub)).join("\n");
  }

  function anweisung(s, u) {
    switch (s.type) {
      case "BlockStatement": return `{ ${block(s, u)} }`;
      case "ExpressionStatement": return a(s.expression, u) + ";";
      case "VariableDeclaration": {
        const text = erklaere(s, u);
        s.declarations.forEach((d) => u.lokal.add(name(d.id)));
        return text;
      }
      case "ReturnStatement": return `return ${s.argument ? a(s.argument, u) : ""};`;
      case "IfStatement":
        return `if (${ja(s.test, u)}) ${anweisung(s.consequent, u)}` + (s.alternate ? ` else ${anweisung(s.alternate, u)}` : "");
      case "ForStatement": {
        const uf = { ...u, lokal: new Set(u.lokal) };
        const init = s.init ? anweisung(s.init, uf) : ";";
        return `for (${init} ${s.test ? ja(s.test, uf) : ""}; ${s.update ? a(s.update, uf) : ""}) ${anweisung(s.body, uf)}`;
      }
      case "SwitchStatement":
        return `switch (${a(s.discriminant, u)}) { ${s.cases.map((c) => (c.test ? `case ${a(c.test, u)}:` : "default:") + c.consequent.map((x) => anweisung(x, u)).join(" ")).join("\n")} }`;
      case "TryStatement": {
        const c = s.handler;
        const p = name(c.param);
        return `try { ${block(s.block, u)} } catch (${p}) { L.nurUhrfehler(${p}); ${block(c.body, { ...u, lokal: new Set([...u.lokal, p]) })} }`;
      }
    }
    return fehler(s, u, "unbekannt: " + s.type);
  }

  // Bedingungen müssen auf der Uhr wirklich Ja oder Nein sein.
  function ja(n, u) {
    return `L.ja(${a(n, u)})`;
  }

  function a(n, u) {
    switch (n.type) {
      case "Literal": return typeof n.value === "string" ? JSON.stringify(n.value) : String(n.value);
      case "ThisExpression": return "this";
      case "Identifier": return bezeichner(n, u);
      case "ArrayExpression": return `[${n.elements.map((e) => a(e, u)).join(", ")}]`;
      case "ObjectExpression": return `new L.Woerterbuch([${n.properties.map((p) => `[${a(p.key, u)}, ${a(p.value, u)}]`).join(", ")}])`;
      case "ConditionalExpression": return `(${ja(n.test, u)} ? ${a(n.consequent, u)} : ${a(n.alternate, u)})`;
      case "LogicalExpression": return `(${ja(n.left, u)} ${n.operator} ${ja(n.right, u)})`;
      case "UnaryExpression":
        if (n.operator === ":") return `Symbol.for("${n.argument.name}")`;
        if (n.operator === "!") return `!${ja(n.argument, u)}`;
        if (n.operator.trim() === "as") return a(n.argument, u);
        return `(${n.operator}${a(n.argument, u)})`;
      case "UpdateExpression": return n.prefix ? n.operator + ziel(n.argument, u) : ziel(n.argument, u) + n.operator;
      case "AssignmentExpression":
        if (n.operator === "+=") return `${ziel(n.left, u)} = L.plus(${a(n.left, u)}, ${a(n.right, u)})`;
        if (n.operator !== "=") return fehler(n, u, "unbekannt: " + n.operator);
        return `${ziel(n.left, u)} ${n.operator} ${a(n.right, u)}`;
      case "BinaryExpression":
        if (n.operator.trim() === "as") return a(n.left, u);
        if (n.operator === "has") return `L.hat(${a(n.left, u)}, ${a(n.right, u)})`;
        if (n.operator === "instanceof") return `L.ist(${a(n.left, u)}, "${kette(n.right)}")`;
        // JavaScript kennt keinen Unterschied zwischen 1000 und 1000.0, Monkey C teilt nur beim ersten ganzzahlig.
        if (n.operator === "/" && [n.left, n.right].some((x) => x.type === "Literal" && /[.f]/.test(x.raw))) {
          return `L.zahlen(${a(n.left, u)}, ${a(n.right, u)}, (x, y) => x / y)`;
        }
        if (RECHNEN[n.operator]) return `L.${RECHNEN[n.operator]}(${a(n.left, u)}, ${a(n.right, u)})`;
        if (n.operator === "==" || n.operator === "!=") return `(${a(n.left, u)} ${n.operator}= ${a(n.right, u)})`;
        return `L.zahlen(${a(n.left, u)}, ${a(n.right, u)}, (x, y) => x ${n.operator} y)`;
      case "MemberExpression":
        if (n.computed) return `L.stelle(${a(n.object, u)}, ${a(n.property, u)})`;
        pruefePrivat(n, u);
        return `L.hol(${a(n.object, u)}, "${n.property.name}")`;
      case "NewExpression": return `new (${a(n.callee, u)})(${n.arguments.map((x) => a(x, u)).join(", ")})`;
      case "CallExpression": {
        const p = n.arguments.map((x) => a(x, u)).join(", ");
        if (n.callee.type === "MemberExpression" && !n.callee.computed) {
          // Mutterklasse.initialize(): erledigt hier schon der Konstruktor.
          if (n.callee.property.name === "initialize") return "undefined";
          pruefePrivat(n.callee, u);
          return `L.ruf(${a(n.callee.object, u)}, "${n.callee.property.name}", [${p}])`;
        }
        const m = u.klasse && !u.lokal.has(n.callee.name) && klassen.get(u.klasse).get(n.callee.name);
        if (m) return m.statisch ? `${u.klasse}.${n.callee.name}(${p})` : `this.${n.callee.name}(${p})`;
        if (n.callee.name === "method") return `L.methode(this, ${p})`;
        return `${bezeichner(n.callee, u)}(${p})`;
      }
    }
    return fehler(n, u, "unbekannt: " + n.type);
  }

  function ziel(n, u) {
    if (n.type === "Identifier") return bezeichner(n, u);
    if (n.computed) return `L.fach(${a(n.object, u)}, ${a(n.property, u)}).wert`;
    pruefePrivat(n, u);
    return `${a(n.object, u)}.${n.property.name}`;
  }

  // Ohne Typen ist nicht bekannt, wessen Mitglied gemeint ist: Heißt anderswo eines gleich und ist offen, gilt es.
  function pruefePrivat(n, u) {
    const wer = privat.get(n.property.name);
    if (n.object.type !== "ThisExpression" && wer && !offen.has(n.property.name) && !wer.includes(u.klasse)) fehler(n, u, `${n.property.name} ist privat in ${wer}`);
  }

  function bezeichner(n, u) {
    if (n.name === "self" || n.name === "me") return "this";
    if (u.lokal.has(n.name)) return n.name;
    const m = u.klasse && klassen.get(u.klasse).get(n.name);
    if (m) return (m.statisch ? u.klasse : "this") + "." + n.name;
    if (u.module.has(n.name) || oben.has(n.name)) return n.name;
    return fehler(n, u, "unbekannter Name: " + n.name);
  }
}

module.exports = { lade };
