"""Gelenknetz der App am PC: haltung_pc.py <Ereignisse.json> <Video> <Ausgabe.npz> <Teil> <Teile>. Je Schlag im Ballwechsel 21 Bilder, -14/30 bis +6/30 s."""
import os
import json, subprocess, sys, time
import cv2, numpy as np
from ai_edge_litert.interpreter import Interpreter
src, video, out, part, parts = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4]), int(sys.argv[5])
d = json.load(open(src)); fps, W, H, N = d["fps"], d["w"], d["h"], d["bilder"]
hits = [e for e in d["ereignisse"] if not e["aufsprung"] and not e["aufschlag"] and e["punkt"]]
OFF = np.arange(-14, 7)
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from haltung import before, frame_times
TIMES = frame_times(video)  # genaue Bildzeiten; aus der Bildrate gerechnet läge der Sprung oft ein Bild daneben
net = Interpreter(os.environ["BALLISTIC_DATEN"] + "/modell/gelenke.tflite", num_threads=1); net.allocate_tensors()
inp = net.get_input_details()[0]["index"]; outs = {o["name"]: o["index"] for o in net.get_output_details()}
def sel(sh): return [o["index"] for o in net.get_output_details() if tuple(o["shape"]) == sh][0]
LM, PE = outs.get("Identity", sel((1, 195))), outs.get("Identity_1", sel((1, 1)))
def crop(img, b):  # wie Koerper.ausschnitt
    x, y, w, h = b; s = 1.5 * h / 256; n = min(8, max(1, int(np.ceil(s))))
    x0, y0 = x + w / 2 - 128 * s, y + h / 2 - 128 * s
    g = (np.arange(256 * n) + 0.5) / n * s - 0.5
    u, v = np.meshgrid((x0 + g).astype(np.float32), (y0 + g).astype(np.float32))
    if n > 1: u, v = np.round(u), np.round(v)
    p = cv2.remap(img, u, v, cv2.INTER_LINEAR if n == 1 else cv2.INTER_NEAREST, borderMode=cv2.BORDER_CONSTANT)
    if n > 1: p = p.reshape(256, n, 256, n, 3).mean((1, 3))
    return (p[:, :, ::-1] / 255.0).astype(np.float32)[None]
res = {}; t0 = time.time(); tn = 0; k = 0
for j in range(part, len(hits), parts):
    e = hits[j]; hit = int(np.floor(e["t"] * fps + 0.5)); idx = [hit + int(np.floor(o / 30 * fps + 0.5)) for o in OFF]
    B = {int(b[0]): b[1:] for b in e["kaesten"]}
    use = {}
    for q, i in enumerate(idx):
        if not 0 <= i < N: continue
        for a in range(0, int(np.floor(16 / 30 * fps + 0.5)) + 1):
            f = i - a if i - a in B else i + a if i + a in B else None
            if f is not None: use[q] = (i, B[f], a); break
    lm = np.full((len(OFF), 39, 5), np.nan, np.float32); pe = np.zeros(len(OFF), np.float32); bx = np.full((len(OFF), 5), np.nan, np.float32)
    if use:
        fr = sorted({i for i, _, _ in use.values()}); first = fr[0]; s = "+".join(f"eq(n\\,{i - first})" for i in fr)
        raw = subprocess.run(["ffmpeg", "-v", "error", "-threads", "1", "-ss", f"{before(TIMES, first):.6f}", "-i", video, "-frames:v", str(len(fr)), "-vf", f"select='{s}'", "-fps_mode", "passthrough", "-f", "rawvideo", "-pix_fmt", "bgr24", "-"], capture_output=True).stdout
        img = np.frombuffer(raw, np.uint8); img = img[: len(img) // (W * H * 3) * W * H * 3].reshape(-1, H, W, 3)
        for q, (i, b, a) in use.items():
            if fr.index(i) >= len(img): continue
            x = crop(img[fr.index(i)], b); t1 = time.time(); net.set_tensor(inp, x); net.invoke(); tn += time.time() - t1; k += 1
            lm[q] = net.get_tensor(LM)[0].reshape(39, 5); pe[q] = net.get_tensor(PE).ravel()[0]; bx[q] = [*b, a / fps]
    res[f"lm{j}"], res[f"pe{j}"], res[f"bx{j}"] = lm, pe, bx
np.savez_compressed(f"{out}.{part}.npz", **res)
print(f"{out.split('/')[-1]}.{part}: {len(res) // 3} Schlaege, {k} Bilder, Netz {1000 * tn / max(1, k):.0f} ms, gesamt {time.time() - t0:.0f} s")
