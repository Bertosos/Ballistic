from dataclasses import replace

import numpy as np
import pytest

from ballistic.camera import Camera
from ballistic.court import HALF_LENGTH, CourtHalf, Side
from ballistic.points import find_winners
from ballistic.serves import Serve, after_cuts, choose_serves, court_top, find_serves, group_points, half_of, jump_cuts, stance_halves, suspected_cuts
from ballistic.shots import analyze_segments, toss_hit
from ballistic.synthetic import make_rally, observe, slice_serve, tossed_serve

LOW = Camera.look_at([0, -HALF_LENGTH - 6.3, 1.3], [0, 2.0, 0.6], hfov_deg=74)
HIGH = Camera.look_at([0, -HALF_LENGTH - 7.0, 3.5], [0, 2.0, 0], hfov_deg=70)
FPS = 30.0
# Aufschlag, dann Grundschläge hin und her
FAR = ([-0.8, 11.6, 2.75], [((2.0, -5.0), 125, 0.0), ((-1.5, 8.0), 95, 0.15), ((1.5, -8.5), 90, 0.15), ((-1.0, 9.0), 90, 0.15)])
NEAR = ([-1.0, -11.6, 2.75], [((2.2, 5.2), 120, 0.05), ((1.5, -8.0), 90, 0.15), ((-1.0, 8.5), 95, 0.15), ((1.0, -9.0), 90, 0.15)])


def _track(cam, start, shots, pause=1.5, seed=0):
    r = make_rally(start, shots, fps=FPS)
    uv = np.vstack([np.full((int(pause * FPS), 2), np.nan), observe(cam, r, noise_px=0.8, seed=seed, outliers=0)])
    return np.arange(len(uv)) / FPS, uv, r, pause


def _hits(r, pause, start):
    side = Side.FAR if start[1] > 0 else Side.NEAR
    return [(s.hit_time + pause, side if k % 2 == 0 else side.other) for k, s in enumerate(r.shots)]


@pytest.mark.parametrize("cam", [LOW, HIGH])
@pytest.mark.parametrize("rally,side,half", [(FAR, Side.FAR, CourtHalf.DEUCE), (NEAR, Side.NEAR, CourtHalf.AD)])
def test_only_the_serve_starts_a_point(cam, rally, side, half):
    t, uv, r, pause = _track(cam, *rally)
    s = find_serves(cam, t, uv, _hits(r, pause, rally[0]))
    assert [(x.side, x.half) for x in s] == [(side, half)]
    assert abs(s[0].t - pause) < 0.1
    assert abs(s[0].landing[1] - rally[1][0][0][1]) < 1.5


def test_groundstroke_alone_is_no_serve():
    """Fängt das Video mitten im Ballwechsel an, ist der erste Schlag kein Aufschlag: Er startet zu tief."""
    wrong = 0
    for cam in (LOW, HIGH):
        for d in (1, -1):
            for z in (0.5, 0.9, 1.3):
                for x, target in ((1.0, -1.5), (-2.5, 2.5), (3.0, 1.0)):
                    t, uv, _, _ = _track(cam, [x, 11.7 * d, z], [((target, -8.0 * d), 90, 0.15)])
                    wrong += len(find_serves(cam, t, uv))
    assert wrong <= 1  # von 36; einzelne hoch getroffene, langsame Bälle bleiben verwechselbar


def test_side_spin_does_not_delay_the_hit():
    """Mit Drall zur Seite passt die Bahn ab einem späteren Bild besser als ab dem Treffen. So wurden im ganzen Match aus gut 110 km/h bis zu 179."""
    cam = Camera.look_at([0.1, -HALF_LENGTH - 6.3, 1.3], [0, 1.0, 0], hfov_deg=73)
    for speed, target, drift, seed in ((95, (2.2, -5.6), -4, 0), (105, (2.2, -5.6), -6, 1), (105, (1.2, -5.6), -4, 1), (105, (1.2, -5.6), 4, 2)):
        t, uv = slice_serve(cam, speed, target, drift, 0.15, seed)
        s = find_serves(cam, t, uv)
        assert len(s) == 1 and abs(s[0].t - 40 / 30) < 0.08, (speed, target, drift, seed)


TV = Camera.look_at([0.0, -HALF_LENGTH - 33.0, 10.3], [0, 0.0, 0], hfov_deg=26)


@pytest.mark.parametrize("cam,fps,start,target,speed", [(TV, 50.0, [1.7, -11.7, 3.0], (-0.8, 6.0), 188), (LOW, 60.0, [1.7, 11.6, 2.9], (-3.0, -5.4), 170),
                                                        (LOW, 30.0, [-1.4, 11.6, 2.9], (3.3, -5.4), 120)])
def test_the_toss_ends_where_the_ball_was_hit(cam, fps, start, target, speed):
    """Die Flugbahn passt oft auch, wenn sie schon im Ballwurf beginnt: Im Finale zeigte die App 162 statt 188 km/h."""
    side = Side.NEAR if start[1] < 0 else Side.FAR
    for seed in range(5):
        t, uv, hit = tossed_serve(cam, fps, start, target, speed, seed)
        for off in (-0.08, 0.0, 0.05):
            s = Serve(hit + off, side, CourtHalf.DEUCE, np.array(start), np.array(target), hit + 0.5, speed, 1.0, fits_from=lambda _: True)
            assert abs(toss_hit(cam, t, uv, s) - hit) < 0.2 / fps + 0.002, (seed, off)
            assert toss_hit(cam, t, uv, replace(s, fits_from=lambda _: False)) is None  # Von dort aus müsste er auch ins Feld geflogen sein


def test_only_a_toss_tells_when_the_ball_was_hit():
    """Ein angeflogener Ball knickt beim Schlag auch ab, war aber kein Ballwurf."""
    for start, shots in (FAR, NEAR):
        t, uv, r, pause = _track(LOW, start, shots)
        for s, (hit, side) in zip(r.shots[1:], _hits(r, pause, start)[1:]):
            assert toss_hit(LOW, t, uv, Serve(hit, side, CourtHalf.DEUCE, np.r_[s.hit_pos[:2], 2.75], s.bounce_pos[:2], hit + 0.5, 100, 1.0, fits_from=lambda _: True)) is None


def test_analysis_takes_the_end_of_the_toss(monkeypatch):
    t, uv, hit = tossed_serve(LOW, 30.0, [-1.4, 11.6, 2.9], (3.3, -5.4), 120, 1)

    def error():
        s, = [e for e in analyze_segments(LOW, uv, 30.0, [(0, len(uv))]).hits if e.serve]
        return abs(s.t - hit), abs(s.speed_kmh - 120)

    new = error()
    monkeypatch.setattr("ballistic.shots.toss_hit", lambda *_: None)
    old = error()
    assert new[0] < 0.01 < 0.03 < old[0] and new[1] < 4 < old[1], (new, old)


def test_ball_into_the_net_is_still_a_serve():
    t, uv, r, pause = _track(LOW, *FAR)
    uv[t > pause + 0.42] = np.nan  # nach dem Netz ist der Ball weg
    s = find_serves(LOW, t, uv)
    assert len(s) == 1 and s[0].half is CourtHalf.DEUCE and abs(s[0].t - pause) < 0.1


def test_ball_slowed_by_the_net_does_not_hide_the_serve():
    """Das Netz bremst den Ball, ein paar Bilder ist er noch zu sehen: Dann passt nur das Stück bis zum Netz. Das längere passte
    auch, aber schlecht, und verhinderte so den Aufschlag; an seiner Stelle erschien einer von der anderen Seite."""
    t, uv, r, pause = _track(LOW, FAR[0], [((2.0, -3.6), 110, 0.0), *FAR[1][1:]])
    k = int(np.argmax(r.t >= 0.36))
    dt = np.arange(1, 5)[:, None] / FPS
    slowed = r.pos[k] + 0.5 * (r.pos[k] - r.pos[k - 1]) * FPS * dt - [0, 0, 4.905] * dt**2
    uv[t > pause + r.t[k]] = np.nan
    first = int(np.argmax(t > pause + r.t[k]))
    uv[first : first + 4] = LOW.project(slowed)
    s = find_serves(LOW, t, uv)
    assert [(x.side, x.half) for x in s] == [(Side.FAR, CourtHalf.DEUCE)] and abs(s[0].t - pause) < 0.1
    assert s[0].at_net < 1.2


@pytest.mark.parametrize("flight", [1.6, 2.0, 2.4])
def test_smash_after_a_lob_is_no_serve(flight):
    """Der Schmetterball startet so hoch wie ein Aufschlag. Davor kommt ein Lob herunter, der wie ein Ballwurf aussieht."""
    t, uv, r, pause = _track(LOW, *FAR, pause=3.0)
    start, k = np.array([0.5, -11.0, 1.0]), np.nonzero((t > pause - flight) & (t < pause - 0.01))[0]
    x = (t[k] - pause + flight)[:, None]
    lob = start + (r.pos[0] - start) * x / flight + [0, 0, 4.905] * x * (flight - x)
    uv[k] = LOW.project(lob)
    uv[k[(uv[k, 1] < 0)]] = np.nan  # über dem Bild
    uv[: k[0] : 2] = LOW.project(np.array([[0.4, -11.2, 0.8]]))  # davor war der Ball schon zu sehen: Der Ballwechsel läuft
    hits = [(pause - flight, Side.NEAR), *_hits(r, pause, FAR[0])]
    assert not [s for s in find_serves(LOW, t, uv, hits) if abs(s.t - pause) < 0.5]


def test_running_rally_rejects_only_doubtful_serves():
    """Schlug der Gegner eben erst, muss der Aufschlag fast perfekt passen: Auch gemeldete Schläge können falsch sein."""
    before = [(0.8, Side.NEAR)]
    approach = np.column_stack([np.linspace(900, 700, 10), np.linspace(500, 650, 10)])  # der Ball fliegt nach vorn
    t, uv, r, pause = _track(LOW, *FAR, pause=2.0)
    uv[12:22] = approach
    assert len(find_serves(LOW, t, uv, before)) == 1
    t, uv, r, pause = _track(LOW, [-0.8, 11.6, 3.25], FAR[1], pause=2.0)  # ungewöhnlich hoch getroffen
    assert len(find_serves(LOW, t, uv)) == 1
    assert len(find_serves(LOW, t, uv, before)) == 1  # niemand hat den Ball kommen sehen: kein echter Schlag
    uv[12:22] = approach
    assert find_serves(LOW, t, uv, before) == []
    assert len(find_serves(LOW, t, uv, before, cuts=[0.7])) == 1  # gleich nach dem Schnitt springt der Ball nur
    assert len(find_serves(LOW, t, uv, before, suspected=[1.0])) == 1  # dazwischen fehlt eine Pause


def _toss(t, pos, contact, flight, end=0.0):
    """Ballwurf, der `flight` Sekunden vor dem Treffen die Hand (1,6 m hoch) verlässt und `end` m unter dem Treffpunkt ankäme."""
    x, up = t - contact + flight, (pos[2] - end - 1.6) / flight + 4.905 * flight
    return np.column_stack([np.full(len(t), pos[0] - 0.2) + 0.2 * x / flight, np.full(len(t), pos[1]), 1.6 + up * x - 4.905 * x**2])


@pytest.mark.parametrize("cam", [LOW, HIGH])
def test_high_toss_is_no_running_rally(cam, monkeypatch):
    """Im ganzen Match flog der Ballwurf oben aus dem Bild, 1,4 s bis zum Treffen. Das Hochwerfen wurde als Schlag gezählt,
    und damit galt der Aufschlag als Schlag im laufenden Ballwechsel."""
    t, uv, r, pause = _track(cam, [-1.0, -11.6, 3.2], NEAR[1], pause=3.0)  # hoch getroffen: Die Bahn passt nur mäßig

    def serves(flight, **toss):
        w = uv.copy()
        w[30:40] = np.column_stack([np.linspace(900, 930, 10), np.linspace(500, 540, 10)])  # der Ball wird aufgetippt
        k = np.nonzero((t > pause - flight) & (t < pause - 0.01))[0]
        w[k] = cam.project(_toss(t[k], r.pos[0], pause, flight, **toss)) + np.random.default_rng(1).normal(0, 0.8, (len(k), 2))
        w[k[w[k, 1] < 0]] = np.nan  # über dem Bild
        found = find_serves(cam, t, w, [(pause - flight - 0.2, Side.FAR), (pause - flight + 0.1, Side.NEAR)])
        return [s for s in found if abs(s.t - pause) < 0.1], w[k]

    found, seen = serves(1.4)
    assert len(found) == 1 and found[0].high_toss
    assert not serves(1.4, end=1.8)[0]  # Dieser Ball käme viel tiefer an: ein hoher Ball im Ballwechsel
    if cam is LOW:  # wie im Match: Der Ball ist eine Weile nicht zu sehen, und nur der erkannte Ballwurf rettet den Aufschlag
        assert np.isnan(seen[:, 0]).sum() >= 5
        monkeypatch.setattr("ballistic.serves._high_toss", lambda *a: False)
        assert not serves(1.4)[0]


@pytest.mark.parametrize("fps", [30.0, 60.0, 120.0])
def test_frame_rate_does_not_matter(fps, monkeypatch):
    """Ein schneller, tiefer Ballwurf: Die Hand hebt den Ball, das sieht aus wie ein Ball von unten. In einem Video mit 60 Bildern/s
    zählte das doppelt so viel wie bei 30, und fast alle Aufschläge von hinten fehlten."""
    n = int(2 * fps)
    r = make_rally(FAR[0], [((3.6, -5.8), 170, 0.0)], fps=fps)
    t = np.arange(n + len(r.t)) / fps
    lift = np.nonzero((t > 1.2) & (t < 1.45))[0]
    k = np.nonzero((t >= 1.45) & (t < 1.99))[0]
    hand = np.column_stack([np.full(len(lift), r.pos[0, 0] - 0.2), np.full(len(lift), r.pos[0, 1]), np.interp(t[lift], [1.2, 1.45], [0.9, 1.6])])
    uv = np.vstack([np.full((n, 2), np.nan), LOW.project(r.pos)])
    uv[lift], uv[k] = LOW.project(hand), LOW.project(_toss(t[k], r.pos[0], 2.0, 0.55))
    uv += np.random.default_rng(4).normal(0, 0.6, uv.shape)
    s = find_serves(LOW, t, uv)
    assert len(s) == 1 and abs(s[0].t - 2.0) < 0.08
    assert 5 <= s[0].incoming <= 9, s[0].incoming
    monkeypatch.setattr("ballistic.serves._per_frame", lambda t: 1)
    assert len(find_serves(LOW, t, uv)) == (fps == 30.0)


def test_first_shot_after_a_cut_is_the_serve():
    """In geschnittenen Videos beginnt jeder Punkt kurz vor dem Aufschlag. Was dort beim Aufschläger zu sehen ist, ist der Ballwurf:
    Angeflogen sein kann der Ball nicht, solange der Gegner seit dem Schnitt keinen geschlagen hat."""
    t = np.arange(0, 20, 1 / 30)
    uv = np.full((len(t), 2), 500.0)

    def kept(hits=(), cuts=(), suspected=(), **k):
        c = [Serve(x, Side.FAR, half, np.zeros(3), np.zeros(2), x + 0.6, 120.0, 0.5, **k) for x, half in at]
        return [s.t for s in choose_serves(c, t, uv, hits, cuts, suspected)]

    at = [(10.0, CourtHalf.DEUCE)]
    assert kept(incoming=15) == [] and kept(cuts=[8.5], incoming=15) == [10.0]
    assert kept(cuts=[6.0], incoming=15) == []  # zu lange her
    assert kept(suspected=[8.5], incoming=15) == []  # in ungeschnittenen Videos gibt es Hunderte davon
    assert kept([(9.0, Side.NEAR)], [8.5], incoming=15) == []  # der Gegner hat geschlagen, der Ball kann angeflogen sein
    # Ein Schlag gleich nach einem Schnitt ist keiner: Niemand hat den Ball kommen sehen
    at = [(10.0, CourtHalf.DEUCE)]
    assert kept([(8.8, Side.NEAR)], suspected=[8.5], incoming=3) == [10.0]
    assert kept([(9.2, Side.NEAR)], suspected=[8.5], incoming=3) == []
    # Der nächste Punkt beginnt auf der anderen Hälfte, auch wenn der Schnitt nur vermutet ist
    at = [(10.0, CourtHalf.DEUCE), (13.7, CourtHalf.AD)]
    assert kept() == [10.0] and kept(suspected=[12.0]) == [10.0, 13.7]


def _edited(n=8, lead=1.5, length=10.0):
    """Stücke von je 10 s, in jedem schlägt hinten 1,5 s nach dem Schnitt auf, der Return kommt 1,2 s danach."""
    cuts = [length * k + 1.0 for k in range(n)]
    serves = [Serve(c + lead, Side.FAR, CourtHalf.AD if k % 2 else CourtHalf.DEUCE, np.zeros(3), np.zeros(2), c + lead + 0.6, 150.0, 1.0) for k, c in enumerate(cuts)]
    hits = [h for c in cuts for h in ((c + lead, Side.FAR), (c + lead + 1.2, Side.NEAR), (c + lead + 2.5, Side.FAR))]
    t = np.arange(0, cuts[-1] + length, 1 / 30)
    return cuts, serves, hits, t, np.full((len(t), 2), np.nan)


def test_every_piece_between_cuts_starts_with_a_serve():
    """Herausgeschnitten wird bis kurz vor den Aufschlag. Fehlt er in einem Stück, ist es der erste Schlag dessen, der gerade aufschlägt."""
    cuts, serves, hits, t, uv = _edited()
    lost, others = serves[3], [s for k, s in enumerate(serves) if k != 3]
    after = lambda chosen, spots=(), h=hits, **k: after_cuts(HIGH, t, uv, chosen, [*chosen, *spots], h, cuts, **k)  # noqa: E731
    assert after(serves) == serves
    # Der Sucher hatte ihn, war sich aber zu unsicher
    got = after(others, [lost])
    assert got == serves
    lost.cost = 20.0  # passt gar nicht: dann zählt der Schlag, und die Hälfte wechselt gegenüber dem Punkt davor
    new = after(others, [lost])[3]
    assert new is not lost and (new.t, new.side, new.half) == (lost.t, Side.FAR, CourtHalf.AD)
    # Ohne Return war es wohl keiner
    alone = [h for h in hits if not cuts[3] < h[0] < cuts[4] or h[1] is Side.FAR]
    assert after(others, h=alone) == others
    # Ein Knall wäre zu hören gewesen
    assert after(others, [lost], accept=lambda s: False) == others
    # Den Scheinaufschlag des Gegners danach ersetzt der richtige
    fake = Serve(cuts[3] + 2.7, Side.NEAR, CourtHalf.DEUCE, np.zeros(3), np.zeros(2), cuts[3] + 3.3, 120.0, 3.0)
    assert [(s.t, s.side) for s in after(sorted([*others, fake], key=lambda s: s.t))] == [(s.t, s.side) for s in serves]
    # Auch ein hoher Ball später im Ballwechsel ist kein Aufschlag
    lob = Serve(cuts[5] + 6.0, Side.FAR, CourtHalf.DEUCE, np.zeros(3), np.zeros(2), cuts[5] + 6.6, 120.0, 3.0, toss=30, smooth=True)
    assert after(sorted([*serves, lob], key=lambda s: s.t)) == serves
    # Hat der Gegner nicht geschlagen, war es ein zweiter Aufschlag mit hohem Ballwurf
    second, fault = sorted([*serves, lob], key=lambda s: s.t), [h for h in hits if not cuts[5] < h[0] < cuts[6]]
    assert after(second, h=fault) == second


def test_the_return_tells_the_half_of_a_missed_serve():
    cuts, serves, hits, t, uv = _edited()
    for x, half in ((-3.0, CourtHalf.AD), (3.0, CourtHalf.DEUCE)):  # hinten schlägt über Kreuz auf
        back = cuts[4] + 2.7
        k = (t > back - 0.2) & (t < back)
        uv[k] = HIGH.project([[x, -11.6, 1.0]])[0]
        got = after_cuts(HIGH, t, uv, serves[:4] + serves[5:], [], hits, cuts)
        assert got[4].half is half


def _standing(serves, absent=()):
    """Wo beide vor dem Aufschlag stehen: der Aufschläger 1,2 m neben der Mitte, der Rückschläger 3,5 m, beide auf der Seite der Hälfte."""
    def f(lo, hi, side):
        s = next((s for s in serves if s.t - 1.6 < lo < s.t), None)
        if s is None or s.t in absent:
            return None
        away = 1.2 if side is s.side else 3.5
        return away if (side is Side.NEAR) == (s.half is CourtHalf.DEUCE) else -away
    return f


def test_the_players_show_who_serves_and_from_where():
    cuts, serves, hits, t, uv = _edited()
    run = lambda chosen, spots=(), h=hits, at=_standing(serves): after_cuts(HIGH, t, uv, chosen, [*chosen, *spots], h, cuts, stands=at)  # noqa: E731
    look = lambda got: [(round(s.t, 1), s.side, s.half) for s in got]  # noqa: E731
    want = look(serves)
    assert look(run(serves)) == want
    # Der Rückschläger galt als Aufschläger
    wrong = Serve(serves[3].t + 0.3, Side.NEAR, CourtHalf.AD, np.zeros(3), np.zeros(2), 0.0, 120.0, 1.0)
    assert look(run([*serves[:3], wrong, *serves[4:]])) == want
    # Die Hälfte war falsch gemessen: Zwei Punkte wären sonst einer
    flipped = replace(serves[3], half=serves[2].half)
    assert len(group_points(after_cuts(HIGH, t, uv, [*serves[:3], flipped, *serves[4:]], [], hits, cuts), (), cuts)) == 7
    got = run([*serves[:3], flipped, *serves[4:]])
    assert look(got) == want and len(group_points(got, (), cuts)) == 8
    # Nur der Return ist zu sehen. Der Aufschlag davor ist erschlossen und hat kein Tempo
    unseen = [h for h in hits if h[0] != serves[3].t]
    got = run(serves[:3] + serves[4:], h=unseen)
    assert look(got) == want and [s.inferred for s in got] == [k == 3 for k in range(8)] and got[3].speed_kmh == 0
    # Ein Stück, in dem niemand schlägt, bekommt keinen Punkt
    silent = [h for h in hits if not cuts[3] < h[0] < cuts[4]]
    assert look(run(serves[:3] + serves[4:], h=silent)) == want[:3] + want[4:]


def test_a_shot_in_the_rally_is_no_second_serve():
    """Vor einem 2. Aufschlag stehen beide wieder an ihrem Platz, im Ballwechsel nicht. In sehr langen Stücken fehlen vielleicht Schnitte, da zählt das nicht."""
    for length, kept in ((10.0, False), (40.0, True)):
        cuts, serves, hits, t, uv = _edited(length=length)
        shot = replace(serves[2], t=serves[2].t + 6.0)
        calm = _standing([*serves, shot])
        running = lambda lo, hi, side: (-3.0 if side is Side.FAR else 0.3) if shot.t - 1.6 < lo < shot.t else calm(lo, hi, side)  # noqa: B023, E731
        run = lambda at: [s.t for s in after_cuts(HIGH, t, uv, sorted([*serves, shot], key=lambda s: s.t), [*serves, shot], hits, cuts, stands=at)]  # noqa: B023, E731
        assert shot.t in run(calm) and (shot.t in run(running)) == kept
        assert set(s.t for s in serves) <= set(run(running))


def test_a_missing_point_does_not_turn_the_others_around():
    """Die Hälften wechseln nur ab, wenn kein Punkt fehlt. Der Standort jedes einzelnen Punkts wiegt deshalb schwerer als die Reihenfolge."""
    cuts, serves, hits, t, uv = _edited(9)
    odd = [s if k < 4 else replace(s, half=CourtHalf.DEUCE if s.half is CourtHalf.AD else CourtHalf.AD) for k, s in enumerate(serves)]  # vor dem fünften fehlt einer
    got = after_cuts(HIGH, t, uv, odd, [], hits, cuts, stands=_standing(odd))
    assert [s.half for s in got] == [s.half for s in odd]
    # Tiebreak: Die Seite wechselt auch auf der Vorteilseite, nach jedem zweiten Punkt
    swap = [replace(s, side=Side.FAR if (k + 1) // 2 % 2 == 0 else Side.NEAR) for k, s in enumerate(serves)]
    rally = [h for s in swap for h in ((s.t, s.side), (s.t + 1.2, s.side.other))]
    got = after_cuts(HIGH, t, uv, swap, [], rally, cuts, stands=_standing(swap))
    assert [(s.side, s.half) for s in got] == [(s.side, s.half) for s in swap]


def test_without_players_everything_stays_as_before():
    """Alte Messdaten ohne Spielerkästen: Der Ball allein entscheidet, genau wie bisher."""
    cuts, serves, hits, t, uv = _edited()
    late = replace(serves[5], half=CourtHalf.DEUCE)
    same = lambda a, b: [(s.t, s.side, s.half, s.speed_kmh, s.cost, s.inferred, *s.pos) for s in a] == [(s.t, s.side, s.half, s.speed_kmh, s.cost, s.inferred, *s.pos) for s in b]  # noqa: E731
    for chosen, spots in ((serves, []), (serves[:3] + serves[4:], [serves[3]]), (serves[:3] + serves[4:], []), ([*serves[:5], late, *serves[6:]], [])):
        old = after_cuts(HIGH, t, uv, chosen, [*chosen, *spots], hits, cuts)
        for nobody in (lambda *_: None, _standing(serves, [s.t for s in serves[:6]])):  # niemand zu sehen, oder nur in jedem vierten Stück
            assert same(after_cuts(HIGH, t, uv, chosen, [*chosen, *spots], hits, cuts, stands=nobody), old)
        assert stance_halves(old, None) is old and same(stance_halves(old, lambda *_: None, cuts), old)


def test_players_correct_the_half_without_cuts():
    """Auch ungeschnitten: Wer nahe der Mitte aufschlägt, steht trotzdem auf seiner Seite, und der Rückschläger verrät sie erst recht."""
    s = Serve(20.0, Side.FAR, CourtHalf.AD, np.zeros(3), np.zeros(2), 20.6, 150.0, 1.0)
    at = lambda far, near: lambda lo, hi, side: far if side is Side.FAR else near  # noqa: E731
    half = lambda *x, **k: stance_halves([s], at(*x), **k)[0].half  # noqa: E731
    assert half(-0.8, 3.4) is CourtHalf.DEUCE  # hinten links und vorn rechts: Einstand
    assert half(0.8, -3.4) is CourtHalf.AD
    assert half(-0.8, -3.4) is CourtHalf.AD  # widersprüchlich: bleibt
    assert half(-0.8, 3.4, cuts=[19.9]) is CourtHalf.AD  # davor ist geschnitten, dort stand noch jemand anders


def test_uncut_videos_stay_as_they_are():
    """Ein paar Schnitte irgendwo sagen nichts über den Vorlauf."""
    cuts, serves, hits, t, uv = _edited()
    others = serves[:3] + serves[4:]
    assert after_cuts(HIGH, t, uv, others, serves, hits, cuts[:4]) is others
    late = [c - 5.0 for c in cuts[1:]]  # hier kommt der Aufschlag erst 6,5 s nach dem Schnitt
    assert after_cuts(HIGH, t, uv, others, serves, hits, late) is others


def test_nobody_serves_again_from_the_other_half_within_seconds():
    """Ein hoher Ball im Ballwechsel sah im ganzen Match aus wie ein zweiter Aufschlag, 3,5 s nach dem ersten und von der anderen Hälfte."""
    first = _track(LOW, FAR[0], FAR[1][:1], pause=1.0)[1]
    other = _track(LOW, [0.8, 11.6, 2.75], [((-2.0, -5.0), 125, 0.0)], pause=0.0)[1]

    def serves(gap, second, **k):
        start = int((1.0 + gap) * FPS)
        uv = np.vstack([first[:start], np.full((max(0, start - len(first)), 2), np.nan), second])
        return [round(s.t) for s in find_serves(LOW, np.arange(len(uv)) / FPS, uv, **k)]

    assert serves(3.5, other) == [1]
    assert serves(5.0, other) == [1, 6]
    assert len(serves(3.5, other, cuts=[3.0])) == 2  # dazwischen ist etwas herausgeschnitten
    assert len(serves(3.5, first[int(FPS):])) == 2  # von derselben Hälfte: der zweite Versuch


def test_halves_and_points():
    assert half_of(1.0, Side.NEAR) is CourtHalf.DEUCE and half_of(1.0, Side.FAR) is CourtHalf.AD

    def s(t, half, side=Side.FAR):
        return Serve(t, side, half, np.zeros(3), np.zeros(2), t + 0.6, 120.0, 0.0)

    D, A = CourtHalf.DEUCE, CourtHalf.AD
    p = group_points([s(1, D), s(7, D), s(17, A), s(30, D), s(40, D, Side.NEAR)])
    assert [len(x.serves) for x in p] == [2, 1, 1, 1]
    assert [x.t for x in p] == [1, 17, 30, 40]
    p = group_points([s(1, D), s(27, D), s(105, D)])  # nach über einer Minute ist es kein 2. Aufschlag mehr, sondern das nächste Spiel
    assert [len(x.serves) for x in p] == [2, 1]


def test_a_rally_ends_the_point_even_if_the_next_one_was_missed():
    s = lambda t: Serve(t, Side.FAR, CourtHalf.DEUCE, np.zeros(3), np.zeros(2), t + 0.6, 120.0, 0.0)  # noqa: E731
    hits = lambda n, every=1.4: [(1.0 + every * (k + 1), Side.FAR if k % 2 else Side.NEAR) for k in range(n)]  # noqa: E731
    points = lambda then, h, cuts=(): len(group_points([s(1.0), s(then)], h, cuts))  # noqa: E731
    assert points(14.0, hits(4)) == 2  # letzter Schlag bei 6,6 s, dann Pause
    assert points(14.0, hits(3)) == 1  # so viel wird auch nach einem Fehlaufschlag noch geschlagen
    assert points(10.0, hits(4)) == 1  # eher ein hoher Schlag im selben Ballwechsel
    assert points(10.0, hits(4), [8.0]) == 2  # außer es wurde geschnitten
    assert points(10.0, hits(4), [4.0]) == 1  # ein Schnitt mitten im Ballwechsel sagt nichts
    assert points(14.0, [(t, Side.NEAR) for t, _ in hits(4)]) == 1  # nur eine Seite: Bälle auftippen, zuspielen
    assert points(25.0, hits(4, 3.0)) == 1  # zu lange Pausen: kein Ballwechsel


def test_analysis_marks_serve_and_keeps_speed():
    t, uv, r, pause = _track(HIGH, *FAR, seed=3)
    res = analyze_segments(HIGH, uv, FPS, [(int(pause * FPS), len(uv))])
    assert [h.serve for h in res.hits] == [True] + [False] * (len(res.hits) - 1) and len(res.hits) >= 3
    assert len(res.points) == 1
    assert res.hits[0].metrics.launch_kmh == pytest.approx(125, rel=0.12)
    assert res.bounces[0].area == "Aufschlagfeld deuce" and res.bounces[0].call.is_in
    assert all(b.area == "Feld" for b in res.bounces[1:])


def test_a_cut_ends_the_point_even_if_the_next_serve_was_missed():
    """Herausgeschnitten wird zwischen den Punkten: Was danach kommt, gehört nicht mehr zu diesem."""
    t, uv, r, pause = _track(HIGH, *FAR, seed=3)
    res = analyze_segments(HIGH, uv, FPS, [(int(pause * FPS), len(uv))])
    whole = find_winners(HIGH, t, uv, res)[0].end
    res.cuts = [0.5, (res.hits[1].t + res.hits[2].t) / 2]  # der erste liegt vor dem Punkt
    end = find_winners(HIGH, t, uv, res)[0].end
    assert (whole.strokes, end.strokes) == (len(res.hits), 2)
    assert end.t <= res.cuts[1] < whole.t


def test_long_serve_is_judged_by_the_service_box_even_if_the_hit_was_missed(monkeypatch):
    from ballistic import shots

    real = shots.find_hits
    monkeypatch.setattr(shots, "find_hits", lambda *a, **k: [h for h in real(*a, **k) if h.side < 0])
    t, uv, r, pause = _track(HIGH, FAR[0], [((2.0, -7.4), 125, 0.0), *FAR[1][1:]])  # 1 m hinter der Aufschlaglinie
    res = analyze_segments(HIGH, uv, FPS, [(int(pause * FPS), len(uv))])
    assert res.hits[0].serve and abs(res.hits[0].t - pause) < 0.1
    b = res.bounces[0]
    assert b.area == "Aufschlagfeld deuce" and b.call.distance_m == pytest.approx(-1.0, abs=0.3)


def test_suspected_cut_is_a_single_frame_jump():
    rng = np.random.default_rng(0)
    d, local = 1.0 + 0.1 * rng.random(300), 8.0 + rng.random(300)
    local[100] = 60.0  # nur die Spieler springen: ein Bild lang
    local[180:190] = 60.0  # schnelle Bewegung über mehrere Bilder ist kein Schnitt
    d[250] = local[250] = 80.0  # schon als sicherer Schnitt bekannt
    assert suspected_cuts(d, local, [250]) == [100]


def test_cut_with_the_camera_standing_still_is_a_single_frame_jump():
    """Nur die Spieler springen. Gemessen wird gegen die Nachbarbilder, nicht gegen eine halbe Sekunde: Es darf vorher und nachher gelaufen werden."""
    rng = np.random.default_rng(0)
    strong, local = 0.004 + 0.002 * rng.random(300), 30.0 + 10 * rng.random(300)
    strong[100], local[100] = 0.012, 80.0
    strong[180:190], local[180:190] = 0.012, 80.0  # schnelle Bewegung über mehrere Bilder
    local[250] = 80.0  # nur an einer Stelle blitzt etwas auf
    assert jump_cuts(strong, local) == [100]
    step = np.full(300, 33.3)
    step[100] = 100.0  # zwei Bilder ausgelassen: Dann springt auch eine echte Aufnahme
    assert jump_cuts(strong, local, step) == []
    step[100] = 5000.0  # so lange fehlt nur etwas, wenn die Aufnahme angehalten war
    assert jump_cuts(strong, local, step) == [100]
    assert jump_cuts(np.zeros(0), np.zeros(0)) == []


def test_overlays_above_the_court_are_ignored():
    top = court_top(HIGH)
    assert top == pytest.approx(HIGH.project([[0.0, HALF_LENGTH, 3.0]])[0][1]) and 0 < top < HIGH.project([[0.0, HALF_LENGTH, 0.0]])[0][1]
    down = Camera.look_at([0, -HALF_LENGTH - 7.0, 3.5], [0, -8.0, 0], hfov_deg=40)
    assert court_top(down) == 0.0


def test_a_late_serve_is_found_anywhere_in_its_piece():
    """Vor diesem Aufschlag tippte der Spieler den Ball noch auf: Er kommt 4 s später als sonst, und das Auftippen galt als Schlag."""
    cuts, serves, hits, t, uv = _edited()
    late = Serve(cuts[3] + 5.5, Side.FAR, CourtHalf.AD, np.zeros(3), np.zeros(2), cuts[3] + 6.1, 150.0, 6.0)
    worse = Serve(cuts[3] + 7.5, Side.FAR, CourtHalf.AD, np.zeros(3), np.zeros(2), cuts[3] + 8.1, 150.0, 8.0)
    other = Serve(cuts[3] + 4.5, Side.NEAR, CourtHalf.AD, np.zeros(3), np.zeros(2), cuts[3] + 5.1, 150.0, 1.0)
    others = [s for k, s in enumerate(serves) if k != 3]
    hits = [h for h in hits if not cuts[3] < h[0] < cuts[4]]
    after = lambda **k: after_cuts(HIGH, t, uv, others, [*others, worse, other, late], hits, cuts, **k)  # noqa: E731
    assert after() == [*serves[:3], late, *serves[4:]]
    assert after(accept=lambda s: s is not late and s is not worse) == others
    # Wechselt dazwischen der Aufschläger, ist die Seite offen: Dann bleibt es bei der üblichen Zeit
    turned = [*others[:3], *(Serve(s.t, Side.NEAR, s.half, s.pos, s.landing, s.t_landing, s.speed_kmh, s.cost) for s in others[3:])]
    assert after_cuts(HIGH, t, uv, turned, [*turned, late], hits, cuts) == turned


def test_a_third_serve_after_a_cut_is_the_next_point():
    s = lambda t: Serve(t, Side.FAR, CourtHalf.DEUCE, np.zeros(3), np.zeros(2), t + 0.6, 120.0, 0.0)  # noqa: E731
    sizes = lambda *a, cuts=(): [len(p.serves) for p in group_points([s(t) for t in a], [], cuts)]  # noqa: E731
    assert sizes(1, 10, 20) == [3]  # der erste Versuch wurde wiederholt
    assert sizes(1, 10, 20, cuts=[15.0]) == [2, 1]
    assert sizes(1, 10, cuts=[5.0]) == [2]  # auch vor dem 2. Aufschlag wird geschnitten
