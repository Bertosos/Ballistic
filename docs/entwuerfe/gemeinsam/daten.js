// Erfundenes Match für die Entwürfe: Anna gegen Ben. Alle drei Vorschläge zeigen genau diese Zahlen.
// Ein fester Zufall würfelt Punkte und Schläge, Spielstand und Statistik werden daraus gerechnet.
const D = (() => {
  let s = 8618;
  const zufall = () => { s |= 0; s = s + 0x6D2B79F5 | 0; let t = Math.imul(s ^ s >>> 15, 1 | s); t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t; return ((t ^ t >>> 14) >>> 0) / 4294967296; };
  const normal = () => Math.sqrt(-2 * Math.log(zufall() + 1e-9)) * Math.cos(6.2832 * zufall());
  const klemme = (x, a, b) => Math.max(a, Math.min(b, x));
  const N = { A: 'Anna', B: 'Ben' };
  const anderer = p => p === 'A' ? 'B' : 'A';
  const uhr = t => { const z = Math.round(t * 10); return `${Math.floor(z / 600)}:${String(Math.floor(z % 600 / 10)).padStart(2, '0')},${z % 10}`; };
  const uhrKurz = t => uhr(t).split(',')[0];

  const zahl = ['0', '15', '30', '40'];
  const stand = (a, b) => a >= 3 && b >= 3 ? (a === b ? ['40', '40'] : a > b ? ['AD', '40'] : ['40', 'AD']) : [zahl[a], zahl[b]];

  // Ein Spiel mit vorgegebenem Sieger, vier bis zehn Punkte lang
  const spiel = sieger => { for (;;) { const p = []; const z = { A: 0, B: 0 }; while (p.length < 11) { const w = zufall() < 0.56 ? sieger : anderer(sieger); p.push(w); z[w]++; if (z[w] >= 4 && z[w] - z[anderer(w)] >= 2) return w === sieger && p.length <= 9 ? p : spiel(sieger); } } };
  const saetze = [['A', 'B', 'A', 'A', 'B', 'A', 'B', 'A', 'A'], ['B', 'A', 'B', 'A', 'A']];
  const letztes = ['A', 'B', 'A']; // 30:15, hier endet das Video

  const punkte = [], schlaege = [];
  let t = 11.4, nr = 0, vornA = true;
  const fertig = [];
  saetze.concat([[null]]).forEach((liste, si) => {
    const satz = Math.min(si, 1);
    if (si < 2) fertig[si] = { A: 0, B: 0 };
    liste.forEach((sieger) => {
      const auf = nr % 2 === 0 ? 'A' : 'B';
      const folge = sieger ? spiel(sieger) : letztes;
      const z = { A: 0, B: 0 };
      let wechsel = false;
      const imSatz = fertig[satz].A + fertig[satz].B;
      if (nr > 0 && (imSatz % 2 === 1 || (satz === 1 && imSatz === 0))) { vornA = !vornA; wechsel = true; }
      folge.forEach((g, k) => {
        const vorher = { ...z }, spieleVor = { ...fertig[satz] };
        const rueck = anderer(auf);
        const erster = zufall() < 0.61, doppel = !erster && zufall() < 0.13 && g === rueck, ass = !doppel && g === auf && zufall() < 0.05;
        const lang = doppel ? 2 : ass ? 1 : 1 + Math.floor(-Math.log(zufall() + 0.02) * 3.1 + zufall() * 2);
        const p = {
          nr: punkte.length + 1, t, satz, spiel: nr, auf, gewinner: g, vornA, wechsel: wechsel && k === 0, haelfte: (vorher.A + vorher.B) % 2 ? 'V' : 'E', vorher, spieleVor, erster, doppel, ass, laenge: Math.max(1, lang),
          fertigeSaetze: fertig.slice(0, satz).map(x => ({ ...x })), sicher: true, bestaetigt: false, stern: false, tempo: Math.round((erster ? 142 : 112) + 11 * normal()),
        };
        // Aufschlag: Ort im Feld aus Sicht des Aufschlägers, links Einstand
        const aufOrt = (drin) => { const seite = p.haelfte === 'E' ? -1 : 1; const zone = zufall(); const x = zone < .42 ? 3.3 : zone < .6 ? 2.0 : 0.65; return { x: seite * klemme(x + .42 * normal(), .12, drin ? 3.95 : 4.6), y: drin ? klemme(5.2 + .75 * normal(), 2.6, 6.3) : 6.75 + .45 * zufall() }; };
        const gesehen = () => zufall() < 0.86;
        if (!erster && gesehen()) schlaege.push({ p, s: auf, auf: true, zweiter: false, drin: false, gewonnen: false, ...aufOrt(false) });
        if (gesehen()) schlaege.push({ p, s: auf, auf: true, zweiter: !erster, drin: !doppel, gewonnen: g === auf, ...aufOrt(!doppel) });
        // Winner oder Fehler; der letzte Schlag gehört danach dem Sieger oder dem Verlierer
        p.winner = doppel ? false : ass ? true : zufall() < 0.37;
        const letzter = p.winner ? g : anderer(g);
        let wer = rueck; const n = doppel || ass ? 0 : Math.max(1, p.laenge - 1);
        const start = (n % 2 === 1) === (letzter === rueck) ? n : n + 1;
        if (n) p.laenge = start + 1;
        for (let i = 0; i < (n ? start : 0); i++) {
          const ende = i === start - 1, fehler = ende && !p.winner;
          const vh = zufall() < (wer === 'A' ? .58 : .66), art = zufall() < .08 ? null : vh ? 'V' : 'R', volley = i > 1 && zufall() < .06;
          const cross = (vh ? -1 : 1) * (zufall() < .68 ? 1 : -.8);
          schlaege.push({ p, s: wer, art, volley, drin: !fehler, gewonnen: g === wer, x: klemme(cross * 2.3 + 1.2 * normal(), fehler ? -5.4 : -4, fehler ? 5.4 : 4), y: fehler ? (zufall() < .6 ? 12.2 + 1.1 * zufall() : klemme(9 + normal(), 6, 11)) : klemme(8.6 + 1.7 * normal(), 3, 11.7),
            px: klemme((vh ? 1 : -1) * 1.5 + 1.5 * normal(), -5, 5), py: volley ? klemme(3 + normal(), 1, 5.5) : klemme(12.4 + 1.1 * normal(), 8, 15), kmh: Math.round((vh ? 98 : 86) + 14 * normal()), ortSicher: zufall() < .84, posSicher: zufall() < .93 });
          wer = anderer(wer);
        }
        z[g]++;
        const vorbei = z[g] >= 4 && z[g] - z[anderer(g)] >= 2;
        if (vorbei) { fertig[satz][g]++; p.spielEnde = g; }
        p.nachher = vorbei ? ['0', '0'] : stand(z.A, z.B);
        p.spieleNach = { ...fertig[satz] };
        const [v1, v2] = stand(vorher[auf], vorher[rueck]);
        p.standVor = `${v1}:${v2}`;
        const [n1, n2] = stand(z[auf], z[rueck]);
        p.standNach = vorbei ? 'Spiel' : `${n1}:${n2}`;
        const chance = q => { const a = vorher[q] + 1, b = vorher[anderer(q)]; return a >= 4 && a - b >= 2; };
        p.spielball = chance(auf); p.breakball = chance(rueck);
        const m = Math.min(vorher.A, vorher.B), e = vorher[auf], r = vorher[rueck];
        p.druck = p.breakball || (r === 2 && e <= 2) || (m >= 3 && vorher.A === vorher.B);
        punkte.push(p);
        t += 8 + p.laenge * 1.5 + (vorbei ? 34 : 17) + 8 * zufall();
      });
      nr++;
    });
  });

  // Was der Nutzer schon bestätigt oder markiert hat, und wo die App unsicher ist
  punkte.forEach((p, i) => { p.bestaetigt = i < 22 && i % 3 !== 1; p.stern = [7, 18, 33, 47, 60, 71].includes(i); });
  const jetzt = punkte.findIndex(p => p.satz === 1 && p.spiel === 12 && p.vorher[p.auf] + p.vorher[p.auf === 'A' ? 'B' : 'A'] === 3);
  [29, jetzt, punkte.length - 1].forEach(i => { punkte[i].sicher = false; punkte[i].bestaetigt = false; });
  const fehltVor = jetzt - 1; // davor fehlt wohl ein Punkt

  const knappe = [[7, 'IN', 2, 2], [18, 'OUT', 4, 3], [33, 'IN', 1, 2], [40, 'OUT', 6, 3], [52, 'KNAPP', 0, 2], [jetzt, 'OUT', 3, 2], [jetzt + 6, 'IN', 3, 2]]
    .map(([i, urteil, cm, pm]) => ({ i, urteil, cm, pm, t: punkte[i].t + 5.3, stern: [7, 33].includes(i) }));

  // ---------------------------------------------------------------- Statistik mit denselben Zeilen wie in der App
  function statistik(satz = null) {
    const P = punkte.filter(p => satz === null || p.satz === satz), S = schlaege.filter(x => satz === null || x.p.satz === satz);
    const q = (ja, von) => ({ text: von ? `${Math.round(100 * ja / von)} %` : '–', zusatz: von ? `${ja}/${von}` : '', menge: von ? ja / von : null });
    const z = n => ({ text: `${n}`, zusatz: '', menge: n, zahl: true });
    const kmh = (v, ca) => ({ text: v ? `${ca ? '~' : ''}${Math.round(v)}` : '–', einheit: 'km/h', zusatz: '', menge: v, zahl: true });
    const mittel = l => l.length ? l.reduce((a, b) => a + b, 0) / l.length : null;
    const beide = f => ['A', 'B'].map(f);
    const zeile = (titel, f, besser = 1) => { const w = beide(f); const [a, b] = w.map(x => x.menge); return { titel, werte: w, besser: besser === 0 || a === null || b === null || a === b ? -1 : (a > b) === (besser > 0) ? 0 : 1 }; };
    const auf = x => P.filter(p => p.auf === x), ret = x => P.filter(p => p.auf !== x), w = (l, x) => l.filter(p => p.gewinner === x).length;
    const spiele = x => { const e = P.filter(p => p.spielEnde && p.auf === x); return [e.filter(p => p.spielEnde === x).length, e.length]; };
    const serie = x => { let m = 0, k = 0; for (const p of P) { k = p.gewinner === x ? k + 1 : 0; m = Math.max(m, k); } return m; };
    const sch = x => S.filter(y => y.s === x && !y.auf);
    const laenge = (a, b) => P.filter(p => p.laenge >= a && p.laenge <= b);
    return {
      kopf: `${P.length} Punkte, davon ${P.filter(p => !p.sicher).length} unsicher · längster Ballwechsel ${Math.max(...P.map(p => p.laenge))} Schläge`,
      gruppen: [
        { titel: 'Aufschlag', zeilen: [
          zeile('Asse', x => z(auf(x).filter(p => p.ass).length)), zeile('Doppelfehler', x => z(auf(x).filter(p => p.doppel).length), -1),
          zeile('1. Aufschlag im Feld', x => q(auf(x).filter(p => p.erster).length, auf(x).length)),
          zeile('Punkte mit 1. Aufschlag', x => { const l = auf(x).filter(p => p.erster); return q(w(l, x), l.length); }),
          zeile('Punkte mit 2. Aufschlag', x => { const l = auf(x).filter(p => !p.erster); return q(w(l, x), l.length); }),
          zeile('Breakbälle abgewehrt', x => { const l = auf(x).filter(p => p.breakball); return q(w(l, x), l.length); }),
          zeile('Aufschlagspiele gewonnen', x => q(...spiele(x)))] },
        { titel: 'Return', zeilen: [
          zeile('Punkte gegen 1. Aufschlag', x => { const l = ret(x).filter(p => p.erster); return q(w(l, x), l.length); }),
          zeile('Punkte gegen 2. Aufschlag', x => { const l = ret(x).filter(p => !p.erster); return q(w(l, x), l.length); }),
          zeile('Breakbälle genutzt', x => { const l = ret(x).filter(p => p.breakball); return q(w(l, x), l.length); })] },
        { titel: 'Punkte', zeilen: [
          zeile('Punkte gewonnen', x => q(w(P, x), P.length)), zeile('Längste Punkteserie', x => z(serie(x))),
          zeile('Winner (ohne Asse)', x => z(P.filter(p => p.winner && !p.ass && p.gewinner === x).length)),
          zeile('Fehler (ohne Doppelfehler)', x => z(P.filter(p => !p.winner && !p.doppel && p.gewinner !== x).length), -1)] },
        { titel: 'Gewonnen nach Länge des Ballwechsels', kurz: 'Länge', zeilen: [[1, 4], [5, 8], [9, 99]].map(([a, b]) => zeile(b > 90 ? '9+ Schläge' : `${a}–${b} Schläge`, x => { const l = laenge(a, b); return q(w(l, x), l.length); })) },
        { titel: 'Tempo', zeilen: [
          zeile('Schnellster Aufschlag', x => kmh(Math.max(...auf(x).map(p => p.tempo)))), zeile('Schnellste Vorhand', x => kmh(Math.max(...sch(x).filter(y => y.art === 'V').map(y => y.kmh)), true)),
          zeile('Schnellste Rückhand', x => kmh(Math.max(...sch(x).filter(y => y.art === 'R').map(y => y.kmh)), true)),
          zeile('1. Aufschlag Ø', x => kmh(mittel(auf(x).filter(p => p.erster).map(p => p.tempo))), 0), zeile('2. Aufschlag Ø', x => kmh(mittel(auf(x).filter(p => !p.erster).map(p => p.tempo))), 0),
          zeile('Schläge im Ballwechsel Ø', x => kmh(mittel(sch(x).map(y => y.kmh)), true), 0), zeile('Vorhand Ø', x => kmh(mittel(sch(x).filter(y => y.art === 'V').map(y => y.kmh)), true), 0),
          zeile('Rückhand Ø', x => kmh(mittel(sch(x).filter(y => y.art === 'R').map(y => y.kmh)), true), 0), zeile('Übrige Ø (Art nicht erkannt)', x => kmh(mittel(sch(x).filter(y => !y.art).map(y => y.kmh)), true), 0)] },
        { titel: 'Schläge im Ballwechsel, soweit erkannt', kurz: 'Schläge', zeilen: [
          zeile('Vorhand', x => { const l = sch(x).filter(y => y.art); return q(l.filter(y => y.art === 'V').length, l.length); }, 0), zeile('Rückhand', x => { const l = sch(x).filter(y => y.art); return q(l.filter(y => y.art === 'R').length, l.length); }, 0),
          zeile('Art nicht erkannt', x => q(sch(x).filter(y => !y.art).length, sch(x).length), 0), zeile('Volleys', x => z(sch(x).filter(y => y.volley).length), 0),
          zeile('Punkte mit Volley gewonnen', x => { const l = [...new Set(sch(x).filter(y => y.volley).map(y => y.p))]; return q(w(l, x), l.length); })] },
      ],
      auf: x => S.filter(y => y.s === x && y.auf), aufGesamt: x => auf(x).length + auf(x).filter(p => !p.erster).length, schlaege: sch,
    };
  }

  /** Zwei Zeilen der Tafel; nach: Stand nach dem Punkt, der Verlierer ist matt. */
  const tafel = (p, nach = false) => ['A', 'B'].map(x => ({
    name: N[x], aufschlag: p.auf === x, saetze: p.fertigeSaetze.map(f => f[x]), spiele: (nach ? p.spieleNach : p.spieleVor)[x],
    punkte: nach ? p.nachher[x === 'A' ? 0 : 1] : stand(p.vorher.A, p.vorher.B)[x === 'A' ? 0 : 1], matt: nach && p.gewinner !== x,
  }));
  const ort = (p, x) => (x === 'A') === p.vornA ? 'vorn' : 'hinten';
  const grund = p => p.doppel ? 'Doppelfehler' : p.ass ? 'Ass' : p.winner ? `Ball von ${N[p.gewinner]} kommt nicht zurück` : p.nr % 3 ? `Ball von ${N[anderer(p.gewinner)]} im Aus` : `Ball von ${N[anderer(p.gewinner)]} bleibt im Netz`;
  const dauer = punkte[punkte.length - 1].t + 26;
  return { N, punkte, schlaege, knappe, jetzt, fehltVor, statistik, tafel, ort, grund, uhr, uhrKurz, anderer, dauer, offen: punkte.filter(p => !p.sicher).length, sterne: punkte.filter(p => p.stern), fps: 50, video: 'Samstag Sandplatz.mp4' };
})();
