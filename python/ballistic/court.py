"""Tennisplatz-Geometrie, Homographie und In/Out-Entscheidung.

Koordinatensystem (Meter), Blick von der Kamera aus:
    Ursprung = Mitte des Netzes am Boden
    x = quer zum Platz, positiv nach rechts
    y = längs zum Platz, positiv vom Kamera-Ende weg (y < 0: nahe Hälfte)
    z = Höhe über dem Boden

Alle ITF-Maße beziehen sich auf die Außenkanten der Linien: die Linie gehört
zum Feld. Ein Ball ist "in", wenn sein Aufsprungpunkt die Linie berührt.
"""
from __future__ import annotations

from dataclasses import dataclass
from enum import Enum

import numpy as np

# --- ITF-Maße -----------------------------------------------------------------
COURT_LENGTH = 23.77
HALF_LENGTH = COURT_LENGTH / 2  # 11.885
SINGLES_WIDTH = 8.23
DOUBLES_WIDTH = 10.97
SINGLES_HALF_WIDTH = SINGLES_WIDTH / 2  # 4.115
DOUBLES_HALF_WIDTH = DOUBLES_WIDTH / 2  # 5.485
SERVICE_LINE_Y = 6.40  # Abstand Aufschlaglinie - Netz
NET_HEIGHT_CENTER = 0.914
NET_HEIGHT_POST = 1.07
BALL_RADIUS = 0.0335

# Benannte Bodenpunkte (Linienkreuzungen) für die Kalibrierung.
# near = Kamera-Hälfte, far = gegenüberliegende Hälfte; left/right aus Kamerasicht.
COURT_KEYPOINTS: dict[str, tuple[float, float]] = {
    "far_left_doubles": (-DOUBLES_HALF_WIDTH, HALF_LENGTH),
    "far_left_singles": (-SINGLES_HALF_WIDTH, HALF_LENGTH),
    "far_right_singles": (SINGLES_HALF_WIDTH, HALF_LENGTH),
    "far_right_doubles": (DOUBLES_HALF_WIDTH, HALF_LENGTH),
    "far_service_left": (-SINGLES_HALF_WIDTH, SERVICE_LINE_Y),
    "far_service_T": (0.0, SERVICE_LINE_Y),
    "far_service_right": (SINGLES_HALF_WIDTH, SERVICE_LINE_Y),
    "near_service_left": (-SINGLES_HALF_WIDTH, -SERVICE_LINE_Y),
    "near_service_T": (0.0, -SERVICE_LINE_Y),
    "near_service_right": (SINGLES_HALF_WIDTH, -SERVICE_LINE_Y),
    "near_left_doubles": (-DOUBLES_HALF_WIDTH, -HALF_LENGTH),
    "near_left_singles": (-SINGLES_HALF_WIDTH, -HALF_LENGTH),
    "near_right_singles": (SINGLES_HALF_WIDTH, -HALF_LENGTH),
    "near_right_doubles": (DOUBLES_HALF_WIDTH, -HALF_LENGTH),
}

# Linien als Segmente (für Overlays / Plausibilitätsprüfung)
COURT_LINES: list[tuple[tuple[float, float], tuple[float, float]]] = [
    ((-DOUBLES_HALF_WIDTH, -HALF_LENGTH), (DOUBLES_HALF_WIDTH, -HALF_LENGTH)),
    ((-DOUBLES_HALF_WIDTH, HALF_LENGTH), (DOUBLES_HALF_WIDTH, HALF_LENGTH)),
    ((-DOUBLES_HALF_WIDTH, -HALF_LENGTH), (-DOUBLES_HALF_WIDTH, HALF_LENGTH)),
    ((DOUBLES_HALF_WIDTH, -HALF_LENGTH), (DOUBLES_HALF_WIDTH, HALF_LENGTH)),
    ((-SINGLES_HALF_WIDTH, -HALF_LENGTH), (-SINGLES_HALF_WIDTH, HALF_LENGTH)),
    ((SINGLES_HALF_WIDTH, -HALF_LENGTH), (SINGLES_HALF_WIDTH, HALF_LENGTH)),
    ((-SINGLES_HALF_WIDTH, -SERVICE_LINE_Y), (SINGLES_HALF_WIDTH, -SERVICE_LINE_Y)),
    ((-SINGLES_HALF_WIDTH, SERVICE_LINE_Y), (SINGLES_HALF_WIDTH, SERVICE_LINE_Y)),
    ((0.0, -SERVICE_LINE_Y), (0.0, SERVICE_LINE_Y)),
    ((-DOUBLES_HALF_WIDTH, 0.0), (DOUBLES_HALF_WIDTH, 0.0)),  # Netz (Bodenlinie)
]


class Side(str, Enum):
    NEAR = "near"
    FAR = "far"

    @property
    def other(self) -> "Side":
        return Side.FAR if self is Side.NEAR else Side.NEAR


class CourtHalf(str, Enum):
    """Aufschlagfeld aus Sicht des Rückschlägers (Deuce = Einstand = rechts)."""

    DEUCE = "deuce"
    AD = "ad"


@dataclass(frozen=True)
class Rect:
    x_min: float
    x_max: float
    y_min: float
    y_max: float

    def signed_distance(self, x: float, y: float) -> float:
        """> 0: innerhalb (Abstand zur nächsten Kante), < 0: außerhalb."""
        dx = min(x - self.x_min, self.x_max - x)
        dy = min(y - self.y_min, self.y_max - y)
        if dx >= 0 and dy >= 0:
            return min(dx, dy)
        ox = max(0.0, -dx)
        oy = max(0.0, -dy)
        return -float(np.hypot(ox, oy))

    def contains(self, x: float, y: float, margin: float = 0.0) -> bool:
        return self.signed_distance(x, y) >= -margin


def half_court(target: Side, doubles: bool = False) -> Rect:
    """Feld, in dem ein Ball auf der Seite `target` landen muss (Ballwechsel)."""
    hw = DOUBLES_HALF_WIDTH if doubles else SINGLES_HALF_WIDTH
    if target is Side.FAR:
        return Rect(-hw, hw, 0.0, HALF_LENGTH)
    return Rect(-hw, hw, -HALF_LENGTH, 0.0)


def service_box(target: Side, half: CourtHalf) -> Rect:
    """Aufschlagfeld auf der Seite `target`.

    Deuce ist immer die rechte Seite des Rückschlägers. Der Rückschläger auf der
    fernen Seite blickt in -y, seine rechte Hand zeigt nach -x.
    """
    w = SINGLES_HALF_WIDTH
    if target is Side.FAR:
        y0, y1 = 0.0, SERVICE_LINE_Y
        right_is_negative_x = True
    else:
        y0, y1 = -SERVICE_LINE_Y, 0.0
        right_is_negative_x = False
    deuce_neg = right_is_negative_x
    if (half is CourtHalf.DEUCE) == deuce_neg:
        return Rect(-w, 0.0, y0, y1)
    return Rect(0.0, w, y0, y1)


@dataclass(frozen=True)
class LineCall:
    is_in: bool
    distance_m: float  # > 0 im Feld, < 0 im Aus (Abstand zur nächsten Linie)
    uncertainty_m: float = 0.10  # Messunsicherheit in Richtung dieser Linie

    @property
    def is_close(self) -> bool:
        """Zu knapp für eine sichere Entscheidung."""
        return abs(self.distance_m) < self.uncertainty_m


def call_ball(x: float, y: float, area: Rect, uncertainty_m: float = 0.10) -> LineCall:
    """In/Out für einen Aufsprungpunkt (Ballmitte über dem Boden).

    Der Ball deformiert sich beim Aufsprung, die Kontaktfläche ist ein paar
    Zentimeter lang; wir werten den Mittelpunkt aus und geben den Abstand mit,
    damit die UI knappe Bälle markieren kann.
    """
    d = area.signed_distance(x, y)
    return LineCall(is_in=d >= 0.0, distance_m=d, uncertainty_m=uncertainty_m)


# --- Platzierungszonen (für Heatmaps / Statistik) ----------------------------
class ServeZone(str, Enum):
    WIDE = "wide"
    BODY = "body"
    T = "T"


def serve_zone(x: float) -> ServeZone:
    """Drittelung des Aufschlagfelds quer: T (Mitte), Body, Wide (außen)."""
    ax = abs(x)
    third = SINGLES_HALF_WIDTH / 3
    if ax < third:
        return ServeZone.T
    if ax < 2 * third:
        return ServeZone.BODY
    return ServeZone.WIDE


class DepthZone(str, Enum):
    SHORT = "short"  # vor der Aufschlaglinie
    MID = "mid"
    DEEP = "deep"  # letzte ~2,7 m vor der Grundlinie


def depth_zone(y: float) -> DepthZone:
    ay = abs(y)
    if ay < SERVICE_LINE_Y:
        return DepthZone.SHORT
    if ay < SERVICE_LINE_Y + (HALF_LENGTH - SERVICE_LINE_Y) / 2:
        return DepthZone.MID
    return DepthZone.DEEP


# --- Homographie (DLT mit Normalisierung, nur numpy) -------------------------
def _normalize(pts: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    c = pts.mean(axis=0)
    d = np.sqrt(((pts - c) ** 2).sum(axis=1)).mean()
    s = np.sqrt(2) / d if d > 0 else 1.0
    T = np.array([[s, 0, -s * c[0]], [0, s, -s * c[1]], [0, 0, 1]])
    ph = np.c_[pts, np.ones(len(pts))] @ T.T
    return ph, T


def find_homography(src: np.ndarray, dst: np.ndarray) -> np.ndarray:
    """H mit dst ~ H @ src. Mindestens 4 Punkte, keine 3 kollinear."""
    src = np.asarray(src, float)
    dst = np.asarray(dst, float)
    if len(src) < 4 or len(src) != len(dst):
        raise ValueError("mindestens 4 Punktpaare nötig")
    s, Ts = _normalize(src)
    d, Td = _normalize(dst)
    rows = []
    for (x, y, _), (u, v, _) in zip(s, d):
        rows.append([-x, -y, -1, 0, 0, 0, u * x, u * y, u])
        rows.append([0, 0, 0, -x, -y, -1, v * x, v * y, v])
    _, _, vt = np.linalg.svd(np.asarray(rows))
    Hn = vt[-1].reshape(3, 3)
    H = np.linalg.inv(Td) @ Hn @ Ts
    return H / H[2, 2]


def apply_homography(H: np.ndarray, pts: np.ndarray) -> np.ndarray:
    pts = np.atleast_2d(np.asarray(pts, float))
    ph = np.c_[pts, np.ones(len(pts))] @ H.T
    return ph[:, :2] / ph[:, 2:3]


@dataclass
class CourtCalibration:
    """Abbildung Bild <-> Platz (Bodenebene)."""

    H_img_to_court: np.ndarray

    @classmethod
    def from_keypoints(cls, image_points: dict[str, tuple[float, float]]) -> "CourtCalibration":
        names = [n for n in image_points if n in COURT_KEYPOINTS]
        if len(names) < 4:
            raise ValueError("mindestens 4 bekannte Platzpunkte nötig")
        img = np.array([image_points[n] for n in names])
        court = np.array([COURT_KEYPOINTS[n] for n in names])
        return cls(find_homography(img, court))

    @property
    def H_court_to_img(self) -> np.ndarray:
        H = np.linalg.inv(self.H_img_to_court)
        return H / H[2, 2]

    def to_court(self, uv) -> np.ndarray:
        return apply_homography(self.H_img_to_court, uv)

    def to_image(self, xy) -> np.ndarray:
        return apply_homography(self.H_court_to_img, xy)

    def reprojection_error_px(self, image_points: dict[str, tuple[float, float]]) -> float:
        names = [n for n in image_points if n in COURT_KEYPOINTS]
        pred = self.to_image(np.array([COURT_KEYPOINTS[n] for n in names]))
        obs = np.array([image_points[n] for n in names])
        return float(np.sqrt(((pred - obs) ** 2).sum(axis=1)).max())
