// Fotografiert die Entwürfe mit Chromium und prüft sie: abgeschnittener Text, zu kleine Schrift, Kontrast.
// Aufruf: node fotografieren.js a|b|c [nur diese Nummern, z. B. 08,13]
const { chromium } = require('playwright'); const path = require('path'), fs = require('fs');
const NAMEN = { a: 'a_schaltpult.html', b: 'b_flutlicht.html', c: 'c_hochkant.html' };
(async () => {
  const [wer, nur] = process.argv.slice(2);
  const browser = await chromium.launch(); const seite = await browser.newPage({ viewport: { width: 1660, height: 1200 }, deviceScaleFactor: 2 });
  seite.on('pageerror', e => console.log('FEHLER', e.message));
  await seite.goto('file://' + path.join(__dirname, NAMEN[wer])); await seite.evaluate(() => document.fonts.ready);
  const mangel = await seite.evaluate(() => {
    const aus = [];
    const farbe = s => { const m = s.match(/[\d.]+/g).map(Number); return [m[0], m[1], m[2], m[3] === undefined ? 1 : m[3]]; };
    const hell = c => { const f = c.slice(0, 3).map(v => (v /= 255) <= .03928 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4); return .2126 * f[0] + .7152 * f[1] + .0722 * f[2]; };
    const grund = e => { for (let x = e; x; x = x.parentElement) { const c = farbe(getComputedStyle(x).backgroundColor); if (c[3] > .5) return c; if (x.classList.contains('handy')) return c; } return [0, 0, 0, 1]; };
    const deckt = e => { let d = 1; for (let x = e; x; x = x.parentElement) d *= +getComputedStyle(x).opacity; return d; };
    for (const h of document.querySelectorAll('.handy')) {
      const R = h.querySelector('.app').getBoundingClientRect();
      const lauf = document.createTreeWalker(h, NodeFilter.SHOW_TEXT);
      for (let n; (n = lauf.nextNode());) {
        const t = n.textContent.trim(), e = n.parentElement; if (!t || e.closest('svg')) continue;
        const c = getComputedStyle(e), g = parseFloat(c.fontSize), r = document.createRange(); r.selectNodeContents(n); const b = r.getBoundingClientRect(); if (!b.width) continue;
        const wo = `${h.id}: „${t.slice(0, 34)}“`;
        if (g < 12) aus.push(`klein ${g}px ${wo}`);
        const K = (a, d) => (Math.max(a, d) + .05) / (Math.min(a, d) + .05), k = K(hell(farbe(c.color)), hell(grund(e)));
        if (deckt(e) > .9 && k < 5.5) aus.push(`Kontrast ${k.toFixed(1)} ${wo}`);
        if (e.closest('.uhrzeit')) continue;
        for (let x = e; x && x !== h; x = x.parentElement) { const o = getComputedStyle(x), q = x.getBoundingClientRect(); if ((o.overflowX !== 'visible' || x.tagName === 'BUTTON') && o.textOverflow !== 'ellipsis' && (b.right > q.right + 1 || b.left < q.left - 1)) { aus.push(`breit +${Math.round(Math.max(b.right - q.right, q.left - b.left))} ${wo}`); break; } if (x.tagName === 'BUTTON' && (b.bottom > q.bottom + 1 || b.top < q.top - 1)) { aus.push(`hoch ${wo}`); break; } }
        if (b.right > R.right + 1 || b.left < R.left - 1) aus.push(`Rand ${wo}`);
        const y = Math.min(b.bottom, 1e9); if (b.top < R.bottom - 1 && y > R.bottom + 1 && !e.closest('[data-rollt]')) aus.push(`unten angeschnitten ${wo}`);
      }
      for (const b of h.querySelectorAll('button, .wahl, .karte, p')) { const q = b.getBoundingClientRect(); for (let x = b.parentElement; x && x !== h; x = x.parentElement) { const r = x.getBoundingClientRect(); if (getComputedStyle(x).overflowY === 'hidden' && !x.closest('[data-rollt]') && (q.bottom > r.bottom + 1 || q.top < r.top - 1)) { aus.push(`verdeckt ${Math.round(q.bottom - r.bottom)} ${h.id} „${b.textContent.trim().slice(0, 24)}“`); break; } } }
      for (const b of h.querySelectorAll('button')) { const q = b.getBoundingClientRect(); if (q.top < R.bottom && (q.height < 35.5 || q.width < 33)) aus.push(`Tippfläche ${Math.round(q.width)}x${Math.round(q.height)} ${h.id} „${b.textContent.trim().slice(0, 20) || b.getAttribute('aria-label') || 'Symbol'}“`); }
    }
    return aus;
  });
  console.log(mangel.join('\n') || 'keine Mängel gefunden');
  let n = 0;
  for (const h of await seite.$$('.handy')) { const id = await h.getAttribute('id'); if (nur && !nur.split(',').some(x => id.startsWith(`${wer}_${x}`))) continue; let q = 84, d; do { d = await h.screenshot({ type: 'jpeg', quality: q }); q -= 8; } while (d.length > 200e3 && q > 40); fs.writeFileSync(path.join(__dirname, id + '.jpg'), d); n++; }
  console.log(n, 'Bilder'); await browser.close();
})();
