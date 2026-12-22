"""Kontrollvideo: Platzlinien, Ballspur, Schlag-Kennzahlen und In/Out ins Bild zeichnen."""
from __future__ import annotations

import subprocess

import cv2
import numpy as np

from ballistic.court import COURT_LINES, Side
from ballistic.shots import call_text

W, H = 1280, 720


def _put(img, txt, org, col=(255, 255, 255), s=0.7):
    for c, th in (((0, 0, 0), 4), (col, 2)):
        cv2.putText(img, txt, org, cv2.FONT_HERSHEY_SIMPLEX, s, c, th, cv2.LINE_AA)


def _shot_lines(h):
    where = "vorn" if h.side is Side.NEAR else "hinten"
    m = h.metrics
    out = [(f"{'Aufschlag' if h.serve else 'Schlag'} ({where}{', geschaetzt' if h.estimated else ''})" + (f" - {m.spin_label}" if m else ""), 0.75, (255, 255, 255))]
    if m:
        out.append((f"Abflug {m.launch_kmh:.0f} km/h", 1.0, (0, 255, 255)))
        out.append((f"O {m.mean_kmh:.0f} km/h   Aufsprung {m.landing_kmh:.0f} km/h", 0.65, (255, 255, 255)))
        b = m.behind_baseline_m
        out.append((f"Treffpunkt {m.hit_height_m:.1f} m hoch, " + (f"{b:.1f} m hinter Grundlinie" if b >= 0 else f"{-b:.1f} m im Feld"), 0.6, (255, 255, 255)))
        if m.net_clearance_m is not None:
            out.append((f"Netz: {abs(m.net_clearance_m):.2f} m {'drueber' if m.net_clearance_m >= 0 else 'zu tief'}", 0.6, (255, 255, 255)))
    return out


def render(video, out, cam, lens, uv, res, fps, start=0, stop=None):
    cap = cv2.VideoCapture(video)
    sc = W / cap.get(cv2.CAP_PROP_FRAME_WIDTH)

    def img_pt(p3):
        return lens.distort(cam.project(np.atleast_2d(p3))) * sc

    lines = [img_pt(np.c_[np.linspace(a[0], b[0], 40), np.linspace(a[1], b[1], 40), np.zeros(40)]).astype(np.int32) for a, b in COURT_LINES]
    ff = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgr24", "-s", f"{W}x{H}", "-r", str(fps), "-i", "-",
                           "-c:v", "libx264", "-preset", "veryfast", "-crf", "25", "-pix_fmt", "yuv420p", out], stdin=subprocess.PIPE)
    i = 0
    while stop is None or i < stop:
        ok, img = cap.read()
        if not ok:
            break
        if i >= start:
            img = cv2.resize(img, (W, H), interpolation=cv2.INTER_AREA)
            cv2.polylines(img, lines, False, (0, 200, 255), 1, cv2.LINE_AA)
            for j in range(max(0, i - 12), i + 1):
                if not np.isnan(uv[j, 0]):
                    p = tuple(int(q) for q in uv[j] * sc)
                    cv2.circle(img, p, 5 if j == i else 2, (0, 255, 255), 2 if j == i else -1, cv2.LINE_AA)
            act = [h for h in res.hits if 0 <= i / fps - h.t < 2.5]
            if act:
                rows, x0, y0 = _shot_lines(act[-1]), W - 430, 60
                box = img[y0 - 30 : y0 + 32 * len(rows) - 8, x0 - 12 : W - 10]
                box[:] = (box * 0.55).astype(np.uint8)
                for k, (tx, sz, col) in enumerate(rows):
                    _put(img, tx, (x0, y0 + 32 * k), col, sz)
            for b in res.bounces:
                if 0 <= i / fps - b.t < 2.5:
                    q, col = img_pt(b.pos)[0].astype(int), (0, 200, 255) if b.call.is_close else (0, 220, 0) if b.call.is_in else (0, 0, 255)
                    cv2.ellipse(img, (int(q[0]), int(q[1])), (14, 5), 0, 0, 360, col, 2, cv2.LINE_AA)
                    word = call_text(b.call)
                    _put(img, word, (int(q[0]) + 16, int(q[1]) + 5), col)
                    if i / fps - b.t < 1.6:
                        _put(img, f"Aufsprung {b.area}: {word} ({b.call.distance_m * 100:+.0f} cm zur Linie)", (30, H - 25), col)
            ff.stdin.write(img.tobytes())
        i += 1
    ff.stdin.close()
    ff.wait()
