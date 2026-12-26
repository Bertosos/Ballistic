"""Bildreihen zum Markieren: bogen.py <Probe.json> <Video> <Ordner> [von bis] [--test]. Je Schlag eine Zeile, 4 Schlaege je Bogen."""
import json, os, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
import cv2, numpy as np
args = [a for a in sys.argv[1:] if not a.startswith("--")]
d = json.load(open(args[0])); video, folder = args[1], args[2]
P, fps, W, H = d["probe"], d["fps"], d["w"], d["h"]
lo, hi = (int(args[3]), int(args[4])) if len(args) > 4 else (0, len(P))
STEPS = [-0.36, -0.22, -0.12, -0.04, 0.04, 0.14, 0.30]; T, ROWS = 224, 5
os.makedirs(folder, exist_ok=True)
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from haltung import before, frame_times
TIMES = frame_times(video)  # genaue Bildzeiten; aus der Bildrate gerechnet läge der Sprung oft ein Bild daneben
def row(k):
    r = P[k]; hit = round(r["t"] * fps); idx = [max(0, hit + round(s * fps)) for s in STEPS]
    first = max(0, idx[0]); n = idx[-1] - first + 1
    sel = "+".join(f"eq(n\\,{i - first})" for i in sorted(set(idx)))
    raw = subprocess.run(["ffmpeg", "-v", "error", "-threads", "2", "-ss", f"{before(TIMES, first):.6f}", "-i", video, "-frames:v", str(len(set(idx))), "-vf", f"select='{sel}'", "-fps_mode", "passthrough", "-f", "rawvideo", "-pix_fmt", "bgr24", "-"], capture_output=True).stdout
    img = np.frombuffer(raw, np.uint8); img = img[: len(img) // (W * H * 3) * W * H * 3].reshape(-1, H, W, 3)
    B = {int(b[0]): b[1:] for b in r["kaesten"]}
    if B:
        fr = np.array(sorted(B)); cx = np.array([B[i][0] + B[i][2] / 2 for i in fr]); cy = np.array([B[i][1] + B[i][3] / 2 for i in fr])
        hgt = float(np.median([B[i][3] for i in fr])); size = int(min(H, max(2.2 * hgt, 0.13 * H)))
    out = []
    order = sorted(set(idx))
    for s, i in zip(STEPS, idx):
        if order.index(i) >= len(img): out.append(np.zeros((T, T, 3), np.uint8)); continue
        im = img[order.index(i)]
        if B:
            near = np.abs(fr - i) <= max(round(0.12 * fps), np.abs(fr - i).min())
            x, y = np.median(cx[near]), np.median(cy[near])
        else:
            size = int(H * 0.75) if r["seite"] == "vorn" else int(H * 0.45); x, y = W / 2, H * 0.62 if r["seite"] == "vorn" else H * 0.33
        x0, y0 = int(np.clip(x - size / 2, 0, W - size)), int(np.clip(y - size / 2, 0, H - size))
        part = im[y0:y0 + size, x0:x0 + size].copy()
        if "--test" in sys.argv and i in B:
            b = B[i]; cv2.rectangle(part, (int(b[0] - x0), int(b[1] - y0)), (int(b[0] + b[2] - x0), int(b[1] + b[3] - y0)), (0, 255, 0), 1)
        part = cv2.resize(part, (T, T), interpolation=cv2.INTER_AREA if size > T else cv2.INTER_CUBIC)
        cv2.putText(part, f"{s:+.2f}", (4, 16), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (0, 255, 255), 1)
        out.append(part)
    bar = np.zeros((22, T * len(STEPS), 3), np.uint8)
    cv2.putText(bar, f"Nr {k}   {r['t']:.2f} s   {r['seite']}" + ("" if B else "   (kein Kasten)"), (6, 16), cv2.FONT_HERSHEY_SIMPLEX, 0.55, (255, 255, 255), 1)
    return np.vstack([bar, np.hstack(out)])
with ThreadPoolExecutor(3) as ex:
    rows = list(ex.map(row, range(lo, min(hi, len(P)))))
for a in range(0, len(rows), ROWS):
    cv2.imwrite(f"{folder}/{lo + a:03d}.jpg", np.vstack(rows[a:a + ROWS]), [cv2.IMWRITE_JPEG_QUALITY, 85])
print(len(rows), "Schlaege")
