"""Fensterwahl: wo das Ballnetz hinsieht und wo es sich Durchläufe spart."""
import numpy as np
import pytest

from ballistic.camera import Camera
from ballistic.court import HALF_LENGTH
from ballistic.windows import SMALL, WindowChooser, strip


def play(fps, n, ball, **kw):
    """ball(i, k, a): Ort in Bild i, wenn es an Stelle k des Fensters ab a liegt, oder None."""
    ran = {}

    def run(a, where):
        ran[a] = where
        for k in range(3):
            p = ball(a + k * c.stride, k, a)
            if p is not None:
                c.found(a + k * c.stride, [p])

    c = WindowChooser(fps, 1920, run, **kw)
    held = 0
    for i in range(n):
        c.add(i)
        held = max(held, i + 1 - c.done)
    c.finish()
    assert held <= c.lookback
    return c, ran


@pytest.mark.parametrize("fps", [30.0, 50.0, 60.0, 120.0])
def test_empty_video_is_looked_at_once(fps):
    c, ran = play(fps, 900, lambda i, k, a: None)
    seen = [a + k * c.stride for a in ran for k in range(3)]
    assert len(seen) == len(set(seen)) and set(range(900 - 3 * c.stride + 1)) <= set(seen)


@pytest.mark.parametrize("fps", [30.0, 50.0, 60.0])
def test_second_looks_only_near_a_ball(fps):
    first, last = round(10 * fps), round(11 * fps)
    c, ran = play(fps, round(20 * fps), lambda i, k, a: (300 + 600 * i / fps % 1500, 400.0) if first <= i <= last else None)
    again = [a for a in ran if a % (3 * c.stride) >= c.stride]
    assert again and all(first - c.gap <= a + 2 * c.stride and a <= last + c.gap for a in again)
    assert set(range(first - c.gap, last + c.gap)) <= {a + k * c.stride for a in again for k in range(3)} | set(range(first, last + 1))


def test_a_ball_lying_around_needs_no_second_look():
    _, ran = play(30.0, 900, lambda i, k, a: (500.0, 600.0))
    assert all(a % 3 == 0 for a in ran)


def test_gap_in_a_flight_gets_two_more_looks_in_a_small_cut_out():
    path = lambda i: (300.0 + 12 * (i - 100), 400.0)  # noqa: E731
    c, ran = play(30.0, 240, lambda i, k, a: path(i) if 100 <= i <= 160 and i != 130 else None)
    again = [a for a in ran if a % 3]
    assert sum(a <= 130 <= a + 2 for a in ran) == 3
    for a in again:
        if a <= 130 <= a + 2:
            assert ran[a] is not None and np.hypot(*np.subtract(ran[a], path(130))) < 40
    assert all(ran[a] is None for a in ran if a % 3 == 0)  # im ersten Durchgang immer das ganze Bild
    assert all(100 - c.gap <= a + 2 and a <= 160 + c.gap for a in again)
    assert {a for a in range(100, 159) if a % 3} & set(ran) == {128, 130}  # mitten im Flug nur um die Lücke
    assert max(SMALL) <= 288


def test_two_balls_far_apart_need_the_whole_picture():
    """Am Rand liegt ein Ball, der in keinem Bild fehlt; der echte fehlt in Bild 130. Um den liegenden herum wäre er nicht zu sehen."""
    def ran(lying):
        c = WindowChooser(30.0, 1920, lambda a, where: (out.__setitem__(a, where), [c.found(i, [p for p in ([lying] if i % 2 else []) + ([(900.0 + i, 400.0)] if 100 <= i <= 160 and not 129 <= i <= 131 else [])]) for i in range(a, a + 3)]))
        out = {}
        for i in range(240):
            c.add(i)
        c.finish()
        return [out[a] for a in out if a % 3 and a <= 130 <= a + 2]

    assert ran((1666.0, 601.0)) == [None, None]
    assert None not in ran((1000.0, 450.0))


def test_no_second_look_without_gaps():
    _, ran = play(30.0, 240, lambda i, k, a: (300.0 + 12 * i, 400.0) if 100 <= i <= 160 and i != 130 else None, gaps=False)
    assert all(a % 3 == 0 for a in ran)


def test_strip_covers_the_court_and_high_balls():
    for height, far in ((1.3, 6.3), (2.4, 6.4), (3.4, 6.5), (3.5, 7.0)):
        cam = Camera.look_at([0, -HALF_LENGTH - far, height], [0, 1.0, 0], hfov_deg=74, width=1920, height=1080)
        top, h = strip(cam)
        assert top % 8 == 0 and h % 8 == 0 and 0 <= top <= 288 - h
        if h < 288:
            rows = [cam.project([[0.0, y, z]])[0, 1] * 512 / 1920 for y, z in ((0, 5.9), (HALF_LENGTH, 3.0), (-HALF_LENGTH, 0.0))]
            assert all(top <= max(0, r) <= top + h for r in rows)
