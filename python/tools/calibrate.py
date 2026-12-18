#!/usr/bin/env python3
"""Platz kalibrieren: Linienkreuzungen in einem Videobild anklicken.

    python tools/calibrate.py --video match.mp4 --frame 100 --out calib.json
    python tools/calibrate.py --points punkte.json --size 1920 1080 --out calib.json

Interaktiv (braucht opencv-python mit GUI, nicht "headless"):
    Linksklick = Punkt setzen   s = Punkt überspringen (nicht sichtbar)
    u = letzten Punkt zurück    q / Enter = fertig (mind. 4 Punkte, besser 8+)

Tipp: Punkte auf beiden Platzhälften wählen, möglichst weit auseinander.
Die Genauigkeit der fernen Punkte bestimmt die In/Out-Genauigkeit hinten.
"""
from __future__ import annotations

import argparse
import json
import os
import sys

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from ballistic.court import COURT_KEYPOINTS, COURT_LINES  # noqa: E402
from ballistic.io import Calibration  # noqa: E402

ORDER = [
    "near_left_singles", "near_right_singles", "near_left_doubles", "near_right_doubles",
    "near_service_left", "near_service_T", "near_service_right",
    "far_service_left", "far_service_T", "far_service_right",
    "far_left_singles", "far_right_singles", "far_left_doubles", "far_right_doubles",
]


def draw_overlay(img, calib: Calibration):
    import cv2

    out = img.copy()
    for (x0, y0), (x1, y1) in COURT_LINES:
        xs = np.linspace(x0, x1, 30)
        ys = np.linspace(y0, y1, 30)
        uv = calib.camera.project(np.c_[xs, ys, np.zeros(30)])
        pts = uv[calib.camera.is_visible(np.c_[xs, ys, np.zeros(30)])].astype(np.int32)
        if len(pts) > 1:
            cv2.polylines(out, [pts], False, (0, 255, 255), 2, cv2.LINE_AA)
    for n, (u, v) in calib.points.items():
        cv2.circle(out, (int(u), int(v)), 6, (0, 0, 255), 2)
    return out


def click_points(img) -> dict[str, tuple[float, float]]:
    import cv2

    pts: dict[str, tuple[float, float]] = {}
    i = 0
    clicked: list[tuple[float, float]] = []

    def on_mouse(ev, x, y, flags, param):
        if ev == cv2.EVENT_LBUTTONDOWN:
            clicked.append((float(x), float(y)))

    win = "Kalibrierung"
    cv2.namedWindow(win, cv2.WINDOW_NORMAL)
    cv2.setMouseCallback(win, on_mouse)
    history: list[str] = []
    while i < len(ORDER):
        name = ORDER[i]
        view = img.copy()
        for n, (u, v) in pts.items():
            cv2.circle(view, (int(u), int(v)), 6, (0, 0, 255), 2)
        cv2.putText(view, f"Klicke: {name}   (s=ueberspringen, u=zurueck, q=fertig)", (20, 40),
                    cv2.FONT_HERSHEY_SIMPLEX, 0.9, (0, 255, 255), 2)
        cv2.imshow(win, view)
        k = cv2.waitKey(30) & 0xFF
        if clicked:
            pts[name] = clicked.pop()
            history.append(name)
            i += 1
        elif k == ord("s"):
            history.append("")
            i += 1
        elif k == ord("u") and history:
            last = history.pop()
            pts.pop(last, None)
            i -= 1
        elif k in (ord("q"), 13) and len(pts) >= 4:
            break
    cv2.destroyWindow(win)
    return pts


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--video")
    ap.add_argument("--image")
    ap.add_argument("--frame", type=int, default=0)
    ap.add_argument("--points", help="JSON {punktname: [u, v]} statt Klicken")
    ap.add_argument("--size", type=int, nargs=2, metavar=("W", "H"), help="Bildgröße (nur mit --points ohne Bild)")
    ap.add_argument("--out", default="calib.json")
    a = ap.parse_args()

    img = None
    if a.video or a.image:
        import cv2

        if a.video:
            cap = cv2.VideoCapture(a.video)
            cap.set(cv2.CAP_PROP_POS_FRAMES, a.frame)
            ok, img = cap.read()
            if not ok:
                sys.exit("Frame konnte nicht gelesen werden")
        else:
            img = cv2.imread(a.image)
    if a.points:
        with open(a.points, encoding="utf-8") as f:
            pts = {k: tuple(v) for k, v in json.load(f).items()}
    elif img is not None:
        pts = click_points(img)
    else:
        sys.exit("--video/--image oder --points angeben")
    if img is not None:
        h, w = img.shape[:2]
    elif a.size:
        w, h = a.size
    else:
        sys.exit("--size W H angeben")

    calib = Calibration.from_points(pts, w, h)
    calib.save(a.out)
    c = calib.camera.center
    print(f"{len(pts)} Punkte, Reprojektionsfehler max {calib.reprojection_error_px:.2f} px")
    print(f"Kamera geschätzt: {abs(c[1]) - 11.885:.1f} m hinter der Grundlinie, {c[2]:.2f} m hoch, "
          f"seitlich {c[0]:+.1f} m, Bildwinkel {calib.camera.hfov_deg:.0f}°")
    if calib.reprojection_error_px > 3:
        print("⚠ Reprojektionsfehler > 3 px: Punkte prüfen (falscher Name? Linsenverzeichnung?)")
    print("gespeichert:", a.out)
    if img is not None:
        import cv2

        ov = os.path.splitext(a.out)[0] + "_overlay.jpg"
        cv2.imwrite(ov, draw_overlay(img, calib))
        print("Kontrollbild:", ov)


if __name__ == "__main__":
    main()
