"""Einfaches radiales Linsenmodell in Pixeln: u = c + (d - c)(1 + k1 r^2 + k2 r^4), r = |d - c| / R."""
import numpy as np
class Lens:
    def __init__(self, k1, k2, w, h):
        self.k1, self.k2 = k1, k2; self.c = np.array([w / 2, h / 2]); self.R = np.hypot(w / 2, h / 2)
    def undistort(self, pts):
        p = np.asarray(pts, float); d = p - self.c; r2 = (d ** 2).sum(-1, keepdims=True) / self.R ** 2
        return self.c + d * (1 + self.k1 * r2 + self.k2 * r2 ** 2)
    def distort(self, pts):
        u = np.asarray(pts, float); d = u - self.c; x = d.copy()
        for _ in range(30):
            r2 = (x ** 2).sum(-1, keepdims=True) / self.R ** 2
            x = d / (1 + self.k1 * r2 + self.k2 * r2 ** 2)
        return self.c + x
