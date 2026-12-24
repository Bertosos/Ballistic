"""Vorhand/Rückhand aus der Körperseite des Balls (tools/prototyp/schlagart.py)."""
import os
import sys

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "tools", "prototyp"))

from ballistic.court import Side  # noqa: E402
from schlagart import body_side, stroke  # noqa: E402

FPS = 30.0


def scene(before: float, after: float):
    """Spieler mit Mitte bei u = 500, 200 Pixel hoch; der Ball kommt bei `before` an und fliegt bei `after` weg. Treffer in Bild 20."""
    uv = np.full((40, 2), np.nan)
    uv[10:21] = [500 + before, 400]
    uv[21:30] = [500 + after, 400]
    return uv, [{Side.NEAR: (450, 300, 100, 200), Side.FAR: (450, 300, 100, 200)} for _ in range(40)]


def test_side_decides_and_far_player_is_mirrored():
    uv, boxes = scene(80, -80)
    for side, art in ((Side.NEAR, "vorhand"), (Side.FAR, "rueckhand")):
        o = body_side(uv, boxes, 20 / FPS, side, FPS)
        assert o == 0.4  # der abfliegende Ball zählt nicht
        assert stroke(o, side) == art
        assert stroke(o, side, left_handed=True) != art


def test_unknown_stays_open():
    uv, boxes = scene(10, 80)
    assert stroke(body_side(uv, boxes, 20 / FPS, Side.NEAR, FPS), Side.NEAR) is None  # vor dem Körper
    uv[:21] = np.nan
    assert body_side(uv, boxes, 20 / FPS, Side.NEAR, FPS) is None  # erst nach dem Treffer zu sehen
    uv, _ = scene(80, 80)
    assert body_side(uv, [{} for _ in range(40)], 20 / FPS, Side.NEAR, FPS) is None  # Spieler nicht im Bild
