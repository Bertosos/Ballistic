"""Dateiformate: Kalibrierung (JSON) und Ballspuren (CSV)."""
from __future__ import annotations

import csv
import json
from dataclasses import dataclass

import numpy as np

from .camera import Camera
from .court import COURT_KEYPOINTS, CourtCalibration


@dataclass
class Calibration:
    image_size: tuple[int, int]
    points: dict[str, tuple[float, float]]
    court: CourtCalibration
    camera: Camera

    @classmethod
    def from_points(cls, points: dict[str, tuple[float, float]], width: int, height: int) -> "Calibration":
        unknown = [n for n in points if n not in COURT_KEYPOINTS]
        if unknown:
            raise ValueError(f"unbekannte Punktnamen: {unknown}")
        court = CourtCalibration.from_keypoints(points)
        cam = Camera.from_ground_homography(court.H_court_to_img, width, height)
        return cls((width, height), dict(points), court, cam)

    @property
    def reprojection_error_px(self) -> float:
        return self.court.reprojection_error_px(self.points)

    def save(self, path: str) -> None:
        data = {
            "image_size": list(self.image_size),
            "points": {k: list(map(float, v)) for k, v in self.points.items()},
            "H_img_to_court": self.court.H_img_to_court.tolist(),
            "camera": {
                "K": self.camera.K.tolist(),
                "R": self.camera.R.tolist(),
                "t": self.camera.t.tolist(),
                "position_m": self.camera.center.tolist(),
                "hfov_deg": self.camera.hfov_deg,
            },
            "reprojection_error_px": self.reprojection_error_px,
        }
        with open(path, "w", encoding="utf-8") as f:
            json.dump(data, f, indent=2)

    @classmethod
    def load(cls, path: str) -> "Calibration":
        with open(path, encoding="utf-8") as f:
            d = json.load(f)
        w, h = d["image_size"]
        return cls.from_points({k: tuple(v) for k, v in d["points"].items()}, w, h)


def read_track_csv(path: str, fps: float | None = None) -> tuple[np.ndarray, np.ndarray]:
    """Liest Ballspuren.

    Unterstützt
      - TrackNet(V2/V3)-Format:  Frame,Visibility,X,Y
      - einfaches Format:        frame,u,v   oder   t,u,v  (leere Felder = nicht gesehen)
    Rückgabe: Zeiten [s], uv (N,2) mit NaN für fehlende Frames.
    """
    with open(path, newline="", encoding="utf-8") as f:
        rows = list(csv.DictReader(f))
    if not rows:
        raise ValueError("leere CSV")
    keys = {k.lower().strip(): k for k in rows[0]}
    t, uv = [], []
    for r in rows:
        g = {k.lower().strip(): (v or "").strip() for k, v in r.items()}
        if "t" in keys:
            ti = float(g["t"])
        else:
            if fps is None:
                raise ValueError("CSV hat Frame-Nummern: --fps angeben")
            ti = float(g["frame"]) / fps
        vis = g.get("visibility", "1")
        u = g.get("x", g.get("u", ""))
        v = g.get("y", g.get("v", ""))
        if vis in ("0", "") or u == "" or v == "" or (float(u) == 0 and float(v) == 0):
            uv.append((np.nan, np.nan))
        else:
            uv.append((float(u), float(v)))
        t.append(ti)
    return np.array(t), np.array(uv, float)


def write_track_csv(path: str, frames, uv) -> None:
    with open(path, "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["Frame", "Visibility", "X", "Y"])
        for i, (u, v) in zip(frames, uv):
            if np.isnan(u):
                w.writerow([int(i), 0, 0, 0])
            else:
                w.writerow([int(i), 1, f"{u:.2f}", f"{v:.2f}"])
