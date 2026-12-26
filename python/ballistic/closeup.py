"""Knapper Ball als kurze Animation: Ablauf, Kamerafahrt und Urteil. Vorlage für KnapperBall.kt, gezeichnet wird anderswo.

Ablauf: echtes Bild in Zeitlupe -> derselbe Blick auf einen gezeichneten Platz -> Fahrt zur Linie -> Aufsprung, Abdruck, Urteil.
Gemessen sind Kamera, Flug bis zum Aufsprung, Ort und Unsicherheit. Nicht gemessen ist die Form des Abdrucks (mark_size).
Beim Aufprall löst sich der Ball auf: Der Flug danach ist oft zu kurz zu sehen, und von oben wirkt auch der richtige wie ein Knick.
"""
from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Optional

import numpy as np

from .camera import Camera
from .camera_motion import _rot, rotation_vector
from .court import DOUBLES_HALF_WIDTH, HALF_LENGTH, SERVICE_LINE_Y, SINGLES_HALF_WIDTH, Side
from .trajectory import Flight

NEAR = 0.30  # m; so nah an der Linie ist ein Ball knapp
EXACT = 0.10  # m; nur so genau gemessene Aufsprünge werden gezeigt
SERVE_EXACT = 0.15  # m; Aufschläge: Die Aufschlaglinie ist weiter weg als die Grundlinie, dort misst die App gröber

REAL, FADE, RIDE, CLOSE, HOLD = 1.5, 0.55, 2.3, 1.1, 2.0  # s je Abschnitt
DURATION = REAL + FADE + RIDE + CLOSE + HOLD
START = 0.93  # s vor dem Aufsprung beginnt das echte Bild
LEAD = 0.22  # s vor dem Aufsprung wechselt es zum gezeichneten
TRAIL = 0.35  # s; so lang ist die Ballspur
DISSOLVE = 0.55  # s; so lang löst sich der Ball nach dem Aufprall auf
MARK_WIDTH = 0.045  # m, geschätzt
WIDE, TIGHT = 2.11, 1.14  # m Platz im Bild, erst über dem Abdruck, dann ganz nah


def is_exact(side: Side, uncertainty_m: float, serve: bool = False) -> bool:
    """Hinten ist die Messung meist zu grob, und die Fahrt dorthin würde mehr versprechen, als sie hält. Aufschläge zählen auch dort."""
    return uncertainty_m <= SERVE_EXACT if serve else side is Side.NEAR and uncertainty_m <= EXACT


def is_close(side: Side, distance_m: float, uncertainty_m: float, serve: bool = False) -> bool:
    return is_exact(side, uncertainty_m, serve) and abs(distance_m) <= NEAR


def mark_size(speed_ms: float) -> tuple[float, float]:
    """Länge und Breite des Abdrucks in m. Faustformel, nicht gemessen: Der Ball rutscht rund 4 ms über den Boden."""
    return MARK_WIDTH + 0.6 * 0.004 * speed_ms, MARK_WIDTH


def at_sideline(x: float, y: float, distance_m: float) -> bool:
    """Gehört der Abstand zu einer Seiten- oder Mittellinie (sonst Grund- oder Aufschlaglinie)?"""
    lines = [(abs(abs(abs(x) - w) - abs(distance_m)), True) for w in (SINGLES_HALF_WIDTH, DOUBLES_HALF_WIDTH, 0.0)]
    lines += [(abs(abs(abs(y) - w) - abs(distance_m)), False) for w in (HALF_LENGTH, SERVICE_LINE_Y)]
    return min(lines)[1]


def centimetres(m: float) -> str:
    return f"{abs(m):.1f} m".replace(".", ",") if abs(m) >= 0.995 else f"{max(1, math.floor(100 * abs(m) + 0.5))} cm"


@dataclass
class Shot:
    """Was zu einem Zeitpunkt der Animation zu sehen ist."""

    video_t: Optional[float]  # Zeit im Video; None: nur noch gezeichnet
    drawn: float  # Deckkraft des gezeichneten Platzes, 0 bis 1
    R: np.ndarray
    C: np.ndarray
    lens: float  # wie stark die Verzeichnung des Objektivs noch gilt, 0 bis 1
    ball: Optional[np.ndarray]  # None: noch nicht gezeichnet
    solid: float  # Deckkraft von Ball und Schatten; nach dem Aufprall löst sich der Ball auf
    trail: tuple[float, float, float]  # Ballspur von, bis [s im Video] und Deckkraft
    mark: float
    ring: float
    sign: float  # 0: Überschrift, 1: Urteil


def smooth(x: float) -> float:
    x = min(1.0, max(0.0, x))
    return x * x * x * (x * (6 * x - 15) + 10)


class CloseUp:
    """call: Urteil wie überall in der App (IN, OUT, ZU KNAPP). camera: wie sie im Bild beim Übergang stand."""

    def __init__(self, before: Flight, camera: Camera, distance_m: float, uncertainty_m: float, call: str, serve: bool = False):
        self.before, self.camera, self.serve = before, camera, serve
        self.t, (self.x, self.y) = before.t_anchor, before.p_anchor[:2]
        self.distance_m, self.uncertainty_m = distance_m, uncertainty_m
        vx, vy = before.v_anchor[:2]
        self.direction, self.mark = math.atan2(vy, vx), mark_size(math.hypot(vx, vy))
        # Die App misst bis zur Ballmitte, zu sehen ist aber der Rand des Abdrucks
        a, b = (math.cos(self.direction), math.sin(self.direction)) if at_sideline(self.x, self.y, distance_m) else (math.sin(self.direction), math.cos(self.direction))
        self.gap = abs(distance_m) - math.hypot(a * self.mark[0] / 2, b * self.mark[1] / 2)
        # Berührt der gezeichnete Abdruck die Linie, wäre „OUT“ ein Widerspruch zum Bild
        self.call = "ZU KNAPP" if call == "OUT" and self.gap < 0.005 else call
        self._start, self._target = np.asarray(camera.center, float), np.array([self.x, self.y, 0.0])
        self._far = float(np.linalg.norm(self._start - self._target))
        self._from = (self._start - self._target) / self._far
        # Fliegt der Ball von der Kamera weg, liegt er unter der Blickrichtung zum Aufsprung und fiele aus dem Bild
        self._follow = 0.7 if before.v_anchor[:2] @ (self._target - self._start)[:2] > 0 else 0.0
        to = np.array([-0.10 * np.sign(self.x), -0.42, 0.90])
        self._to = to / np.linalg.norm(to)

    @property
    def title(self) -> str:
        what = "AUFSCHLAG" if self.serve else "BALL"
        return f"KNAPPER {what}" if abs(self.distance_m) <= NEAR else "AUFSCHLAG" if self.serve else "AUFSPRUNG"

    @property
    def detail(self) -> str:
        u = f"± {centimetres(self.uncertainty_m)}"
        if self.call == "IN":
            return f"{centimetres(self.distance_m)} im Feld, {u}"
        return f"{centimetres(self.gap)} Abstand, {u}" if self.call == "OUT" else f"Messung auf {u} genau"

    def ball_at(self, t: float) -> np.ndarray:
        """Bis zum Aufsprung; dort bleibt er."""
        return self.before.state_at(min(t, self.t))[0][0]

    def ride(self, x: float, y: float, ball: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
        """Kamera auf dem Weg vom echten Standort (x = 0) über den Abdruck (x = 1) und noch näher heran (y = 1)."""
        e, angle = smooth(x), math.acos(min(1.0, max(-1.0, float(self._from @ self._to))))
        d = (math.sin((1 - e) * angle) * self._from + math.sin(e * angle) * self._to) / math.sin(angle)
        over = WIDE * self.camera.focal_px / self.camera.width
        C = self._target + d * math.exp((1 - e) * math.log(self._far) + e * math.log(over)) * (TIGHT / WIDE) ** smooth(y)
        ahead = self._target + [0, 0, 0.03 * (1 - y)] + self._follow * (ball - self.before.p_anchor) - C
        ahead /= np.linalg.norm(ahead)
        right = np.cross(ahead, [0, 0, 1.0])
        right /= np.linalg.norm(right)
        goal = np.stack([right, np.cross(ahead, right), ahead])
        return _rot(rotation_vector(goal @ self.camera.R.T) * smooth(1.35 * x)) @ self.camera.R, C

    def at(self, s: float) -> Shot:
        """s: Sekunden seit Beginn der Animation."""
        since = self.before.t_lo  # davor flog der Ball noch anders

        def trail(t: float, length: float, strength: float):
            return max(since, t - length), t, strength if t > since else 0.0

        handover = self.t - LEAD
        if s < REAL:
            t = self.t - START + (START - LEAD) * s / REAL
            return Shot(t, 0.0, self.camera.R, self._start, 1.0, None, 0.0, trail(t, TRAIL, 0.75), 0.0, 0.0, 0.0)
        s -= REAL
        if s < FADE:
            t = handover + 0.03 * s / FADE
            return Shot(handover, smooth(s / FADE), self.camera.R, self._start, 1.0, self.ball_at(t), 1.0, trail(t, TRAIL, 0.75), 0.0, 0.0, 0.0)
        s, handover = s - FADE, handover + 0.03
        if s < RIDE:
            x, y = s / RIDE, 0.0
        else:
            x, y = 1.0, min(1.0, (s - RIDE) / (CLOSE + 0.4))
        t = handover + (self.t - handover) * (1 - (1 - x) ** 1.6)
        ball = self.ball_at(t)
        R, C = self.ride(x, y, ball)
        hit = max(0.0, s - RIDE)
        return Shot(None, 1.0, R, C, 1 - smooth(1.35 * x), ball, 1 - smooth(hit / DISSOLVE), trail(t, 0.3 * (1 - 0.55 * smooth(x)), 0.55 * max(0.0, 1 - hit / DISSOLVE)),
                    min(1.0, hit / 0.1), smooth((hit - 1.0) / 0.5), min(1.0, max(0.0, (hit - 0.75) / 0.3)))
