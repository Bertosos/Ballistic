#!/usr/bin/env python3
"""Ballspur eines Ballwechsels auswerten: Aufsprünge, In/Out, Schläge, Tempo, Spin.

    python tools/analyze.py --calib calib.json --track ball.csv --fps 60
    python tools/analyze.py --calib calib.json --track ball.csv --fps 60 \
        --video match.mp4 --out overlay.mp4          # Kontrollvideo (opencv)

ball.csv: TrackNet-Format (Frame,Visibility,X,Y) oder frame,u,v.
--serve-half: von welcher Seite aufgeschlagen wird (deuce = Einstand, ad = Vorteil).
"""
from __future__ import annotations

import argparse
import os
import sys

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from ballistic.court import COURT_LINES, CourtHalf, Side  # noqa: E402
from ballistic.io import Calibration, read_track_csv  # noqa: E402
from ballistic.rally import interpret_rally, side_of_y  # noqa: E402
from ballistic.trajectory import EventKind, analyze_track  # noqa: E402


def describe(res, rr) -> str:
    lines = []
    for e in res.events:
        x, y, z = e.pos
        if e.kind is EventKind.BOUNCE:
            lines.append(f"  {e.t:7.3f}s  Aufsprung  x={x:+.2f} m  y={y:+.2f} m")
        else:
            spin = "" if e.spin_cl is None else f"  Spin {e.spin_cl:+.2f}"
            lines.append(f"  {e.t:7.3f}s  Schlag     ({side_of_y(y).value}, Höhe {z:.1f} m)  "
                         f"{e.speed_kmh:.0f} km/h{spin}")
    lines.append("")
    for i, s in enumerate(rr.shots):
        b = "-" if s.bounce_xy is None else f"({s.bounce_xy[0]:+.2f}, {s.bounce_xy[1]:+.2f}) {s.result}"
        lines.append(f"  Schlag {i + 1}: Spieler {s.player + 1} {s.stroke.value:8s} {s.spin.value:8s} "
                     f"{(s.speed_kmh or 0):5.0f} km/h  Aufsprung {b}")
    win = "" if rr.winner_side is None else f", Punkt für Seite {rr.winner_side.value}"
    lines.append(f"\nErgebnis: {rr.outcome.value}{win}, {rr.end.value} – {rr.reason}")
    return "\n".join(lines)


def render(video, out, calib, t, uv, res, fps):
    import cv2

    cap = cv2.VideoCapture(video)
    w, h = calib.image_size
    vw = cv2.VideoWriter(out, cv2.VideoWriter_fourcc(*"mp4v"), fps, (w, h))
    cam = calib.camera
    bounces = [e for e in res.events if e.kind is EventKind.BOUNCE]
    hits = [e for e in res.events if e.kind is EventKind.HIT]
    for i in range(len(t)):
        ok, img = cap.read()
        if not ok:
            break
        for (x0, y0), (x1, y1) in COURT_LINES:
            a = cam.project([[x0, y0, 0]])[0].astype(int)
            b = cam.project([[x1, y1, 0]])[0].astype(int)
            cv2.line(img, tuple(a), tuple(b), (0, 200, 255), 1, cv2.LINE_AA)
        for j in range(max(0, i - 8), i + 1):
            if not np.isnan(uv[j, 0]):
                cv2.circle(img, (int(uv[j, 0]), int(uv[j, 1])), 3, (0, 255, 255), -1)
        for b in bounces:
            if b.t <= t[i]:
                p = cam.project([b.pos])[0].astype(int)
                cv2.circle(img, tuple(p), 7, (0, 255, 0), 2)
        last = [hh for hh in hits if hh.t <= t[i]]
        if last:
            cv2.putText(img, f"{last[-1].speed_kmh:.0f} km/h", (30, 60), cv2.FONT_HERSHEY_SIMPLEX, 1.5,
                        (255, 255, 255), 3)
        vw.write(img)
    vw.release()
    print("Kontrollvideo:", out)


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--calib", required=True)
    ap.add_argument("--track", required=True)
    ap.add_argument("--fps", type=float)
    ap.add_argument("--serve-half", choices=["deuce", "ad"], default="deuce")
    ap.add_argument("--video")
    ap.add_argument("--out")
    a = ap.parse_args()

    calib = Calibration.load(a.calib)
    t, uv = read_track_csv(a.track, a.fps)
    res = analyze_track(calib.camera, t, uv)
    hits = res.hits
    if not hits:
        print("Kein Schlag erkannt.")
        return
    server_side = side_of_y(hits[0].pos[1])
    rr = interpret_rally(res.events, server_side, CourtHalf(a.serve_half), {Side.NEAR: 0, Side.FAR: 1})
    print(describe(res, rr))
    if a.video and a.out:
        render(a.video, a.out, calib, t, res.events and uv, res, a.fps or 1 / np.median(np.diff(t)))


if __name__ == "__main__":
    main()
