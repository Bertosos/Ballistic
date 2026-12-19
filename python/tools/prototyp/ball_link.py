"""Kandidaten zu Ballspur verknüpfen: Tracklets mit ~konstanter Geschwindigkeit."""
import json, sys, numpy as np
C = json.load(open(sys.argv[1]))
N = len(C)
P = [np.array([[c[0], c[1]] for c in cs]) if cs else np.zeros((0, 2)) for cs in C]
MAXV, TOL, MINV = 90.0, 4.0, 1.5

def seeds():
    out = []
    for t in range(1, N - 1):
        A, B, Cc = P[t - 1], P[t], P[t + 1]
        if not len(A) or not len(B) or not len(Cc):
            continue
        for j, b in enumerate(B):
            da = np.linalg.norm(A - b, axis=1); dc = np.linalg.norm(Cc - b, axis=1)
            for i in np.nonzero((da < MAXV) & (da > MINV))[0]:
                pred = 2 * b - A[i]
                e = np.linalg.norm(Cc - pred, axis=1)
                k = int(np.argmin(e))
                if e[k] < TOL and dc[k] > MINV:
                    out.append((t, i, j, k, e[k]))
    return out

def extend(track, direction):
    # track: list of (t, idx) sorted
    gap = 0
    while True:
        if direction > 0:
            (t1, i1), (t2, i2) = track[-2], track[-1]
        else:
            (t2, i2), (t1, i1) = track[0], track[1]
        p1, p2 = P[t1][i1], P[t2][i2]
        v = (p2 - p1) / (t2 - t1)
        found = False
        for step in range(1, 4):
            t = t2 + direction * step
            if t < 0 or t >= N or not len(P[t]):
                continue
            pred = p2 + v * step
            e = np.linalg.norm(P[t] - pred, axis=1)
            k = int(np.argmin(e))
            if e[k] < TOL + 2.0 * step + 0.08 * np.linalg.norm(v) * step:
                if direction > 0: track.append((t, k))
                else: track.insert(0, (t, k))
                found = True
                break
        if not found:
            return track

S = seeds()
print(len(S), "Seeds")
tracks = []
for t, i, j, k, e in S:
    tr = extend([(t - 1, i), (t, j), (t + 1, k)], +1)
    tr = extend(tr, -1)
    tracks.append(tr)
# Duplikate entfernen
uniq = {}
for tr in tracks:
    key = (tr[0], tr[-1], len(tr))
    uniq[key] = tr
tracks = list(uniq.values())
def score(tr):
    pts = np.array([P[t][i] for t, i in tr])
    disp = np.linalg.norm(np.diff(pts, axis=0), axis=1).mean()
    return len(tr) * min(1.0, disp / 4.0)
tracks.sort(key=score, reverse=True)
used = np.zeros(N, bool)
chosen = []
for tr in tracks:
    if len(tr) < 5 or score(tr) < 4:
        continue
    ts = [t for t, _ in tr]
    if used[ts].any():
        # Ueberlappung: nur nicht belegte Frames uebernehmen, wenn Rest lang genug
        tr = [(t, i) for t, i in tr if not used[t]]
        if len(tr) < 5:
            continue
        ts = [t for t, _ in tr]
    used[ts] = True
    chosen.append(tr)
chosen.sort(key=lambda tr: tr[0][0])
uv = np.full((N, 2), np.nan)
for tr in chosen:
    for t, i in tr:
        uv[t] = P[t][i]
print(len(chosen), "Tracklets,", int((~np.isnan(uv[:, 0])).sum()), "Frames mit Ball")
for tr in chosen:
    a = P[tr[0][0]][tr[0][1]]; b = P[tr[-1][0]][tr[-1][1]]
    print(f"  {tr[0][0]:5d}-{tr[-1][0]:5d} n={len(tr):3d}  ({a[0]:.0f},{a[1]:.0f}) -> ({b[0]:.0f},{b[1]:.0f})")
np.save(sys.argv[2], uv)
