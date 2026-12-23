"""Schläge und Aufsprünge robust aus einer Ballspur bestimmen – auch bei 30 fps und mit Lücken.

Aufruf: rally_events.py <ordner> <fps> [--track wasb.npy] [--cuts 234,430] [--range lo,hi] [--out events_neu.json]
<ordner> enthält camera.json (oder calib.json) und die Ballspur (N x ≥2, NaN = kein Ball).
Bewerten gegen Markierungen: eval_events.py pruefdaten/<datei>.json <ordner>/events_neu.json

Ablauf
1. Spur säubern: Punkte zu glatten Teilspuren verknüpfen (Toleranz wächst mit dem Tempo); Fremdbälle
   (Nachbarplatz), stehende Objekte und Einzelpunkte fallen weg.
2. Kandidaten: Knicke in m/s statt Pixeln (ferne Ereignisse zählen so viel wie nahe) + Lücken in der Spur.
3. Anker = bestätigte Aufsprünge: Anflug- und Absprung-Fit (Schwerkraft, Luftwiderstand, Spin) durch den
   Bodenpunkt passen, Ball kommt von oben, springt hoch, behält die Richtung. Fit-Fenster ≤ 10 Bilder, an starken
   Knicken abgeschnitten; Schwelle wächst mit dem Bildtempo.
4. Reihenfolge als Regel: Schlag hinten -> Aufsprung vorn -> Schlag vorn -> Aufsprung hinten -> ... Fehlendes
   zwischen zwei Ankern kommt aus Kandidaten der richtigen Seite, sonst zeitlich geschätzt (`estimated`).
   Aufschlag = Tempo-Sprung kurz vor dem ersten Aufsprung; Schlag vorn = tiefster Bildpunkt bzw. Lücke danach.
5. Kennzahlen je Schlag mit Fehlerband (Wiederholungs-Fits mit verrauschten Bildpunkten, Zeit-Unsicherheit von
   Schlag und Aufsprung) und Stufe: gemessen / geschätzt / unsicher / unbekannt.
Ausgabe: events_neu.json (Format wie events.json von pipeline.py, plus sigma/stufe/estimated)."""
import argparse, json, os, sys
import numpy as np

_h = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(_h, '..', '..')); sys.path.insert(0, _h)
from ballistic.camera import Camera
from ballistic.io import Calibration
from ballistic.court import BALL_RADIUS
from ballistic.trajectory import fit_anchored, kink_scores, subframe_kink, shot_metrics
from ballistic.court import HALF_LENGTH


# ------------------------------------------------------------------ 1. Spur säubern
def tracklets(uv, fps, cuts=()):
    """Detektionen zu glatten Teilspuren verknüpfen (konstante Geschwindigkeit, Toleranz wächst mit Tempo)."""
    k = max(1.0, 50.0 / fps)
    open_, done = [], []
    cutset = set(cuts)
    for i in range(len(uv)):
        if i in cutset:
            done += open_; open_ = []
        if np.isnan(uv[i, 0]):
            continue
        p = uv[i, :2]; best = None
        for tr in open_:
            j, q = tr[-1]
            if i - j > 4: continue
            if len(tr) >= 2:
                j0, q0 = tr[-2]; v = (q - q0) / (j - j0); pred = q + v * (i - j); tol = (10 + 0.6 * np.linalg.norm(v)) * k
            else:
                pred = q; tol = 60 * k
            d = np.linalg.norm(p - pred)
            if d < tol and (best is None or d < best[0]): best = (d, tr)
        if best: best[1].append((i, p))
        else: open_.append([(i, p)])
        still = []
        for tr in open_:
            (done if i - tr[-1][0] > 4 else still).append(tr)
        open_ = still
    done += open_
    out = []
    for tr in done:
        if len(tr) < 4: continue
        P = np.array([q for _, q in tr]); steps = np.linalg.norm(np.diff(P, axis=0), axis=1)
        if np.median(steps) < 1.5: continue  # steht (liegender Ball, Fleck)
        out.append(tr)
    # Überlappungen: längere Teilspur gewinnt
    out.sort(key=len, reverse=True); used = set(); clean = np.full((len(uv), 2), np.nan)
    for tr in out:
        fr = [i for i, _ in tr]
        if sum(f in used for f in fr) > 0.3 * len(fr): continue
        for i, q in tr:
            if i not in used: clean[i] = q; used.add(i)
    return clean


# ------------------------------------------------------------------ Hilfen
def noise_px(speed):
    """Erwartete Lage-Streuung eines Ballpunkts [px] (WASB + Bewegungsunschärfe)."""
    return 1.5 + 0.06 * speed


# ------------------------------------------------------------------ 2./3. Kandidaten prüfen
def bounce_test(cam, t, uv, i, lo, hi):
    """Aufsprung bei Bild i? Fit-Fenster nur [lo, hi] (Nachbar-Kandidaten). Gibt dict oder None."""
    sk = subframe_kink(t, uv, i, w=3)
    if sk is None: return None
    tb, pb_uv = sk
    p = cam.backproject_to_height([pb_uv], BALL_RADIUS)[0]; pb = np.array([p[0], p[1], BALL_RADIUS])
    if abs(pb[0]) > 9 or abs(pb[1]) > HALF_LENGTH + 6: return None
    sel_in = (np.arange(len(t)) >= lo) & (t < tb); sel_out = (np.arange(len(t)) <= hi) & (t > tb)
    if np.sum(~np.isnan(uv[sel_in, 0])) < 3 or np.sum(~np.isnan(uv[sel_out, 0])) < 3: return None
    fin = fit_anchored(cam, t[sel_in][-12:], uv[sel_in][-12:], tb, pb)
    fout = fit_anchored(cam, t[sel_out][:12], uv[sel_out][:12], tb, pb)
    if fin is None or fout is None: return None
    sp = np.nanmedian(np.linalg.norm(np.diff(uv[max(lo, i - 4):min(hi, i + 4) + 1], axis=0), axis=1))
    lim = 1.6 * noise_px(sp)
    ok = (fin.rms_px <= lim and fout.rms_px <= lim and fin.v_anchor[2] < 0 and fout.v_anchor[2] > 0
          and np.sign(fin.v_anchor[1]) == np.sign(fout.v_anchor[1]) and np.linalg.norm(fin.v_anchor) < 55)
    return dict(ok=bool(ok), t=tb, pos=pb, fin=fin, fout=fout, rms=max(fin.rms_px, fout.rms_px), lim=lim)


def side_of(y): return 'near' if y < 0 else 'far'


def px_per_m(cam, uv, z=1.0):
    """Bildmaßstab [px/m] an einer Bildstelle (Ball in Höhe z angenommen)."""
    p = np.r_[np.clip(cam.backproject_to_height([uv], z)[0][:2], [-8, -14], [8, 14]), z]  # Lobs: auf den Platz begrenzen
    q = cam.project(np.array([p, p + [1, 0, 0], p + [0, 1, 0]]))
    return max(1.0, 0.5 * (np.linalg.norm(q[1] - q[0]) + np.linalg.norm(q[2] - q[0])))


def hit_side(cam, uv, z=1.0):
    """Seite eines Ereignisses aus der Bildlage (Ball in Höhe z angenommen: Schlag ~1 m, Aufsprung am Boden)."""
    p = cam.backproject_to_height([uv], z)[0]
    return side_of(p[1])


# Ballwechsel als Kreis: Schlag hinten -> Aufsprung vorn -> Schlag vorn -> Aufsprung hinten -> ...
PHASE = {('hit', 'far'): 0, ('bounce', 'near'): 1, ('hit', 'near'): 2, ('bounce', 'far'): 3}
KIND_OF = {0: ('hit', 'far'), 1: ('bounce', 'near'), 2: ('hit', 'near'), 3: ('bounce', 'far')}


def analyze_anchor(cam, uv_raw, fps, cuts=(), rng=None):
    """Alter Weg (bis 22.12.2026): Anker suchen, Fehlendes auffüllen. Nur noch zum Vergleich (--methode anker)."""
    n = len(uv_raw); t = np.arange(n) / fps
    uv = tracklets(uv_raw, fps, cuts)
    if rng: uv[:rng[0]] = np.nan; uv[rng[1]:] = np.nan
    valid = np.flatnonzero(~np.isnan(uv[:, 0]))
    if not len(valid): return [], uv
    # Knick in Metern (statt Pixeln): ferne Ereignisse zählen so viel wie nahe
    ks_px = kink_scores(t, uv, w=3)
    ks = np.array([ks_px[i] / px_per_m(cam, uv[i]) * fps if ks_px[i] > 0 else 0.0 for i in range(n)])  # ~ m/s
    strong = [i for i in range(1, n - 1) if ks_px[i] >= 8 and ks_px[i] >= ks_px[i - 1] and ks_px[i] >= ks_px[i + 1]]
    cand = [i for i in range(1, n - 1) if ks[i] >= 2.0 and ks[i] >= ks[i - 1] and ks[i] >= ks[i + 1]] + strong
    keep = []
    for i in sorted(cand, key=lambda i: -ks[i]):
        if all(abs(i - k) > 3 for k in keep): keep.append(i)
    cand = sorted(keep)
    # Punkte: Lücken > 1,5 s oder Schnitt trennen
    pts = []; s0 = valid[0]
    for a, b in zip(valid[:-1], valid[1:]):
        if b - a > 1.5 * fps or any(a < c <= b for c in cuts): pts.append((s0, a)); s0 = b
    pts.append((s0, valid[-1]))
    events = []
    for lo, hi in pts:
        cs = [c for c in cand if lo < c < hi]
        # Rand eines sichtbaren Stücks (Ball kurz verdeckt, z. B. am Schläger) ebenfalls als Kandidat
        vv = valid[(valid >= lo) & (valid <= hi)]
        for a, b in zip(vv[:-1], vv[1:]):
            if b - a > 1 and all(abs(a - c) > 3 for c in cs): cs.append(int(a))
        cs = sorted(cs)
        info = {}
        for c in cs:
            # Fit-Fenster: bis 10 Bilder, an starken Knicken (Schläge nahe der Kamera) abgeschnitten
            prev = max([x for x in strong if x < c - 1] + [c - 10, lo]); nxt = min([x for x in strong if x > c + 1] + [c + 10, hi])
            b = None
            for g in (c, c - 1, c + 1):
                bb = bounce_test(cam, t, uv, g, prev, nxt)
                if bb is not None and (b is None or (bb['ok'] and not b['ok']) or (bb['ok'] == b['ok'] and bb['rms'] < b['rms'])): b = bb
            ok = not np.isnan(uv[c, 0])
            info[c] = dict(frame=c, ks=ks[c], bounce=b, side_img=hit_side(cam, uv[c]) if ok else None,
                           side_gnd=hit_side(cam, uv[c], BALL_RADIUS) if ok else None)
            if b and b['ok']:  # nur bestätigte Aufsprünge sind Anker; Schläge folgen aus der Reihenfolge
                info[c]['anchor'] = ('bounce', side_of(b['pos'][1]))
        events += decode_point(cam, t, uv, fps, lo, hi, info)
    return sorted(events, key=lambda e: e['t']), uv


def _mk(cam, t, uv, fps, c, kind, side, info, estimated=False, t_est=None):
    if t_est is not None:  # geschätzt ohne Kandidat
        f = int(round(t_est * fps))
        j = np.flatnonzero(~np.isnan(uv[:, 0])); j = j[np.argmin(abs(j - f))]
        z = BALL_RADIUS if kind == 'bounce' else 1.0
        p = np.r_[cam.backproject_to_height([uv[j]], z)[0][:2], z]
        return dict(kind=kind, side=side, t=float(t_est), frame=f, pos=p, estimated=True)
    inf = info.get(c, {}); b = inf.get('bounce')
    if kind == 'bounce' and b is not None:
        return dict(kind=kind, side=side, t=b['t'], frame=int(round(b['t'] * fps)), pos=b['pos'], fin=b['fin'], fout=b['fout'],
                    kmh=float(np.linalg.norm(b['fin'].v_anchor) * 3.6), estimated=estimated or not b['ok'])
    z = BALL_RADIUS if kind == 'bounce' else 1.0
    p = np.r_[cam.backproject_to_height([uv[c]], z)[0][:2], z]
    return dict(kind=kind, side=side, t=float(t[c]), frame=int(c), pos=p, estimated=estimated)


def bounce_plaus(inf):
    """Wie gut passt ein (nicht bestätigter) Kandidat zu einem Aufsprung? Struktur zuerst, dann Fit-Güte."""
    b = inf.get('bounce')
    if b is None: return -1e3 + inf['ks'] * 0.01
    s = 0.0
    s += 2 if b['fin'].v_anchor[2] < 0 else 0
    s += 2 if b['fout'].v_anchor[2] > 0 else 0
    s += 2 if np.sign(b['fin'].v_anchor[1]) == np.sign(b['fout'].v_anchor[1]) else 0
    return s - b['rms'] / b['lim']


def snap_to_gap(uv, c, r=3):
    """Schlag: Ball ist am Schläger oft kurz verdeckt -> Lücke in der Nähe ist die bessere Schlagzeit."""
    miss = [i for i in range(c - r, c + r + 1) if 0 <= i < len(uv) and np.isnan(uv[i, 0])]
    if not miss: return c
    # zusammenhängende Lücke, die c am nächsten liegt, und deren Mitte
    runs, cur = [], [miss[0]]
    for i in miss[1:]:
        if i == cur[-1] + 1: cur.append(i)
        else: runs.append(cur); cur = [i]
    runs.append(cur)
    run = min(runs, key=lambda r_: min(abs(i - c) for i in r_))
    return int(round((run[0] + run[-1]) / 2))


def serve_frame(cam, uv, lo, c0, fps, side):
    """Aufschlag-Treffpunkt im sichtbaren Bogen vor dem ersten Aufsprung: Stelle des größten Tempo-Sprungs
    (Hochwurf langsam -> Aufschlag schnell); ist der Hochwurf nicht zu sehen, der erste sichtbare Punkt."""
    j = np.flatnonzero(~np.isnan(uv[lo:c0, 0])) + lo
    if not len(j): return None
    j = j[(j >= c0 - int(0.9 * fps)) & (j <= c0 - int(0.25 * fps))]  # Aufschlag fliegt ~0,3–0,9 s bis zum Aufsprung
    j = np.array([i for i in j if hit_side(cam, uv[i]) == side], int)  # Treffpunkt liegt auf der Seite des Aufschlägers
    if not len(j): return None
    if len(j) < 3: return int(j[0]) if len(j) else None
    sp = np.full(c0 - j[0] + 1, np.nan)
    for a, b in zip(j[:-1], j[1:]):
        sp[a - j[0]] = np.linalg.norm(uv[b] - uv[a]) / (b - a)
    best, f_best = 0.0, int(j[0])
    for i in range(len(sp)):
        aft = np.nanmean(sp[i:i + 3]) if np.any(~np.isnan(sp[i:i + 3])) else np.nan
        bef = np.nanmean(sp[max(0, i - 3):i]) if i > 0 and np.any(~np.isnan(sp[max(0, i - 3):i])) else 0.0
        r = aft / (bef + 2.0) if np.isfinite(aft) else 0
        if r > best: best, f_best = r, int(j[0]) + i
    # Tempo-Sprung direkt nach einer Lücke: Treffpunkt liegt in der Lücke (Ball am Schläger verdeckt/verwischt)
    k = f_best - 1
    if k >= 0 and np.isnan(uv[k, 0]):
        g0 = k
        while g0 - 1 >= 0 and np.isnan(uv[g0 - 1, 0]) and f_best - g0 < 8: g0 -= 1
        f_best = int(round((g0 + k) / 2))
    return f_best


def near_hit_frame(uv, t, t_from, t_to, fallback):
    """Schlag vorn: Ball ist dort der Kamera am nächsten = am tiefsten im Bild. Verschwindet er danach (am
    Schläger verdeckt), liegt der Schlag in dieser Lücke."""
    win = [i for i in range(len(uv)) if t_from <= t[i] <= t_to and not np.isnan(uv[i, 0])]
    if not win: return fallback
    c = max(win, key=lambda i: uv[i, 1])
    if c + 1 < len(uv) and np.isnan(uv[c + 1, 0]):
        g = c + 1
        while g + 1 < len(uv) and np.isnan(uv[g + 1, 0]) and g - c < 6: g += 1
        c = int(round((c + 1 + g) / 2))
    return c


def _continue_cycle(cam, t, uv, fps, info, used, ev, c_last, p_last, hi, max_steps=1):
    """Nach dem letzten Anker den Kreis weiterführen, solange der Ball sichtbar ist und ein passender Kandidat
    im üblichen Zeitfenster liegt (Schlag 0,25–1,0 s nach Aufsprung, Aufsprung 0,35–1,8 s nach Schlag)."""
    c_prev, p = c_last, p_last
    for _ in range(max_steps):
        p = (p + 1) % 4; kind, side = KIND_OF[p]
        lo_t, hi_t = (0.25, 1.0) if kind == 'hit' else (0.35, 1.8)
        t0, t1 = t[c_prev] + lo_t, min(t[c_prev] + hi_t, t[hi])
        if t1 <= t0: return
        if kind == 'hit' and side == 'near':
            c = near_hit_frame(uv, t, t0, t1, None)
        else:
            cands = [c for c in info if t0 <= t[c] <= t1 and c not in used]
            if kind == 'hit':
                cands = [c for c in cands if info[c]['side_img'] == side]
                c = snap_to_gap(uv, max(cands, key=lambda c: info[c]['ks'])) if cands else None
            else:
                cands = [c for c in cands if (side_of(info[c]['bounce']['pos'][1]) if info[c]['bounce'] is not None
                                              else info[c]['side_gnd']) == side]
                c = max(cands, key=lambda c: bounce_plaus(info[c])) if cands else None
        if c is None: return
        used.add(c); ev.append(_mk(cam, t, uv, fps, c, kind, side, info)); c_prev = c


def decode_point(cam, t, uv, fps, lo, hi, info):
    """Anker (sichere Aufsprünge/Schläge) in den Kreis H(fern)-B(nah)-H(nah)-B(fern) einordnen und Fehlendes
    dazwischen aus den Kandidaten (größter Knick, richtige Seite) auffüllen, sonst zeitlich schätzen."""
    anchors = [(c, info[c]['anchor']) for c in sorted(info) if 'anchor' in info[c]]
    # widersprüchliche Nachbarn (gleiche Phase direkt hintereinander, < 0,3 s): den mit größerem Knick behalten
    clean = []
    for c, a in anchors:
        if clean and clean[-1][1] == a and t[c] - t[clean[-1][0]] < 0.6:
            # zweiter "Aufsprung" kurz danach ist meist der Schlag derselben Seite (tief am Boden) -> weglassen,
            # die Lückenfüllung setzt den Schlag dann an die richtige Stelle
            continue
        clean.append((c, a))
    anchors = clean
    if not anchors: return []
    ev = []
    used = set()

    def fill(c1, p1, c2, p2):
        """Zwischen Anker c1 (Phase p1) und c2 (Phase p2) fehlende Phasen auffüllen."""
        miss = (p2 - p1 - 1) % 4
        t1, t2 = t[c1], t[c2]
        if miss == 0: return
        if miss == 3 and t2 - t1 < 1.2: return  # eher Fehlanker als ein ganzer verpasster Kreis
        lo_c = c1
        for m in range(1, miss + 1):
            kind, side = KIND_OF[(p1 + m) % 4]
            frac = m / (miss + 1)
            # Mindestabstand zum vorigen Ereignis: Aufsprung -> Schlag >= 0,25 s, Schlag -> Aufsprung >= 0,35 s
            t_min = t[lo_c] + (0.25 if kind == 'hit' else 0.35)
            cands = [c for c in info if lo_c < c < c2 and c not in used and 'anchor' not in info[c] and t[c] >= t_min]
            if kind == 'hit':
                cands = [c for c in cands if info[c]['side_img'] == side]
            else:
                cands = [c for c in cands if (side_of(info[c]['bounce']['pos'][1]) if info[c]['bounce'] is not None
                                              else info[c]['side_gnd']) == side]
            # Kandidat muss zeitlich zur Reihenfolge passen (vor dem nächsten fehlenden Ereignis Platz lassen)
            t_lim = t1 + (t2 - t1) * (m + 0.5) / (miss + 1)
            cands = [c for c in cands if t[c] <= t_lim]
            if cands:
                c = max(cands, key=lambda c: info[c]['ks'] if kind == 'hit' else bounce_plaus(info[c]))
                if kind == 'hit' and side == 'near':
                    c = near_hit_frame(uv, t, t_min, t_lim, c)
                used.add(c); lo_c = c
                if kind == 'hit': c = snap_to_gap(uv, c)
                ev.append(_mk(cam, t, uv, fps, c, kind, side, info, estimated=False))
            else:
                ev.append(_mk(cam, t, uv, fps, None, kind, side, info, t_est=t1 + frac * (t2 - t1)))

    for (c1, a1), (c2, a2) in zip(anchors[:-1], anchors[1:]):
        fill(c1, PHASE[a1], c2, PHASE[a2])
    for c, a in anchors:
        used.add(c); ev.append(_mk(cam, t, uv, fps, c, a[0], a[1], info))
    # Punktanfang: erster Anker ist Aufsprung -> Schlag davor (Aufschlag) am Beginn des sichtbaren Bogens
    c0, a0 = anchors[0]
    if a0[0] == 'bounce':
        side = 'far' if a0[1] == 'near' else 'near'
        f_srv = serve_frame(cam, uv, lo, c0, fps, side)
        if f_srv is not None: ev.append(_mk(cam, t, uv, fps, f_srv, 'hit', side, info))
    # Punktende: nach letztem Aufsprung noch Ball sichtbar mit Knick derselben Seite -> Schlag
    cz, az = anchors[-1]
    if az[0] == 'bounce':
        _continue_cycle(cam, t, uv, fps, info, used, ev, cz, PHASE[az], hi)

    for e in ev:
        e.setdefault('side', side_of(e['pos'][1]))
    return ev


# ------------------------------------------------------------------ Neuer Weg: globale Suche (rally_search.py)
def analyze(cam, uv_raw, fps, cuts=(), rng=None):
    """Ereignisse über die beste Gesamterklärung jedes Ballwechsels bestimmen (rally_search.py)."""
    import rally_search
    uv = tracklets(uv_raw, fps, cuts)
    if rng: uv[:rng[0]] = np.nan; uv[rng[1]:] = np.nan
    valid = np.flatnonzero(~np.isnan(uv[:, 0]))
    if not len(valid): return [], uv
    parts = []; s0 = valid[0]
    for a, b in zip(valid[:-1], valid[1:]):
        if b - a > 2.2 * fps or any(a < c <= b for c in cuts): parts.append((s0, a)); s0 = b
    parts.append((s0, valid[-1]))
    step = np.full(len(uv), np.nan)
    for a, b in zip(valid[:-1], valid[1:]):
        v = np.linalg.norm(uv[b] - uv[a]) / (b - a); step[a] = np.nanmax([step[a], v]); step[b] = v
    sig = noise_px(np.nan_to_num(step, nan=10.0) * fps / 30.0)  # Bewegungsunschärfe hängt am Tempo je Sekunde
    events = []
    for lo, hi in parts:
        if hi - lo < 0.4 * fps: continue
        events += rally_search.find_events(cam, uv, sig, fps, px_per_m, int(lo), int(hi))
    return sorted(events, key=lambda e: e['t']), uv


# ------------------------------------------------------------------ 5. Kennzahlen mit Fehlerband
def metrics_with_sigma(cam, ev, uv, t, n_rep=12, seed=0):
    """Je Schlag: ganzen Bogen vom Schlag bis zum nächsten Aufsprung fitten (Anker = Aufsprungpunkt), daraus
    Kennzahlen. Fehlerband: Wiederholungs-Fits mit verrauschten Bildpunkten + Schlagzeit ±1 Bild.
    Stufe: gemessen (Ø-Tempo ±≤6 km/h, Ereignisse beobachtet) / geschätzt (±≤15 km/h oder Ereignis geschätzt) /
    unsicher (mehr) / unbekannt (kein Aufsprung danach oder zu wenig Bildpunkte)."""
    rng = np.random.default_rng(seed); dt = float(np.median(np.diff(t)))
    for k, e in enumerate(ev):
        if e['kind'] != 'hit': continue
        nb = next((b for b in ev[k + 1:] if b['kind'] == 'bounce'), None)
        nh = next((h for h in ev[k + 1:] if h['kind'] == 'hit'), None)
        if nb is None or (nh is not None and nh['t'] < nb['t']):
            e['stufe'] = 'unbekannt'; continue
        sel = (t > e['t'] + 0.5 * dt) & (t < nb['t']) & ~np.isnan(uv[:, 0])
        if sel.sum() < 4:
            e['stufe'] = 'unbekannt'; continue
        tb, pb = nb['t'], np.asarray(nb['pos'], float)
        f = fit_anchored(cam, t[sel], uv[sel], tb, pb, init=nb.get('fin'))
        if f is None:
            e['stufe'] = 'unbekannt'; continue
        m = shot_metrics(f, e['t'], tb)
        e['pos'] = f.state_at([e['t']])[0][0]  # Treffpunkt aus dem Bogen (auch wenn der Ball dort verdeckt war)
        reps = []
        sig_px = max(f.rms_px, 1.0)
        # Zeit-Unsicherheit: Schlag ±1 Bild; Aufsprung ±1 Bild (beobachtet, vorn) bzw. ±3 Bilder (geschätzt oder hinten)
        jb = 3 if (nb.get('estimated') or nb.get('side') == 'far') else 1
        for r in range(n_rep):
            uvn = uv[sel] + rng.normal(0, sig_px, uv[sel].shape)
            g = fit_anchored(cam, t[sel], uvn, tb, pb, init=f)
            if g is None: continue
            th = e['t'] + (r % 3 - 1) * dt
            mm = shot_metrics(g, th, tb); reps.append((mm.launch_kmh, mm.mean_kmh, mm.hit_height_m))
        # robustes Fehlerband: halbe Breite des mittleren 68-%-Bereichs (einzelne entgleiste Fits zählen nicht)
        sig = (np.diff(np.percentile(np.array(reps), [16, 84], axis=0), axis=0)[0] / 2) if len(reps) >= 6 else np.array([np.nan] * 3)
        # Aufsprungzeit-Unsicherheit (gleichverteilt ±jb Bilder) wirkt relativ auf das Tempo: σ_T / Flugzeit
        rel_T = (jb * dt / np.sqrt(3)) / max(m.flight_time_s, dt)
        sig[0] = np.hypot(sig[0], m.launch_kmh * rel_T); sig[1] = np.hypot(sig[1], m.mean_kmh * rel_T)
        e['m'] = dict(launch=m.launch_kmh, mean=m.mean_kmh, landing=m.landing_kmh, height=m.hit_height_m,
                      behind=m.behind_baseline_m, net=m.net_clearance_m, spin=m.spin_label, flight=m.flight_time_s,
                      dist=m.distance_m, apex=m.apex_height_m, fit_rms_px=f.rms_px, n_obs=int(sel.sum()),
                      sigma_launch=float(sig[0]), sigma_mean=float(sig[1]), sigma_height=float(sig[2]))
        s_ = sig[1] if np.isfinite(sig[1]) else 99
        est = e.get('estimated') or nb.get('estimated')
        y_hit = float(e['pos'][1]); want = -1 if e.get('side') == 'near' else 1
        plaus = (0.2 <= m.hit_height_m <= 3.5 and 20 <= m.launch_kmh <= 230
                 and 5.0 <= y_hit * want <= 20.0)  # Treffpunkt im eigenen Feld, nicht am Netz, nicht weit hinter der Bande
        e['stufe'] = ('unsicher' if s_ > 15 or not plaus else ('geschätzt' if est or s_ > 6 else 'gemessen'))
        e['kmh'] = m.launch_kmh
    for e in ev:  # Schläge ohne Bogen: Position aus Nachbarpunkten (Ball am Schläger oft verdeckt)
        if e['kind'] == 'hit' and not np.all(np.isfinite(e['pos'])):
            f = e['frame']; j = np.flatnonzero(~np.isnan(uv[:, 0])); j = j[np.argsort(abs(j - f))][:2]
            if len(j): e['pos'] = np.r_[cam.backproject_to_height([uv[j].mean(axis=0)], 1.0)[0][:2], 1.0]
    return ev


def load_dir(D, track=''):
    """Kamera (camera.json, sonst calib.json) und Ballspur (wasb.npy, sonst tn.npy) aus einem Auswertungsordner."""
    if os.path.exists(os.path.join(D, 'camera.json')):
        c = json.load(open(os.path.join(D, 'camera.json')))
        cam = Camera(np.array(c['K']), np.array(c['R']), np.array(c['t']), c['width'], c['height'])
    else: cam = Calibration.load(os.path.join(D, 'calib.json')).camera
    trk = track or ('wasb.npy' if os.path.exists(os.path.join(D, 'wasb.npy')) else 'tn.npy')
    return cam, np.load(trk if os.path.isabs(trk) else os.path.join(D, trk))[:, :2]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('dir'); ap.add_argument('fps', type=float); ap.add_argument('--track', default='')
    ap.add_argument('--methode', default='suche', choices=['suche', 'anker'], help='anker = alter Weg zum Vergleich')
    ap.add_argument('--cuts', default=''); ap.add_argument('--range', default=''); ap.add_argument('--out', default='events_neu.json')
    a = ap.parse_args()
    D = a.dir; cam, uv = load_dir(D, a.track)
    cuts = [int(c) for c in a.cuts.split(',') if c]
    rng = tuple(int(v) for v in a.range.split(',')) if a.range else None
    ev, uvc = (analyze if a.methode == 'suche' else analyze_anchor)(cam, uv, a.fps, cuts, rng)
    ev = metrics_with_sigma(cam, ev, uvc, np.arange(len(uvc)) / a.fps)
    np.save(os.path.join(D, 'uv_clean.npy'), uvc)
    out = []
    for e in ev:
        d = dict(kind=e['kind'], frame=e['frame'], t=e['t'], pos=np.asarray(e['pos']).tolist(), side=e.get('side'),
                 estimated=bool(e.get('estimated')), stufe=e.get('stufe'))
        if 'kmh' in e: d['kmh'] = e['kmh']
        if 'm' in e: d['m'] = e['m']
        out.append(d)
    json.dump(out, open(os.path.join(D, a.out), 'w', encoding='utf-8'), indent=1, default=float)
    for d in out:
        x, y, z = d['pos']
        s = f"{d['t']:6.2f}s  Bild {d['frame']:5d}  {'Aufsprung' if d['kind'] == 'bounce' else 'Schlag   '} {d['side']:4s}" \
            f"  ({x:+.1f}, {y:+.1f}, {z:.1f}) m" + ('  [geschätzt]' if d['estimated'] else '')
        if 'm' in d:
            m = d['m']; sl = m['sigma_launch']
            sm = m['sigma_mean']
            s += (f"  Abflug {m['launch']:.0f}" + (f" ±{sl:.0f}" if np.isfinite(sl) else '') + f" km/h, Ø {m['mean']:.0f}"
                  + (f" ±{sm:.0f}" if np.isfinite(sm) else '') + f" km/h, Treffpunkt {m['height']:.1f} m  [{d['stufe']}]")
        elif d['kind'] == 'hit':
            s += f"  [{d['stufe'] or 'unbekannt'}]"
        print(s)
    print(len(out), 'Ereignisse ->', os.path.join(D, a.out))


if __name__ == '__main__':
    main()
