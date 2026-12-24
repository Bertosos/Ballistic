import numpy as np
import pytest

from ballistic.camera_motion import rotate_points
from ballistic.court import CourtHalf, Side
from ballistic.players import clothing, plausible_box, sides
from ballistic.points import fit_score

DARK, WHITE = (28.0, 130.0, 129.0), (125.0, 124.0, 139.0)
F, N, D, A = Side.FAR, Side.NEAR, CourtHalf.DEUCE, CourtHalf.AD


def match(rng, lengths, a=DARK, b=WHITE, noise=5.0, light=lambda k: 1.0):
    """Farben hinten und vorn; a beginnt hinten, nach jedem Abschnitt werden die Seiten gewechselt."""
    far, near, start = [], [], []
    for s, n in enumerate(lengths):
        for k in range(n):
            for out, c in ((far, (a, b)[s % 2]), (near, (b, a)[s % 2])):
                c = np.array(c) * [light(len(near)), 1, 1]
                out.append(c + rng.normal(0, [noise, 1.5, 1.5]))
            start.append(k % 2 == 0)
    return far, near, start


def test_side_changes_are_found():
    rng = np.random.default_rng(1)
    far, near, start = match(rng, [6, 14, 9, 5])
    s = sides(far, near, start)
    assert s.front == [0] * 6 + [1] * 14 + [0] * 9 + [1] * 5
    assert [k + 1 for k, c in enumerate(s.changed) if c] == [6, 20, 29] and None not in s.changed


def test_front_player_out_of_view():
    rng = np.random.default_rng(2)
    far, _, start = match(rng, [6, 10])
    assert sides(far, [None] * 16, start).front == [0] * 6 + [1] * 10


def test_light_and_new_shirt_are_no_side_change():
    rng = np.random.default_rng(3)
    far, near, start = match(rng, [24], light=lambda k: 0.6 if k < 12 else 1.0)
    assert True not in sides(far, near, start).changed
    far, near, start = match(rng, [24])
    far[12:] = [c + [90, -10, 20] for c in far[12:]]  # der hintere zieht sich um
    assert True not in sides(far, near, start).changed


def test_similar_clothes_say_nothing():
    rng = np.random.default_rng(4)
    s = sides(*match(rng, [6, 10], WHITE, (120.0, 125.0, 137.0)))
    assert s.front == [None] * 16 and s.changed == [None] * 15
    assert sides([None] * 3, [None] * 3).changed == [None, None] and sides([], []).front == []


def test_change_at_unmeasured_points():
    """Zwei Punkte am Wechsel sind nicht zu sehen: Nur einer davon kann ein Spiel beginnen."""
    rng = np.random.default_rng(5)
    far, near, start = match(rng, [6, 10])
    far[5:7] = near[5:7] = [None, None]
    s = sides(far, near, start)
    assert s.changed[4:7] == [False, True, False] and s.front[4:8] == [0, 0, 1, 1]
    s = sides(far, near)  # ohne diese Hilfe bleibt offen, wo genau
    assert s.changed[4:7] == [None] * 3 and s.front[4:8] == [0, None, None, 1]


def test_first_point_after_the_change_was_missed():
    """Der erste Punkt des neuen Spiels fehlt in der Liste: Der Wechsel ist trotzdem genau dort, wo die Farben tauschen."""
    rng = np.random.default_rng(7)
    far, near, start = match(rng, [6, 10])
    s = sides(far[:6] + far[7:], near[:6] + near[7:], start[:6] + start[7:])
    assert s.front == [0] * 6 + [1] * 9 and s.changed[5]


def planes(shape=(240, 320), y=90, u=110, v=120):
    return np.full(shape, y, np.uint8), np.full((shape[0] // 2, shape[1] // 2), u, np.uint8), np.full((shape[0] // 2, shape[1] // 2), v, np.uint8)


def fill(p, x0, y0, x1, y1, c):
    for plane, value, d in zip(p, c, (1, 2, 2)):
        plane[y0 // d : y1 // d, x0 // d : x1 // d] = value


def test_clothing_ignores_the_wall():
    """Der Spieler füllt nur ein Drittel des Kastens, daneben ist eine helle Wand."""
    empty = planes()
    fill(empty, 100, 0, 320, 120, (200, 128, 128))
    frame = tuple(p.copy() for p in empty)
    fill(frame, 100, 60, 130, 160, (30, 130, 129))
    assert clothing(frame, empty, (100, 40, 90, 140)) == pytest.approx([30, 130, 129])
    assert clothing(empty, empty, (100, 40, 90, 140)) is None
    assert clothing(frame, empty, (400, 40, 90, 140)) is None


def test_clothing_with_a_turned_camera():
    rng = np.random.default_rng(6)
    empty = tuple(np.kron(rng.integers(40, 220, (s[0] // 8, s[1] // 8)), np.ones((8, 8))).astype(np.uint8) for s in ((240, 320), (120, 160), (120, 160)))
    w, f = np.array([0.0, 0.03, 0.0]), 400.0
    yy, xx = np.mgrid[0:240, 0:320]
    q = np.rint(rotate_points(np.c_[xx.ravel(), yy.ravel()], -w, f, 320, 240)).astype(int)
    turned = [np.clip(q[:, 1], 0, 239).reshape(240, 320), np.clip(q[:, 0], 0, 319).reshape(240, 320)]
    frame = (empty[0][turned[0], turned[1]], *(p[turned[0][::2, ::2] // 2, turned[1][::2, ::2] // 2] for p in empty[1:]))
    fill(frame, 140, 60, 170, 160, (30, 130, 129))
    assert clothing(frame, empty, (120, 40, 80, 140), w, f) == pytest.approx([30, 130, 129], abs=25)
    assert clothing(frame, empty, (140, 60, 30, 100), w, f) == pytest.approx([30, 130, 129], abs=2)


def test_whole_person():
    assert plausible_box(50, 130, 125) and not plausible_box(50, 60, 125) and not plausible_box(120, 130, 125) and not plausible_box(60, 300, 125)


def test_change_during_a_gap_is_found():
    """Acht Punkte lang ist niemand zu messen (das Licht hat gewechselt), danach stehen beide anders herum."""
    dark, light = [15.0, 130, 128], [125.0, 126, 138]
    far = [light] * 6 + [None] * 8 + [dark] * 4
    near = [dark] * 5 + [None] * 9 + [light] * 2 + [None] * 2
    r = sides(far, near, [k % 2 == 0 for k in range(18)])
    assert r.front[:6] == [0] * 6 and r.front[14:] == [1] * 4
    assert r.changed[:4] == [False] * 4 and None in r.changed[5:14] and False not in r.changed[5:14]


def test_nothing_is_known_beyond_the_last_measured_point():
    dark, light = [15.0, 130, 128], [125.0, 126, 138]
    r = sides([None] * 2 + [light] * 6 + [None] * 5, [None] * 2 + [dark] * 6 + [None] * 5, [k % 2 == 0 for k in range(13)])
    assert r.front == [None] * 2 + [0] * 6 + [None] * 5
    assert r.changed == [None] * 2 + [False] * 5 + [None] * 5


def test_shown_pictures_overrule_the_shirts():
    dark, light = [15.0, 130, 128], [125.0, 126, 138]
    start = [k % 2 == 0 for k in range(18)]
    far, near = [light] * 6 + [None] * 9 + [dark] * 3, [dark] * 6 + [None] * 12
    assert sides(far, near, start).front[-1] == 1
    # Zwei Wechsel in der Lücke, danach neue Hemden: Der Nutzer zeigt, dass hinten wieder derselbe steht wie am Anfang
    shown = [None] * 18
    shown[2] = shown[17] = True
    r = sides(far, near, start, shown)
    assert r.front[2] == r.front[17] == 0
    # Ein Wechsel ohne jede Spur in den Farben: irgendwo zwischen den beiden gezeigten Punkten, aber nicht außerhalb
    far, near, shown = [light] * 14, [dark] * 14, [None] * 14
    shown[3], shown[9] = True, False
    r = sides(far, near, start[:14], shown)
    assert r.front[:4] == [0] * 4 and r.front[9:] == [1] * 5
    assert r.changed[:3] == [False] * 3 and r.changed[9:] == [False] * 4 and None in r.changed[3:9]


def test_shown_pictures_help_when_both_look_the_same():
    same, shown = [[60.0, 128, 128]] * 10, [None] * 10
    shown[1], shown[4], shown[8] = False, False, True
    r = sides(same, same, None, shown)
    assert [r.front[k] for k in (1, 4, 8)] == [0, 0, 1] and r.changed == [None] * 9


def test_side_change_ends_the_game():
    """Von der Kamera aus schlägt immer dieselbe Seite auf. Ohne die Kleidung sieht 40:0 mit einem verlorenen Punkt wie ein Spielende aus."""
    serving = [(F, D), (F, A)] * 4 + [(F, D)]
    near = [0.1, 0.1, 0.2, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1]
    assert [q.game for q in fit_score(serving, near)] == [0] * 4 + [1] * 5
    changed = [k == 5 for k in range(8)]  # erst nach dem sechsten Punkt ist der andere dran
    r = fit_score(serving, near, (0, 0), changed)
    assert [q.game for q in r] == [0] * 6 + [1] * 3 and r[6].before == (0, 0) and r[6].known
    assert sum(q.winner is N for q in r[:6]) == 2
    r = fit_score(serving[:5], near[:5], (0, 0), [False] * 4)
    assert [q.game for q in r] == [0] * 5  # kein Wechsel, also hat hinten einen Punkt abgegeben


def test_side_change_denied_by_the_user_does_not_end_the_game():
    """Die Kleidung kann sich irren, der Nutzer nicht: Dann muss das Spiel auch gegen viele sichere Punkte weitergehen."""
    serving = [(F, h) for _ in range(2) for h in (D, A, D, A, D)]
    near = [0.03, 0.03, 0.97, 0.03, 0.03] * 2
    same = [False] * 9
    assert fit_score(serving, near, (0, 0), same)[5].game == 1
    assert fit_score(serving, near, (0, 0), same, None, [k == 4 for k in range(9)])[5].game == 0


def test_side_change_after_a_missed_point():
    """Drei Punkte können kein Spiel sein: Einer fehlt, aber nach dem Wechsel steht es sicher 0:0."""
    serving = [(F, D), (F, A), (F, D), (F, D), (F, A)]
    r = fit_score(serving, [0.1, 0.1, 0.1, 0.8, 0.8], (0, 0), [False, False, True, False])
    assert [q.game for q in r] == [0, 0, 0, 1, 1] and r[3].before == (0, 0) and r[3].known


def test_any_point_that_may_be_wrong_is_unsure():
    """Fünf Punkte, einen davon muss der Aufschläger verloren haben: Welcher, ist offen."""
    serving = [(F, D), (F, A), (F, D), (F, A), (F, D)]
    r = fit_score(serving, [0.12] * 5, (0, 0), [False] * 4)
    assert sum(q.winner is N for q in r) == 1
    assert [round(q.fitted, 2) for q in r] == [pytest.approx(0.7, abs=0.02)] * 4 + [pytest.approx(0.88, abs=0.02)]
    r = fit_score(serving, [0.12, 1.0, 0.12, 0.12, 0.12], (0, 0), [False] * 4)  # sagt der Nutzer es, ist der Rest klar
    assert r[1].winner is N and min(q.fitted for i, q in enumerate(r) if i != 1) > 0.85
