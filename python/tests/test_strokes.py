"""Vorhand/Rückhand aus der Körperseite des Balls."""
import numpy as np
import pytest

from ballistic.court import Side
from ballistic.strokes import ball_on_right, body_offset, stroke

FPS = 30.0
HIT = 20 / FPS


def scene(before: float, after: float):
    """Spieler mit Mitte bei u = 500, 200 Pixel hoch; der Ball kommt bei `before` an und fliegt bei `after` weg. Treffer in Bild 20."""
    uv = np.full((40, 2), np.nan)
    uv[10:21] = [500 + before, 400]
    uv[21:30] = [500 + after, 400]
    return uv, lambda i: (450, 300, 100, 200)


@pytest.mark.parametrize("side,art", [(Side.NEAR, "vorhand"), (Side.FAR, "rueckhand")])
def test_side_decides_and_far_player_is_mirrored(side, art):
    uv, box = scene(80, -80)
    offset = body_offset(uv, box, HIT, FPS)
    assert offset == 0.4  # der abfliegende Ball zählt nicht
    right = ball_on_right(offset, side)
    assert stroke(right) == art
    assert stroke(right, left_handed=True) not in (art, None)


def test_unknown_stays_open():
    uv, box = scene(10, 80)
    assert stroke(ball_on_right(body_offset(uv, box, HIT, FPS), Side.NEAR)) is None  # vor dem Körper
    uv[:21] = np.nan
    assert body_offset(uv, box, HIT, FPS) is None  # erst nach dem Treffer zu sehen
    uv, _ = scene(80, 80)
    assert body_offset(uv, lambda i: None, HIT, FPS) is None  # Spieler nicht im Bild
    assert body_offset(uv, lambda i: (450, 300, 100, 200) if i == 3 else None, HIT, FPS) is None  # vor zu langer Zeit gesehen
    assert stroke(None, left_handed=True) is None
