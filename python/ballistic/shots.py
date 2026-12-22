"""Ballspur -> geprüfte Schläge und Aufsprünge mit In/Out (ein Video, beliebig viele Ballwechsel).

`analyze_track` liefert rohe Ereignisse; hier werden unplausible verworfen (mit Begründung im
Protokoll) und Schläge, die selbst nicht zu sehen waren, aus der Anflugbahn zurückgerechnet.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Callable, Optional

import numpy as np

from .camera import Camera, ground_error_jacobian
from .arcs import Arc, find_hits
from .court import BALL_RADIUS, HALF_LENGTH, CourtHalf, LineCall, Side, call_ball, half_court, service_box
from .physics import propagate, solve_shot
from .trajectory import EventKind, ShotMetrics, analyze_track, clean_track, fit_anchored, net_height_at

HIT_HEIGHT = (0.2, 3.6)  # m
MAX_HIT_KMH = 260.0
MIN_BOUNCE_KMH = 35.0  # darunter: Ball vor dem Aufschlag aufgetippt
MAX_BOUNCE_KMH = 160.0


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
CONTACT_M = 0.02  # halbe Länge der Kontaktfläche des Balls


def call_uncertainty(cam: Camera, x: float, y: float, area) -> float:
    """Unsicherheit des Abstands zur nächsten Linie [m]; hinten längs viel größer als quer."""
    ex, ey = np.linalg.norm(ground_error_jacobian(cam, (x, y)), axis=1) * POSITION_ERROR_PX
    d = area.signed_distance(x, y)
    return CONTACT_M + max(abs(area.signed_distance(x + a, y + b) - d) for a, b in ((ex, 0), (-ex, 0), (0, ey), (0, -ey)))


PlayerY = Callable[[float, Side], Optional[float]]
SERVE_POINT = (HALF_LENGTH, 2.7)  # m; Aufschlag wird an der Grundlinie getroffen: |y|, Höhe
SERVE_PAUSE = 3.0  # s ohne Schlag davor
SERVE_MIN_KMH = 70.0
MAX_DEPTH = 15.0  # m; weiter hinten steht beim Schlag niemand
REACH = (1.5, 0.3)  # m; so weit vor/hinter den Füßen wird getroffen
MAX_SPIN = 0.25
MIN_SHOT_KMH = 25.0  # Ø; langsamer: Schlagzeit oder Aufsprung falsch zugeordnet


def _hit_point(p: np.ndarray, side: int, serve: bool, depth: Optional[float]) -> np.ndarray:
    """Die Bahn ist bis zum Schläger nur verlängert, nicht gesehen: auf Stellen begrenzen, an denen ein Spieler
    treffen kann. depth: |y| der Füße, falls der Spieler zu sehen ist."""
    lo, hi = (SERVE_POINT[0], SERVE_POINT[0] + 0.6) if serve else (-3.0, MAX_DEPTH) if depth is None else (depth - REACH[0], depth + REACH[1])
    q = p.copy()
    q[1] = side * float(np.clip(side * p[1], lo, hi))
    q[2] = SERVE_POINT[1] if serve else float(np.clip(p[2], *HIT_HEIGHT))
    return q


def _flight_metrics(state, th: float, te: float, spin: float, hit: np.ndarray) -> ShotMetrics:
    """Kennzahlen vom Schlag bis te. `state(t)` liefert Ort und Tempo, `hit` ist der Treffpunkt."""
    ts = np.linspace(th, te, 120)
    P, V = state(ts)
    speed = np.linalg.norm(V, axis=1) * 3.6
    chord = float(np.linalg.norm(P[-1] - P[0]))
    # Umweg des Bogens gegenüber der geraden Strecke; Strecke selbst aus dem begrenzten Treffpunkt
    detour = float(np.linalg.norm(np.diff(P, axis=0), axis=1).sum()) / max(chord, 1e-6)
    mean = float(np.linalg.norm(P[-1] - hit)) * min(detour, 1.3) / max(te - th, 1e-6) * 3.6
    own = max(float(np.linalg.norm(np.diff(P, axis=0), axis=1).sum()) / max(te - th, 1e-6) * 3.6, 1e-6)
    k = mean / own  # Abflug und Aufsprung im selben Verhältnis anpassen
    clearance = None
    cross = np.nonzero(P[:-1, 1] * P[1:, 1] < 0)[0]
    if len(cross):
        i = int(cross[0])
        c = P[i] + P[i, 1] / (P[i, 1] - P[i + 1, 1]) * (P[i + 1] - P[i])
        clearance = float(c[2] - net_height_at(c[0]))
    return ShotMetrics(float(speed[0]) * k, float(speed[-1]), mean, float(te - th), float(np.linalg.norm(P[-1, :2] - hit[:2])), float(hit[2]),
                       float(abs(hit[1]) - HALF_LENGTH), float(P[:, 2].max()), clearance, spin)


def _landing(arcs: list[Arc], t_next: float) -> Optional[tuple[float, np.ndarray]]:
    """Aufsprung nicht zu sehen: Bahn bis zum Boden verlängern. Ein Flug kann in mehrere Stücke zerfallen,
    das erste, das vor dem nächsten Stück unten ankommt, zählt."""
    for k, a in enumerate(arcs):
        ts = np.arange(a.t0, min(t_next, arcs[k + 1].t_lo + 0.1 if k + 1 < len(arcs) else a.t_hi + 1.0), 0.01)
        down = np.nonzero(a.pos(ts)[:, 2] <= BALL_RADIUS)[0] if len(ts) else []
        if len(down):
            return float(ts[down[0]]), a.pos(ts[down[0]])[0]
    return None


def _arc_bounce(cam: Camera, arcs: list[Arc]) -> Optional[tuple[float, np.ndarray]]:
    """Aufsprung zwischen zwei Flugstücken gleicher Richtung: erst fällt der Ball, dann steigt er. Der Ort ist
    der Schnittpunkt beider Bahnen im Bild, auf den Boden gerechnet; für das Tempo genau genug, für In/Out nicht."""
    for a, b in zip(arcs, arcs[1:]):
        if b.t_lo - a.t_hi > 0.35 or a.state_at(a.t_hi)[1][0, 2] > -1 or b.state_at(b.t_lo)[1][0, 2] < 1:
            continue
        ts = np.linspace(a.t_hi - 0.03, b.t_lo + 0.03, 40)
        pa, pb = cam.project(a.pos(ts)), cam.project(b.pos(ts))
        k = int(np.argmin(np.linalg.norm(pa - pb, axis=1)))
        return float(ts[k]), np.append(cam.backproject_to_height((pa[k] + pb[k]) / 2, BALL_RADIUS).ravel()[:2], BALL_RADIUS)
    return None


def _on_court(p: np.ndarray, side: int) -> bool:
    """Grob: Aufsprung auf dieser Seite, höchstens ein paar Meter im Aus."""
    return abs(float(p[0])) < 9 and -1 < side * float(p[1]) < HALF_LENGTH + 4


def _ballistic(hit: np.ndarray, target: np.ndarray, T: float, spin: float) -> Optional[ShotMetrics]:
    """Kennzahlen aus Treffpunkt, Aufsprung und Flugzeit allein."""
    e = solve_shot(hit, target[:2], T, spin, end_z=float(target[2]))
    if not e.launch_speed_kmh <= MAX_HIT_KMH:  # auch NaN
        return None
    ts = np.linspace(0, T, 120)
    P, V = propagate(hit, e.v0, ts, spin)
    return _flight_metrics(lambda _: (P, V), 0.0, T, spin, hit)


def analyze_segments(
    cam: Camera,
    uv: np.ndarray,
    fps: float,
    segments: list[tuple[int, int]],
    player_y: Optional[PlayerY] = None,
    doubles: bool = False,
    cuts=(),
) -> VideoAnalysis:
    """uv: entzerrte Ballspur (N, 2). player_y(t, seite): Längsposition des Spielers, falls bekannt.

    Aufsprünge kommen aus `analyze_track` (3D, auf Zentimeter genau), Schläge aus der Flugrichtung (`arcs`):
    So zählt ein Schlag auch, wenn der Aufsprung davor oder danach nicht zu sehen war."""
    out = VideoAnalysis()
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
            if MIN_BOUNCE_KMH <= kmh <= MAX_BOUNCE_KMH:
                bounces.append((c, kmh))
            else:
                log(f"   {c.t:6.2f}s  (Aufsprung verworfen: {kmh:.0f} km/h, {'aufgetippt' if kmh < MIN_BOUNCE_KMH else 'unplausibel, eher Schlag'})")

    def depth_of(q: float, side: int) -> Optional[float]:
        y = player_y(q, Side.FAR if side > 0 else Side.NEAR) if player_y else None
        return None if y is None else abs(y)

    found = find_hits(cam, t, clean, [c / fps for c in cuts], depth_of)
    for h in found:
        same = [x for x in exact if abs(x.t - h.t) < 0.35 and x.pos[1] * h.side > 0 and HIT_HEIGHT[0] <= x.pos[2] <= HIT_HEIGHT[1]]
        if same:
            h.t = float(min(same, key=lambda x: abs(x.t - h.t)).t)

    for k, h in enumerate(found):
        side = Side.FAR if h.side > 0 else Side.NEAR
        t_next = found[k + 1].t if k + 1 < len(found) else float("inf")
        serve = k == 0 or h.t - found[k - 1].t > SERVE_PAUSE
        ev = VideoEvent(EventKind.HIT, h.t, np.zeros(3), 0.0, side, estimated=h.unseen)
        b = next((c for c, _ in bounces if h.t + 0.1 < c.t < t_next and c.pos[1] * h.side < 0), None)
        guess_next = k + 1 < len(found) and found[k + 1].unseen
        depth = depth_of(h.t, h.side)
        start, _ = h.arc.state_at(h.t)
        spin = float(np.clip(h.arc.q[6], -MAX_SPIN, MAX_SPIN))
        near = _arc_bounce(cam, h.after)
        if b is not None:
            sel = (t > h.t) & (t < b.t) & ~np.isnan(clean[:, 0])
            f = fit_anchored(cam, t[sel], clean[sel], b.t, b.pos, init=b.incoming) if sel.sum() >= 6 else None
            if f is None or f.rms_px > max(1.5 * b.incoming.rms_px, b.incoming.rms_px + 0.5):
                f = b.incoming
            p, _ = f.state_at(np.array([h.t]))
            start = p if np.all(np.isfinite(p)) else start
            goal, spin = (b.t, np.asarray(b.pos)), f.spin_cl
        elif near is not None and _on_court(near[1], -h.side):
            goal = near
        else:
            goal = _landing(h.after, found[k + 1].arc.t_lo if guess_next else t_next)
            if goal is None and h.after and 0 < t_next - h.after[-1].t_hi < 0.4 and not guess_next:  # aus der Luft genommen
                goal = t_next, h.after[-1].pos(t_next)[0]
        ev.estimated = ev.estimated or b is None
        if goal is not None and not h.unseen and goal[0] - h.t > 0.15 and _on_court(goal[1], -h.side):
            T = goal[0] - h.t
            hit = _hit_point(start[0], h.side, False, depth)
            if serve:
                p = _hit_point(start[0], h.side, True, None)
                if np.linalg.norm(goal[1] - p) / T * 3.6 >= SERVE_MIN_KMH and (depth is None or depth > HALF_LENGTH - 2):
                    hit, ev.serve = p, True
            m = _ballistic(hit, goal[1], T, spin)
            if m is not None and m.mean_kmh >= MIN_SHOT_KMH:
                ev.metrics, ev.pos, ev.speed_kmh = m, hit, m.launch_kmh
        out.events.append(ev)

    for c, kmh in bounces:
        x, y = float(c.pos[0]), float(c.pos[1])
        side = Side.NEAR if y < 0 else Side.FAR
        area, label = half_court(side, doubles), "Feld"
        last = max((e for e in out.hits if e.t < c.t), key=lambda e: e.t, default=None)
        first = last is not None and not any(last.t < d.t < c.t for d, _ in bounces)
        if first and last.serve and last.side is not side:
            deuce = (last.pos[0] > 0) == (last.side is Side.NEAR)
            half = CourtHalf.DEUCE if deuce else CourtHalf.AD
            area, label = service_box(side, half), f"Aufschlagfeld {half.value}"
        out.events.append(VideoEvent(EventKind.BOUNCE, c.t, np.array(c.pos), kmh, side,
                                     call=call_ball(x, y, area, call_uncertainty(cam, x, y, area)), area=label))
    out.events.sort(key=lambda q: q.t)
    for q in out.events:
        log("   " + describe(q))
    return out


def call_text(c: LineCall) -> str:
    return "ZU KNAPP" if c.is_close else "IN" if c.is_in else "OUT"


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
