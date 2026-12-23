#!/usr/bin/env python3
"""Vergleichswerte für den Kotlin-Rechenkern (android/kern) aus den Python-Modulen erzeugen.

    python tools/kern_referenz.py            -> android/kern/src/test/resources/referenz.txt

Nach Änderungen an linking.py, trajectory.py oder shots.py neu erzeugen; der Kotlin-Test zeigt dann,
was im Port nachgezogen werden muss.
"""
from __future__ import annotations

import os
import sys

import numpy as np

_h = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(_h, ".."))

from ballistic.camera import Camera  # noqa: E402
from ballistic.court import HALF_LENGTH  # noqa: E402
from ballistic.linking import fuse_candidates, gravity_px, link_track, split_segments  # noqa: E402
from ballistic.shots import analyze_segments  # noqa: E402
from ballistic.synthetic import make_rally, observe  # noqa: E402

SHOTS = [((1.5, 5.0), 140, 0.15), ((-2.0, -10.0), 100, 0.2), ((3.0, 9.5), 115, -0.1), ((-1.0, -8.0), 85, 0.1), ((0.5, 9.0), 100, 0.2)]
CAMS = {"hoch": Camera.look_at([0, -HALF_LENGTH - 7.0, 3.5], [0, 2.0, 0], hfov_deg=70),
        "tief": Camera.look_at([0.3, -HALF_LENGTH - 6.3, 1.6], [0, 1.0, 0], hfov_deg=74)}


def f(x) -> str:
    return "-" if np.isnan(x) else f"{x:.4f}"


def scene(name: str, fps: float, seed: int, hide: float = 0.0) -> list[str]:
    """hide: so lange [s] vor und nach jedem Aufsprung hinten ist der Ball verdeckt."""
    cam = CAMS[name]
    rally = make_rally([0.5, -11.9, 2.7], SHOTS, fps=fps)
    uv = observe(cam, rally, noise_px=0.6, seed=seed)
    for s in rally.shots:
        if s.bounce_pos[1] > 0:
            uv[np.abs(rally.t - s.bounce_time) < hide] = np.nan
    rng = np.random.default_rng(seed)
    net, classic = [], []
    for p in np.round(uv, 4):
        c = [(900.0, 300.0)] + [tuple(np.round(q, 1)) for q in rng.uniform([0, 0], [1920, 1080], (rng.poisson(0.7), 2))]
        seen = not np.isnan(p[0])
        net.append(c + ([tuple(p)] if seen and rng.random() > 0.15 else []))
        classic.append([tuple(np.round(p + 0.3, 4))] if seen and rng.random() > 0.6 else [])
    track = link_track(fuse_candidates(net, classic), fps, min_gravity_px=gravity_px(cam))
    res = analyze_segments(cam, track, fps, split_segments(track, fps))
    out = [f"szene {name} {fps:.0f}", "kamera " + " ".join(repr(float(x)) for x in [cam.focal_px, *cam.R.ravel(), *cam.t])]
    for a, b, t in zip(net, classic, track):
        out.append("bild " + ";".join(f"{u:.4f},{v:.4f}" for u, v in a) + "|" + ";".join(f"{u:.4f},{v:.4f}" for u, v in b) + f"|{f(t[0])},{f(t[1])}")
    for e in res.events:
        call = "-" if e.call is None else f"{e.call.distance_m:.4f}"
        mean = "-" if e.metrics is None else f"{e.metrics.mean_kmh:.3f}"
        out.append(f"ereignis {e.kind.value} {e.t:.4f} " + " ".join(f"{x:.4f}" for x in e.pos) + f" {e.speed_kmh:.3f} {mean} {call}")
    return out


def main() -> None:
    path = os.path.join(_h, "..", "..", "android", "kern", "src", "test", "resources", "referenz.txt")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    lines = [x for s in (("hoch", 60.0, 1), ("hoch", 120.0, 2), ("tief", 30.0, 3), ("tief", 30.0, 4, 0.12)) for x in scene(*s)]
    with open(path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + "\n")
    print(len(lines), "Zeilen,", sum(x.startswith("ereignis") for x in lines), "Ereignisse")


if __name__ == "__main__":
    main()
