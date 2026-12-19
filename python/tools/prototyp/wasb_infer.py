"""WASB-Ballerkennung per onnxruntime über ein Video.
Vorgehen wie im Original (nttcom/WASB-SBDT, Auswertung mit step=1): jedes Fenster aus 3 Bildern liefert
3 Heatmaps; alle Blobs > 0,5 werden je Bild gesammelt (heatmap-gewichteter Schwerpunkt, Score = Summe),
danach wählt der Online-Tracker je Bild den besten Kandidaten nahe der letzten Position.
Ausgabe: <out>.npy (N x 4: x, y, Fläche, Score – gleiches Format wie tn.npy) und <out>_cands.json.
Aufruf: wasb_infer.py wasb.onnx video.mp4 out [start] [stop] [--step 1|3] [--cpu]
Ausführung wie tracknet_infer.py: CUDA > DirectML > CPU, --cpu erzwingt die CPU."""
import sys, json, time, argparse, numpy as np, cv2
from tracknet_infer import make_session

ap = argparse.ArgumentParser()
ap.add_argument("model"); ap.add_argument("video"); ap.add_argument("out")
ap.add_argument("start", type=int, nargs="?", default=0); ap.add_argument("stop", type=int, nargs="?", default=10**9)
ap.add_argument("--step", type=int, default=1, help="1 = jedes Bild 3x bewertet (genauer), 3 = 3x schneller")
ap.add_argument("--thr", type=float, default=0.5)
ap.add_argument("--cpu", action="store_true", help="CPU statt Grafikkarte")
a = ap.parse_args()

IW, IH = 512, 288
MEAN = np.array([0.485, 0.456, 0.406], np.float32); STD = np.array([0.229, 0.224, 0.225], np.float32)
sess, prov = make_session(a.model, a.cpu)
print("Ausführung:", prov, flush=True)
cap = cv2.VideoCapture(a.video)
W, H, N = int(cap.get(3)), int(cap.get(4)), int(cap.get(7))
# get_affine_transform(center, max(w,h)) aus dem Original: Mitte auf Mitte, einheitlicher Maßstab
sc = IW / max(W, H)
M = np.array([[sc, 0, IW / 2 - sc * W / 2], [0, sc, IH / 2 - sc * H / 2]], np.float32)

def prep(f):
    img = cv2.warpAffine(cv2.cvtColor(f, cv2.COLOR_BGR2RGB), M, (IW, IH), flags=cv2.INTER_LINEAR)
    return ((img.astype(np.float32) / 255.0 - MEAN) / STD).transpose(2, 0, 1)

def blobs(hm):
    if hm.max() <= a.thr: return []
    nl, lab = cv2.connectedComponents((hm > a.thr).astype(np.uint8))
    out = []
    for m in range(1, nl):
        ys, xs = np.where(lab == m); ws = hm[ys, xs]
        x = (xs * ws).sum() / ws.sum(); y = (ys * ws).sum() / ws.sum()
        out.append([(x - M[0, 2]) / sc, (y - M[1, 2]) / sc, float(len(xs)), float(ws.sum()), float(ws.max())])
    return out

stop = min(N, a.stop)
cands = [[] for _ in range(N)]
cap.set(cv2.CAP_PROP_POS_FRAMES, a.start)
buf, idx, batch, bidx = [], a.start, [], []
t0 = time.time()
def flush():
    global batch, bidx
    if not batch: return
    heat = sess.run(None, {"input": np.stack(batch)})[0]
    for first, hms in zip(bidx, heat):
        for k in range(3):
            if first + k < N: cands[first + k] += blobs(hms[k])
    batch, bidx = [], []
while idx < stop:
    ok, f = cap.read()
    if not ok: break
    buf.append(prep(f)); idx += 1
    if len(buf) > 3: buf.pop(0)
    first = idx - 3
    if len(buf) == 3 and (first - a.start) % a.step == 0:
        batch.append(np.concatenate(buf, axis=0)); bidx.append(first)
        if len(batch) == 4: flush()
    if idx % 300 == 0: print(idx, f"{time.time() - t0:.0f}s", flush=True)
flush()

# Online-Tracker wie im Original (max_disp 300 px bei 1280 px Breite, hier auf die Videobreite skaliert)
max_disp = 300 * W / 1280
res = np.full((N, 4), np.nan); last = None
for i in range(a.start, idx):
    c = [d for d in cands[i] if last is None or np.hypot(d[0] - last[0], d[1] - last[1]) < max_disp]
    if c:
        d = max(c, key=lambda d: d[3])
        res[i] = (d[0], d[1], d[2], d[3]); last = d
    else:
        last = None
np.save(a.out + ".npy", res)
json.dump({"W": W, "H": H, "cands": cands}, open(a.out + "_cands.json", "w"))
print("fertig", idx, f"{time.time() - t0:.0f}s", int((~np.isnan(res[:, 0])).sum()), "Bilder mit Ball")
