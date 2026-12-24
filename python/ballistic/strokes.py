"""Vorhand oder Rückhand: Auf welcher Körperseite ist der Ball kurz vor dem Treffer?

Der vordere Spieler ist von hinten zu sehen: Beim Rechtshänder liegt der Ball bei der Vorhand rechts vom Körper. Der hintere schaut
zur Kamera, dort ist es umgekehrt. Gemessen wird der Abstand Ball - Mitte des Spielerkastens in Körperhöhen an den letzten zwei
Bildern mit Ball vor dem Treffer. Nach dem Treffer zählt nichts mehr, da ist der Ball schon unterwegs. Ist der Abstand zu klein oder
fehlt Ball oder Spieler, bleibt die Schlagart offen (None). Ergebnisse an echten Videos: docs/UEBERGABE.md.
"""
from __future__ import annotations

from typing import Callable, Optional

import numpy as np

from .court import Side

BEFORE = 10 / 30  # s vor dem Treffer, in denen der Ball gesucht wird
BOX_GAP = 6 / 30  # s, so weit darf der nächste Spielerkasten vom Ballbild entfernt sein
LAST = 2  # so viele Ballorte vor dem Treffer
MIN_OFFSET = 0.12  # Körperhöhen

FOREHAND, BACKHAND = "vorhand", "rueckhand"


def body_offset(uv: np.ndarray, box: Callable[[int], Optional[tuple]], t: float, fps: float) -> Optional[float]:
    """Abstand des Balls von der Körpermitte kurz vor dem Treffer in Körperhöhen, positiv = rechts im Bild.

    uv: Ballspur je Bild (NaN = nicht gesehen); box(i): Kasten (x, y, Breite, Höhe) des Spielers in Bild i oder None. Beides in
    denselben Pixeln.
    """
    hit, before, gap, offsets = round(t * fps), round(BEFORE * fps), round(BOX_GAP * fps), []
    for i in range(min(hit, len(uv) - 1), max(-1, hit - before - 1), -1):
        if np.isnan(uv[i, 0]):
            continue
        near = sorted((abs(j - i), j) for j in range(max(0, i - gap), min(len(uv), i + gap + 1)))
        b = next((b for _, j in near if (b := box(j)) is not None), None)
        if b is not None:
            offsets.append((uv[i, 0] - b[0] - b[2] / 2) / b[3])
            if len(offsets) == LAST:
                break
    return float(np.median(offsets)) if offsets else None


def ball_on_right(offset: Optional[float], side: Side) -> Optional[bool]:
    """Ist der Ball rechts vom Körper, vom Spieler aus gesehen? None = nicht zu entscheiden."""
    if offset is None or abs(offset) < MIN_OFFSET:
        return None
    return (offset > 0) == (side is Side.NEAR)


def stroke(right: Optional[bool], left_handed: bool = False) -> Optional[str]:
    """Aus der Körperseite des Balls wird erst mit der Schlaghand Vorhand oder Rückhand."""
    return None if right is None else FOREHAND if right != left_handed else BACKHAND
