"""Schläge aus der Flugrichtung: Ballspur in freie Flugstücke zerlegen und je Stück bestimmen, ob der Ball
von der Kamera weg oder auf sie zu fliegt. Wo sich die Richtung umkehrt, war ein Schlag.

`trajectory.analyze_track` findet Schläge nur zwischen zwei bestätigten Aufsprüngen. Hinten ist der Aufsprung
aber oft verdeckt oder zu klein, und Volleys haben keinen. Hier genügt ein kurzes Stück Flug:

Relativ zur waagerecht gedrehten Kamera ist U = X/Y und W = Z/Y (Y = Tiefe). Mit bekannter Schwerkraft ist
die Flugbahn daraus vollständig bestimmbar, auch die Entfernung. Der Luftwiderstand (bei 70 km/h so stark wie
die Schwerkraft) und der Spin gehen als Beschleunigung mit linearer Änderung ein. Kurze Stücke stützt
Vorwissen über Tennisbälle. Welche Folge von Richtungen am besten passt, entscheidet eine Viterbi-Suche.
Nur numpy (Vorlage für den Kotlin-Port `Flugstuecke.kt`).
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Callable, Optional

import numpy as np

from .camera import Camera
from .physics import CD, G, K_AIR

# Vorwissen für die Mitte eines Stücks, in Platzkoordinaten: x, y, z, vx, vy, vz, Spin (Mittel, Streuung)
PRIOR = np.array([0.0, 0.0, 1.6, 0.0, 0.0, 0.0, 0.0])
PRIOR_SD = np.array([3.5, 9.0, 1.5, 4.0, 7.0, 5.0, 0.15])
SPEED_Y = 14.0  # m/s längs, je nach Richtung + oder -
SLOW_SD = 3.0  # Streuung von vy für "fliegt gar nicht längs" (Ballwurf, Auftippen)
NOISE_PX = 1.0  # bei 1920 px Bildbreite
RATE = 32.0  # so viele Punkte je Sekunde genügen für die Zerlegung
MAX_GAP = 0.3  # s; über längere Lücken geht kein Stück
MAX_ARC = 2.4  # s
MIN_POINTS = 5
COST_ARC, COST_SKIP, CLIP = 22.0, 11.0, 4.0  # neues Stück, ausgelassener Punkt, größter Fehler je Punkt (Sigma)
COST_HIT, COST_SLOW, COST_CAP, COST_RESET = 3.0, 3.0, 30.0, 9.0
WRONG_WAY = 15.0  # Aufschlag auf die Kosten, wenn die Bahn der behaupteten Richtung widerspricht
HIT_DEPTH = 11.0  # m; Standort des Spielers, wenn er nicht zu sehen ist
NEW_RALLY = 3.5  # s; danach darf derselbe Spieler wieder schlagen (nächster Aufschlag)
MIN_FLIGHT = 0.7  # s; schneller kommt kein Ball von Spieler zu Spieler
MIN_SUPPORT = 0.3  # s Flug, den der erste und letzte Schlag mindestens haben muss


def _acceleration(v: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """Schwerkraft + Luft, dazu die Wirkung des Spins je Einheit Auftriebsbeiwert."""
    s = float(np.sqrt(v @ v))
    h = max(float(np.hypot(v[0], v[1])), 1e-6)
    k, m = K_AIR * CD * s, K_AIR * s
    return np.array([-k * v[0], -k * v[1], -G - k * v[2]]), np.array([m * v[0] * v[2] / h, m * v[1] * v[2] / h, -m * h])


def _curve(v: np.ndarray):
    """Beschleunigung und ihre Änderung je Sekunde, ohne Spin und je Einheit Spin."""
    v = v * min(1.0, 60.0 / max(float(np.sqrt(v @ v)), 1e-9))
    h = 0.05
    a, m = _acceleration(v)
    a2, m2 = _acceleration(v + a * h)
    return a, (a2 - a) / h, m, (m2 - m) / h


def level_rays(cam: Camera, uv: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    d = np.c_[uv, np.ones(len(uv))] @ np.linalg.inv(cam.K).T @ cam.R
    return d[:, 0] / d[:, 1], d[:, 2] / d[:, 1]


@dataclass
class Arc:
    """Freies Flugstück. q: Ort (relativ zur Kamera), Geschwindigkeit und Spin zur Zeit t0."""

    t0: float
    t_lo: float
    t_hi: float
    n: int
    direction: int  # +1 von der Kamera weg, -1 auf sie zu, 0 langsam
    q: np.ndarray
    center: np.ndarray
    cost: float
    cov: np.ndarray

    def __post_init__(self):
        a, j, m, k = _curve(self.q[3:6])
        self._a, self._j = a + self.q[6] * m, j + self.q[6] * k

    def pos(self, t) -> np.ndarray:
        T = np.atleast_1d(np.asarray(t, float)) - self.t0
        return (self.center + self.q[:3] + np.multiply.outer(T, self.q[3:6]) + np.multiply.outer(T * T / 2, self._a)
                + np.multiply.outer(T**3 / 6, self._j))

    def state_at(self, t) -> tuple[np.ndarray, np.ndarray]:
        """Ort und Geschwindigkeit."""
        T = np.atleast_1d(np.asarray(t, float)) - self.t0
        return self.pos(t), self.q[3:6] + np.multiply.outer(T, self._a) + np.multiply.outer(T * T / 2, self._j)

    def var_y(self, t: float) -> float:
        T = t - self.t0
        return max(0.0, float(self.cov[1, 1] + 2 * T * self.cov[1, 4] + T * T * self.cov[4, 4]))


def fit_arc(t, U, W, f_px: float, noise: float, center: np.ndarray, direction: int) -> Optional[Arc]:
    """Wahrscheinlichste Flugbahn in der angenommenen Richtung (zwei Startwerte: vorn und hinten)."""
    best = None
    for y0 in (-8.0, 8.0) if direction else (-12.0, 12.0):
        a = _fit_arc(t, U, W, f_px / noise, center, direction, y0)
        if a is None:
            continue
        if direction and direction * a.q[4] < 1.5:
            a.cost += WRONG_WAY
        if best is None or a.cost < best.cost:
            best = a
    return best


def _fit_arc(t, U, W, g: float, center, direction: int, y0: float, iters: int = 12) -> Optional[Arc]:
    n, t0 = len(t), (t[0] + t[-1]) / 2
    T = t - t0
    T2, T3 = T * T / 2, T**3 / 6
    mu, sd = PRIOR.copy(), PRIOR_SD.copy()
    mu[:3] -= center
    mu[4] = direction * SPEED_Y
    if direction == 0:
        sd[4] = SLOW_SD
    q, y = mu.copy(), y0 - center[1]
    ku, kw = np.polyfit(T, U, 1), np.polyfit(T, W, 1)
    q[:3] = ku[1] * y, y, kw[1] * y
    q[3], q[5] = (float(np.clip(k[0] * y + k[1] * q[4], -12, 12)) for k in (ku, kw))

    def evaluate(q):
        a, j, m, k = _curve(q[3:6])
        M = np.multiply.outer(T2, m) + np.multiply.outer(T3, k)
        p = q[:3] + np.multiply.outer(T, q[3:6]) + np.multiply.outer(T2, a) + np.multiply.outer(T3, j) + q[6] * M
        if not np.all(np.isfinite(p)) or np.any(p[:, 1] < 0.5):
            return None
        u, w = p[:, 0] / p[:, 1], p[:, 2] / p[:, 1]
        e = g * np.hypot(u - U, w - W)
        cost = float(np.sum(np.where(e > 3, 6 * e - 9, e * e)) + np.sum(((q - mu) / sd) ** 2))  # Huber ab 3 Sigma
        return cost, p[:, 1], u, w, M, e

    z = evaluate(q)
    if z is None:
        return None
    lam = 1e-3
    N = None
    for _ in range(iters):
        cost, Y, u, w, M, e = z
        b = g / Y * np.where(e > 3, np.sqrt(3 / np.maximum(e, 3)), 1.0)
        J = np.zeros((2 * n, 7))
        for o, c, r in ((0, 0, u), (n, 2, w)):
            s = slice(o, o + n)
            J[s, c], J[s, c + 3] = b, b * T
            J[s, 1], J[s, 4] = -r * b, -r * b * T
            J[s, 6] = b * (M[:, c] - r * M[:, 1])
        N = J.T @ J + np.diag(1 / sd**2)
        grad = J.T @ np.r_[b * Y * (u - U), b * Y * (w - W)] + (q - mu) / sd**2
        for _ in range(6):
            q2 = q - np.linalg.solve(N + lam * np.diag(np.diag(N)), grad)
            z2 = evaluate(q2)
            if z2 is not None and z2[0] < cost:
                break
            lam *= 6
        else:
            break
        q, z, lam = q2, z2, max(lam / 5, 1e-7)
        if cost - z[0] < 1e-3 * cost + 1e-3:
            break
    return Arc(t0, float(t[0]), float(t[-1]), n, direction, q, center, z[0], np.linalg.inv(N))


def _arc_error(t, U, W, g: float) -> Optional[np.ndarray]:
    """Fehler [Sigma] je Punkt für die beste freie Flugbahn, direkt gelöst (ohne Vorwissen, etwas ungenau)."""
    n = len(t)
    T = t - t.mean()
    T2, T3 = T * T / 2, T**3 / 6
    w, e = np.ones(n), None
    a, j, m, k = np.array([0.0, 0.0, -G]), np.zeros(3), np.zeros(3), np.zeros(3)
    A, b = np.zeros((2 * n + 1, 7)), np.zeros(2 * n + 1)
    A[2 * n, 6] = 1 / PRIOR_SD[6]
    for _ in range(3):
        d = np.multiply.outer(T2, a) + np.multiply.outer(T3, j)
        M = np.multiply.outer(T2, m) + np.multiply.outer(T3, k)
        for o, c, r in ((0, 0, U), (n, 2, W)):
            s = slice(o, o + n)
            A[s, c], A[s, c + 3] = w, T * w
            A[s, 1], A[s, 4] = -r * w, -r * T * w
            A[s, 6] = (M[:, c] - r * M[:, 1]) * w
            b[s] = -(d[:, c] - r * d[:, 1]) * w
        N = A.T @ A
        x = np.linalg.solve(N + np.diag(1e-10 * np.diag(N) + 1e-12), A.T @ b)
        x[6] = min(max(x[6], -0.6), 0.6)
        p = x[:3] + np.multiply.outer(T, x[3:6]) + d + x[6] * M
        if not np.all(p[:, 1] > 0.3):
            return e
        e, w = g * np.hypot(p[:, 0] / p[:, 1] - U, p[:, 2] / p[:, 1] - W), g / p[:, 1]
        a, j, m, k = _curve(x[3:6])
    return e


def _split(t, U, W, g: float) -> list[tuple[int, int]]:
    """Beste Zerlegung in Flugstücke [i, j) (dynamische Programmierung); schlechte Punkte bleiben außen vor."""
    n = len(t)
    best, prev = np.full(n + 1, np.inf), [-1] * (n + 1)
    best[0] = 0.0
    for j in range(1, n + 1):
        best[j] = best[j - 1] + COST_SKIP
        hopeless = 0
        for i in range(j - MIN_POINTS, -1, -1):
            if t[j - 1] - t[i] > MAX_ARC or hopeless > 5:
                break
            e = _arc_error(t[i:j], U[i:j], W[i:j], g)
            if e is None:
                continue
            mean = float(e @ e) / (j - i)
            hopeless = hopeless + 1 if mean > 30 else 0
            c = best[i] + float(np.sum(np.minimum(e, CLIP) ** 2)) + COST_ARC
            if mean < 9 and c < best[j]:
                best[j], prev[j] = c, i
    out, j = [], n
    while j > 0:
        if prev[j] >= 0:
            out.append((prev[j], j))
        j = prev[j] if prev[j] >= 0 else j - 1
    return out[::-1]


def split_flights(t: np.ndarray, U, W, g: float, cuts=()) -> list[tuple[int, int]]:
    """Wie `_split` für die ganze Spur (nur gültige Punkte), Grenzen an Lücken und Schnitten (Zeiten)."""
    out = []
    stops = [0] + [k + 1 for k in range(len(t) - 1) if t[k + 1] - t[k] > MAX_GAP or any(t[k] < c <= t[k + 1] for c in cuts)] + [len(t)]
    for a, b in zip(stops, stops[1:]):
        idx = [a]  # bei hoher Bildrate genügt ein Teil der Punkte
        for k in range(a + 1, b):
            if t[k] - t[idx[-1]] >= 1 / RATE - 1e-6:
                idx.append(k)
        if b - a >= MIN_POINTS and len(idx) >= MIN_POINTS:
            i = np.array(idx)
            out += [(idx[p], idx[q - 1] + 1) for p, q in _split(t[i], U[i], W[i], g)]
    return out


@dataclass
class DirectionHit:
    t: float
    side: int  # +1 hinten, -1 vorn
    arc: Arc  # Flugstück gleich nach dem Schlag
    after: list[Arc]  # alle Stücke bis zum nächsten Schlag
    before: Optional[Arc]  # Stück davor, falls gesehen
    unseen: bool = False  # Flug nach oder vor diesem Schlag nicht zu sehen, nur erschlossen


DepthOf = Callable[[float, int], Optional[float]]


def _best_directions(options: list[dict[int, Optional[Arc]]]) -> list[Arc]:
    states = (1, -1, 0)

    def switch(a: Optional[Arc], b: Optional[Arc]) -> float:
        if a is None or b is None:
            return 60.0
        if not (a.direction and b.direction):
            return 0.0 if a.direction == b.direction else 1.0
        s, ya, yb = a.direction, a.pos(a.t_hi)[0, 1], b.pos(b.t_lo)[0, 1]
        va, vb = a.var_y(a.t_hi) + 4, b.var_y(b.t_lo) + 4
        if s == b.direction:  # weiter in dieselbe Richtung, darf nicht zurückspringen
            return min(max(0.0, s * (ya - yb) - 4) ** 2 / (va + vb), COST_RESET)
        v = 1 / (1 / va + 1 / vb)  # Schlag: muss auf der Seite liegen, zu der der Ball flog
        return COST_HIT + min(max(0.0, 4 - s * (ya / va + yb / vb) * v) ** 2 / (4 + v), COST_RESET)

    total, back = None, []
    for i, o in enumerate(options):
        c = np.array([o[s].cost if o[s] else 1e3 for s in states])
        c = np.minimum(c - c.min(), COST_CAP) + [0, 0, COST_SLOW]
        if total is not None:
            step = np.array([[total[p] + switch(options[i - 1][a], o[b]) for p, a in enumerate(states)] for b in states])
            back.append(step.argmin(axis=1))
            c = c + step.min(axis=1)
        total = c
    k = int(np.argmin(total))
    path = [k]
    for b in reversed(back):
        path.append(int(b[path[-1]]))
    return [o[states[k]] for o, k in zip(options, reversed(path)) if o[states[k]] is not None]


def find_hits(cam: Camera, t: np.ndarray, uv: np.ndarray, cuts=(), depth_of: Optional[DepthOf] = None) -> list[DirectionHit]:
    """t, uv: bereinigte, entzerrte Spur (NaN = kein Ball). depth_of(t, seite): |y| des Spielers, falls zu sehen."""
    ok = ~np.isnan(uv[:, 0])
    t = np.asarray(t, float)[ok]
    if len(t) < MIN_POINTS:
        return []
    U, W = level_rays(cam, uv[ok])
    f, noise, c0 = cam.focal_px, NOISE_PX * cam.width / 1920, cam.center
    parts = split_flights(t, U, W, f / noise, cuts)
    if not parts:
        return []
    arcs = _best_directions([{s: fit_arc(t[i:j], U[i:j], W[i:j], f, noise, c0, s) for s in (1, -1, 0)} for i, j in parts])

    def image(a: Arc, x):
        p = a.pos(x) - c0
        return np.c_[p[:, 0] / p[:, 1], p[:, 2] / p[:, 1]] * f

    def hit_time(a: Optional[Arc], b: Optional[Arc], side: int) -> float:
        """Kurz vor dem Stück b, so früh, dass der Ball beim Spieler ist (ohne b: kurz nach a)."""
        r = b or a
        edge = b.t_lo if b else a.t_hi
        x = np.linspace(max(a.t_hi, edge - 1.2) if a else edge - 1.2, edge, 80) if b else np.linspace(edge, edge + 1.2, 80)
        depth = min((depth_of(edge, side) if depth_of else None) or HIT_DEPTH, 13.0)
        p = r.pos(x)
        c = np.abs(x - edge) / 0.15 + (np.maximum(0, depth - 1 - side * p[:, 1]) / 2.5) ** 2
        c += (np.maximum(0, 0.2 - p[:, 2]) / 0.3) ** 2 + (np.maximum(0, p[:, 2] - 3) / 0.5) ** 2
        if a and b and b.t_lo - a.t_hi < 0.35:  # kurze Lücke: dort, wo sich beide Bahnen treffen
            c += np.minimum(np.linalg.norm(image(a, x) - image(b, x), axis=1) / (25 * f / 1280), 4) ** 2
        return float(x[np.argmin(c)])

    hits: list[DirectionHit] = []
    before: Optional[Arc] = None  # Stück davor
    last: Optional[Arc] = None  # letztes Stück mit klarer Richtung
    for b in arcs:
        a, before = before, b
        if not b.direction:
            continue
        m, last = last, b
        if m is not None and m.direction == b.direction and b.t_lo - m.t_hi < NEW_RALLY:
            gap = b.t_lo - m.t_hi
            if gap > 1.5 or (gap > 0.4 and b.direction * (m.pos(m.t_hi)[0, 1] - b.pos(b.t_lo)[0, 1]) > 8):
                # Rückflug nicht gesehen: zwei Schläge dazwischen
                t2 = hit_time(None, b, -b.direction)
                t1 = hit_time(m, None, m.direction)  # frühestens; spätestens MIN_FLIGHT vor dem zweiten
                t1 = (t1 + max(t1, t2 - MIN_FLIGHT)) / 2
                hits.append(DirectionHit(t1, m.direction, m, [], m, True))
                hits.append(DirectionHit(max(t2, t1 + 0.3), -b.direction, b, [b], None, True))
            elif hits:
                hits[-1].after.append(b)
            continue
        near = a is not None and b.t_lo - a.t_hi < 1.5
        if a is None:
            th = b.t_lo
        elif near and not a.direction:
            th = (a.t_hi + b.t_lo) / 2
        else:
            th = hit_time(a if near else None, b, -b.direction)
        hits.append(DirectionHit(th, -b.direction, b, [b], a if near else None))

    def support(h: DirectionHit) -> float:
        return sum(q.t_hi - q.t_lo for q in h.after)

    while hits and support(hits[0]) < MIN_SUPPORT:  # Ballwurf, Kappen: am Rand der Spur nicht glauben
        hits.pop(0)
    while hits and support(hits[-1]) < MIN_SUPPORT:
        hits.pop()
    return hits
