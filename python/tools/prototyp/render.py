"""Kontrollvideo: Platzlinien, Ballspur, Schlag-Kennzahlen und In/Out ins Bild zeichnen."""
from __future__ import annotations

import subprocess

import cv2
import numpy as np

from ballistic.camera_motion import rotated
from ballistic.court import COURT_LINES, HALF_LENGTH, Side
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


SERVE, NEAR, FAR = (60, 150, 255), (90, 220, 120), (255, 190, 90)  # Farben (BGR): Aufschlag, vorn, hinten


def court_map(res, t: float, scale: float = 11.0, last_s: float | None = None) -> np.ndarray:
    """Platz von oben (Kamera unten). Linie = Schlag, Punkt = Aufsprung, Farbe = wer geschlagen hat.
    Punktform: gefüllt = IN, Kreuz = OUT, Ring = zu knapp. `last_s`: nur Schläge der letzten Sekunden."""
    aa, half_w, half_l = 3, 7.5, HALF_LENGTH + 4.0
    k = scale * aa

    def px(x, y):
        x, y = np.clip(x, -half_w + 0.3, half_w - 0.3), np.clip(y, -half_l + 0.3, half_l - 0.3)
        return int((x + half_w) * k), int((half_l - y) * k)

    img = np.full((int(2 * half_l * k), int(2 * half_w * k), 3), (52, 44, 38), np.uint8)
    cv2.rectangle(img, px(-5.485, HALF_LENGTH), px(5.485, -HALF_LENGTH), (112, 84, 58), -1)
    for a, b in COURT_LINES:
        cv2.line(img, px(*a), px(*b), (225, 225, 225), aa, cv2.LINE_AA)
    cv2.line(img, px(-6.4, 0), px(6.4, 0), (255, 255, 255), 2 * aa, cv2.LINE_AA)
    shown = [(h, b) for h, b in res.shots() if h.t <= t and (last_s is None or t - h.t < last_s)]
    r = max(3, int(0.42 * scale)) * aa
    for i, (h, b) in enumerate(shown):
        col, newest = SERVE if h.serve else NEAR if h.side is Side.NEAR else FAR, i == len(shown) - 1
        if b is not None and b.t <= t:
            cv2.line(img, px(*h.pos[:2]), px(*b.pos[:2]), col, (2 if newest else 1) * aa, cv2.LINE_AA)
    # Aufsprünge ohne erkannten Schlag bleiben neutral grau
    owner = {id(b): h for h, b in res.shots() if b is not None}
    for b in res.bounces:
        if b.t > t or (last_s is not None and t - b.t >= last_s):
            continue
        h, c = owner.get(id(b)), px(*b.pos[:2])
        col = (200, 200, 200) if h is None else SERVE if h.serve else NEAR if h.side is Side.NEAR else FAR
        if b.call.is_close:
            cv2.circle(img, c, r, col, 2 * aa, cv2.LINE_AA)
        elif b.call.is_in:
            cv2.circle(img, c, r, col, -1, cv2.LINE_AA)
            cv2.circle(img, c, r, (255, 255, 255), aa, cv2.LINE_AA)
        else:
            for d in (-1, 1):
                cv2.line(img, (c[0] - r, c[1] - d * r), (c[0] + r, c[1] + d * r), col, 3 * aa, cv2.LINE_AA)
    return cv2.resize(img, None, fx=1 / aa, fy=1 / aa, interpolation=cv2.INTER_AREA)


def render(video, out, cam, lens, uv, res, fps, start=0, stop=None, turn=None):
    cap = cv2.VideoCapture(video)
    sc = W / cap.get(cv2.CAP_PROP_FRAME_WIDTH)

    now = cam

    def img_pt(p3):
        return lens.distort(now.project(np.atleast_2d(p3))) * sc

    def court():
        return [img_pt(np.c_[np.linspace(a[0], b[0], 40), np.linspace(a[1], b[1], 40), np.zeros(40)]).astype(np.int32) for a, b in COURT_LINES]

    lines = court()
    ff = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgr24", "-s", f"{W}x{H}", "-r", str(fps), "-i", "-",
                           "-c:v", "libx264", "-preset", "veryfast", "-crf", "25", "-pix_fmt", "yuv420p", out], stdin=subprocess.PIPE)
    i = 0
    while stop is None or i < stop:
        ok, img = cap.read()
        if not ok:
            break
        if i >= start:
            img = cv2.resize(img, (W, H), interpolation=cv2.INTER_AREA)
            if turn is not None and i < len(turn):
                now = rotated(cam, turn[i])
                lines = court()
            cv2.polylines(img, lines, False, (0, 200, 255), 1, cv2.LINE_AA)
            for j in range(max(0, i - 12), i + 1):
                if not np.isnan(uv[j, 0]):
                    p = tuple(int(q) for q in uv[j] * sc)
                    cv2.circle(img, p, 5 if j == i else 2, (0, 255, 255), 2 if j == i else -1, cv2.LINE_AA)
            m = court_map(res, i / fps, last_s=20.0)
            y1, x1 = H - 60 - m.shape[0], 20
            img[y1 : y1 + m.shape[0], x1 : x1 + m.shape[1]] = cv2.addWeighted(m, 0.88, img[y1 : y1 + m.shape[0], x1 : x1 + m.shape[1]], 0.12, 0)
            act = [h for h in res.hits if 0 <= i / fps - h.t < 2.5]
            if act:
                rows, x0, y0 = _shot_lines(act[-1]), 32, 60
                box = img[y0 - 30 : y0 + 32 * len(rows) - 8, x0 - 12 : x0 + 410]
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
