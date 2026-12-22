"""Einfaches radiales Linsenmodell in Pixeln (nötig bei Weitwinkel).

u = c + (d - c)(1 + k1 r^2 + k2 r^4), r = |d - c| / R, R = halbe Bilddiagonale.
d = Pixel im Originalbild (verzeichnet), u = entzerrter Pixel (Lochkamera)."""
from __future__ import annotations

import numpy as np


class Lens:
    def __init__(self, k1: float, k2: float, w: int, h: int):
        self.k1, self.k2 = float(k1), float(k2)
        self.c = np.array([w / 2, h / 2])
        self.R = float(np.hypot(w / 2, h / 2))

    def undistort(self, pts) -> np.ndarray:
        d = np.asarray(pts, float) - self.c
        r2 = (d**2).sum(-1, keepdims=True) / self.R**2
        return self.c + d * (1 + self.k1 * r2 + self.k2 * r2**2)

    def distort(self, pts) -> np.ndarray:
        d = np.asarray(pts, float) - self.c
        x = d.copy()
        for _ in range(30):
            r2 = (x**2).sum(-1, keepdims=True) / self.R**2
            x = d / (1 + self.k1 * r2 + self.k2 * r2**2)
        return self.c + x
