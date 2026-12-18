"""Lochkamera-Modell: Projektion 3D -> Bild, Rückprojektion auf Ebenen,
Rekonstruktion der vollen Kamera (Brennweite + Pose) aus der Platz-Homographie.

Welt = Platzkoordinaten aus court.py plus z (Höhe). Bildkoordinaten in Pixeln,
u nach rechts, v nach unten.
"""
from __future__ import annotations

from dataclasses import dataclass

import numpy as np


@dataclass
class Camera:
    K: np.ndarray  # 3x3 Intrinsik
    R: np.ndarray  # 3x3 Welt -> Kamera
    t: np.ndarray  # 3   Welt -> Kamera
    width: int
    height: int

    # ---- Konstruktion ------------------------------------------------------
    @classmethod
    def look_at(
        cls,
        position,
        target,
        hfov_deg: float,
        width: int = 1920,
        height: int = 1080,
    ) -> "Camera":
        pos = np.asarray(position, float)
        fwd = np.asarray(target, float) - pos
        fwd /= np.linalg.norm(fwd)
        world_up = np.array([0.0, 0.0, 1.0])
        right = np.cross(fwd, world_up)
        right /= np.linalg.norm(right)
        down = np.cross(fwd, right)
        R = np.vstack([right, down, fwd])
        t = -R @ pos
        f = (width / 2) / np.tan(np.radians(hfov_deg) / 2)
        K = np.array([[f, 0, width / 2], [0, f, height / 2], [0, 0, 1.0]])
        return cls(K, R, t, width, height)

    @property
    def P(self) -> np.ndarray:
        return self.K @ np.c_[self.R, self.t]

    @property
    def center(self) -> np.ndarray:
        return -self.R.T @ self.t

    @property
    def focal_px(self) -> float:
        return float(self.K[0, 0])

    @property
    def hfov_deg(self) -> float:
        return float(np.degrees(2 * np.arctan(self.width / 2 / self.K[0, 0])))

    # ---- Projektion --------------------------------------------------------
    def project(self, X) -> np.ndarray:
        X = np.atleast_2d(np.asarray(X, float))
        if X.shape[1] == 2:
            X = np.c_[X, np.zeros(len(X))]
        x = np.c_[X, np.ones(len(X))] @ self.P.T
        return x[:, :2] / x[:, 2:3]

    def depth(self, X) -> np.ndarray:
        X = np.atleast_2d(np.asarray(X, float))
        if X.shape[1] == 2:
            X = np.c_[X, np.zeros(len(X))]
        return (X @ self.R.T + self.t)[:, 2]

    def is_visible(self, X, margin_px: float = 0.0) -> np.ndarray:
        uv = self.project(X)
        z = self.depth(X)
        return (
            (z > 0)
            & (uv[:, 0] >= margin_px)
            & (uv[:, 0] <= self.width - margin_px)
            & (uv[:, 1] >= margin_px)
            & (uv[:, 1] <= self.height - margin_px)
        )

    def ray(self, uv) -> tuple[np.ndarray, np.ndarray]:
        """Sehstrahlen (Ursprung, Richtungen) für Pixel uv."""
        uv = np.atleast_2d(np.asarray(uv, float))
        d_cam = np.c_[uv, np.ones(len(uv))] @ np.linalg.inv(self.K).T
        d_world = d_cam @ self.R  # R^T * d
        d_world /= np.linalg.norm(d_world, axis=1, keepdims=True)
        return self.center, d_world

    def backproject_to_height(self, uv, z: float = 0.0) -> np.ndarray:
        """Schnittpunkt der Sehstrahlen mit der Ebene Höhe z -> (x, y).

        Wichtig für den Aufsprung: Der Ballmittelpunkt ist beim Bodenkontakt
        ~3,3 cm über dem Boden. Wer ihn mit der Boden-Homographie (z=0)
        projiziert, verschiebt den Punkt systematisch von der Kamera weg.
        """
        c, d = self.ray(uv)
        s = (z - c[2]) / d[:, 2]
        return (c[None, :] + s[:, None] * d)[:, :2]

    def ground_homography(self) -> np.ndarray:
        """H mit Bildpunkt ~ H @ (x, y, 1) für Punkte am Boden."""
        P = self.P
        H = P[:, [0, 1, 3]]
        return H / H[2, 2]

    # ---- Rekonstruktion aus Homographie -------------------------------------
    @classmethod
    def from_ground_homography(
        cls, H_court_to_img: np.ndarray, width: int, height: int
    ) -> "Camera":
        """Brennweite und Pose aus der Boden-Homographie schätzen.

        Annahmen: Hauptpunkt in Bildmitte, quadratische Pixel, keine
        Verzeichnung (bei Handy-Videos durch die Kamera-Software bereits
        weitgehend korrigiert). Zwei Bedingungen (r1 ⟂ r2, |r1| = |r2|)
        liefern die Brennweite.
        """
        cx, cy = width / 2, height / 2
        T = np.array([[1, 0, -cx], [0, 1, -cy], [0, 0, 1.0]])
        H = T @ H_court_to_img
        h = H
        estimates = []
        den1 = h[2, 0] * h[2, 1]
        if abs(den1) > 1e-12:
            f2 = -(h[0, 0] * h[0, 1] + h[1, 0] * h[1, 1]) / den1
            if f2 > 0:
                estimates.append((abs(den1), f2))
        den2 = h[2, 1] ** 2 - h[2, 0] ** 2
        if abs(den2) > 1e-12:
            f2 = (h[0, 0] ** 2 + h[1, 0] ** 2 - h[0, 1] ** 2 - h[1, 1] ** 2) / den2
            if f2 > 0:
                estimates.append((abs(den2), f2))
        if not estimates:
            raise ValueError("Brennweite nicht bestimmbar (Kamera zu frontal zum Platz?)")
        # besser konditionierte Schätzung bevorzugen
        f = float(np.sqrt(max(estimates)[1]))
        K = np.array([[f, 0, cx], [0, f, cy], [0, 0, 1.0]])
        M = np.linalg.inv(K) @ H_court_to_img
        lam = 1.0 / np.linalg.norm(M[:, 0])
        if (lam * M[:, 2])[2] < 0:  # Platz muss vor der Kamera liegen
            lam = -lam
        r1 = lam * M[:, 0]
        r2 = lam * M[:, 1]
        r3 = np.cross(r1, r2)
        U, _, Vt = np.linalg.svd(np.c_[r1, r2, r3])
        R = U @ Vt
        if np.linalg.det(R) < 0:
            R = -R
        t = lam * M[:, 2]
        return cls(K, R, t, width, height)


def ground_error_jacobian(cam: Camera, xy) -> np.ndarray:
    """d(x,y)/d(u,v) [m/px] an Bodenpunkt xy: wie stark 1 Pixel Fehler am
    Boden durchschlägt."""
    H = cam.ground_homography()
    Hi = np.linalg.inv(H)
    uv = cam.project([[xy[0], xy[1], 0.0]])[0]
    eps = 0.5
    J = np.zeros((2, 2))
    for k in range(2):
        d = np.zeros(2)
        d[k] = eps
        p1 = Hi @ np.r_[uv + d, 1.0]
        p0 = Hi @ np.r_[uv - d, 1.0]
        J[:, k] = (p1[:2] / p1[2] - p0[:2] / p0[2]) / (2 * eps)
    return J
