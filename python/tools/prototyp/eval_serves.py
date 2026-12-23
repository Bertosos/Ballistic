"""Punktbeginn messen: gefundene Aufschläge gegen die von Hand markierten (Zeit auf 0,35 s, Seite, Aufschlagfeld, Punkte).

Aufruf: eval_serves.py <Markierung.json> <Kalibrierung.json> <Ballspur .csv/.npy> [--scan scan.json] [--cuts 64,199] [--from 5700] [--to 9000]
Ballspur wie von pipeline.py (spur.csv) oder wasb_infer.py (wasb.npy). Mit punkte.csv von pipeline.py statt der Ballspur wird das
fertige Ergebnis gemessen (dort sind Objektivverzeichnung und Kamerabewegung schon herausgerechnet)."""
import argparse, csv, json, os, sys

import numpy as np

_h = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [_h, os.path.join(_h, '..', '..')]
from rally_events import load_dir  # noqa: E402
from ballistic.arcs import find_hits  # noqa: E402
from ballistic.court import CourtHalf, Side  # noqa: E402
from ballistic.serves import Serve, find_serves, group_points  # noqa: E402
from ballistic.trajectory import clean_track  # noqa: E402

TOLERANCE = 0.35  # s


def load_track(path):
    if path.endswith('.npy'): return np.load(path)[:, :2]
    a = np.array(list(csv.reader(open(path)))[1:], float)
    return np.where(a[:, 1:2] > 0, a[:, 2:4], np.nan)


def load_truth(path):
    """Aufschläge (Bild, Seite, Feldhälfte oder None, Punkt oder None), Bildrate, ausgewertete Bilder."""
    T = json.load(open(path, encoding='utf-8'))
    if 'serves' in T: return [(s['frame'], s['player'], s['half'], s['punkt']) for s in T['serves']], T['fps'], (0, T['frames'])
    S = [(e['frame'], e['player'], None, None) for e in T['events'] if e['kind'] == 'hit' and 'serve' in e.get('tags', [])]
    return S, T['fps'], tuple(T['range'])


def main():
    ap = argparse.ArgumentParser(); ap.add_argument('truth'); ap.add_argument('calib'); ap.add_argument('track')
    ap.add_argument('--scan'); ap.add_argument('--cuts', default=''); ap.add_argument('--from', dest='lo', type=int, default=0); ap.add_argument('--to', dest='hi', type=int, default=10**9)
    a = ap.parse_args()
    truth, fps, rng = load_truth(a.truth); lo, hi = max(a.lo, rng[0]), min(a.hi, rng[1])
    if os.path.basename(a.track).startswith('punkte'):
        rows = list(csv.DictReader(open(a.track, encoding='utf-8-sig'), delimiter=';')); num = lambda r, k: float(r[k].replace(',', '.'))
        found = [Serve(num(r, 'zeit_s'), Side(r['aufschlaeger']), CourtHalf(r['feldhaelfte']), None, None, 0.0, 0.0, num(r, 'sicherheit_kosten')) for r in rows]
        return report(truth, fps, lo, hi, [s for s in found if lo <= s.t * fps < hi])
    cam, _ = load_dir(os.path.dirname(os.path.abspath(a.calib)), os.path.abspath(a.track)) if a.track.endswith('.npy') else (None, None)
    if cam is None:
        from ballistic.io import Calibration
        cam = Calibration.load(a.calib).camera
    uv = load_track(a.track)[lo:hi]; t = np.arange(lo, lo + len(uv)) / fps
    info = json.load(open(a.scan)) if a.scan else {}
    cuts = [int(c) / fps for c in (a.cuts.split(',') if a.cuts else info.get('cuts', []))]
    uv = clean_track(t, uv); hits = [(h.t, Side.FAR if h.side > 0 else Side.NEAR) for h in find_hits(cam, t, uv, cuts)]
    found = find_serves(cam, t, uv, hits, cuts, [c / fps for c in info.get('suspected', [])])
    report(truth, fps, lo, hi, found)


def report(truth, fps, lo, hi, found):
    truth = [s for s in truth if lo <= s[0] < hi]; used, dt, right = set(), [], 0
    for s in found:
        k = min((k for k, x in enumerate(truth) if k not in used and abs(x[0] / fps - s.t) <= TOLERANCE and x[1] == s.side.value), key=lambda k: abs(truth[k][0] / fps - s.t), default=None)
        text = 'FALSCH'
        if k is not None:
            used.add(k); dt.append(s.t - truth[k][0] / fps); ok = truth[k][2] in (None, s.half.value); right += ok
            text = f'ok {dt[-1]:+.2f} s' + ('' if ok else '  FALSCHE HÄLFTE')
        print(f'{s.t:7.2f} s  {s.side.value:4s} {s.half.value:5s} {s.speed_kmh:4.0f} km/h  Kosten {s.cost:4.1f}  Wurf {s.toss:2d}  Anflug {s.incoming:2d}  {text}')
    miss = [f'{x[0] / fps:.2f}' for k, x in enumerate(truth) if k not in used]
    print(f'{len(used)} von {len(truth)} Aufschlägen gefunden, {len(found) - len(used)} falsch, Feldhälfte richtig bei {right}; verpasst: {", ".join(miss) or "keiner"}'
          + (f'; Zeitfehler im Mittel {np.mean(np.abs(dt)):.3f} s, größter {np.max(np.abs(dt)):.2f} s' if dt else ''))
    if any(x[3] for x in truth):
        want = [min(x[0] for x in truth if x[3] == p) / fps for p in sorted({x[3] for x in truth})]; got = [p.t for p in group_points(found)]
        hit = sum(any(abs(w - g) <= TOLERANCE for g in got) for w in want)
        print(f'Punktanfänge: {hit} von {len(want)} richtig, {len(got) - hit} falsch')


if __name__ == '__main__':
    main()
