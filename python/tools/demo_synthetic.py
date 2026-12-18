#!/usr/bin/env python3
"""Komplette Kette ohne echtes Video: synthetische Ballwechsel -> Kamera ->
Pixel (mit Rauschen) -> Analyse -> Zählung -> ATP-Statistik.

    python tools/demo_synthetic.py
    python tools/demo_synthetic.py --write-example beispiel/   # CSV + calib.json zum Testen von analyze.py
"""
from __future__ import annotations

import argparse
import json
import os
import sys

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from ballistic.camera import Camera  # noqa: E402
from ballistic.court import COURT_KEYPOINTS, HALF_LENGTH, Side  # noqa: E402
from ballistic.io import write_track_csv  # noqa: E402
from ballistic.rally import RallyOutcome, interpret_rally  # noqa: E402
from ballistic.scoring import Match, MatchConfig  # noqa: E402
from ballistic.stats import compute_stats, format_stats  # noqa: E402
from ballistic.synthetic import make_rally, observe  # noqa: E402
from ballistic.trajectory import analyze_track  # noqa: E402

CAM = Camera.look_at([0, -HALF_LENGTH - 7.0, 3.5], [0, 2.0, 0], hfov_deg=70)

# (Ziel-Aufsprung, km/h, Spin) je Schlag; Aufschlag zuerst
RALLIES = [
    # Deuce: Ballwechsel, Gegner gewinnt mit Slice
    [((-1.0, 5.5), 175, 0.0), ((1.5, -9.0), 105, 0.2), ((-3.0, 9.5), 120, 0.25), ((0.5, -8.0), 80, -0.15)],
    [((1.2, 6.6), 185, 0.0)],  # Ad: 1. Aufschlag 20 cm lang
    [((1.5, 5.0), 140, 0.15), ((-2.0, -10.0), 100, 0.2), ((4.4, 10.5), 125, 0.2)],  # 2. Aufschlag, Ball knapp seitlich aus
    [((-3.6, 5.6), 190, 0.0)],  # Deuce: Ass nach außen
]


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--write-example")
    a = ap.parse_args()

    m = Match(MatchConfig(player_names=("Du", "Gegner")))
    for k, spec in enumerate(RALLIES):
        server_side = m.side_of(m.server)
        assert server_side is Side.NEAR  # Demo: ein Aufschlagspiel von der Kameraseite
        # Aufschläger steht rechts (Deuce) bzw. links (Ad) der Mitte
        x0 = 0.5 if m.serve_side.value == "deuce" else -0.5
        rally = make_rally([x0, -11.9, 2.7], spec, fps=60)
        uv = observe(CAM, rally, noise_px=1.0, seed=k)
        res = analyze_track(CAM, rally.t, uv)
        rr = interpret_rally(res.events, server_side, m.serve_side, {Side.NEAR: m.near_player, Side.FAR: 1 - m.near_player})
        print(f"Ballwechsel {k + 1} ({m.score_text()}, {m.serve_number}. Aufschlag): {rr.outcome.value} – {rr.reason}")
        for s in rr.shots:
            print(f"    Spieler {s.player + 1}: {s.stroke.value:7s} {s.spin.value:8s} {(s.speed_kmh or 0):4.0f} km/h"
                  f"  -> {s.bounce_xy and tuple(round(c, 2) for c in s.bounce_xy)} {s.result}")
        if rr.outcome is RallyOutcome.FAULT:
            m.fault(rr.shots[0])
        elif rr.outcome is RallyOutcome.POINT:
            winner = m.near_player if rr.winner_side is Side.NEAR else 1 - m.near_player
            m.point(winner, rr.end, shots=rr.shots)
        if a.write_example and k == 0:
            os.makedirs(a.write_example, exist_ok=True)
            write_track_csv(os.path.join(a.write_example, "ball.csv"), np.arange(len(rally.t)), uv)
            pts = {n: CAM.project([xy])[0].tolist() for n, xy in COURT_KEYPOINTS.items()
                   if CAM.is_visible([xy])[0]}
            with open(os.path.join(a.write_example, "punkte.json"), "w") as f:
                json.dump(pts, f, indent=1)
    print("\nStand:", m.score_text(), "\n")
    print(format_stats(compute_stats(m.points, m.games, m.config.player_names)))


if __name__ == "__main__":
    main()
