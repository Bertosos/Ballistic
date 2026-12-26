// Gezeichnete Tennisszene, Einblendungen, Karten und Symbole. Alles SVG, kein Bild aus einem echten Video.
const Z = (() => {
  const K = { x: -0.35, y: -21.4, z: 4.7, neig: 11.6 * Math.PI / 180, f: 1560 };
  const co = Math.cos(K.neig), si = Math.sin(K.neig);
  const proj = (x, y, z = 0) => { const a = x - K.x, b = y - K.y, c = z - K.z, t = b * co - c * si; return [960 + K.f * a / t, 540 - K.f * (b * si + c * co) / t, t]; };
  const P = (...p) => { const [u, v] = proj(...p); return `${u.toFixed(1)},${v.toFixed(1)}`; };
  const poly = (l, attr) => `<polygon points="${l.map(p => P(...p)).join(' ')}" ${attr}/>`;
  const E = 4.115, DO = 5.485, G = 11.885, T = 6.4;

  // Linien des Platzes: Mitte x0,y0 bis x1,y1 in Metern
  const LINIEN = [[-DO, -G, DO, -G, .1], [-DO, G, DO, G, .1], [-DO, -G, -DO, G, .05], [DO, -G, DO, G, .05], [-E, -G, -E, G, .05], [E, -G, E, G, .05], [-E, -T, E, -T, .05], [-E, T, E, T, .05], [0, -T, 0, T, .05], [0, -G, 0, -G + .3, .05], [0, G - .3, 0, G, .05]];
  const streifen = ([x0, y0, x1, y1, b], mehr = 0) => { const h = b / 2 + mehr; return x0 === x1 ? [[x0 - h, y0], [x0 + h, y0], [x0 + h, y1], [x0 - h, y1]] : [[x0, y0 - h], [x1, y0 - h], [x1, y0 + h], [x0, y0 + h]]; };
  const drahtlinien = (farbe, dick, versatz = p => p) => LINIEN.slice(0, 9).map(([x0, y0, x1, y1]) => { const a = versatz([x0, y0]), b = versatz([x1, y1]); return `<line x1="${P(...a).split(',')[0]}" y1="${P(...a).split(',')[1]}" x2="${P(...b).split(',')[0]}" y2="${P(...b).split(',')[1]}" stroke="${farbe}" stroke-width="${dick}" stroke-linecap="round"/>`; }).join('');

  let id = 0;
  /** Spieler in Zentimetern über dem Boden; von hinten (Kameraseite) oder von vorn. */
  function spieler(x, y, { hemd, hose, haar, haut = '#C98F6B', pose = 'schlag', spiegel = false }) {
    const [u, v, t] = proj(x, y); const m = K.f / t / 100 * (spiegel ? -1 : 1), h = K.f / t / 100;
    const glied = (d, b, f) => `<path d="${d}" fill="none" stroke="${f}" stroke-width="${b}" stroke-linecap="round" stroke-linejoin="round"/>`;
    const schuh = (a, b) => `<ellipse cx="${a}" cy="${b}" rx="9" ry="4.5" fill="#F2F2F0"/>`;
    const poses = {
      schlag: () => glied('M-6 -92 L-24 -52 L-40 -6', 15, haut) + glied('M8 -92 L26 -52 L22 -4', 15, haut) + schuh(-43, -4) + schuh(25, -2) +
        glied('M-6 -94 L-20 -62', 21, hose) + glied('M8 -94 L23 -62', 21, hose) + glied('M-16 -138 L-36 -118 L-26 -98', 9, haut) +
        `<path d="M-19 -146 Q0 -152 20 -146 L15 -92 Q1 -86 -14 -92 Z" fill="${hemd}"/>` + glied('M17 -141 L30 -126', 14, hemd) + glied('M30 -126 L44 -116 L62 -112', 9, haut) + glied('M-16 -141 L-27 -127', 13, hemd) +
        glied('M62 -112 L84 -116', 3.4, '#222') + `<ellipse cx="102" cy="-120" rx="18" ry="13.5" transform="rotate(-12 102 -120)" fill="rgba(255,255,255,.28)" stroke="#1B1B1D" stroke-width="3.4"/>`,
      bereit: () => glied('M-7 -90 L-20 -50 L-22 -4', 14, haut) + glied('M7 -90 L20 -50 L22 -4', 14, haut) + schuh(-23, -2) + schuh(23, -2) + glied('M-7 -92 L-18 -62', 20, hose) + glied('M7 -92 L18 -62', 20, hose) +
        `<path d="M-19 -144 Q0 -150 19 -144 L14 -90 Q0 -85 -14 -90 Z" fill="${hemd}"/>` + glied('M-17 -138 L-27 -114 L-8 -102', 9, haut) + glied('M17 -138 L27 -114 L10 -102', 9, haut) + glied('M4 -103 L-12 -120', 3.2, '#222') + `<ellipse cx="-22" cy="-131" rx="12" ry="16" transform="rotate(-42 -22 -131)" fill="rgba(255,255,255,.25)" stroke="#1B1B1D" stroke-width="3"/>`,
    };
    return `<ellipse cx="${u + 70 * h}" cy="${v + 2 * h}" rx="${105 * h}" ry="${11 * h}" fill="rgba(50,16,6,.38)"/><g transform="translate(${u} ${v}) scale(${m} ${h})">${poses[pose]()}<circle cx="0" cy="-164" r="12" fill="${haut}"/><path d="M-12.6 -163 Q-13 -178 0 -178.5 Q13 -178 12.6 -163 Q8 -156 0 -155 Q-8 -156 -12.6 -163Z" fill="${haar}"/></g>`;
  }
  const ANNA = { hemd: '#F4F6F8', hose: '#23406E', haar: '#5A3A22' }, BEN = { hemd: '#1F3C78', hose: '#E9EBEE', haar: '#2A2320', haut: '#BF8560' };

  /** Hintergrund, Platz und Netz. */
  function platz() {
    const n = ++id;
    const baeume = Array.from({ length: 26 }, (_, i) => { const x = i * 80 - 30, r = 70 + 34 * Math.sin(i * 2.3) + 16 * Math.cos(i * 5.1); return `<ellipse cx="${x}" cy="${228 - r * .35}" rx="${r}" ry="${r * .92}" fill="${['#35553A', '#2C4A33', '#41643F', '#264030'][i % 4]}"/>`; }).join('');
    return `<defs><linearGradient id="hi${n}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#8FB6D8"/><stop offset="1" stop-color="#DDE8EC"/></linearGradient>
      <linearGradient id="bo${n}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#B7683F"/><stop offset="1" stop-color="#C97A4C"/></linearGradient>
      <filter id="ko${n}" x="0" y="0" width="1" height="1"><feTurbulence type="fractalNoise" baseFrequency=".9 1.6" numOctaves="2" seed="4"/><feColorMatrix values="0 0 0 0 .32  0 0 0 0 .13  0 0 0 0 .06  0 0 0 -1.5 .9"/></filter></defs>
      <rect width="1920" height="1080" fill="url(#hi${n})"/>${baeume}
      ${poly([[-40, 19, 0], [40, 19, 0], [40, 19, 3], [-40, 19, 3]], 'fill="#1F4A3A"')}
      ${Array.from({ length: 17 }, (_, i) => poly([[-16 + 2 * i - .04, 19, 0], [-16 + 2 * i + .04, 19, 0], [-16 + 2 * i + .04, 19, 4], [-16 + 2 * i - .04, 19, 4]], 'fill="#17382C"')).join('')}
      <rect y="${proj(0, 19)[1]}" width="1920" height="${1080 - proj(0, 19)[1]}" fill="url(#bo${n})"/>
      ${poly([[-DO, -G], [DO, -G], [DO, G], [-DO, G]], 'fill="#CF8053"')}
      <rect y="${proj(0, 19)[1]}" width="1920" height="${1080 - proj(0, 19)[1]}" filter="url(#ko${n})" opacity=".38"/>
      ${LINIEN.map(l => poly(streifen(l), 'fill="#F4EFE8"')).join('')}`;
  }
  const netz = () => { const o = Array.from({ length: 21 }, (_, i) => { const x = -6.4 + i * .64; return [x, 0, .914 + .156 * Math.pow(Math.abs(x) / 6.4, 1.6)]; });
    return `${poly([...o, [6.4, 0, 0], [-6.4, 0, 0]], 'fill="rgba(20,24,22,.42)"')}<polyline points="${o.map(p => P(...p)).join(' ')}" fill="none" stroke="#F7F5F0" stroke-width="6"/>${[-6.4, 6.4].map(x => poly([[x - .05, 0, 0], [x + .05, 0, 0], [x + .05, 0, 1.09], [x - .05, 0, 1.09]], 'fill="#22332B"')).join('')}`; };

  /** Flugbahn von a nach b (Meter), Scheitel h; anteil: bis dahin geflogen. */
  const bahn = (a, b, h, n = 40) => Array.from({ length: n + 1 }, (_, i) => { const s = i / n; return [a[0] + s * (b[0] - a[0]), a[1] + s * (b[1] - a[1]), a[2] * (1 - s) + b[2] * s + 4 * h * s * (1 - s)]; });
  const spur = (l, dick = 11) => l.slice(1).map((p, i) => { const [a, b] = [proj(...l[i]), proj(...p)], s = (i + 1) / l.length; return `<line x1="${a[0]}" y1="${a[1]}" x2="${b[0]}" y2="${b[1]}" stroke="#FFE94A" stroke-opacity="${(.12 + .85 * s).toFixed(2)}" stroke-width="${(3 + (dick - 3) * s).toFixed(1)}" stroke-linecap="round"/>`; }).join('');
  const ball = p => { const [u, v, t] = proj(...p); return `<circle cx="${u}" cy="${v}" r="${Math.max(6, .036 * K.f / t * 1.5)}" fill="#E8F24A" stroke="#7C8420" stroke-width="1.2"/>`; };

  const AUS = [4.21, -8.9]; // Punkt 73: Annas Ball, 3 cm neben der Linie
  const DRIN = [1.7, -7.4];
  /** art: ballwechsel (kurz nach dem knappen Aufsprung), drin (anderer Ballwechsel, Ball im Feld), leer. */
  function szene(art = 'ballwechsel') {
    if (art === 'leer') return platz() + netz();
    const drin = art === 'drin';
    const hin = drin ? bahn([-1.4, 11.6, 1], [...DRIN, .03], 1.9) : bahn([-1.2, 12.1, 1], [...AUS, .03], 1.7);
    const auf = drin ? bahn([...DRIN, .03], [2.05, -10.4, .85], .25, 8) : bahn([...AUS, .03], [4.6, -11, .8], .25, 8);
    const [vorn, hinten] = drin ? [ANNA, BEN] : [BEN, ANNA];
    return platz() + spieler(drin ? -1.6 : -1.5, 12.3, { ...hinten, pose: 'bereit' }) + netz() + spur([...hin.slice(14), ...auf.slice(1, 5)]) + spieler(drin ? 1.5 : 3.55, drin ? -13 : -12.9, { ...vorn, pose: 'schlag' }) + ball(auf[4]);
  }
  const AUFSPRUNG = { ballwechsel: AUS, drin: DRIN };

  // ---------------------------------------------------------------- Zeichen: Form = Schlagart, Füllung = IN/OUT oder gewonnen/verloren, Kreuz = Fehler
  const FARBE = { V: '#E3A800', R: '#A894F5', A: '#FFFFFF', null: '#A7B0BA' };
  function marke(x, y, r, art, wie = 'voll', { rand = '#0A0E12', deckt = 1, farbe } = {}) {
    const f = farbe || FARBE[art];
    const form = (rr, attr) => art === 'V' ? `<circle cx="${x}" cy="${y}" r="${rr}" ${attr}/>` : art === 'R' ? `<rect x="${x - rr * .9}" y="${y - rr * .9}" width="${rr * 1.8}" height="${rr * 1.8}" ${attr}/>`
      : art === 'A' ? `<path d="M${x} ${y - rr * 1.15} L${x + rr * 1.1} ${y + rr * .8} L${x - rr * 1.1} ${y + rr * .8}Z" stroke-linejoin="round" ${attr}/>` : `<path d="M${x} ${y - rr * 1.2} L${x + rr * 1.2} ${y} L${x} ${y + rr * 1.2} L${x - rr * 1.2} ${y}Z" ${attr}/>`;
    const w = r * .42;
    if (wie === 'kreuz') { const k = r * .95; return `<g opacity="${deckt}"><path d="M${x - k} ${y - k}L${x + k} ${y + k}M${x - k} ${y + k}L${x + k} ${y - k}" stroke="${rand}" stroke-width="${w * 2.4}" stroke-linecap="round"/><path d="M${x - k} ${y - k}L${x + k} ${y + k}M${x - k} ${y + k}L${x + k} ${y - k}" stroke="${f}" stroke-width="${w}" stroke-linecap="round"/></g>`; }
    return `<g opacity="${deckt}">${form(r + w * .7, `fill="${rand}"`)}${wie === 'voll' ? form(r, `fill="${f}"`) : form(r - w / 2, `fill="${rand}" stroke="${f}" stroke-width="${w}"`)}${wie === 'knapp' ? `<circle cx="${x}" cy="${y}" r="${r * .3}" fill="${f}"/>` : ''}</g>`;
  }
  /** Kleines Zeichen für Legenden im Text. */
  const zeichen = (art, wie = 'voll', g = 14, farbe) => `<svg class="zeichen" width="${g}" height="${g}" viewBox="0 0 20 20">${marke(10, 10, 6.6, art, wie, { rand: 'transparent', farbe })}</svg>`;

  /** Aufsprünge des laufenden Spiels in Platzkoordinaten, dazu der letzte Flug. */
  function aufspruenge(art, jetzt = D.punkte[D.jetzt]) {
    const l = D.schlaege.filter(s => s.p.spiel === jetzt.spiel && s.p.nr < jetzt.nr && s.drin !== undefined).slice(-9).map(s => { const v = (s.s === 'A') === s.p.vornA ? 1 : -1; return { x: v * s.x, y: v * s.y, art: s.auf ? 'A' : s.art, wie: s.drin ? 'voll' : 'leer' }; });
    return [...l, art === 'drin' ? { x: DRIN[0], y: DRIN[1], art: 'R', wie: 'voll', letzter: true, von: [-1.4, 12.3] } : { x: AUS[0] + .25, y: AUS[1], art: 'V', wie: 'leer', letzter: true, von: [-1.5, 12.3] }];
  }
  /** Platz von oben; m: Bildpunkte je Meter, r: Größe der Zeichen. */
  function minikarte(cx, cy, m, r, { linie = '#C9D2DA', netzfarbe = '#FFF', feld = 'none', dick = 1, art, punkt } = {}) {
    const x = q => cx + Math.max(-7.4, Math.min(7.4, q)) * m, y = q => cy - Math.max(-14.6, Math.min(14.6, q)) * m;
    const a = aufspruenge(art, punkt), z = a[a.length - 1];
    return `<rect x="${x(-DO)}" y="${y(G)}" width="${2 * DO * m}" height="${2 * G * m}" fill="${feld}"/>` + LINIEN.slice(0, 9).map(([x0, y0, x1, y1]) => `<line x1="${x(x0)}" y1="${y(y0)}" x2="${x(x1)}" y2="${y(y1)}" stroke="${linie}" stroke-width="${dick}"/>`).join('') +
      `<line x1="${x(-6.6)}" y1="${y(0)}" x2="${x(6.6)}" y2="${y(0)}" stroke="${netzfarbe}" stroke-width="${dick * 2}"/>` +
      `<line x1="${x(z.von[0])}" y1="${y(z.von[1])}" x2="${x(z.x)}" y2="${y(z.y)}" stroke="${FARBE[z.art]}" stroke-width="${dick * 1.8}"/>` + a.map((p, i) => marke(x(p.x), y(p.y), p.letzter ? r * 1.3 : r, p.art, p.wie, { deckt: p.letzter ? 1 : i < a.length - 6 ? .6 : .95 })).join('');
  }

  // ---------------------------------------------------------------- Einblendungen im Video (Maße in Prozent der Bildhöhe, wie in der App)
  const p = 10.8;
  /** Schild am Aufsprung: Zeichen, Wort und Abstand. */
  function urteil(wo, wort, text, s) {
    const [u, v] = proj(...wo); const f = { IN: s.in, OUT: s.out, KNAPP: s.knapp }[wort], rx = 3 * p, breit = s.urteilBreit * p, h = 10.4 * p, x = Math.min(1920 - breit - p, Math.max(p, u - breit / 2 - (s.links || 0))), y = v + 4 * p;
    return `<ellipse cx="${u}" cy="${v}" rx="${rx}" ry="${rx * .42}" fill="none" stroke="${f}" stroke-width="7"/><rect x="${x}" y="${y}" width="${breit}" height="${h}" rx="${s.rund * p}" fill="${s.grund}"/>
      <rect x="${x}" y="${y}" width="${s.wortBreit * p}" height="${h}" rx="${s.rund * p}" fill="${f}"/>${symbolform(wort, x + 3.3 * p, y + h / 2, 2.1 * p, s.aufFarbe)}
      <text x="${x + 6.6 * p}" y="${y + h / 2}" dy=".36em" font-family="${s.schrift}" font-weight="700" font-size="${6.4 * p}" fill="${s.aufFarbe}">${wort === 'KNAPP' ? 'ZU KNAPP' : wort}</text>
      <text x="${x + (s.wortBreit + 1.6) * p}" y="${y + h / 2}" dy=".36em" font-family="${s.schrift}" font-weight="600" font-size="${5.6 * p}" fill="#FFF">${text}</text>`;
  }
  /** IN: Haken, OUT: Kreuz, zu knapp: Raute. So bleibt das Urteil auch ohne Farbe lesbar. */
  const symbolform = (wort, x, y, r, f) => wort === 'IN' ? `<path d="M${x - r} ${y} L${x - r * .25} ${y + r * .75} L${x + r} ${y - r * .75}" fill="none" stroke="${f}" stroke-width="${r * .48}" stroke-linecap="round" stroke-linejoin="round"/>`
    : wort === 'OUT' ? `<path d="M${x - r * .8} ${y - r * .8}L${x + r * .8} ${y + r * .8}M${x - r * .8} ${y + r * .8}L${x + r * .8} ${y - r * .8}" stroke="${f}" stroke-width="${r * .48}" stroke-linecap="round"/>` : `<path d="M${x} ${y - r}L${x + r} ${y}L${x} ${y + r}L${x - r} ${y}Z" fill="none" stroke="${f}" stroke-width="${r * .4}"/>`;
  const urteilzeichen = (wort, g, f) => `<svg width="${g}" height="${g}" viewBox="0 0 24 24">${symbolform(wort, 12, 12, 8, f)}</svg>`;

  /** Abdruck neben der Linie, von schräg oben: der Schluss der Animation. */
  function abdruck() {
    const n = ++id;
    return `<defs><filter id="ab${n}" x="0" y="0" width="1" height="1"><feTurbulence type="fractalNoise" baseFrequency=".035 .05" numOctaves="4" seed="9"/><feColorMatrix values="0 0 0 0 .36  0 0 0 0 .15  0 0 0 0 .07  0 0 0 -1.7 1.02"/></filter><radialGradient id="ag${n}"><stop offset="0" stop-color="#5E2A15"/><stop offset=".72" stop-color="#74371D"/><stop offset="1" stop-color="#8E4A2A" stop-opacity=".2"/></radialGradient></defs>
      <rect width="1920" height="1080" fill="#C97A4C"/><path d="M560 -20 L770 -20 L880 1100 L640 1100Z" fill="#F3EEE7"/><rect width="1920" height="1080" filter="url(#ab${n})" opacity=".6"/>
      <g transform="rotate(12 1010 470)"><ellipse cx="1010" cy="470" rx="92" ry="150" fill="url(#ag${n})"/></g><ellipse cx="1010" cy="470" rx="176" ry="212" fill="none" stroke="#FFF" stroke-width="5" stroke-dasharray="26 18"/>
      <path d="M836 470 L916 470" stroke="#FFF" stroke-width="5"/><path d="M836 446V494M916 446V494" stroke="#FFF" stroke-width="5"/>`;
  }

  // ---------------------------------------------------------------- Karten der Statistik (gleiche Aufteilung wie in der App)
  const txt = (x, y, s, g, f, fett = 400, extra = '') => `<text x="${x}" y="${y}" font-size="${g}" fill="${f}" font-weight="${fett}" text-anchor="middle" ${extra}>${s}</text>`;
  function aufschlagkarte(b, h, orte, s) {
    const R = 4.9, TI = 7.6, oben = s.klein + 6, unten = s.klein + 7;
    const x = q => b / 2 * (1 + Math.max(-R + .2, Math.min(R - .2, q)) / R), y = q => oben + (h - oben - unten) * (1 - Math.max(0, Math.min(TI - .2, q)) / TI);
    let o = `<rect x="${x(-E)}" y="${y(T)}" width="${x(E) - x(-E)}" height="${y(0) - y(T)}" fill="${s.feld}"/>` + [-2, -1, 1, 2].map(i => `<line x1="${x(i * E / 3)}" y1="${y(0)}" x2="${x(i * E / 3)}" y2="${y(T)}" stroke="${s.teiler}" stroke-dasharray="4 4"/>`).join('') +
      `<rect x="${x(-E)}" y="${y(T)}" width="${x(E) - x(-E)}" height="${y(0) - y(T)}" fill="none" stroke="#FFF" stroke-width="2"/><line x1="${x(0)}" y1="${y(0)}" x2="${x(0)}" y2="${y(T)}" stroke="#FFF" stroke-width="2"/><line x1="${x(-E) - 8}" y1="${y(0)}" x2="${x(E) + 8}" y2="${y(0)}" stroke="#FFF" stroke-width="4"/>`;
    const drin = orte.filter(q => q.drin);
    o += orte.slice().sort((a, c) => a.drin - c.drin).map(q => marke(x(q.x), y(q.y), s.r, 'A', !q.drin ? 'kreuz' : q.gewonnen ? 'voll' : 'leer', { rand: s.rand, farbe: !q.drin ? s.matt : q.gewonnen ? s.gewonnen : s.verloren })).join('');
    for (const v of [-1, 1]) {
      const seite = drin.filter(q => Math.sign(q.x) === v);
      o += txt(x(v * E / 2), s.klein, v < 0 ? 'bei Einstand' : 'bei Vorteil', s.klein, s.matt, 500);
      ['Mitte', 'Körper', 'außen'].forEach((name, i) => { const um = x(v * E * (i + .5) / 3), l = seite.filter(q => Math.min(2, Math.floor(Math.abs(q.x) / (E / 3))) === i);
        o += txt(um, y(0) + s.klein + 5, name, s.klein, s.matt, 500);
        if (l.length) o += `<g paint-order="stroke" stroke="${s.feld}" stroke-width="4" stroke-linejoin="round">${txt(um, y(0) - s.klein - 9, `${Math.round(100 * l.length / seite.length)} %`, s.gross, '#FFF', 700)}${txt(um, y(0) - 6, `${l.filter(q => q.gewonnen).length}/${l.length}${s.kurz ? '' : ' gew.'}`, s.klein, s.hell, 500)}</g>`; });
    }
    return `<svg class="karte" width="${b}" height="${h}" viewBox="0 0 ${b} ${h}">${o}</svg>`;
  }
  /** eigenes: von wo geschlagen (Netz oben), sonst wohin (Netz unten). */
  function schlagkarte(b, h, alle, eigenes, s) {
    const TI = 15.5, li = s.rand0 || 54, zahl = (s.grossSchlag || s.gross) + 5, netzb = 4, R = 7.2;
    s = { ...s, gross: s.grossSchlag || s.gross };
    const m = Math.min((b - li) / (2 * R), (h - zahl - netzb) / TI * 1.25), mx = li + (b - li) / 2, my = (h - zahl - netzb) / TI;
    const x = q => mx + Math.max(-R + .2, Math.min(R - .2, q)) * m, y = q => { const f = Math.max(0, Math.min(TI - .2, q)); return eigenes ? netzb + my * f : zahl + my * (TI - f); };
    const orte = alle.map(q => eigenes ? { ...q, x: q.px, y: q.py } : q);
    const re = (x0, y0, x1, y1, a) => `<rect x="${x(x0)}" y="${Math.min(y(y0), y(y1))}" width="${x(x1) - x(x0)}" height="${Math.abs(y(y1) - y(y0))}" ${a}/>`, li2 = (x0, y0, x1, y1, a) => `<line x1="${x0}" y1="${y0}" x2="${x1}" y2="${y1}" ${a}/>`, w = 'stroke="#FFF" stroke-width="2"', te = `stroke="${s.teiler}" stroke-dasharray="4 4"`;
    let o = re(-E, 0, E, G, `fill="${s.feld}"`) + [-1, 1].map(i => li2(x(i * E / 3), y(0), x(i * E / 3), y(TI), te)).join('') + re(-DO, 0, DO, G, `fill="none" ${w}`) + re(-E, 0, E, G, `fill="none" ${w}`) + li2(x(-E), y(T), x(E), y(T), w) + li2(x(0), y(0), x(0), y(T), w) + li2(x(-DO) - 6, y(0), x(DO) + 6, y(0), 'stroke="#FFF" stroke-width="4"') + li2(li - 6, y(T), x(-DO), y(T), te) + (eigenes ? li2(li - 6, y(G), x(-DO), y(G), te) : '');
    o += orte.slice().sort((a, c) => a.drin - c.drin).map(q => marke(x(q.x), y(q.y), s.r, q.art, !q.drin ? 'kreuz' : q.gewonnen ? 'voll' : 'leer', { rand: s.rand })).join('');
    const zaehlt = eigenes ? orte : orte.filter(q => q.drin), ant = l => `${Math.round(100 * l.length / (zaehlt.length || 1))} %`;
    [-1, 0, 1].forEach(k => { const l = zaehlt.filter(q => Math.max(0, Math.min(2, Math.floor((q.x + E) / (2 * E / 3)))) === k + 1); o += txt(x(k * 2 * E / 3), eigenes ? h - 4 : s.gross, ant(l), s.gross, '#FFF', 700); });
    (eigenes ? [[0, T, 'am Netz'], [T, G, 'im Feld'], [G, 99, 'dahinter']] : [[0, T, 'kurz'], [T, 99, 'lang']]).forEach(([a, c, name]) => { const um = y((a + Math.min(c, eigenes ? TI : G)) / 2); o += txt((li - 8) / 2, um, ant(zaehlt.filter(q => q.y >= a && q.y < c)), s.gross, '#FFF', 700) + txt((li - 8) / 2, um + s.klein + 3, name, s.klein, s.matt, 500); });
    return `<svg class="karte" width="${b}" height="${h}" viewBox="0 0 ${b} ${h}">${o}</svg>`;
  }

  // ---------------------------------------------------------------- Symbole, eigene Zeichnungen auf 24 x 24
  const strich = d => `<path d="${d}" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"/>`, voll = d => `<path d="${d}" fill="currentColor"/>`;
  const SYM = {
    start: voll('M7 4.5v15a.8.8 0 0 0 1.2.7l12-7.5a.8.8 0 0 0 0-1.4l-12-7.5A.8.8 0 0 0 7 4.5z'), pause: voll('M6 4h4.5v16H6zM13.5 4H18v16h-4.5z'), stopp: voll('M6 6h12v12H6z'),
    aufvor: strich('M3 9.5Q7.5 5 10 17Q13.5 6 18 9.5') + voll('M21.5 13.5L15.6 12.4 19.6 7.8z') + strich('M4 20.5h13'), aufzurueck: strich('M21 9.5Q16.5 5 14 17Q10.5 6 6 9.5') + voll('M2.5 13.5L8.4 12.4 4.4 7.8z') + strich('M20 20.5H7'),
    vor: strich('M9 5l7 7-7 7'), zurueck: strich('M15 5l-7 7 7 7'), ab: strich('M5 9l7 7 7-7'), hoch: strich('M5 15l7-7 7 7'), heim: strich('M20 12H4M10 6l-6 6 6 6'),
    lupe: strich('M10.5 17a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13zM15.5 15.5L21 21M10.5 7.8v5.4M7.8 10.5h5.4'), stern: strich('M12 3.2l2.7 5.6 6.1.8-4.5 4.2 1.2 6-5.5-3-5.5 3 1.2-6L3.2 9.6l6.1-.8z'), sternvoll: voll('M12 2.6l2.9 6 6.7.9-4.9 4.6 1.3 6.6-6-3.3-6 3.3 1.3-6.6L2.4 9.5l6.7-.9z'),
    knapp: strich('M4 3v18M9 14.5c0-2.2 2-4 4.5-4s5 1.8 5 4-2.5 4-5 4-4.5-1.8-4.5-4z') + voll('M12 3.5a2 2 0 1 0 .1 0z'), anzeige: strich('M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z') + voll('M12 9.3a2.7 2.7 0 1 0 .1 0z'),
    bericht: strich('M6 3h8.5L19 7.5V21H6zM9.5 12h6M9.5 16h6M9.5 8h2.5'), export: strich('M12 3v11.5M7.5 10.5L12 15l4.5-4.5M4 19.5h16'), statistik: strich('M5 20V11M12 20V4M19 20v-6.5'), punkte: strich('M8.5 6H21M8.5 12H21M8.5 18H21') + voll('M4 4.6a1.5 1.5 0 1 0 .1 0zM4 10.6a1.5 1.5 0 1 0 .1 0zM4 16.6a1.5 1.5 0 1 0 .1 0z'),
    mehr: voll('M12 3.8a2 2 0 1 0 .1 0zM12 10a2 2 0 1 0 .1 0zM12 16.2a2 2 0 1 0 .1 0z'), kamera: strich('M3 7h11.5v10H3zM14.5 10.5L21 7.5v9l-6.5-3'), video: strich('M3 5h18v14H3zM8 5v14M16 5v14M3 12h18'), technik: strich('M7 7h10v10H7zM10 3v4M14 3v4M10 17v4M14 17v4M3 10h4M3 14h4M17 10h4M17 14h4'),
    teilen: strich('M8.3 10.8l7.4-4.3M8.3 13.2l7.4 4.3') + voll('M18 3a2.7 2.7 0 1 0 .1 0zM5.8 9.3a2.7 2.7 0 1 0 .1 0zM18 15.6a2.7 2.7 0 1 0 .1 0z'), stift: strich('M4 20l1-4.5L16 4.5l3.5 3.5L8.5 19z'), tausch: strich('M4 8.5h15M15.5 5L19 8.5 15.5 12M20 15.5H5M8.5 12L5 15.5 8.5 19'),
    haken: strich('M4.5 12.5l5 5L19.5 7'), kreuz: strich('M6 6l12 12M18 6L6 18'), plus: strich('M12 5v14M5 12h14'), minus: strich('M5 12h14'), uhr: strich('M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 7v5.5l3.5 2'), warm: strich('M10 13.5V5a2 2 0 0 1 4 0v8.5a4.2 4.2 0 1 1-4 0z'),
    filter: strich('M3.5 5h17l-6.5 8v6l-4-2v-4z'), clip: strich('M7 9a2.7 2.7 0 1 0 0-5.4A2.7 2.7 0 0 0 7 9zM7 20.4A2.7 2.7 0 1 0 7 15a2.7 2.7 0 0 0 0 5.4zM9.3 7.9L20 17.5M9.3 16.1L20 6.5'), weg: strich('M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM5.8 5.8l12.4 12.4'), linien: strich('M7 5h10l4 14H3zM5 12.5h14M12 5v7.5'), speicher: strich('M5 3h11l3.5 3.5V21H5zM9 3v5h6V3M8.5 21v-7h7v7'), gross: strich('M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5'), klein: strich('M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5'), nochmal: strich('M5 12a7 7 0 1 0 2.2-5.1M7.5 3v4.3h4.3'), hand: strich('M12 3v18M12 3c5 2.5 5 10 0 12.5'),
    sieger: voll('M16 5.5v13a.8.8 0 0 1-1.3.6l-8-6.5a.8.8 0 0 1 0-1.2l8-6.5a.8.8 0 0 1 1.3.6z'),
    lauter: strich('M4 9.5h3.5L12 5.5v13l-4.5-4H4zM15.5 9.5v5M13 12h5'),
  };
  const sym = (n, g = 22) => `<svg class="sym" width="${g}" height="${g}" viewBox="0 0 24 24" aria-hidden="true">${SYM[n]}</svg>`;
  const bild = (inhalt, vb = '0 0 1920 1080', extra = '') => `<svg class="videobild" viewBox="${vb || '0 0 1920 1080'}" preserveAspectRatio="xMidYMid slice" ${extra}>${inhalt}</svg>`;
  return { proj, szene, platz, netz, bild, minikarte, marke, zeichen, urteil, urteilzeichen, symbolform, abdruck, aufschlagkarte, schlagkarte, sym, drahtlinien, spieler, ANNA, BEN, AUS, AUFSPRUNG, FARBE, p, spur, bahn, ball };
})();
