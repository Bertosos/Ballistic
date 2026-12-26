"""Zweiter Blick: lupe.py <Probe.json> <Video> <Ordner> <Auftraege.json> <Teil> <Teile>. Auftrag: [Nr, "v"] ganze Breite vorn, [Nr, "h", x, y] enger
Ausschnitt hinten um (x, y), [Nr, "h"] hinten entlang der Kaesten, [Nr, "w"] ganze hintere Haelfte. Zwoelf Bilder von -0,9 bis +0,8 s."""
import json, os, subprocess, sys
import cv2, numpy as np
d = json.load(open(sys.argv[1])); video, folder = sys.argv[2], sys.argv[3]
jobs = json.load(open(sys.argv[4]))[int(sys.argv[5])::int(sys.argv[6])]
P, fps, W, H = d["probe"], d["fps"], d["w"], d["h"]; os.makedirs(folder, exist_ok=True)
ST = [-0.9, -0.7, -0.52, -0.38, -0.26, -0.14, -0.04, 0.08, 0.2, 0.34, 0.54, 0.8]
F = W / 1920
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from haltung import before, frame_times
TIMES = frame_times(video)  # genaue Bildzeiten; aus der Bildrate gerechnet läge der Sprung oft ein Bild daneben
for job in jobs:
    k, mode = job[0], job[1]; r = P[k]; hit = round(r["t"] * fps); idx = [max(0, hit + round(s * fps)) for s in ST]
    first = idx[0]; uniq = sorted(set(idx)); sel = "+".join(f"eq(n\\,{i - first})" for i in uniq)
    raw = subprocess.run(["ffmpeg", "-v", "error", "-threads", "1", "-ss", f"{before(TIMES, first):.6f}", "-i", video, "-frames:v", str(len(uniq)), "-vf", f"select='{sel}'", "-fps_mode", "passthrough", "-f", "rawvideo", "-pix_fmt", "bgr24", "-"], capture_output=True).stdout
    img = np.frombuffer(raw, np.uint8); img = img[: len(img) // (W * H * 3) * W * H * 3].reshape(-1, H, W, 3)
    B = {int(b[0]): b[1:] for b in r["kaesten"]}
    if mode == "v": tw, th, per, rect = 480, 210, 4, (0, int(0.222 * H), W, int(0.222 * H) + int(W * 210 / 480))
    elif mode == "w": tw, th, per, rect = 480, 180, 4, (int(0.28 * W), int(0.25 * H), int(0.28 * W) + int(0.48 * W), int(0.25 * H) + int(0.48 * W * 180 / 480))
    else: tw, th, per, rect = 256, 256, 6, None
    out = []
    for s, i in zip(ST, idx):
        j = uniq.index(i)
        if j >= len(img): out.append(np.zeros((th, tw, 3), np.uint8)); continue
        if rect: x0, y0, x1, y1 = rect
        else:
            z = int((job[4] if len(job) > 4 else 170) * F)
            if len(job) > 2: cx, cy = job[2] * F, job[3] * F
            else:
                fr = np.array(sorted(B)); near = np.abs(fr - i) <= max(round(0.12 * fps), np.abs(fr - i).min())
                cx = np.median([B[f][0] + B[f][2] / 2 for f in fr[near]]); cy = np.median([B[f][1] + B[f][3] / 2 for f in fr[near]])
            x0, y0 = int(np.clip(cx - z / 2, 0, W - z)), int(np.clip(cy - z / 2, 0, H - z)); x1, y1 = x0 + z, y0 + z
        p = cv2.resize(img[j][y0:y1, x0:x1], (tw, th), interpolation=cv2.INTER_AREA if x1 - x0 > tw else cv2.INTER_CUBIC)
        cv2.putText(p, f"{s:+.2f}", (4, 16), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (0, 255, 255), 1); out.append(p)
    rows = [np.hstack(out[a:a + per]) for a in range(0, 12, per)]
    bar = np.zeros((22, rows[0].shape[1], 3), np.uint8)
    cv2.putText(bar, f"Nr {k}   {r['t']:.2f} s   {r['seite']}", (6, 16), cv2.FONT_HERSHEY_SIMPLEX, 0.55, (255, 255, 255), 1)
    cv2.imwrite(f"{folder}/{k:03d}.png", np.vstack([bar] + rows))
