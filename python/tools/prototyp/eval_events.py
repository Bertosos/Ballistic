"""Erkannte Schläge/Aufsprünge gegen bildgenaue Markierungen bewerten (Prüfdatensatz).

Aufruf: eval_events.py markierung.json events.json [--range lo,hi] [--verbose]
markierung.json: {"fps": 29.96, "range": [lo, hi], "events": [{"frame": 113, "kind": "bounce"|"hit", ...}],
                  "ignore": [[lo, hi], ...]}   # frame = erstes Bild mit Bodenkontakt (Aufsprung) bzw. Schlägerkontakt
events.json: Ausgabe von pipeline.py (kind "hit"/"bounce", frame).

Zuordnung wie im tennis-bounce-hit-benchmark (Data CC-BY-4.0): ein gieriger 1:1-Abgleich über beide Klassen,
nächstgelegenes Bild zuerst, Toleranz round(0,15·fps) Bilder. Ein Treffer mit falscher Klasse zählt als
Verwechslung (für beide Klassen falsch)."""
import argparse, json


def load_events(path, lo, hi, ignore):
    ev = json.load(open(path, encoding='utf-8'))
    ev = ev['events'] if isinstance(ev, dict) else ev
    out = []
    for e in ev:
        f = int(round(e['frame']))
        if lo <= f < hi and not any(a <= f < b for a, b in ignore):
            out.append((f, e['kind']))
    return out


def match(truth, pred, tol):
    pairs = sorted((abs(t[0] - p[0]), i, j) for i, t in enumerate(truth) for j, p in enumerate(pred) if abs(t[0] - p[0]) <= tol)
    ti, pj, res = set(), set(), []
    for d, i, j in pairs:
        if i in ti or j in pj: continue
        ti.add(i); pj.add(j); res.append((i, j))
    return res


def score(truth, pred, tol):
    m = match(truth, pred, tol)
    out = {}
    for k in ('bounce', 'hit'):
        tp = sum(1 for i, j in m if truth[i][1] == k and pred[j][1] == k)
        n_t = sum(1 for t in truth if t[1] == k); n_p = sum(1 for p in pred if p[1] == k)
        P = tp / n_p if n_p else 0.0; R = tp / n_t if n_t else 0.0
        out[k] = dict(tp=tp, truth=n_t, pred=n_p, P=P, R=R, F1=2 * P * R / (P + R) if P + R else 0.0)
    out['verwechselt'] = sum(1 for i, j in m if truth[i][1] != pred[j][1])
    out['matches'] = m
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('truth'); ap.add_argument('pred'); ap.add_argument('--range', default='')
    ap.add_argument('--verbose', action='store_true')
    a = ap.parse_args()
    T = json.load(open(a.truth, encoding='utf-8'))
    lo, hi = (int(v) for v in a.range.split(',')) if a.range else tuple(T.get('range', (0, 10 ** 9)))
    ignore = [tuple(r) for r in T.get('ignore', [])]
    truth = load_events(a.truth, lo, hi, ignore); pred = load_events(a.pred, lo, hi, ignore)
    tol = round(0.15 * T['fps'])
    s = score(truth, pred, tol)
    print(f"Bilder {lo}-{hi}, Toleranz ±{tol} Bilder")
    for k in ('bounce', 'hit'):
        r = s[k]
        print(f"{'Aufsprung' if k == 'bounce' else 'Schlag':10s} markiert {r['truth']:3d}  erkannt {r['pred']:3d}  richtig {r['tp']:3d}"
              f"  Präzision {r['P']:.2f}  Trefferquote {r['R']:.2f}  F1 {r['F1']:.2f}")
    print(f"verwechselt (Schlag<->Aufsprung): {s['verwechselt']}")
    if a.verbose:
        mt = {i: j for i, j in s['matches']}; mp = {j for _, j in s['matches']}
        for i, t in enumerate(truth):
            j = mt.get(i)
            print(f"  markiert {t[0]:5d} {t[1]:6s} -> " + ('FEHLT' if j is None else f"{pred[j][0]:5d} {pred[j][1]}" + ('' if pred[j][1] == t[1] else '  (falsche Klasse)')))
        for j, p in enumerate(pred):
            if j not in mp: print(f"  Fehlalarm {p[0]:5d} {p[1]}")


if __name__ == '__main__':
    main()
