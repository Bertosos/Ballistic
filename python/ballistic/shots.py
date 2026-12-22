"""Ballspur -> geprüfte Schläge und Aufsprünge mit In/Out (ein Video, beliebig viele Ballwechsel).

`analyze_track` liefert rohe Ereignisse; hier werden unplausible verworfen (mit Begründung im
Protokoll) und Schläge, die selbst nicht zu sehen waren, aus der Anflugbahn zurückgerechnet.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Callable, Optional

import numpy as np

from .camera import Camera, ground_error_jacobian
from .court import CourtHalf, LineCall, Side, call_ball, half_court, service_box
from .trajectory import EventKind, ShotMetrics, analyze_track, shot_metrics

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
    estimated: bool = False  # Schlag aus der Anflugbahn zurückgerechnet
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


def _back_calculated_hit(flight, t_bounce: float, hitter: Side, y_hit: float):
    """Schlagzeitpunkt = wo die Anflugbahn die Linie y_hit (Standort des Spielers) kreuzt."""
    ts = np.linspace(t_bounce - 2.0, t_bounce, 400)
    P, _ = flight.state_at(ts)
    beyond = P[:, 1] >= y_hit if hitter is Side.FAR else P[:, 1] <= y_hit
    k = np.nonzero(beyond)[0]
    return (float(ts[k[-1]]), P[k[-1]]) if len(k) else None


def analyze_segments(
    cam: Camera,
    uv: np.ndarray,
    fps: float,
    segments: list[tuple[int, int]],
    player_y: Optional[PlayerY] = None,
    doubles: bool = False,
) -> VideoAnalysis:
    """uv: entzerrte Ballspur (N, 2). player_y(t, seite): Längsposition des Spielers, falls bekannt."""
    out = VideoAnalysis()
    for s, e in segments:
        t = np.arange(s, e) / fps
        log = out.log.append
        log(f"Abschnitt {s / fps:5.1f}-{e / fps:5.1f} s ({int((~np.isnan(uv[s:e, 0])).sum())} Ballbilder)")
        try:
            res = analyze_track(cam, t, uv[s:e])
        except (ValueError, np.linalg.LinAlgError) as ex:
            log(f"   Fehler: {ex}")
            continue
        out.bounce_candidates += len(res.bounce_candidates)
        flights = {round(c.t, 4): c.incoming for c in res.bounce_candidates if c.ok}
        seg: list[VideoEvent] = []
        for ev in res.events:
            x, y, z = (float(q) for q in ev.pos)
            side = Side.NEAR if y < 0 else Side.FAR
            if ev.kind is EventKind.HIT:
                m = ev.metrics
                bad = None
                if not (HIT_HEIGHT[0] <= z <= HIT_HEIGHT[1]):
                    bad = f"Treffpunkt {z:.1f} m hoch"
                elif ev.speed_kmh > MAX_HIT_KMH:
                    bad = f"{ev.speed_kmh:.0f} km/h"
                elif m is not None and m.net_clearance_m is None:
                    bad = "Bahn überquert das Netz nicht (Spur beginnt mitten im Flug)"
                if bad:
                    log(f"   {ev.t:6.2f}s  (Schlag verworfen: {bad})")
                    continue
                serve = not seg and abs(y) > 10.5 and z > 1.9
                seg.append(VideoEvent(EventKind.HIT, ev.t, np.array(ev.pos), float(ev.speed_kmh), side, serve, metrics=m))
                continue
            if ev.speed_kmh < MIN_BOUNCE_KMH or ev.speed_kmh > MAX_BOUNCE_KMH:
                why = "aufgetippt" if ev.speed_kmh < MIN_BOUNCE_KMH else "unplausibel, eher Schlag"
                log(f"   {ev.t:6.2f}s  (Aufsprung verworfen: {ev.speed_kmh:.0f} km/h, {why})")
                continue
            last = seg[-1] if seg else None
            area, label = half_court(side, doubles), "Feld"
            if last is not None and last.kind is EventKind.HIT and last.serve:
                deuce = (last.pos[0] > 0) == (last.side is Side.NEAR)
                half = CourtHalf.DEUCE if deuce else CourtHalf.AD
                area, label = service_box(side, half), f"Aufschlagfeld {half.value}"
            if last is None or last.kind is not EventKind.HIT:
                fl, hitter = flights.get(round(ev.t, 4)), side.other
                y_p = player_y(ev.t - 0.5, hitter) if player_y else None
                if y_p is None:
                    y_p = 12.5 if hitter is Side.FAR else -12.5
                bc = _back_calculated_hit(fl, ev.t, hitter, y_p) if fl is not None else None
                if bc is not None:
                    th, ph = bc
                    m = shot_metrics(fl, th, ev.t)
                    if HIT_HEIGHT[0] <= ph[2] <= 3.2 and m.launch_kmh <= MAX_HIT_KMH and (last is None or th > last.t):
                        seg.append(VideoEvent(EventKind.HIT, th, ph, m.launch_kmh, hitter, estimated=True, metrics=m))
                    else:
                        log(f"   (Rückrechnung verworfen: Treffpunkt {ph[2]:.1f} m, {m.launch_kmh:.0f} km/h)")
            seg.append(VideoEvent(EventKind.BOUNCE, ev.t, np.array(ev.pos), float(ev.speed_kmh), side,
                                  call=call_ball(x, y, area, call_uncertainty(cam, x, y, area)), area=label))
        for q in seg:
            log("   " + describe(q))
        out.events += seg
    out.events.sort(key=lambda q: q.t)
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
    txt = f"{e.t:6.2f}s  {'AUFSCHLAG' if e.serve else 'Schlag'} {where}{' (zurückgerechnet)' if e.estimated else ''}"
    if m is None:
        return f"{txt}  {e.speed_kmh:.0f} km/h"
    net = "" if m.net_clearance_m is None else f", Netz {m.net_clearance_m:+.2f} m"
    return (f"{txt}  Abflug {m.launch_kmh:3.0f} | Ø {m.mean_kmh:3.0f} | Aufsprung {m.landing_kmh:3.0f} km/h  "
            f"Treffpunkt {m.hit_height_m:.1f} m hoch, {m.behind_baseline_m:+.1f} m zur Grundlinie{net}, {m.spin_label}")
