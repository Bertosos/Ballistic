"""Zwei Ballerkenner auf demselben Video vergleichen – ohne markierte Wahrheit.
Kennzahlen je Modell:
  erkannt   – Bilder mit einer Erkennung
  glatt     – Erkennung liegt auf einer glatten Bahn mit Vor- und Nachbild (Schritt < MAXSTEP px,
              Krümmung |p[t-1] - 2 p[t] + p[t+1]| < CURV px) → mit hoher Wahrscheinlichkeit der Ball im Flug
  stehend   – Erkennung bewegt sich über 9 Bilder < 3 px (liegender Ball, Kappe, Fleck)
  overlay   – Erkennung im eingeblendeten Spielstand
  fern      – glatte Erkennungen oberhalb der Netzkante im Bild (hintere Hälfte / hohe Bälle)
  allein    – glatte Erkennung, die das andere Modell nicht (innerhalb 12 px) hat
Aufruf: compare_detectors.py a.npy b.npy --names WASB,TrackNet --net-y 568 [--overlay x0,y0,x1,y1]
        [--range 0,1800] [--cuts 199,882] [--sheet video.mp4 sheet.png]"""
import argparse, numpy as np

MAXSTEP, CURV = 140.0, 14.0


def smooth_mask(p, cuts):
    ok = ~np.isnan(p[:, 0])
    m = np.zeros(len(p), bool)
    for t in range(1, len(p) - 1):
        if not (ok[t - 1] and ok[t] and ok[t + 1]) or any(t - 1 < c <= t + 1 for c in cuts): continue
        a, b, c = p[t - 1, :2], p[t, :2], p[t + 1, :2]
        if np.hypot(*(b - a)) < MAXSTEP and np.hypot(*(c - b)) < MAXSTEP and np.hypot(*(a - 2 * b + c)) < CURV:
            m[t] = True
    return m


def static_mask(p):
    ok = ~np.isnan(p[:, 0]); m = np.zeros(len(p), bool)
    for t in range(4, len(p) - 4):
        w = p[t - 4:t + 5, :2]
        if ok[t - 4:t + 5].all() and np.ptp(w[:, 0]) < 3 and np.ptp(w[:, 1]) < 3: m[t - 4:t + 5] = True
    return m & ok


def stats(p, other, net_y, overlay, cuts):
    ok = ~np.isnan(p[:, 0]); sm = smooth_mask(p, cuts); st = static_mask(p)
    ov = ok & (p[:, 0] >= overlay[0]) & (p[:, 0] <= overlay[2]) & (p[:, 1] >= overlay[1]) & (p[:, 1] <= overlay[3]) \
        if overlay else np.zeros(len(p), bool)
    far = sm & (p[:, 1] < net_y)
    oth_ok = ~np.isnan(other[:, 0])
    near_other = oth_ok & ok & (np.hypot(p[:, 0] - other[:, 0], p[:, 1] - other[:, 1]) < 12)
    alone = sm & ~near_other
    return dict(erkannt=ok, glatt=sm, stehend=st, overlay=ov, fern=far, allein=alone)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("a"); ap.add_argument("b"); ap.add_argument("--names", default="A,B")
    ap.add_argument("--net-y", type=float, required=True); ap.add_argument("--overlay", default="")
    ap.add_argument("--range", default=""); ap.add_argument("--cuts", default="")
    ap.add_argument("--sheet", nargs=2, metavar=("VIDEO", "PNG"))
    ap.add_argument("--seed", type=int, default=1)
    o = ap.parse_args()
    A, B = np.load(o.a), np.load(o.b)
    n = min(len(A), len(B))
    lo, hi = (int(v) for v in o.range.split(",")) if o.range else (0, n)
    A, B = A[lo:hi], B[lo:hi]
    cuts = [int(c) - lo for c in o.cuts.split(",") if c]
    overlay = [float(v) for v in o.overlay.split(",")] if o.overlay else None
    na, nb = o.names.split(",")
    sa, sb = stats(A, B, o.net_y, overlay, cuts), stats(B, A, o.net_y, overlay, cuts)
    both = ~np.isnan(A[:, 0]) & ~np.isnan(B[:, 0])
    agree = both & (np.hypot(A[:, 0] - B[:, 0], A[:, 1] - B[:, 1]) < 12)
    N = len(A)
    print(f"Bilder {lo}–{hi} ({N})")
    print(f"{'':10s}{na:>10s}{nb:>10s}")
    for k in ("erkannt", "glatt", "fern", "allein", "stehend", "overlay"):
        print(f"{k:10s}{sa[k].sum():10d}{sb[k].sum():10d}")
    print(f"beide gleich (< 12 px): {agree.sum()}  ({agree.sum() / max(1, both.sum()):.0%} der Bilder, in denen beide etwas finden)")
    if o.sheet:
        sheet(o.sheet[0], o.sheet[1], A, B, sa, sb, lo, (na, nb), o.seed)


def sheet(video, png, A, B, sa, sb, lo, names, seed, per=12):
    """Stichprobe: Bilder, in denen nur ein Modell eine glatte Erkennung hat. Rot = A, Blau = B."""
    import cv2
    rng = np.random.default_rng(seed)
    rows = []
    for mask, label in ((sa["allein"], f"nur {names[0]}"), (sb["allein"], f"nur {names[1]}")):
        idx = np.flatnonzero(mask)
        pick = sorted(rng.choice(idx, size=min(per, len(idx)), replace=False)) if len(idx) else []
        cap = cv2.VideoCapture(video); tiles = []
        for t in pick:
            cap.set(cv2.CAP_PROP_POS_FRAMES, t + lo); ok, f = cap.read()
            ref = A[t] if label.endswith(names[0]) else B[t]
            cx, cy = int(ref[0]), int(ref[1])
            x0 = max(0, min(f.shape[1] - 200, cx - 100)); y0 = max(0, min(f.shape[0] - 200, cy - 100))
            crop = f[y0:y0 + 200, x0:x0 + 200].copy()
            for p, col in ((A[t], (0, 0, 255)), (B[t], (255, 128, 0))):
                if not np.isnan(p[0]): cv2.circle(crop, (int(p[0]) - x0, int(p[1]) - y0), 11, col, 2)
            crop = cv2.resize(crop, (220, 220), interpolation=cv2.INTER_NEAREST)
            cv2.putText(crop, f"{label} #{t + lo}", (4, 16), 0, 0.45, (0, 255, 255), 1)
            tiles.append(crop)
        while len(tiles) < per: tiles.append(np.zeros((220, 220, 3), np.uint8))
        rows += [np.hstack(tiles[:per // 2]), np.hstack(tiles[per // 2:])]
    cv2.imwrite(png, np.vstack(rows))
    print("Stichprobe:", png)


if __name__ == "__main__":
    main()
