"""TrackNet per onnxruntime über ein Video laufen lassen → ball_tn.npy (N x 4: x, y, fläche, max)."""
import sys, time, numpy as np, cv2, onnxruntime as ort
model, video, out = sys.argv[1:4]
start = int(sys.argv[4]) if len(sys.argv) > 4 else 0
stop = int(sys.argv[5]) if len(sys.argv) > 5 else 10**9
so = ort.SessionOptions(); so.intra_op_num_threads = 4
sess = ort.InferenceSession(model, so, providers=["CPUExecutionProvider"])
cap = cv2.VideoCapture(video)
W, H = int(cap.get(3)), int(cap.get(4)); n = int(cap.get(7))
cap.set(cv2.CAP_PROP_POS_FRAMES, max(0, start - 2))
res = np.full((n, 4), np.nan)
import os
if start > 0 and os.path.exists(out): res = np.load(out)
buf = []
i = max(0, start - 2); t0 = time.time(); B = 4; batch = []; idxs = []
def flush():
    global batch, idxs
    if not batch: return
    heat = sess.run(None, {"input": np.stack(batch)})[0]
    for k, hm in zip(idxs, heat):
        m = (hm > 127).astype(np.uint8)
        nl, lab, st, cen = cv2.connectedComponentsWithStats(m)
        if nl > 1:
            j = 1 + int(np.argmax(st[1:, 4]))
            res[k] = (cen[j][0] * W / 640, cen[j][1] * H / 360, st[j, 4], hm[lab == j].max())
    batch, idxs = [], []
while i < min(n, stop):
    ok, f = cap.read()
    if not ok: break
    buf.append(cv2.resize(f, (640, 360)).astype(np.float32) / 255.0)
    if len(buf) > 3: buf.pop(0)
    if len(buf) == 3:
        x = np.concatenate([buf[2], buf[1], buf[0]], axis=2).transpose(2, 0, 1)
        batch.append(x); idxs.append(i)
        if len(batch) == B: flush()
    i += 1
    if i % 200 == 0:
        print(i, f"{time.time() - t0:.0f}s", flush=True); np.save(out, res)
flush()
np.save(out, res)
print("fertig", i, f"{time.time() - t0:.0f}s", int((~np.isnan(res[:, 0])).sum()), "Frames mit Ball")
