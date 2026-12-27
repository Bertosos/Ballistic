"""Ballspur -> geprüfte Schläge und Aufsprünge mit In/Out (ein Video, beliebig viele Ballwechsel).

Schläge kommen aus der Flugrichtung (`arcs.find_hits`), das Tempo aus Treffpunkt, Aufsprung und Flugzeit. Der Aufsprung
kommt, je nachdem was zu sehen war, aus (1) zwei 3D-Bahnen (`analyze_track`, auf Zentimeter genau), (2) dem Knick der
Bildspur (`image_bounce`) oder (3) der Flugbahn ab dem Standort des Spielers (`flight_from_player`, nur für das Tempo).

Warum (2) und (3): Hinten entspricht ein Bild Verspätung mehreren Metern. Früher wurde der Aufsprung dort zu spät
angesetzt und das Tempo der Schläge von vorn deshalb im Mittel rund 8 km/h zu niedrig (17 Schläge von Hand nachgemessen).
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Callable, Optional, Sequence

import numpy as np

from .camera import Camera, ground_error_jacobian
from .arcs import Arc, DirectionHit, find_hits, level_rays
from .court import BALL_RADIUS, HALF_LENGTH, CourtHalf, LineCall, Side, call_ball, half_court, service_box
from .physics import G, propagate, solve_shot
from .serves import CONTACT_IN, HEIGHT_RANGE, Point, Serve, Stands, after_cuts, choose_serves, group_points, serve_candidates, stance_halves
from .sound import FAINT, MIN_RISE, Offset, Sound, audible, contact, find_offset, listened
from .trajectory import EventKind, Flight, ShotMetrics, _levenberg_marquardt, analyze_track, clean_track, fit_anchored, net_height_at, shot_metrics

HIT_HEIGHT = (0.2, 3.6)  # m
MAX_HIT_KMH = 260.0
MIN_BOUNCE_KMH = 35.0  # darunter: Ball vor dem Aufschlag aufgetippt
MAX_BOUNCE_KMH = 160.0
# Auftippen vor dem Aufschlag, gemessen an fünf Spielern auf drei Plätzen: Abweichung 0,1-3,7, Drift höchstens 0,8 m/s.
# Echte Bälle an der Grundlinie: Drift ab 1,3 m/s oder Abweichung ab 8.
DROP_FIT, DROP_DRIFT = 4.0, 1.0
# Knick zwischen Ballwurf und Flug beim Aufschlag (toss_hit)
TOSS_NEAR = 0.2  # s neben der Zeit aus der Flugbahn
TOSS_DRIFT = 4.0  # m/s; schneller treibt ein Ballwurf nicht zur Seite
TOSS_FALL = (-2.0, 9.0)  # m/s nach unten kurz vor dem Treffen
TOSS_JUMP = 6.0  # m/s; so stark ändert sich die Geschwindigkeit im Bild mindestens
TOSS_COST = 6.0  # Kosten des Knicks (image_kinks); unschärfer ist seine Zeit nicht genauer als die der Flugbahn
TOSS_ASIDE = 1.2  # m neben dem Treffpunkt der Flugbahn


@dataclass
class VideoEvent:
    kind: EventKind
    t: float
    pos: np.ndarray
    speed_kmh: float
    side: Side  # HIT: Seite des Schlägers, BOUNCE: Seite des Aufsprungs
    serve: bool = False
    estimated: bool = False  # Aufsprung nicht gesehen: Tempo aus der freien Flugbahn
    metrics: Optional[ShotMetrics] = None
    call: Optional[LineCall] = None
    area: str = ""


@dataclass
class VideoAnalysis:
    events: list[VideoEvent] = field(default_factory=list)
    log: list[str] = field(default_factory=list)
    bounce_candidates: int = 0
    serves: list[Serve] = field(default_factory=list)
    sound: Optional[Offset] = None  # Versatz des Tons, falls er die Trefferzeiten der Aufschläge liefert
    cuts: Sequence[float] = ()  # s

    @property
    def points(self) -> list[Point]:
        """Punktanfänge: 1. Aufschlag und alle weiteren von derselben Seite."""
        return group_points(self.serves, [(h.t, h.side) for h in self.hits if not h.serve], self.cuts)

    @property
    def hits(self) -> list[VideoEvent]:
        return [e for e in self.events if e.kind is EventKind.HIT]

    @property
    def bounces(self) -> list[VideoEvent]:
        return [e for e in self.events if e.kind is EventKind.BOUNCE]

    def shots(self) -> list[tuple[VideoEvent, Optional[VideoEvent]]]:
        """Jeder Schlag mit seinem Aufsprung (None, wenn vorher der nächste Schlag kommt)."""
        out = []
        for i, e in enumerate(self.events):
            if e.kind is EventKind.HIT:
                nxt = self.events[i + 1] if i + 1 < len(self.events) else None
                out.append((e, nxt if nxt is not None and nxt.kind is EventKind.BOUNCE else None))
        return out


POSITION_ERROR_PX = 1.5  # Aufsprungpunkt im Bild inkl. Kalibrierung (Linienfehler 0,6-1 px)
MAX_CALL_ERROR = 3.0  # m; ungenauere Aufsprünge zählen nur für das Tempo
CONTACT_M = 0.02  # halbe Länge der Kontaktfläche des Balls


def call_uncertainty(cam: Camera, x: float, y: float, area, error_px: float = POSITION_ERROR_PX) -> float:
    """Unsicherheit des Abstands zur nächsten Linie [m]; hinten längs viel größer als quer."""
    ex, ey = np.linalg.norm(ground_error_jacobian(cam, (x, y)), axis=1) * error_px
    d = area.signed_distance(x, y)
    return CONTACT_M + max(abs(area.signed_distance(x + a, y + b) - d) for a, b in ((ex, 0), (-ex, 0), (0, ey), (0, -ey)))


PlayerY = Callable[[float, Side], Optional[float]]
SERVE_POINT = (HALF_LENGTH, 2.7)  # m; Aufschlag wird an der Grundlinie getroffen: |y|, Höhe
SERVE_PAUSE = 3.0  # s ohne Schlag davor: Der Ballwurf kann als Flugstück erscheinen
SERVE_WINDOW = (1.0, 0.45)  # s vor und nach dem Aufschlag; Schläge desselben Spielers darin sind Wurf oder Aufschlag selbst
MAX_DEPTH = 15.0  # m; weiter hinten steht beim Schlag niemand
REACH = (1.5, 0.3)  # m; so weit vor/hinter den Füßen wird getroffen
HIT_DEPTH = 11.5  # m; Standort des Spielers, wenn er nicht zu sehen ist
MAX_SPIN = 0.25
MIN_SHOT_KMH = 25.0  # Ø; langsamer: Schlagzeit oder Aufsprung falsch zugeordnet


def _hit_point(cam: Camera, p: np.ndarray, side: int, serve: bool, depth: Optional[float]) -> np.ndarray:
    """Die Bahn ist bis zum Schläger nur verlängert, nicht gesehen: entlang des Sehstrahls dorthin schieben, wo ein
    Spieler treffen kann. depth: |y| der Füße, falls der Spieler zu sehen ist."""
    lo, hi = (SERVE_POINT[0], SERVE_POINT[0] + 0.6) if serve else (-3.0, MAX_DEPTH) if depth is None else (depth - REACH[0], depth + REACH[1])
    c = cam.center
    y = side * float(np.clip(side * p[1], lo, hi))
    q = c + (p - c) * ((y - c[1]) / (p[1] - c[1])) if p[1] - c[1] > 0.5 else np.array([p[0], y, p[2]])
    q[2] = SERVE_POINT[1] if serve else float(np.clip(q[2], *HIT_HEIGHT))
    return q


@dataclass(eq=False)
class Kink:
    t: float
    uv: np.ndarray
    before: np.ndarray  # Bildgeschwindigkeit [px/s bei 720 Zeilen]
    after: np.ndarray
    cost: float
    error_px: float  # Unsicherheit des Orts; wächst mit der Lücke in der Spur
    turn: tuple[float, np.ndarray]  # Zeit und Ort, wo sich nur die Höhen treffen (genauer beim Aufsprung)


def image_kinks(cam: Camera, t: np.ndarray, uv: np.ndarray, t_from: float, t_to: float, side: int) -> list[Kink]:
    """Stellen, an denen die Bildspur einen Knick hat (Schlag oder Aufsprung), auf Bruchteile eines Bildes genau: Schnitt
    zweier kurzer Kurven davor und danach, auch über kleine Lücken. side: ungefähre Entfernung (+1 hinten)."""
    px = cam.height / 720
    idx = np.nonzero(~np.isnan(uv[:, 0]) & (t > t_from) & (t < t_to))[0]
    if len(idx) < 7:
        return []
    dt = float(np.min(np.diff(t[idx])))
    fall = 0.5 * G * cam.focal_px / abs(side * 7.0 - cam.center[1])  # halbe Bildbeschleunigung, falls zu wenige Punkte

    def fit(k, t0):
        x, bent = t[k] - t0, len(k) >= 6 and t[k[-1]] - t[k[0]] > 0.12
        cv = np.polyfit(x, uv[k, 1], 2) if bent else np.r_[fall, np.polyfit(x, uv[k, 1] - fall * x * x, 1)]
        cu = np.polyfit(x, uv[k, 0], 2) if bent else np.r_[0.0, np.polyfit(x, uv[k, 0], 1)]
        r2 = (np.polyval(cu, x) - uv[k, 0]) ** 2 + (np.polyval(cv, x) - uv[k, 1]) ** 2
        return np.c_[cu, cv], float(np.sqrt(r2.mean())) / px

    def value(c, x):
        return c[0] * x * x + c[1] * x + c[2]

    out = []
    for m in range(4, len(idx) - 2):
        i = idx[m - 1]
        a = idx[:m][t[idx[:m]] > t[i] - 0.22]
        if len(a) < 4:
            continue
        for skip in range(4):  # gleich nach dem Knick liegen manchmal falsche Punkte (Netz, Linie, Schuh)
            j = idx[min(m + skip, len(idx) - 1)]
            b = idx[m + skip :][t[idx[m + skip :]] < t[j] + 0.18]
            if t[j] - t[i] > 0.35 or len(b) < 3:
                break
            t0 = (t[i] + t[j]) / 2
            (ca, ra), (cb, rb) = fit(a, t0), fit(b, t0)
            if max(ra, rb) > 1.8:
                continue
            xs = np.linspace(t[i] - dt - t0, t[j] + dt - t0, 60)
            best = min((float(np.linalg.norm(value(ca - cb, x))), float(x)) for x in xs)
            miss, x = best[0] / px, best[1]
            blind = max(0.0, float(t[j] - t[i]) - 2 * dt)
            if miss > 6 + 60 * blind:
                continue
            high = np.array([value(ca - cb, z)[1] for z in xs])
            cross = [xs[k] + (xs[k + 1] - xs[k]) * high[k] / (high[k] - high[k + 1]) for k in range(len(xs) - 1) if high[k] * high[k + 1] < 0]
            z = float(min(cross, key=lambda q: abs(q - x), default=x))
            out.append(Kink(x + t0, (value(ca, x) + value(cb, x)) / 2, (2 * ca[0] * x + ca[1]) / px, (2 * cb[0] * x + cb[1]) / px,
                            ra + rb + miss / 3 + 8 * float(t[j] - t[i]) + skip / 2, (2.5 + 150 * blind) * px,
                            (z + t0, (value(ca, z) + value(cb, z)) / 2)))
            break
    return out


def _bounces(cam: Camera, kinks: list[Kink], side: int) -> list[tuple[Kink, np.ndarray]]:
    """Knicke, die Aufsprünge auf dieser Seite sein können (Bild-Höhe wächst nach unten), mit dem Ort am Boden."""
    out = []
    for k in kinks:
        p = np.append(cam.backproject_to_height(k.turn[1], BALL_RADIUS).ravel()[:2], BALL_RADIUS)
        if not np.all(np.isfinite(p)) or not _on_court(p, side):
            continue
        metre = cam.focal_px / float(np.linalg.norm(p - cam.center)) / (cam.height / 720)  # Bildpunkte je Meter dort
        # Wer übers Netz kam, fällt schneller als 2,5 m/s. Steigt er danach kaum, fiel er ins Netz.
        if k.before[1] >= 2.5 * metre and k.after[1] <= -max(30.0, 0.35 * k.before[1]):
            out.append((k, p))
    return out


def image_bounce(cam: Camera, t: np.ndarray, uv: np.ndarray, t_from: float, t_to: float, side: int) -> Optional[tuple[float, np.ndarray, float]]:
    """Aufsprung als Knick der Bildspur: Der Ball fällt und steigt sofort wieder. Braucht keine Tiefe und ist deshalb
    weit hinten viel genauer als eine 3D-Bahn; dort entspricht ein Bild Verspätung mehreren Metern.

    side: Seite, auf der er aufspringt. Ergebnis: Zeit, Ort (Knick im Bild, auf den Boden gerechnet), Fehler [px]."""
    k = min(_bounces(cam, image_kinks(cam, t, uv, t_from, t_to, side), side), key=lambda q: q[0].cost, default=None)
    return None if k is None else (k[0].turn[0], k[1], k[0].error_px)


def image_hit(cam: Camera, t: np.ndarray, uv: np.ndarray, t_hit: float, side: int) -> Optional[float]:
    """Genaue Schlagzeit nahe t_hit, falls der Ball davor und danach zu sehen war. Liegt dort in Wahrheit der Aufsprung
    kurz vor dem Schlag, zählt der nächste Knick."""
    ks = image_kinks(cam, t, uv, t_hit - 0.45, t_hit + 0.8, side)
    ground = [k for k, _ in _bounces(cam, ks, side)]
    first = min((k.t for k in ground if abs(k.t - t_hit) < 0.15), default=None)
    lo, hi = (t_hit - 0.2, t_hit + 0.2) if first is None else (first + 0.1, first + 0.6)
    jumps = [(float(np.linalg.norm(k.after - k.before)), k) for k in ks if lo < k.t < hi and k not in ground]
    good = [(k.cost - min(j, 3000.0) / 300, k.t) for j, k in jumps if j > 150]  # im Zweifel der schärfere Knick
    return min(good)[1] if good else None


def flight_from_player(cam: Camera, t: np.ndarray, uv: np.ndarray, hit: DirectionHit, depth: float, serve: bool,
                       t_end: float, bounce: Optional[tuple] = None) -> Optional[Flight]:
    """Flugbahn ab dem Schlag. Wo der Spieler steht, ist bekannt; das legt die Entfernung viel besser fest als die
    Krümmung eines kurzen Bahnstücks. bounce: gesehener Aufsprung (Zeit, Ort)."""
    sel = (t > hit.t + 1e-6) & (t <= t_end) & ~np.isnan(uv[:, 0])
    T, P, px, c0 = t[sel] - hit.t, uv[sel], cam.height / 720, cam.center
    if len(T) < 5:
        return None
    y, sd_y = hit.side * (SERVE_POINT[0] + 0.3 if serve else depth - 0.6), 0.4 if serve else 0.7
    z, sd_z = (SERVE_POINT[1], 0.25) if serve else (1.1, 0.7)
    U, W = level_rays(cam, P[:6])
    ku, kw, d = np.polyfit(T[:6], U, 1), np.polyfit(T[:6], W, 1), y - c0[1]
    if d < 0.5:
        return None
    times = np.r_[T, [bounce[0] - hit.t] if bounce else []]
    grid = np.arange(0.1, 1.6, 0.05)
    big = np.full(2 * len(T) + 7, 1e3)

    def under_net(x) -> float:
        """So weit [m] flöge der Ball unter der Netzkante durch: Bei tiefer Kamera verrät erst das die Entfernung."""
        pos, _ = propagate(x[:3], x[3:6], grid, x[6])
        over = np.nonzero(hit.side * pos[:, 1] <= 0)[0]
        if not len(over) or over[0] == 0:
            return 0.0
        a, b = pos[over[0] - 1], pos[over[0]]
        q = a + (b - a) * (a[1] / (a[1] - b[1]))
        return max(0.0, net_height_at(float(q[0])) + BALL_RADIUS - float(q[2]))

    def resid(x):
        pos, _ = propagate(x[:3], x[3:6], times, x[6])
        if not np.all(np.isfinite(pos)) or np.any(cam.depth(pos) < 0.5):
            return big
        e = (cam.project(pos[: len(T)]) - P) / px
        n = np.maximum(np.hypot(e[:, 0], e[:, 1]), 1e-9)
        e = e * np.where(n > 2.5, np.sqrt(np.maximum(5 * n - 6.25, 0)) / n, 1.0)[:, None]  # Huber ab 2,5 px
        know = [(x[1] - y) / sd_y, (x[2] - z) / sd_z, x[6] / 0.15, (np.linalg.norm(x[3:6]) - 22) / 12,
                (pos[-1, 2] - BALL_RADIUS) / 0.05 if bounce else 0.0, under_net(x) / 0.05,
                max(0.0, BALL_RADIUS - float(pos[: len(T), 2].min())) / 0.02]  # bis zum letzten Bild noch in der Luft
        return np.r_[e.ravel(), know]

    best = None
    for v in (15.0, 28.0):
        vy = -hit.side * v
        x = np.r_[c0[0] + ku[1] * d, y, np.clip(c0[2] + kw[1] * d, 0.3, 3.0), ku[0] * d + ku[1] * vy, vy,
                  np.clip(kw[0] * d + kw[1] * vy, -8, 12), 0.0]
        x = _levenberg_marquardt(resid, x, iters=40, ftol=1e-5)
        cost = float(np.sum(resid(x) ** 2))
        if best is None or cost < best[0]:
            best = cost, x
    x = best[1]
    e = cam.project(propagate(x[:3], x[3:6], T, x[6])[0]) - P
    rms = float(np.sqrt(np.median(np.sum(e**2, axis=1)))) / px
    if not rms < 3 or hit.side * x[4] > -5:
        return None
    return Flight(hit.t, x[:3], x[3:6], float(x[6]), hit.t, float(t[sel][-1]), rms)


def _landing(arcs: list[Arc], t_next: float) -> Optional[tuple[float, np.ndarray]]:
    """Aufsprung nicht zu sehen: Bahn bis zum Boden verlängern. Ein Flug kann in mehrere Stücke zerfallen,
    das erste, das vor dem nächsten Stück unten ankommt, zählt."""
    for k, a in enumerate(arcs):
        ts = np.arange(a.t0, min(t_next, arcs[k + 1].t_lo + 0.1 if k + 1 < len(arcs) else a.t_hi + 1.0), 0.01)
        down = np.nonzero(a.pos(ts)[:, 2] <= BALL_RADIUS)[0] if len(ts) else []
        if len(down):
            return float(ts[down[0]]), a.pos(ts[down[0]])[0]
    return None


def _first_flight(arcs: list[Arc]) -> tuple[float, float]:
    """(Ende des Flugs bis zum Aufsprung, Beginn des nächsten Stücks), soweit gesehen."""
    for a, b in zip(arcs, arcs[1:]):
        if b.t_lo - a.t_hi > 0.3 or (a.state_at(a.t_hi)[1][0, 2] < -1 and b.state_at(b.t_lo)[1][0, 2] > 1):
            return a.t_hi, b.t_lo
    return (arcs[-1].t_hi if arcs else -np.inf), np.inf


def _after_toss(cam: Camera, h: DirectionHit) -> None:
    """Aufschlag: Der fallende Ballwurf sieht aus wie das erste Flugstück. Knickt die Bahn über Kamerahöhe ab, kann das
    kein Aufsprung sein, sondern erst dort wurde geschlagen."""
    if len(h.after) < 2:
        return
    a, b = h.after[:2]
    if b.t_lo - a.t_hi > 0.35 or a.t_hi - h.t > 0.8:
        return
    e = 0.01
    pa, pb = cam.project(a.pos([a.t_hi - e, a.t_hi])), cam.project(b.pos([b.t_lo, b.t_lo + e]))
    jump = np.linalg.norm((pb[1] - pb[0]) - (pa[1] - pa[0])) / e / (cam.height / 720)
    if jump > 400 and min(level_rays(cam, pa[1:])[1][0], level_rays(cam, pb[:1])[1][0]) > 0:
        x = np.linspace(a.t_hi, b.t_lo, 40)
        h.t = float(x[np.argmin(np.linalg.norm(cam.project(a.pos(x)) - cam.project(b.pos(x)), axis=1))])
        h.arc, h.after = b, h.after[1:]


def _late_start(cam: Camera, t: np.ndarray, uv: np.ndarray, h: DirectionHit) -> None:
    """Beginnt die Spur erst mitten im Aufschlag, sieht dessen Aufsprung wie der Schlag aus. Der Schlag war dann vor
    Beginn der Spur; wann genau, ist nicht zu sehen, also gibt es kein Tempo."""
    if h.before is None or h.before.direction:
        return
    b = image_bounce(cam, t, uv, h.before.t_lo - 0.01, h.arc.t_hi, -h.side)
    if b is not None and abs(b[0] - h.t) < 0.15:
        h.t, h.unseen, h.after = h.before.t_lo, True, []


def _follow(t: np.ndarray, uv: np.ndarray, start: float, px: float, d: int) -> float:
    """Zeit des letzten Punkts, der von `start` aus ohne Lücke und ohne Knick erreichbar ist (ein einzelner Ausreißer
    wird übersprungen). d: +1 vorwärts, -1 zurück."""
    idx = np.nonzero(~np.isnan(uv[:, 0]))[0]
    k = int(np.argmin(np.abs(t[idx] - start)))
    path = [i for i in (k - 3 * d, k) if 0 <= i < len(idx)]
    while len(path) > 1:
        b, c = idx[path[-1]], idx[path[-2] if path[-1] - path[-2] != d or len(path) < 3 else path[-3]]
        v = (uv[b] - uv[c]) / (t[b] - t[c])
        for m in (path[-1] + d, path[-1] + 2 * d):
            if 0 <= m < len(idx):
                dt = t[idx[m]] - t[b]
                if abs(dt) < 0.08 and np.linalg.norm(uv[idx[m]] - uv[b] - v * dt) < 3 * px + 0.3 * np.linalg.norm(v) * abs(dt):
                    path.append(m)
                    break
        else:
            break
    return float(t[idx[path[-1]]])


def _keeps_falling(t: np.ndarray, uv: np.ndarray, tb: float) -> bool:
    """Fällt der Ball im Bild nach tb einfach weiter? Dann war dort kein Aufsprung."""
    have = ~np.isnan(uv[:, 0])
    a, b = np.nonzero(have & (t > tb - 0.12) & (t <= tb))[0], np.nonzero(have & (t > tb) & (t < tb + 0.15))[0]
    if len(a) < 2 or len(b) < 2:
        return False
    before, after = ((uv[k[-1], 1] - uv[k[0], 1]) / (t[k[-1]] - t[k[0]]) for k in (a, b))
    return bool(before > 0 and after > 0.5 * before)


def _dropped_by_hand(cam: Camera, t: np.ndarray, uv: np.ndarray, tb: float, pos: np.ndarray) -> bool:
    """Hat der Aufschläger vorn den Ball nur aufgetippt?

    Ein aufgetippter Ball fällt an der Grundlinie fast senkrecht aus der Hand und springt fast senkrecht zurück. Diese Bahn
    wird an die Bilder rund um den Aufsprung gelegt; ein Ball des Gegners kommt schräg und passt nicht. Aus der Richtung
    des angenommenen Flugs allein geht es nicht: Die Suche unterstellt einen Schlag und macht aus 20 km/h auch einmal 100.
    Hinten ist der Ball dafür zu klein."""
    if not HALF_LENGTH - 1.3 < -float(pos[1]) < HALF_LENGTH + 2.5:
        return False
    seen = ~np.isnan(uv[:, 0])
    before, after = np.nonzero(seen & (t >= tb - 0.2) & (t <= tb))[0], np.nonzero(seen & (t > tb) & (t <= tb + 0.2))[0]
    holes = np.nonzero(np.diff(np.r_[t[before], tb]) > 0.1)[0]
    before = before[holes[-1] + 1 :] if len(holes) else before  # ohne Lücke bis zum Aufsprung
    if len(before) < 3 or len(after) < 3:
        return False
    k = np.r_[before, after]
    dt, seen_uv = t[k] - tb, uv[k]
    px, weight = cam.height / 720, min(1.0, np.sqrt(12 / len(k)))

    def errors(q: np.ndarray) -> np.ndarray:
        s = dt - q[8]
        v = np.where(s[:, None] < 0, q[2:5], q[5:8])
        p = np.column_stack([q[0] + v[:, 0] * s, q[1] + v[:, 1] * s, BALL_RADIUS + v[:, 2] * s - G / 2 * s * s])
        r = (cam.project(p) - seen_uv).ravel() / px
        return np.r_[weight * r / np.sqrt(1 + (r / 6) ** 2), (q[:2] - pos[:2]) / 0.5, q[[2, 3, 5, 6]] / 0.7, (q[4] + 4.5) / 1.5, (q[7] - 3.5) / 1.2, q[8] / 0.02]

    q = _levenberg_marquardt(errors, np.array([pos[0], pos[1], 0, 0, -4.5, 0, 0, 3.5, 0], float))
    r = errors(q)
    return float(r @ r) / (2 * min(len(k), 12)) < DROP_FIT and float(np.abs(q[[2, 3, 5, 6]]).max()) < DROP_DRIFT


def _on_court(p: np.ndarray, side: int) -> bool:
    """Grob: Aufsprung auf dieser Seite, höchstens ein paar Meter im Aus."""
    return abs(float(p[0])) < 9 and -1 < side * float(p[1]) < HALF_LENGTH + 4


def _ballistic(t_hit: float, hit: np.ndarray, t_end: float, target: np.ndarray, spin: float) -> Optional[ShotMetrics]:
    """Kennzahlen aus Treffpunkt, Aufsprung und Flugzeit allein."""
    e = solve_shot(hit, target[:2], t_end - t_hit, spin, end_z=float(target[2]))
    if not e.launch_speed_kmh <= MAX_HIT_KMH:  # auch NaN
        return None
    return shot_metrics(Flight(t_hit, hit, e.v0, spin, t_hit, t_end, 0.0), t_hit, t_end)


def toss_hit(cam: Camera, t: np.ndarray, uv: np.ndarray, serve: Serve) -> Optional[float]:
    """Genaue Trefferzeit eines Aufschlags, wenn der Ballwurf bis zum Treffen zu sehen ist: Der Ball fällt fast senkrecht und schießt
    dann weg. Die Flugbahn allein sagt es weniger genau; von hoch oben gefilmt passt sie auch, wenn sie schon im Wurf beginnt (74 ms zu
    früh, 162 statt 188 km/h). Jeder andere Knick (angeflogener Ball, Auftippen) zählt nicht, dann bleibt die Zeit, wie sie ist."""
    s = 1 if serve.side is Side.FAR else -1
    depth = s * (HALF_LENGTH - CONTACT_IN) - cam.center[1]
    metre = cam.focal_px / abs(depth) / (cam.height / 720)  # Bildpunkte je Meter an der Grundlinie
    good = []
    for k in image_kinks(cam, t, uv, serve.t - 0.45, serve.t + 0.45, s):
        if abs(k.t - serve.t) > TOSS_NEAR or k.cost > TOSS_COST:
            continue
        (side, down), jump = k.before / metre, float(np.linalg.norm(k.after - k.before)) / metre
        if abs(side) > TOSS_DRIFT or not TOSS_FALL[0] < down < TOSS_FALL[1] or jump < TOSS_JUMP:
            continue
        u, w = level_rays(cam, k.uv[None])
        if abs(u[0] * depth + cam.center[0] - serve.pos[0]) > TOSS_ASIDE or not HEIGHT_RANGE[0] < w[0] * depth + cam.center[2] < HEIGHT_RANGE[1] + 0.2:
            continue
        if serve.fits_from(k.t):
            good.append((k.cost, k.t))
    return min(good)[1] if good else None


def _place_serves(found: list[DirectionHit], serves: list[Serve]) -> dict[int, Serve]:
    """Aufschläge mit den Schlägen aus der Flugrichtung zusammenführen: Der nächstliegende Schlag desselben Spielers
    bekommt die genaue Zeit, weitere kurz davor waren Ballwurf oder Auftippen. Ergebnis: id() des Schlags -> Aufschlag."""
    out = {}
    for s in serves:
        d = 1 if s.side is Side.FAR else -1
        near = [h for h in found if h.side == d and s.t - SERVE_WINDOW[0] < h.t < s.t + SERVE_WINDOW[1] and id(h) not in out]
        if not near:
            continue
        best = min(near, key=lambda h: abs(h.t - s.t))
        best.t = s.t
        out[id(best)] = s
        for h in near:
            if h is not best:
                found.remove(h)
    found.sort(key=lambda h: h.t)
    return out


def _hear_serves(cam: Camera, t: np.ndarray, uv: np.ndarray, serves: list[Serve], sound: Sound, found: list[DirectionHit],
                 choose: Callable[..., list[Serve]]) -> tuple[Optional[Offset], list[Serve], int]:
    """Trefferzeit der Aufschläge aus dem Schlagton; ohne Knall war es keiner. Den Versatz zum Bild verraten am besten die Aufschläge,
    bei denen Ballwurf und Flug zu sehen sind (Knick); ohne Wurf beginnt die Spur oft zu spät. choose(accept=...): Auswahl wiederholen.
    Ergebnis: Versatz, Aufschläge, wie viele davon weggefallen sind."""
    far = lambda s: float(np.linalg.norm(s.pos - cam.center))  # noqa: E731
    kinks = [image_hit(cam, t, uv, s.t, 1 if s.side is Side.FAR else -1) for s in serves]
    offset = find_offset(sound, [(s.t if k is None else k, far(s)) for s, k in zip(serves, kinks)])
    if offset is None:
        return None, serves, 0
    hear = lambda s: contact(sound, offset, s.t, far(s), s.fits_from)  # noqa: E731
    there = lambda s: listened(sound, offset, s.t, far(s))  # noqa: E731
    heard = [(s.side, hear(s)) for s in serves if there(s)]
    clear = [side for side in Side if sound.least <= FAINT and audible([None if h is None else h[1] for q, h in heard if q is side])]
    kept = choose(accept=lambda s: s.side not in clear or not there(s) or hear(s) is not None) if clear else serves
    dropped = sum(all(s.t != k.t for k in kept) for s in serves)
    for s in kept:
        h = hear(s)
        if h is not None and h[1] >= MIN_RISE:
            _move_serve(s, h[0], found)
            s.heard = True
    return offset, kept, dropped


def _move_serve(s: Serve, t: float, found: list[DirectionHit]) -> None:
    """Getroffen wurde in Wahrheit bei t. Schläge des Gegners, die der Aufschlag dabei überholt, fallen weg: So schnell schlägt niemand zurück."""
    lo, hi = sorted((s.t, t))
    found[:] = [x for x in found if (x.side > 0) == (s.side is Side.FAR) or not lo <= x.t <= hi]
    s.t = t


def analyze_segments(
    cam: Camera,
    uv: np.ndarray,
    fps: float,
    segments: list[tuple[int, int]],
    player_y: Optional[PlayerY] = None,
    doubles: bool = False,
    cuts=(),
    suspected=(),
    sound: Optional[Sound] = None,
    stands: Optional[Stands] = None,
) -> VideoAnalysis:
    """uv: entzerrte Ballspur (N, 2). player_y(t, seite): Längsposition des Spielers, falls bekannt.
    stands(von, bis, seite): wo er in dieser Zeit quer stand, siehe `serves.after_cuts`.

    Aufsprünge kommen aus `analyze_track` (3D, auf Zentimeter genau), Schläge aus der Flugrichtung (`arcs`):
    So zählt ein Schlag auch, wenn der Aufsprung davor oder danach nicht zu sehen war."""
    out = VideoAnalysis(cuts=[c / fps for c in cuts])
    log = out.log.append
    t = np.arange(len(uv)) / fps
    clean = np.full_like(uv, np.nan)
    bounces, exact = [], []
    for s, e in segments:
        log(f"Abschnitt {s / fps:5.1f}-{e / fps:5.1f} s ({int((~np.isnan(uv[s:e, 0])).sum())} Ballbilder)")
        try:
            clean[s:e] = clean_track(t[s:e], uv[s:e])
            res = analyze_track(cam, t[s:e], uv[s:e])
        except (ValueError, np.linalg.LinAlgError) as ex:
            log(f"   Fehler: {ex}")
            continue
        out.bounce_candidates += len(res.bounce_candidates)
        exact += [h for h in res.hits if h.frame is None]  # zwischen zwei Aufsprüngen: Schnitt zweier 3D-Bahnen
        for c in res.bounce_candidates:
            if not c.ok:
                continue
            kmh = float(np.linalg.norm(c.incoming.v_anchor) * 3.6)
            if c.outgoing is None and _keeps_falling(t, clean, c.t):
                log(f"   {c.t:6.2f}s  (Aufsprung verworfen: Ball fällt danach weiter)")
            elif not MIN_BOUNCE_KMH <= kmh <= MAX_BOUNCE_KMH:
                log(f"   {c.t:6.2f}s  (Aufsprung verworfen: {kmh:.0f} km/h, {'aufgetippt' if kmh < MIN_BOUNCE_KMH else 'unplausibel, eher Schlag'})")
            elif _dropped_by_hand(cam, t, clean, c.t, c.pos):
                log(f"   {c.t:6.2f}s  (Aufsprung verworfen: fällt senkrecht aus der Hand, aufgetippt)")
            else:
                bounces.append((c, kmh))

    def depth_of(q: float, side: int) -> Optional[float]:
        y = player_y(q, Side.FAR if side > 0 else Side.NEAR) if player_y else None
        return None if y is None else abs(y)

    found = find_hits(cam, t, clean, [c / fps for c in cuts], depth_of)
    for h in found:
        same = [x for x in exact if abs(x.t - h.t) < 0.35 and x.pos[1] * h.side > 0 and HIT_HEIGHT[0] <= x.pos[2] <= HIT_HEIGHT[1]]
        if same:
            h.t = float(min(same, key=lambda x: abs(x.t - h.t)).t)

    for k, h in enumerate(found):
        if k == 0 or h.t - found[k - 1].t > SERVE_PAUSE:
            _after_toss(cam, h)
            _late_start(cam, t, clean, h)
        gap = h.before is None or h.arc.t_lo - h.before.t_hi > 0.35
        if gap and h.after and h.arc is h.after[0]:  # Schläger nicht gesehen: gleich vor dem ersten Ballbild
            h.t = h.t if h.side > 0 else min(h.t, _follow(t, clean, h.arc.t_lo, cam.height / 720, -1) - 0.5 / fps)
        q = None if gap else image_hit(cam, t, clean, h.t, h.side)
        h.t = h.t if q is None else q

    sides = [(h.t, Side.FAR if h.side > 0 else Side.NEAR) for h in found]
    candidates = serve_candidates(cam, t, clean, out.cuts)

    def choose(accept: Callable[[Serve], bool] = lambda _: True) -> list[Serve]:
        serves = choose_serves(candidates, t, clean, sides, out.cuts, [c / fps for c in suspected], accept)
        return stance_halves(after_cuts(cam, t, clean, serves, candidates, sides, out.cuts, accept, stands), stands, [*out.cuts, *(c / fps for c in suspected)])

    out.serves = choose()
    if sound is not None:
        out.sound, out.serves, dropped = _hear_serves(cam, t, clean, out.serves, sound, found, choose)
        log("Ton: passt nicht zu den Aufschlägen, bleibt außen vor" if out.sound is None else
            f"Ton: {out.sound.seconds * 1000:+.0f} ms neben dem Bild ({out.sound.witnesses} von {out.sound.of} Aufschlägen, ± {out.sound.spread * 1000:.0f} ms){f', {dropped} ohne Knall verworfen' if dropped else ''}")
    for s in out.serves:  # Der Ton ist genauer als das Bild
        q = None if s.heard or s.inferred else toss_hit(cam, t, clean, s)
        if q is not None:
            _move_serve(s, q, found)
    if any(s.inferred for s in out.serves):
        log("Aufschlag nur aus Standort und Return erschlossen, ohne Tempo und In/Out: " + ", ".join(f"{s.t:.1f} s" for s in out.serves if s.inferred))
    served = _place_serves(found, out.serves)
    boxes: dict[float, CourtHalf] = {}  # Zeit des Aufschlags -> Aufschlagfeld

    landings = [(float(c.t), np.asarray(c.pos), kmh, POSITION_ERROR_PX) for c, kmh in bounces]
    for k, h in enumerate(found):
        side = Side.FAR if h.side > 0 else Side.NEAR
        t_next = found[k + 1].t if k + 1 < len(found) else float("inf")
        serve = id(h) in served
        ev = VideoEvent(EventKind.HIT, h.t, np.zeros(3), 0.0, side, serve=serve, estimated=h.unseen)
        b = next((c for c, _ in bounces if h.t + 0.1 < c.t < t_next and c.pos[1] * h.side < 0), None)
        guess_next = k + 1 < len(found) and found[k + 1].unseen
        depth = depth_of(h.t, h.side)
        start, _ = h.arc.state_at(h.t)
        spin = float(np.clip(h.arc.q[6], -MAX_SPIN, MAX_SPIN))
        goal = seen = None
        if b is not None:
            sel = (t > h.t) & (t < b.t) & ~np.isnan(clean[:, 0])
            f = fit_anchored(cam, t[sel], clean[sel], b.t, b.pos, init=b.incoming) if sel.sum() >= 6 else None
            if f is None or f.rms_px > max(1.5 * b.incoming.rms_px, b.incoming.rms_px + 0.5):
                f = b.incoming
            p, _ = f.state_at(np.array([h.t]))
            start = p if np.all(np.isfinite(p)) else start
            goal, spin = (b.t, np.asarray(b.pos)), f.spin_cl
        elif h.after:
            seen = image_bounce(cam, t, clean, h.t + 0.15, t_next - 0.05, -h.side)
            goal = seen = None if seen is not None and _dropped_by_hand(cam, t, clean, seen[0], seen[1]) else seen
            end, again = _first_flight(h.after)
            end = min(_follow(t, clean, end, cam.height / 720, 1), again)
            f = flight_from_player(cam, t, clean, h, depth or HIT_DEPTH, serve,
                                   goal[0] if goal else end, goal)
            if f is not None:
                start, spin = f.p_anchor[None], float(np.clip(f.spin_cl, -MAX_SPIN, MAX_SPIN))
                if goal is None:
                    ts = np.arange(h.t + 0.15, min(t_next, again + 0.05, end + 1.0), 0.005)
                    ps, _ = f.state_at(ts)
                    down = np.nonzero(ps[:, 2] <= BALL_RADIUS)[0]
                    if len(down):
                        goal = float(ts[down[0]]), ps[down[0]]
                    elif t_next - end < 0.4 and not guess_next:  # aus der Luft genommen
                        goal = t_next, f.state_at(np.array([t_next]))[0][0]
        if goal is None:
            goal = _landing(h.after, found[k + 1].arc.t_lo if guess_next else t_next)
            if goal is None and h.after and 0 < t_next - h.after[-1].t_hi < 0.4 and not guess_next:
                goal = t_next, h.after[-1].pos(t_next)[0]
        ev.estimated = ev.estimated or b is None
        if goal is not None and h.after and goal[0] - h.t > 0.15 and _on_court(goal[1], -h.side) and not (serve and served[id(h)].inferred):
            T = goal[0] - h.t
            hit = _hit_point(cam, start[0], h.side, serve, None if serve else depth)
            m = _ballistic(h.t, hit, goal[0], goal[1], spin)
            if m is not None and m.mean_kmh >= MIN_SHOT_KMH:
                ev.metrics, ev.pos, ev.speed_kmh = m, hit, m.launch_kmh
                # Nur im Bild gesehen: ungenauer als eine 3D-Bahn, sagt die Unsicherheit. Direkt am Netz bleibt die Seite offen.
                if seen is not None and -h.side * seen[1][1] > 0:
                    landings.append((seen[0], seen[1], m.landing_kmh, seen[2]))
        out.events.append(ev)
        if serve:
            boxes[h.t] = served[id(h)].half
    for a in out.serves:  # Aufschläge, zu denen die Flugrichtung keinen Schlag ergab
        if any(a is q for q in served.values()):
            continue
        d = 1 if a.side is Side.FAR else -1
        ev = VideoEvent(EventKind.HIT, a.t, np.asarray(a.pos), 0.0, a.side, serve=True, estimated=True)
        first = min((q for q in landings if a.t + 0.15 < q[0] < a.t + 1.3 and q[1][1] * d < 0), key=lambda q: q[0], default=None)
        m = _ballistic(a.t, _hit_point(cam, a.pos, d, True, None), first[0], first[1], 0.0) if first and not a.inferred else None
        if m is not None and m.mean_kmh >= MIN_SHOT_KMH:
            ev.metrics, ev.speed_kmh = m, m.launch_kmh
        out.events.append(ev)
        boxes[a.t] = a.half

    for tb, pos, kmh, error_px in sorted(landings, key=lambda q: q[0]):
        x, y = float(pos[0]), float(pos[1])
        side = Side.NEAR if y < 0 else Side.FAR
        area, label = half_court(side, doubles), "Feld"
        last = max((e for e in out.hits if e.t < tb), key=lambda e: e.t, default=None)
        first = last is not None and not any(last.t < q[0] < tb for q in landings)
        if first and last.serve and last.side is not side:
            if any(a.inferred and a.t == last.t for a in out.serves):
                continue  # Wann und wo getroffen wurde, ist nur erschlossen
            half = boxes[last.t]
            area, label = service_box(side, half), f"Aufschlagfeld {half.value}"
        error = call_uncertainty(cam, x, y, area, error_px)
        if error < MAX_CALL_ERROR:
            out.events.append(VideoEvent(EventKind.BOUNCE, tb, np.array(pos), kmh, side, call=call_ball(x, y, area, error), area=label))
    out.events.sort(key=lambda q: q.t)
    for q in out.events:
        log("   " + describe(q))
    return out


def call_text(c: LineCall) -> str:
    """UNKLAR: Aufsprung zu ungenau gesehen; ZU KNAPP: gut gesehen, aber näher an der Linie, als sich messen lässt."""
    if c.is_close:
        return "ZU KNAPP" if c.uncertainty_m < 0.5 else "UNKLAR"
    return "IN" if c.is_in else "OUT"


def describe(e: VideoEvent) -> str:
    where = "vorn" if e.side is Side.NEAR else "hinten"
    if e.kind is EventKind.BOUNCE:
        c = e.call
        return (f"{e.t:6.2f}s  Aufsprung {where}  x={e.pos[0]:+.2f} y={e.pos[1]:+.2f}  {call_text(c)} "
                f"({e.area}, {c.distance_m * 100:+.0f} ± {c.uncertainty_m * 100:.0f} cm)  ankommend {e.speed_kmh:.0f} km/h")
    m = e.metrics
    txt = f"{e.t:6.2f}s  {'AUFSCHLAG' if e.serve else 'Schlag'} {where}{' (geschätzt)' if e.estimated else ''}"
    if m is None:
        return f"{txt}  (Tempo nicht messbar)"
    net = "" if m.net_clearance_m is None else f", Netz {m.net_clearance_m:+.2f} m"
    return (f"{txt}  Abflug {m.launch_kmh:3.0f} | Ø {m.mean_kmh:3.0f} | Aufsprung {m.landing_kmh:3.0f} km/h  "
            f"Treffpunkt {m.hit_height_m:.1f} m hoch, {m.behind_baseline_m:+.1f} m zur Grundlinie{net}, {m.spin_label}")
