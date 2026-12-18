"""Ballereignisse eines Ballwechsels -> Schläge + Vorschlag für die Zählung.

Die Zuordnung ist bewusst ein *Vorschlag*: Die App zeigt ihn an, der Nutzer
bestätigt oder korrigiert (Undo). Netzberührungen, Volleys und Fußfehler
werden hier noch nicht erkannt.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from enum import Enum
from typing import Optional

from .court import CourtHalf, Side, call_ball, half_court, service_box
from .scoring import PointEnd, Shot, Spin, Stroke
from .trajectory import BallEvent, EventKind


class RallyOutcome(str, Enum):
    FAULT = "fault"  # Fehlaufschlag (1. oder 2.)
    POINT = "point"
    UNKNOWN = "unknown"  # Aufzeichnung endet ohne Entscheidung -> manuell


@dataclass
class RallyResult:
    outcome: RallyOutcome
    shots: list[Shot] = field(default_factory=list)
    winner_side: Optional[Side] = None
    end: PointEnd = PointEnd.UNKNOWN
    reason: str = ""


def side_of_y(y: float) -> Side:
    return Side.NEAR if y < 0 else Side.FAR


def spin_from_cl(cl: Optional[float]) -> Spin:
    if cl is None:
        return Spin.UNKNOWN
    if cl > 0.06:
        return Spin.TOPSPIN
    if cl < -0.06:
        return Spin.SLICE
    return Spin.FLAT


def interpret_rally(
    events: list[BallEvent],
    server_side: Side,
    serve_half: CourtHalf,
    player_on: dict[Side, int],
    doubles: bool = False,
) -> RallyResult:
    """events: zeitlich sortiert (HIT/BOUNCE) ab dem Aufschlag."""
    evs = sorted(events, key=lambda e: e.t)
    hits = [i for i, e in enumerate(evs) if e.kind is EventKind.HIT]
    if not hits:
        return RallyResult(RallyOutcome.UNKNOWN, reason="kein Schlag erkannt")
    shots: list[Shot] = []
    for n, hi in enumerate(hits):
        h = evs[hi]
        hitter = server_side if n == 0 else side_of_y(h.pos[1])
        target = hitter.other
        nxt = hits[n + 1] if n + 1 < len(hits) else len(evs)
        bounces = [e for e in evs[hi + 1 : nxt] if e.kind is EventKind.BOUNCE]
        shot = Shot(
            player=player_on[hitter],
            stroke=Stroke.SERVE if n == 0 else Stroke.UNKNOWN,
            spin=spin_from_cl(h.spin_cl),
            speed_kmh=h.speed_kmh,
            time_s=h.t,
        )
        shots.append(shot)
        if not bounces:
            if n + 1 < len(hits):
                continue  # Volley/Flugball: Gegner hat vor dem Aufsprung getroffen
            return RallyResult(RallyOutcome.UNKNOWN, shots, reason="Ende ohne Aufsprung")
        b = bounces[0]
        shot.bounce_xy = (float(b.pos[0]), float(b.pos[1]))
        area = service_box(target, serve_half) if n == 0 else half_court(target, doubles)
        call = call_ball(b.pos[0], b.pos[1], area)
        shot.result = "in" if call.is_in else "out"
        if not call.is_in:
            if n == 0:
                return RallyResult(RallyOutcome.FAULT, shots, reason=f"Aufschlag aus ({call.distance_m * 100:+.0f} cm)")
            return RallyResult(
                RallyOutcome.POINT, shots, winner_side=target, end=PointEnd.UNKNOWN,
                reason=f"Ball aus ({call.distance_m * 100:+.0f} cm)",
            )
        if len(bounces) >= 2 or n + 1 == len(hits):
            # zweiter Aufsprung bzw. nicht mehr zurückgespielt
            end = PointEnd.ACE if n == 0 else PointEnd.WINNER
            reason = "zweiter Aufsprung" if len(bounces) >= 2 else "nicht zurückgespielt"
            if len(bounces) < 2 and n + 1 == len(hits):
                # Aufzeichnung endet nach gültigem Aufsprung: sehr wahrscheinlich Punkt
                reason += " (unbestätigt)"
            return RallyResult(RallyOutcome.POINT, shots, winner_side=hitter, end=end, reason=reason)
    return RallyResult(RallyOutcome.UNKNOWN, shots, reason="unklar")
