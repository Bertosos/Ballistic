"""Alle Prüfdatensätze auf einmal messen: alter Weg (anker) gegen neue Suche.

Aufruf: messen.py <auswertung> [--verbose] [--jobs 3]
<auswertung> enthält je Video einen Ordner mit wasb.npy, calib.json und (falls vorhanden) camera.json, auf dem
Windows-PC also  D:\\Eigene Dateien\\Ballistic-Daten\\auswertung  . Fehlende Ordner werden übersprungen, geschrieben
wird nichts. Teil B2 und medenspiel_lang2 stehen absichtlich nicht hier: erst markieren, dann messen."""
import argparse, json, os, sys
from multiprocessing import Pool

_h = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, _h)
import eval_events, rally_events

# Markierung, mögliche Ordner (Kalibrierung), Ordner der Ballspur (falls woanders), ausgewertete Bilder, Schnitte
SETS = [
    ('sand_clip_14s', ['medenspiel_sand'], [], None, []),
    ('sand_lang_teilA', ['medenspiel_lang_A', 'medenspiel_lang'], ['medenspiel_lang'], (0, 997), []),
    ('sand_lang_teilB', ['medenspiel_lang_B'], ['medenspiel_lang'], (997, 2026), []),
    ('hartplatz1_30fps', ['hart1', 'hartplatz1_30fps'], [], None, []),
    ('hartplatz2_30fps', ['hart2', 'hartplatz2_30fps'], [], (0, 1199), [100, 441, 1199]),
    ('hartplatz2_teil2_30fps', ['hart2b', 'hart2', 'hartplatz2_30fps'], ['hart2', 'hartplatz2_30fps'], (1200, 2312), [1316, 1424, 1764, 1840]),
]


def find(root, dirs, names):
    for d in dirs:
        for n in names:
            if os.path.exists(os.path.join(root, d, n)): return os.path.join(root, d, n)
    return None


def run(job):
    root, (label, dirs, tdirs, rng, cuts), method = job
    cal = find(root, dirs, ['camera.json', 'calib.json']); trk = find(root, dirs + tdirs, ['wasb.npy', 'tn.npy'])
    if not cal or not trk: return label, method, None, None
    path = os.path.join(_h, 'pruefdaten', label + '.json'); T = json.load(open(path, encoding='utf-8'))
    lo, hi = T['range']; ig = T.get('ignore', [])
    cam, uv = rally_events.load_dir(os.path.dirname(cal), os.path.abspath(trk))
    ev, _ = (rally_events.analyze if method == 'suche' else rally_events.analyze_anchor)(cam, uv, T['fps'], cuts, rng)
    pred = [(int(round(e['frame'])), e['kind']) for e in ev]
    pred = [p for p in pred if lo <= p[0] < hi and not any(a <= p[0] < b for a, b in ig)]
    truth = eval_events.load_events(path, lo, hi, ig); s = eval_events.score(truth, pred, round(0.15 * T['fps']))
    # Versatz der richtig erkannten Aufsprünge vorn (Bilder, + = zu spät)
    near = {int(e['frame']) for e in T['events'] if e.get('side') == 'near'}
    off = sorted(pred[j][0] - truth[i][0] for i, j in s['matches'] if truth[i][1] == pred[j][1] == 'bounce' and truth[i][0] in near)
    hit_t = {i for i, j in s['matches'] if truth[i][1] == pred[j][1]}; hit_p = {j for i, j in s['matches'] if truth[i][1] == pred[j][1]}
    miss = [f'{f} {k}' for i, (f, k) in enumerate(truth) if i not in hit_t]; extra = [f'{f} {k}' for j, (f, k) in enumerate(pred) if j not in hit_p]
    return label, method, s, (off, miss, extra)


def main():
    ap = argparse.ArgumentParser(); ap.add_argument('daten'); ap.add_argument('--verbose', action='store_true'); ap.add_argument('--jobs', type=int, default=3)
    a = ap.parse_args()
    with Pool(a.jobs) as p: R = p.map(run, [(a.daten, S, m) for S in SETS for m in ('anker', 'suche')], chunksize=1)
    print(f"{'Prüfdatensatz':24s} {'Weg':6s} {'Aufsprung P / T / F1':24s} {'Schlag P / T / F1':24s} Versatz vorn")
    for label, method, s, x in R:
        if s is None:
            if method == 'suche': print(f'{label:24s} – keine Daten in {a.daten}')
            continue
        c = [f"{r['P']:.2f} / {r['R']:.2f} / {r['F1']:.2f} ({r['tp']}/{r['truth']})" for r in (s['bounce'], s['hit'])]
        print(f"{label:24s} {method:6s} {c[0]:24s} {c[1]:24s} {(f'{x[0][len(x[0]) // 2]:+d} Bilder' if x[0] else '–')}")
        if a.verbose and method == 'suche': print('    verpasst:', ', '.join(x[1]) or '–', '\n    falsch:  ', ', '.join(x[2]) or '–')


if __name__ == '__main__':
    main()
