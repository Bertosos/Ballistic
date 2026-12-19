"""Ball-Kandidaten v2: 3-Frame-Differenz + Farbe, Spieler (große Vordergrund-Blobs) ausmaskiert."""
import cv2, numpy as np, sys, json
path, bgpath, out = sys.argv[1:4]
MX, MY = (int(v) for v in (sys.argv[4] if len(sys.argv) > 4 else "600,185").split(","))
bg = cv2.imread(bgpath).astype(np.int16)
cap = cv2.VideoCapture(path)
res, players = [], []
prev2 = prev1 = None
K = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (15, 15))
def frame_cands(p2, p1, c):
    d1 = np.abs(p1 - p2).max(axis=2); d2 = np.abs(p1 - c).max(axis=2)
    mov = (np.minimum(d1, d2) > 22).astype(np.uint8)
    b, g, r = p1[..., 0], p1[..., 1], p1[..., 2]
    col = ((g > 120) & (g >= b - 25) & (g + 25 >= r)).astype(np.uint8)
    m = mov & col
    m[:MY, :MX] = 0
    m = cv2.morphologyEx(m, cv2.MORPH_OPEN, np.ones((2, 2), np.uint8))
    m = cv2.dilate(m, np.ones((3, 3), np.uint8))
    # Spieler: Vordergrund gegen Hintergrund, groß
    fg = (np.abs(p1 - bg).max(axis=2) > 40).astype(np.uint8)
    fg[:MY, :MX] = 0
    fg = cv2.morphologyEx(fg, cv2.MORPH_CLOSE, K)
    n2, lab2, st2, _ = cv2.connectedComponentsWithStats(fg)
    boxes = [st2[i, :4].tolist() for i in range(1, n2) if st2[i, 4] > 600 and st2[i, 3] > 30]
    n, lab, st, cen = cv2.connectedComponentsWithStats(m)
    cands = []
    for i in range(1, n):
        x, y, w, h, a = st[i]
        if a < 4 or a > 600 or w > 40 or h > 40:
            continue
        cx, cy = cen[i]
        inside = any(bx - 6 <= cx <= bx + bw + 6 and by - 6 <= cy <= by + bh + 6 for bx, by, bw, bh in boxes)
        ys, xs = np.nonzero(lab[y:y+h, x:x+w] == i)
        mb, mg, mr = p1[y + ys, x + xs].mean(0)
        cands.append([round(float(cx), 2), round(float(cy), 2), int(a), int(w), int(h),
                      round(float(mr), 1), round(float(mg), 1), round(float(mb), 1), int(inside)])
    return cands, boxes
ok, f = cap.read()
while ok:
    cur = cv2.GaussianBlur(f, (3, 3), 0).astype(np.int16)
    if prev2 is not None:
        c, bx = frame_cands(prev2, prev1, cur); res.append(c); players.append(bx)
    elif prev1 is not None:
        res.append([]); players.append([])
    prev2, prev1 = prev1, cur
    ok, f = cap.read()
res.append([]); players.append([])
json.dump({"cands": res, "players": players}, open(out, "w"))
print(len(res), "frames,", sum(len(c) for c in res), "Kandidaten,", sum(1 for cs in res for c in cs if not c[8]), "außerhalb Spieler")
