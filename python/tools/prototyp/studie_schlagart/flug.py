"""Aufsprung oder nicht? flug.py <Probe.json> <Video> <Ordner> <Auftraege.json>. Auftrag: [Nr, x, y, Breite, von, bis] (Pixel in 1920er Breite, Zeiten zum gemeldeten Schlag). 15 Bilder."""
import json, os, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
import cv2, numpy as np
d = json.load(open(sys.argv[1])); video, folder = sys.argv[2], sys.argv[3]; jobs = json.load(open(sys.argv[4]))
P, fps, W, H = d["probe"], d["fps"], d["w"], d["h"]; os.makedirs(folder, exist_ok=True); F = W / 1920
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from haltung import before, frame_times
TIMES = frame_times(video)  # genaue Bildzeiten; aus der Bildrate gerechnet läge der Sprung oft ein Bild daneben
def run(job):
    k, cx, cy, z, a, b = job; r = P[k]; ST = np.linspace(a, b, 15); idx = [max(0, round((r["t"] + s) * fps)) for s in ST]
    first = idx[0]; uniq = sorted(set(idx)); sel = "+".join(f"eq(n\\,{i - first})" for i in uniq)
    raw = subprocess.run(["ffmpeg", "-v", "error", "-threads", "1", "-ss", f"{before(TIMES, first):.6f}", "-i", video, "-frames:v", str(len(uniq)), "-vf", f"select='{sel}'", "-fps_mode", "passthrough", "-f", "rawvideo", "-pix_fmt", "bgr24", "-"], capture_output=True).stdout
    img = np.frombuffer(raw, np.uint8); img = img[: len(img) // (W * H * 3) * W * H * 3].reshape(-1, H, W, 3)
    tw, th = 380, 260; w = int(z * F); h = int(w * th / tw); x0 = int(np.clip(cx * F - w / 2, 0, W - w)); y0 = int(np.clip(cy * F - h / 2, 0, H - h)); out = []
    for s, i in zip(ST, idx):
        p = cv2.resize(img[min(uniq.index(i), len(img) - 1)][y0:y0 + h, x0:x0 + w], (tw, th), interpolation=cv2.INTER_AREA if w > tw else cv2.INTER_CUBIC)
        cv2.putText(p, f"{s:+.2f}", (4, 16), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (0, 255, 255), 1); out.append(p)
    bar = np.zeros((22, tw * 5, 3), np.uint8); cv2.putText(bar, f"Nr {k}   {r['t']:.2f} s   {r['seite']}", (6, 16), cv2.FONT_HERSHEY_SIMPLEX, 0.55, (255, 255, 255), 1)
    cv2.imwrite(f"{folder}/{k:03d}.jpg", np.vstack([bar] + [np.hstack(out[a:a + 5]) for a in (0, 5, 10)]), [cv2.IMWRITE_JPEG_QUALITY, 88])
with ThreadPoolExecutor(4) as ex: list(ex.map(run, jobs))
