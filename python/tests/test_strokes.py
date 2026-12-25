"""Vorhand/Rückhand aus der Körperseite des Balls."""
import numpy as np
import pytest

from ballistic.court import Side
from ballistic.strokes import ball_on_right, body_offset, feet_depth, hand_offset, is_volley, stroke, stroke_by_hands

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


def test_volley_needs_net_and_no_bounce():
    assert is_volley(False, 1.2, 6.0)
    assert not is_volley(True, 1.2, 6.0)  # aufgesprungen
    assert not is_volley(False, 1.2, 12.0)  # an der Grundlinie sagt ein fehlender Aufsprung nichts
    assert not is_volley(False, 2.4, 6.0)  # so lange fliegt kaum ein Ball
    assert not is_volley(False, None, 6.0)  # Return oder zwei Schläge derselben Seite
    assert not is_volley(False, 1.2, None)


def test_single_wrong_box_does_not_move_the_player():
    feet = {15: 13.0, 18: 13.2, 20: 4.0, 23: 13.1, 39: 5.0}
    assert feet_depth(feet.get, 40, HIT, FPS) == pytest.approx(13.05)  # Bild 39 liegt außerhalb des Zeitfensters
    assert feet_depth(lambda i: None, 40, HIT, FPS) is None


def test_hands_decide_where_the_ball_tells_nothing():
    assert hand_offset([0.2, None, -0.9, 0.22, None], Side.NEAR) == 0.2  # ein Ausreißer zählt nicht
    assert hand_offset([0.2, None, -0.9, 0.22, None], Side.FAR) == -0.2  # er schaut zur Kamera
    assert hand_offset([None, 0.2, None], Side.NEAR) is None
    assert [stroke_by_hands(r, 0.0) for r in (0.2, 0.07, 0.0, -0.1, None)] == ["vorhand", None, None, "rueckhand", None]
    assert [stroke_by_hands(0.0, l, left_handed=True) for l in (-0.2, 0.0, 0.2, None)] == ["vorhand", None, "rueckhand", None]
