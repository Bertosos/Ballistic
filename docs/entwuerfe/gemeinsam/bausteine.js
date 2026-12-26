// Kleine Helfer, die alle drei Entwürfe benutzen: Rahmen, Texte des Berichts, Bilder für „Wer ist wer?“.
const H = (() => {
  const schirme = [];
  const tasten = hoch => { const a = ['<path d="M7 6v12M12 6v12M17 6v12" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>', '<rect x="5.5" y="5.5" width="13" height="13" rx="3" fill="none" stroke="currentColor" stroke-width="2"/>', '<path d="M15 5l-7 7 7 7" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>']; return `<div class="tasten">${a.map(x => `<svg width="20" height="20" viewBox="0 0 24 24">${x}</svg>`).join('')}</div>`; };
  /** Ein Bildschirm. art: quer, breit (quer ohne Android-Tasten) oder hoch. */
  const schirm = (id, art, inhalt, klasse = '') => schirme.push(`<section class="handy ${art === 'breit' ? 'quer breit' : art} ${klasse}" id="${id}">${art === 'hoch' ? '<div class="uhrzeit"><b>10:24</b><b>84 %</b></div>' : ''}<div class="app">${inhalt}</div><i class="loch"></i>${art === 'breit' ? '' : tasten()}</section>`);
  const zeige = () => { document.body.innerHTML = schirme.join('\n'); };

  /** Bildausschnitt eines Spielers, wie ihn „Wer ist wer?“ zeigt. */
  const kachelbild = (wer, vorn, i) => { const x = vorn ? [-2.5, 1.2, 3, -.6][i % 4] : [2, -1.5, .5, -3][i % 4], y = vorn ? -12.6 : 12.4; const [u, v, t] = Z.proj(x, y); const h = 2.55 * 1560 / t, b = h * .84;
    return Z.bild(Z.platz() + (vorn ? Z.netz() : '') + Z.spieler(x, y, { ...(wer === 'A' ? Z.ANNA : Z.BEN), pose: vorn && i % 2 ? 'schlag' : 'bereit', spiegel: i % 3 === 0 }) + (vorn ? '' : Z.netz()), `${u - b / 2} ${v - h * .765} ${b} ${h}`); };
  /** Zehn Bilder aus dem Video: Punktnummer, vorn?, was die App vermutet oder der Nutzer angetippt hat. */
  const kacheln = [[1, 1], [7, 1], [18, 0], [23, 1], [29, 0], [41, 1], [53, 1], [58, 0], [70, 0], [84, 1]].map(([nr, vorn], i) => { const p = D.punkte[nr - 1], wer = p.vornA === !!vorn ? 'A' : 'B'; return { nr, zeit: D.uhrKurz(p.t), wer, unklar: i === 7, bild: kachelbild(wer, !!vorn, i) }; });

  const j = D.punkte[D.jetzt];
  const berichtkopf = ['1920 × 1080, 50,0 Bilder/s, 3354,1 s lang', 'Ausgewertet in 2236,0 s auf dem KI-Chip, App 0.31.1', '75 Bilder je Sekunde; Netz 14,4 ms je Durchlauf', 'Handy: Wärme: normal (49 %), mäßig (41 %), stark (10 %)', 'Ton: Aufschläge am Schlagton geprüft'];
  const berichtpunkte = D.punkte.map((p, i) => ({ vor: (p.wechsel ? 'Seitenwechsel' : '') || (i === D.fehltVor ? 'Hier fehlt wohl ein Punkt' : ''), nr: p.nr, zeit: D.uhr(p.t), stand: p.standNach === 'Spiel' ? `Spiel ${D.N[p.gewinner]}` : p.standNach, text: `Punkt ${D.N[p.gewinner]}${p.sicher ? '' : ' ?'}, ${p.bestaetigt ? 'von dir angegeben' : D.grund(p)}` }));
  const menue = [['plus', `Fehlenden Punkt ab ${D.uhr(j.t + 5.8)} hinzufügen`], ['aufvor', `Punkt ${j.nr} lief mit dem ${j.erster ? 2 : 1}. Aufschlag`], ['tausch', `Seitenwechsel vor Punkt ${j.nr}`], ['punkte', `Neuer Satz oder Tiebreak ab Punkt ${j.nr}`], ['uhr', 'Stand am Anfang oder Vorsprung'], ['anzeige', 'Bilder neu zuordnen: Wer ist wer?'], ['stift', 'Spielernamen und Linkshänder'], ['weg', 'Alle meine Angaben verwerfen']];
  const tests = ['A: Analyse-Stream 60 fps, Auto-Belichtung', 'A2: Analyse 60 fps, 1/1000 s, ohne Aufnahme', 'B: Analyse + Aufnahme 60 fps, 1/1000 s', 'C: High-Speed 120 fps, Auto-Belichtung', 'D: High-Speed 120 fps, Belichtung −2 EV', 'E: High-Speed maximale fps (z. B. 240)'];
  const protokoll = ['Ballistic Kamera-Test v0.31.1. Tipp: draußen bei Tageslicht testen, Handy auf dem Stativ.', '', '✓ Ballmodell geladen.', '', 'C: High-Speed 120 fps, Auto-Belichtung', '  High-Speed 1920x1080 @ [120,120]', '  Kamera (Sensor): 119,9 Bilder/s, 0 Aussetzer', '  Encoder (Video): 119,9 Bilder/s', '  Temperatur danach: normal'];
  const videos = [{ name: D.video, stand: 'Anna – Ben  6:3 2:3', zahl: `${D.punkte.length} Punkte, ${D.offen} unsicher`, dauer: D.uhrKurz(D.dauer), art: 'ballwechsel' }, { name: 'Halle Donnerstag.mp4', stand: 'Mara – Jonas  4:6 3:1', zahl: '71 Punkte ✓', dauer: '41:07', art: 'drin' }, { name: 'Vereinsabend Teil 1.mp4', stand: 'ohne Namen  2:1', zahl: '24 Punkte, 5 unsicher', dauer: '15:30', art: 'ballwechsel' }];
  const filter = { gewaehlt: D.punkte.filter(p => p.breakball), name: 'Breakball' };
  const export_ = { dauer: '14:26', mitAnimation: '14:40', teile: 86, von: D.uhrKurz(D.dauer) };
  return { schirm, zeige, kacheln, berichtkopf, berichtpunkte, menue, tests, protokoll, videos, filter, j, export_ };
})();
