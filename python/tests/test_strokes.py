"""Vorhand/Rückhand aus Schulterdrehung und Körperseite des Balls, Volley."""
import numpy as np
import pytest

from ballistic.camera import Camera
from ballistic.court import Side
from ballistic.strokes import (Look, Person, Strip, ball_box, ball_on_right, body_offset, feet_depth, fell_below_feet, is_unsure, is_volley, reaching_box,
                               shoulder_turn, stroke, stroke_by_body, stroke_by_hands)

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
    assert offset == pytest.approx(0.4)  # der abfliegende Ball zählt nicht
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


def test_ball_crossing_the_body_counts_where_it_is_going():
    """Rückhand: Der Ball kommt von rechts und ist beim (etwas zu früh erkannten) Treffer noch nicht vorbei."""
    for fps in (30.0, 60.0):
        uv, k = np.full((80, 2), np.nan), np.arange(80)
        hit = round(20 / 30 * fps)
        uv[: hit + 1] = np.c_[500 + 30 - 1200 * (k[: hit + 1] - hit) / fps, np.full(hit + 1, 400)]  # 6 Körperhöhen je Sekunde nach links
        assert body_offset(uv, lambda i: (450, 300, 100, 200), 20 / 30, fps) == pytest.approx(0.15 - 0.4, abs=1e-6)
        uv[: hit - 1] = np.nan  # zu wenige Bilder für eine Richtung
        assert 0.15 <= body_offset(uv, lambda i: (450, 300, 100, 200), 20 / 30, fps) < 0.3


def test_near_player_with_a_long_step_or_cut_off_legs():
    head = lambda b: None if b[1] < 400 else 400.0  # noqa: E731
    assert reaching_box([(600, 500, 320, 300), (900, 420, 30, 60), (0, 100, 300, 300)], head, 1080) == (600, 500, 320, 300)  # weiter Schritt
    assert reaching_box([(300, 900, 200, 180)], head, 1080) == (300, 900, 200, 400.0)  # Beine unterhalb des Bilds
    assert reaching_box([(300, 1050, 90, 30)], head, 1080) is None  # nur ein Arm
    assert reaching_box([(300, 600, 200, 200)], head, 1080) is None  # zu klein für jemanden, der dort steht


def test_volley_needs_net_and_no_bounce():
    assert is_volley(False, 1.2, 6.0)
    assert not is_volley(True, 1.2, 6.0)  # aufgesprungen
    assert not is_volley(False, 1.2, 12.0)  # an der Grundlinie sagt ein fehlender Aufsprung nichts
    assert not is_volley(False, 1.9, 6.0)  # so lange fliegt kaum ein Ball
    assert not is_volley(False, None, 6.0)  # Return oder zwei Schläge derselben Seite
    assert not is_volley(False, 1.2, None)


def test_single_wrong_box_does_not_move_the_player():
    feet = {15: 13.0, 18: 13.2, 20: 4.0, 23: 13.1, 39: 5.0}
    assert feet_depth(feet.get, 40, HIT, FPS) == pytest.approx(13.05)  # Bild 39 liegt außerhalb des Zeitfensters
    assert feet_depth(lambda i: None, 40, HIT, FPS) is None


def test_shoulders_decide_and_the_ball_helps_where_they_are_unclear():
    assert shoulder_turn([-0.5, None, -0.6], Side.NEAR) == pytest.approx(0.55)  # rechte Schulter näher an der Kamera, also hinten
    assert shoulder_turn([-0.5, 0.9, -0.6], Side.FAR) == -0.5  # er schaut zur Kamera; ein Ausreißer zählt nicht
    assert shoulder_turn([None, 0.5, None], Side.NEAR) is None
    fore, back = "vorhand", "rueckhand"
    assert [stroke_by_body(0.5, r) for r in (True, False, None)] == [fore] * 3  # deutlich gedreht: Der Ball zählt nicht
    assert [stroke_by_body(-0.5, r) for r in (True, False, None)] == [back] * 3
    assert [stroke_by_body(0.1, r) for r in (True, False, None)] == [fore, None, None]  # kaum gedreht: Beide müssen passen
    assert [stroke_by_body(None, r) for r in (True, False, None)] == [fore, back, None]  # niemand erkannt: nur der Ball
    assert [stroke_by_body(t, r, left_handed=True) for t, r in ((0.5, None), (-0.5, None), (-0.1, False), (-0.1, True), (None, True))] == [back, fore, fore, None, back]


def test_without_shoulders_the_old_rule_with_the_hands_holds():
    fore, back = "vorhand", "rueckhand"
    assert [stroke_by_hands(r, 0.0) for r in (0.2, 0.07, 0.0, -0.1, None)] == [fore, None, None, back, None]
    assert [stroke_by_hands(0.0, l, left_handed=True) for l in (-0.2, 0.0, 0.2, None)] == [fore, None, back, None]
    assert [stroke_by_body(None, r, hands=(-0.1, 0.0)) for r in (True, False, None)] == [fore, back, back]  # der Ball geht vor
    assert stroke_by_body(None, None, True, (0.0, -0.2)) == fore
    assert [stroke_by_body(t, None, hands=(-0.1, 0.0)) for t in (0.5, 0.1)] == [fore, None]  # sind die Schultern bekannt, zählen die Hände nicht


def test_unsure_when_only_one_weak_sign_decides():
    assert [is_unsure(t, True, True) for t in (0.5, 0.1, -0.1, -0.5, None)] == [False, True, True, False, True]
    assert [is_unsure(None, False, r) for r in (True, False, None)] == [False, False, True]  # nicht angesehen: wie in App 0.31


def test_player_next_to_the_ball():
    cam = Camera.look_at([0.0, -19.0, 3.0], [0.0, 0.0, 0.5], 70.0)
    for side, y in ((Side.FAR, 12.0), (Side.NEAR, -12.0)):
        ball, foot, head = cam.project([[1.0, y, 1.0], [1.0, y, 0.0], [1.0, y, 1.8]])
        h, down = ball_box(cam, ball, side, y)
        assert h == pytest.approx(foot[1] - head[1]) and ball[1] + down == pytest.approx((foot[1] + head[1]) / 2)
        assert ball_box(cam, ball, side, 0.0) == ball_box(cam, ball, side, -y) == ball_box(cam, ball, side, 12.5 if y > 0 else -12.5)  # unbekannt oder falsche Seite


def test_ball_below_the_feet_of_the_far_player_has_bounced():
    drop = [(-0.9, 1.0), (-0.7, 0.4), (-0.5, -0.2), (-0.2, 0.3)]
    assert fell_below_feet(drop, 1.2, Side.FAR)
    assert not fell_below_feet(drop, 1.2, Side.NEAR)
    assert not fell_below_feet(drop, 0.6, Side.FAR)  # der tiefste Ort ist gleich nach dem Schlag des Gegners
    assert not fell_below_feet([(-0.5, -0.2), (-0.3, 0.6), (-0.2, 0.7)], 1.2, Side.FAR)  # steigt vom Schläger des Gegners hoch


def person(x: float, y: float, h: float, turn: float):
    """Gelenknetz, das genau einen Menschen sieht: Mitte (x, y), h Pixel hoch, rechte Schulter um turn Körperhöhen weiter weg als die linke."""
    calls = []

    def net(u, v, edge):
        calls.append((u, v, edge))
        if abs(x - u) > 0.3 * edge or abs(y - v) > 0.3 * edge or not 0.3 * edge < h < 0.95 * edge:
            return None
        p = [[(x - u) / edge + 0.5, (y - v) / edge + 0.5, 0.0] for _ in range(33)]
        p[0][1] -= h / 1.12 / 2 / edge
        for i in range(27, 33):
            p[i][1] += h / 1.12 / 2 / edge
        p[12][2] = turn * h / edge
        return p

    return net, calls


def test_look_uses_the_box_and_searches_at_the_ball_without_one():
    net, calls = person(500, 400, 100, -0.4)
    look = Look(Side.NEAR, [(480, 350, 40, 100)] * 3, (900, 400, 100))
    for k in range(3):
        look.see(k, net)
    assert look.turn() == pytest.approx(0.4) and calls == [(500, 400, 150)] * 3

    net, calls = person(500, 400, 100, 0.4)
    look = Look(Side.FAR, [None] * 3, (560, 395, 110))  # Ball rechts neben ihm, Größe nur ungefähr bekannt
    for k in range(3):
        look.see(k, net)
    assert look.turn() == pytest.approx(0.4) and len(calls) <= 6
    assert calls[-1] == pytest.approx((500, 400, 150), abs=1)  # beim nächsten Bild gleich an der Stelle

    for place, height in (((560, 395, 250), 100), ((560, 395, 110), 300), (None, 100)):  # zu klein, zu groß, Ball nicht gesehen
        net, calls = person(500, 400, height, 0.4)
        look = Look(Side.FAR, [None] * 3, place)
        look.see(0, net)
        assert look.turns[0] is None and look.turn() is None


def test_look_searches_the_whole_width():
    """Ohne Kasten und ohne Ball: Einer schaut zu, der andere läuft und holt aus."""
    strip = Strip(300.0, 1020.0, 400.0, 60.0)
    watcher, runner = Person(0.8, 400, 400, 20, 60), [Person(0.6, 700 + 25 * i, 405, 20, 58) for i in range(3)]

    def turn(near_ball, people, boxes=None):
        look, asked = Look(Side.FAR, boxes or [None] * 3, near_ball, strip), []

        def net(x, y, edge):
            if not boxes and edge not in (90, 87):
                return None  # neben dem Ball gesucht
            p = [[0.5, 0.5, 0.0] for _ in range(33)]
            p[12][2] = (-0.5 if x < 500 else 0.4) / 1.5
            return p

        for k in range(3):
            look.see(k, net, lambda s, k=k: asked.append(s) or people(k))
        return look.turn(), len(asked)

    both = lambda k: [watcher, runner[k]]  # noqa: E731
    assert turn(None, both) == (pytest.approx(0.4), 3)
    assert turn((390, 400, 200), both) == (pytest.approx(-0.5), 3)  # der Ball ist beim anderen
    assert turn((100, 400, 200), both) == (pytest.approx(0.4), 3)  # der Ball ist auf dem Nachbarplatz
    assert turn(None, both, [(690, 370, 20, 60)] * 3) == (pytest.approx(0.4), 0)  # im Kasten erkannt: nicht gesucht
    assert turn(None, lambda k: [runner[1]] if k == 1 else []) == (None, 3)


def test_strip_keeps_everyone_once_and_only_on_the_far_side():
    strip = Strip(300.0, 1020.0, 400.0, 60.0)
    assert strip.tiles() == [(540, 400, 480), (780, 400, 480)] and Strip(300.0, 700.0, 400.0, 60.0).tiles() == [(500, 400, 480)]
    good = Person(0.5, 500, 410, 20, 60)
    wrong = [Person(0.4, 503, 408, 22, 58), Person(0.9, 600, 600, 30, 70), Person(0.9, 700, 400, 20, 30), Person(0.9, 800, 400, 50, 120), Person(0.9, 200, 400, 20, 60)]
    assert strip.people(wrong + [good]) == [good]  # doppelt, der vordere Spieler, zu klein, zu groß, neben dem Platz
