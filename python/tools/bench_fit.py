#!/usr/bin/env python3
"""Tempo und Genauigkeit des 3D-Fits auf synthetischen Ballwechseln (Wahrheit bekannt).

    python tools/bench_fit.py [--fps 60 120] [--seeds 2]
"""
from __future__ import annotations

import argparse
import os
import sys
import time

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
sys.path.insert(0, os.path.dirname(__file__))

from ballistic import physics  # noqa: E402
from ballistic.synthetic import make_rally, observe  # noqa: E402
from ballistic.trajectory import analyze_track  # noqa: E402
from demo_synthetic import CAM, RALLIES  # noqa: E402


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--fps", type=float, nargs="+", default=[60.0, 120.0])
    ap.add_argument("--seeds", type=int, default=2)
    ap.add_argument("--keep", type=float, nargs=2, metavar=("SENKRECHT", "WAAGERECHT"),
                    help="Tempo-Anteil nach dem Aufsprung in der Simulation (Sand ~0.85 0.55, Rasen ~0.65 0.8)")
    a = ap.parse_args()
    if a.keep:
        physics.RESTITUTION_Z, physics.HORIZONTAL_RETENTION = a.keep
    for fps in a.fps:
        secs, dv, db, n_true, n_b, n_h, extra = 0.0, [], [], 0, 0, 0, 0
        for k, spec in enumerate(RALLIES):
            rally = make_rally([0.5 if k % 2 == 0 else -0.5, -11.9, 2.7], spec, fps=fps)
            for seed in range(a.seeds):
                uv = observe(CAM, rally, noise_px=1.0, seed=100 * seed + k)
                t0 = time.perf_counter()
                res = analyze_track(CAM, rally.t, uv)
                secs += time.perf_counter() - t0
                n_true += len(rally.shots)
                extra += max(0, len(res.bounces) - len(rally.shots))
                for s in rally.shots:
                    b = [e for e in res.bounces if abs(e.t - s.bounce_time) < 0.05]
                    h = [e for e in res.hits if abs(e.t - s.hit_time) < 0.08]
                    if b:
                        n_b += 1
                        db.append(np.linalg.norm(b[0].pos[:2] - s.bounce_pos[:2]) * 100)
                    if h:
                        n_h += 1
                        dv.append(abs(h[0].speed_kmh / s.launch_speed_kmh - 1) * 100)
        n = len(RALLIES) * a.seeds
        print(f"{fps:.0f} fps: {secs / n:6.2f} s je Ballwechsel | Aufsprünge {n_b}/{n_true} (+{extra} falsch), "
              f"Fehler median {np.median(db):.1f} / max {np.max(db):.1f} cm | "
              f"Schläge {n_h}/{n_true}, Tempo-Fehler median {np.median(dv):.1f} / max {np.max(dv):.1f} %")


if __name__ == "__main__":
    main()
