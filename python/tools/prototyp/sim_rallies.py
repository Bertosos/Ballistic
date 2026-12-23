"""Simulierter Testsatz im Stil des Sand-Videos: Ballwechsel mit bekannter Wahrheit, Kamera und Fehlern der Ballspur.

Aufruf: sim_rallies.py [--n 24] [--seed 0] [--cam sand|hart] [--methode suche|anker]
Rechnet rally_events.py auf allen Ballwechseln und meldet Präzision/Trefferquote/F1 je Klasse.

Vorbild sind die Markierungen in pruefdaten/ (Zeitabstände Aufschlag→Aufsprung 0,4–0,7 s, Aufsprung→Schlag
0,4–0,9 s vorn / 0,35–0,65 s hinten, Lobs 1,4–1,9 s) und die beschriebenen Fehler von WASB auf 1080p30:
- Ball hinten oft 5–40 Bilder am Stück nicht erkannt, am Schläger verdeckt, einzelne Ausreißer,
- Hochwurf/Auftippen vor dem Aufschlag, Bälle zuspielen nach dem Punkt, Ball auf dem Nachbarplatz.

ACHTUNG: Simulierte Werte sagen nur, ob eine Änderung einen bekannten Fehler behebt. Sie ersetzen keine Messung an
echten, markierten Videos (eval_events.py)."""
import argparse, os, sys
import numpy as np

_h = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(_h, '..', '..')); sys.path.insert(0, _h)
from ballistic.camera import Camera
from ballistic.court import BALL_RADIUS
from ballistic.physics import simulate, solve_shot

CAMS = {  # Lage aus der Kalibrierung der Videos (Höhe / Abstand hinter der Grundlinie)
    'sand': dict(position=(0.0, -11.885 - 7.0, 3.5), target=(0.0, 0.0, 0.0), hfov_deg=68),
    'hart': dict(position=(0.1, -11.885 - 5.25, 1.85), target=(0.1, 0.0, 0.9), hfov_deg=88),
}


def make_point(rng, fps, serve_far=True, max_shots=7):
    """Ein Punkt: Hochwurf, Aufschlag, Ballwechsel, toter Ball. Gibt (Positionen je Bild mit NaN, Ereignisse)."""
    T, X, ev = [], [], []
    s = 1.0 if serve_far else -1.0
    x0 = rng.uniform(0.3, 1.2) * rng.choice([-1, 1])
    hit = np.array([x0, s * 11.8, rng.uniform(2.3, 2.8)])
    # Hochwurf (0,7–1,0 s vor dem Treffpunkt): aus der Hand senkrecht hoch
    tt = np.arange(-rng.uniform(0.7, 1.0), 0, 0.002)
    apex = hit[2] + rng.uniform(0.1, 0.5); t_ap = -np.sqrt(2 * (apex - hit[2]) / 9.81)
    z = apex - 0.5 * 9.81 * (tt - t_ap) ** 2
    ok = z > 1.3
    T.append(tt[ok]); X.append(np.c_[np.full(ok.sum(), hit[0]), np.full(ok.sum(), hit[1]), z[ok]])
    t0 = 0.0; p = hit; n = int(rng.integers(1, max_shots + 1))
    for k in range(n):
        side_hit = np.sign(p[1]); lob = k > 0 and rng.random() < 0.22
        # Flugzeiten wie in den Markierungen: Aufschlag 0,40-0,67 s, Grundschläge 0,64-1,5 s, Lobs 1,4-1,9 s
        if k == 0:
            target = (-np.sign(p[0]) * rng.uniform(0.6, 3.8), -side_hit * rng.uniform(3.8, 6.2)); T_f = rng.uniform(0.45, 0.67); spin = rng.uniform(0, .15)
        elif lob:
            target = (rng.uniform(-3.5, 3.5), -side_hit * rng.uniform(6.5, 11.3)); T_f = rng.uniform(1.4, 1.87); spin = rng.uniform(-.1, .1)
        else:
            target = (rng.uniform(-3.8, 3.8), -side_hit * rng.uniform(5.0, 11.3)); T_f = rng.uniform(0.75, 1.35); spin = rng.uniform(-.1, .25)
        v0 = solve_shot(p, target, T_f, spin).v0
        tr = simulate(p, v0, duration=T_f + 2.3, fps=250, spin_cl=spin, max_bounces=3)
        if not tr.bounce_times: break
        tb = tr.bounce_times[0]
        ev.append((t0, 'hit', 'far' if side_hit > 0 else 'near')); ev.append((t0 + tb, 'bounce', 'far' if side_hit < 0 else 'near'))
        last = k == n - 1
        # nächster Treffpunkt: 0,35–0,9 s nach dem Aufsprung, höchstens beim zweiten Aufsprung, selten Halbvolley
        dt = rng.uniform(0.35, 0.65) if -side_hit > 0 else rng.uniform(0.4, 0.9)
        if rng.random() < 0.05: dt = 0.08
        t2 = (tr.bounce_times[1] if len(tr.bounce_times) > 1 else tb + 2) - tb
        dt = min(dt, t2 - 0.08)
        t_end = tb + (rng.uniform(1.2, 2.2) if last else dt)
        m = tr.t <= t_end
        T.append(t0 + tr.t[m]); X.append(tr.pos[m]); p = tr.pos[m][-1].copy(); t0 = t0 + tr.t[m][-1]
        if p[2] < 0.15: p[2] = 0.15
    T = np.concatenate(T); X = np.concatenate(X); o = np.argsort(T, kind='stable'); T, X = T[o], X[o]
    f = np.arange(int(np.ceil(T[0] * fps)), int(T[-1] * fps)) / fps
    P = np.stack([np.interp(f, T, X[:, k]) for k in range(3)], 1)
    return f, P, ev


def make_clip(cam, fps=29.96, seed=0, n_points=2, gaps=1.0, serve_far=None):
    """Mehrere Punkte mit Pausen. Rückgabe: uv (N x 2, NaN = nicht erkannt), Ereignisse [(Bild, kind, side)], ignore."""
    rng = np.random.default_rng(seed); uv, events, ignore = [], [], []; n = 0
    sf = bool(rng.random() < 0.8) if serve_far is None else serve_far
    for q in range(n_points):
        pre = int(rng.uniform(1.6, 3.0) * fps); uv.append(np.full((pre, 2), np.nan)); a0 = n; n += pre
        # Zwischenspiel: Ball auftippen beim Aufschläger (sieht aus wie Aufsprünge am Ort)
        if rng.random() < 0.5:
            k = int(1.0 * fps); tt = np.arange(k) / fps; z = 0.05 + 0.8 * abs(np.sin(np.pi * tt / 0.55))
            pp = np.c_[np.full(k, 0.8), np.full(k, 11.9 if sf else -11.9), z]
            u = cam.project(pp) + rng.normal(0, 1.0, (k, 2)); u[rng.random(k) < 0.5] = np.nan
            uv[-1][:k] = u[:len(uv[-1])][:k]
        f, P, ev = make_point(rng, fps, sf)
        U = cam.project(P); vis = cam.is_visible(P); far = P[:, 1] > 0
        sp = np.r_[0, np.linalg.norm(np.diff(U, axis=0), axis=1)]
        U = U + rng.normal(0, 1, U.shape) * (0.8 + 0.03 * sp)[:, None]
        # Erkennung: hinten schlechter; am Schläger (±1–2 Bilder) oft verdeckt; ferne Lücken 5–40 Bilder am Stück
        U[~vis] = np.nan
        U[rng.random(len(U)) < np.where(far, 0.12, 0.05)] = np.nan
        for (t, kind, side) in ev:
            i = int(round((t - f[0]) * fps))
            if kind == 'hit' and rng.random() < 0.6:
                w = int(rng.integers(0, 3)); U[max(0, i - w):i + w + 1] = np.nan
            if side == 'far' and rng.random() < 0.40 * gaps:
                L = int(rng.integers(5, 24)); s = i - int(rng.integers(0, L)); sel = np.arange(max(0, s), min(len(U), s + L)); U[sel[far[sel]]] = np.nan
        for j in np.flatnonzero(rng.random(len(U)) < 0.01): U[j] = rng.uniform([200, 200], [1700, 900])
        uv.append(U); last_t = ev[-1][0]
        for (t, kind, side) in ev: events.append((n + (t - f[0]) * fps, kind, side))
        ignore += [(a0, n + int((0 - f[0]) * fps) - 4), (n + int((last_t - f[0]) * fps) + 5, n + len(U))]
        n += len(U)
    uv.append(np.full((10, 2), np.nan)); n += 10
    return np.concatenate(uv), events, ignore


def clip_score(events_pred, truth, ignore, fps):
    from eval_events import score
    keep = lambda f: not any(a <= f < b for a, b in ignore)
    T = [(int(round(f)), k) for f, k, _ in truth]
    Q = [(int(round(e['frame'])), e['kind']) for e in events_pred if keep(e['frame'])]
    return score(T, Q, round(0.15 * fps)), T, Q


def _run(a):
    import rally_events
    cam_name, seed, fps, METHOD = a
    cam = Camera.look_at(**CAMS[cam_name]); uv, ev, ig = make_clip(cam, fps, seed)
    pred, _ = (rally_events.analyze_anchor if METHOD == 'anker' else rally_events.analyze)(cam, uv, fps)
    s, T, Q = clip_score(pred, ev, ig, fps)
    # vorzeichenrichtiger Zeitversatz der richtig erkannten Aufsprünge vorn
    off = [Q[j][0] - T[i][0] for i, j in s['matches'] if T[i][1] == Q[j][1] == 'bounce' and ev[i][2] == 'near']
    side = {}
    hit_i = {i for i, j in s['matches'] if T[i][1] == Q[j][1]}
    for i, (_, k, sd) in enumerate(ev):
        c = side.setdefault((k, sd), [0, 0]); c[1] += 1; c[0] += i in hit_i
    return s, off, side


def main():
    from multiprocessing import Pool
    ap = argparse.ArgumentParser()
    ap.add_argument('--n', type=int, default=24); ap.add_argument('--seed', type=int, default=0)
    ap.add_argument('--cam', default='sand', choices=list(CAMS)); ap.add_argument('--fps', type=float, default=29.96)
    ap.add_argument('--jobs', type=int, default=3); ap.add_argument('--methode', default='suche', choices=['suche', 'anker'])
    a = ap.parse_args()
    with Pool(a.jobs) as p:
        R = p.map(_run, [(a.cam, a.seed + i, a.fps, a.methode) for i in range(a.n)], chunksize=1)
    print(f"SIMULATION ({a.cam}, {a.fps:g} fps, Methode {a.methode}): {a.n} Clips mit je 2 Punkten")
    for k in ('bounce', 'hit'):
        tp, nt, np_ = (sum(r[0][k][q] for r in R) for q in ('tp', 'truth', 'pred'))
        P, Rr = tp / max(np_, 1), tp / max(nt, 1)
        parts = {sd: [sum(r[2].get((k, sd), [0, 0])[q] for r in R) for q in (0, 1)] for sd in ('near', 'far')}
        print(f"{'Aufsprung' if k == 'bounce' else 'Schlag':10s} markiert {nt:4d}  erkannt {np_:4d}  richtig {tp:4d}  Präzision {P:.2f}  "
              f"Trefferquote {Rr:.2f}  F1 {2 * P * Rr / max(P + Rr, 1e-9):.2f}   vorn {parts['near'][0]}/{parts['near'][1]}, hinten {parts['far'][0]}/{parts['far'][1]}")
    off = np.concatenate([np.array(r[1], float) for r in R]) if any(r[1] for r in R) else np.array([np.nan])
    print(f"verwechselt {sum(r[0]['verwechselt'] for r in R)};  Aufsprung vorn: Versatz Median {np.median(off):+.1f} Bilder, |Versatz| ≥ 2 bei {np.mean(abs(off) >= 2):.0%}")


if __name__ == '__main__':
    main()
