"""Wie hoch der Ball beim Aufschlag getroffen wurde. Vorlage für Abschlaghoehe.kt.

Der Sehstrahl zum Ball im Augenblick des Treffens schneidet die Ebene über der Grundlinie, dort stehen Aufschläger. Der Treffpunkt aus shots.py taugt
dafür nicht: Seine Höhe ist mit 2,7 m angenommen. Steht der Spieler 0,3 m weiter vorn oder hinten, macht das je nach Kamera 1 bis 7 cm aus.
"""
from __future__ import annotations

from typing import Optional

import numpy as np

from .camera import Camera
from .court import HALF_LENGTH, Side

DEPTH = HALF_LENGTH - 0.135  # m; getroffen wird knapp vor der Grundlinie
WINDOW = 0.16  # s vor und nach dem Treffen, aus denen der Ort des Balls kommt
GAP_FRAMES, GAP = 2.6, 0.06  # Bilder oder s; so nah am Treffen muss der Ball zu sehen sein
AGREE = 0.4  # m; so weit dürfen davor und danach auseinanderliegen
POSSIBLE = (1.8, 3.6)  # m


def serve_height(uv: np.ndarray, fps: float, camera: Camera, t: float, side: Side) -> Optional[float]:
    """uv: Ball je Bild, entzerrt und auf die Kalibrierung gedreht, NaN: nicht gesehen. t: Treffen [s]. None: Er war dort nicht gut genug zu sehen."""
    k = np.arange(max(0, int(np.floor((t - WINDOW) * fps))), min(len(uv) - 1, int(np.floor((t + WINDOW) * fps)) + 1) + 1)
    k = k[~np.isnan(uv[k, 0])]
    y, heights = DEPTH if side is Side.FAR else -DEPTH, []
    for q in (k[k / fps <= t + 0.25 / fps], k[k / fps >= t - 0.25 / fps]):  # Bahn davor und danach, jeweils bis zum Treffen verlängert
        x = q / fps - t
        if len(q) < 3 or np.abs(x).min() > max(GAP_FRAMES / fps, GAP):
            continue
        path = np.polynomial.polynomial.polyfit(x, uv[q], 1 if len(q) < 5 else 2)
        if np.abs(np.polynomial.polynomial.polyval(x, path).T - uv[q]).max() > camera.height / 60:
            continue
        d = camera.R.T @ np.linalg.solve(camera.K, [*path[0], 1.0])
        far = (y - camera.center[1]) / d[1]
        if far > 0:
            heights.append(camera.center[2] + far * d[2])
    if not heights or max(heights) - min(heights) > AGREE:
        return None
    z = float(np.mean(heights))
    return z if POSSIBLE[0] <= z <= POSSIBLE[1] else None
