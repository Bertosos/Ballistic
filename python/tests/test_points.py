import numpy as np
import pytest

from ballistic.camera import Camera
from ballistic.court import HALF_LENGTH, CourtHalf, Side
from ballistic.points import ShotEvidence, Tail, _look_again, extend_track, fault_probability, fit_score, ground_contacts, judge_all, judge_rally, stopped_by_net, until_pause, was_winner, _Net

LOW = Camera.look_at([0, -HALF_LENGTH - 6.3, 1.3], [0, 2.0, 0.6], hfov_deg=74)
N, F = Side.NEAR, Side.FAR
D, A = CourtHalf.DEUCE, CourtHalf.AD


def shot(t, side, **k):
    return ShotEvidence(t, side, **k)


GOOD, OUT = (1.0, 0.05), (-0.5, 0.05)


def test_out_ball_loses_even_if_it_is_played_back():
    """Nach dem Aus wird der Ball oft noch zurückgeschlagen; das ändert nichts am Punkt."""
    e = judge_rally([shot(0, F, line=GOOD), shot(1, N), shot(2, F, line=OUT), shot(3, N)])
    assert e.winner is N and e.near > 0.85 and e.t == 2 and "aus" in e.reason and e.strokes == 3


def test_ball_that_does_not_come_back_wins():
    e = judge_rally([shot(0, F, line=GOOD), shot(1, N), shot(2, F, line=GOOD), shot(3, N, real=False)])
    assert e.winner is F and e.near < 0.3


def test_ending_is_known_for_either_winner():
    """Korrigiert der Spielstand den Gewinner, passt der Grund trotzdem zu ihm."""
    good = [shot(0, F, line=GOOD), shot(1, N, line=GOOD), shot(2, F, line=GOOD)]
    e = judge_rally(good)
    assert e.winner is F and e.if_far.winner > 0.8 and e.if_far.t == e.t == 2 and was_winner(e.if_far, F)
    assert was_winner(e.if_near, N) is False and e.if_near.t == 2 and "Fehler hinten" in e.if_near.reason
    e = judge_rally(good + [shot(3, N, net=True)])
    assert e.winner is F and was_winner(e.if_far, F) is False and e.if_far.strokes == 4
    e = judge_rally(good[:2])
    assert e.winner is N and was_winner(e.if_near, N) is None  # vielleicht fehlt nur der letzte Schlag hinten


def test_net_and_double_fault():
    assert judge_rally([shot(0, F, line=GOOD), shot(1, N, net=True)]).near < 0.1
    assert judge_rally([shot(0, F, line=OUT)]).near > 0.9


def test_long_rally_outweighs_an_early_suspicion():
    """Folgen noch viele Schläge, war der unsichere Ball am Anfang gut."""
    rally = [shot(0, F, line=GOOD), shot(1, N, line=(-0.5, 2.0))]
    rally += [shot(2 + k, N if k % 2 else F, line=GOOD) for k in range(7)] + [shot(9, N, net=True)]
    e = judge_rally(rally)
    assert e.t == 9 and e.near < 0.1


def test_a_ball_in_the_net_cannot_be_returned():
    """Schlägt der Gegner danach noch, war es wohl kein Netzball. Ein Ball im Aus wird dagegen oft noch gespielt."""
    rally = lambda *after, **k: judge_rally([shot(0, N, line=GOOD), shot(1.3, F, **k), *after])  # noqa: E731
    back = shot(2.6, N)
    assert rally(net=True).near > 0.9
    assert rally(back, net=True).near < rally(back, line=(-1.0, 0.1)).near - 0.03
    assert rally(back, line=(-1.0, 0.1)).near > 0.9


def test_the_cut_shows_when_the_point_was_over():
    """Zwischen den Punkten geschnitten: Der Schnitt kommt immer etwa gleich lange nach dem Ende."""
    # Der Aufschlag sah aus wie im Aus, aber sie spielten weiter, und geschnitten wurde erst nach dem letzten Ball
    rally = [shot(0, F, line=(-0.4, 0.05)), shot(1.3, N), shot(2.8, F, line=GOOD), shot(4.2, N, net=True)]
    assert judge_rally(rally).winner is N and judge_rally(rally, tail=Tail(1.9, 2.5)).near > 0.9
    late = judge_rally(rally, tail=Tail(6.7, 2.5))
    assert late.winner is F and late.t == 4.2
    # Vergeht viel mehr Zeit als üblich, fehlen am Ende Schläge: Wer gewonnen hat, ist offen
    known = [shot(0, F, line=GOOD)]
    assert judge_rally(known, tail=Tail(2.5, 2.5)).near < 0.2
    assert 0.3 < judge_rally(known, tail=Tail(8.0, 2.5)).near < 0.7


def test_only_videos_cut_after_each_point_show_a_usual_tail():
    sure = [shot(0, F, line=GOOD), shot(1.3, N, net=True)]
    odd = [shot(0, F, line=(-0.4, 0.05)), shot(1.3, N), shot(2.8, F, line=GOOD), shot(4.2, N, net=True)]
    points = lambda cuts: judge_all([(sure, 1, 1.3 + 2.5 if k < cuts else None) for k in range(9)] + [(odd, 1, 6.7)])  # noqa: E731
    assert points(9)[-1].winner is F
    assert points(9)[0].near < 0.1
    assert points(5)[-1] == judge_rally(odd, 1) and points(5)[-1].winner is N  # nach jedem zweiten Punkt fehlt der Schnitt, etwa in eigenen Aufnahmen
    few = [(odd, 1, 6.7)] * 3
    assert judge_all(few) == [judge_rally(odd, 1)] * 3  # zu wenige, um den üblichen Nachlauf zu kennen
    assert judge_all([(sure, 1, None)] * 9) == [judge_rally(sure, 1)] * 9


def test_server_hitting_again_proves_a_missed_return():
    """Wo der Aufschlag landete, war nicht zu sehen. Schlägt der Aufschläger noch einmal, kam er zurück, war also eher gut."""
    serve = shot(0, N)
    alone = judge_rally([serve])
    assert 0.3 < alone.near < 0.75  # Fehler beim Return oder Aufschlagfehler: offen
    e = judge_rally([serve, shot(1.2, F, real=False), shot(3.5, N, line=GOOD)])
    assert e.winner is N and e.near > alone.near + 0.1
    assert judge_rally([serve, shot(0.4, N, line=GOOD)]).near == judge_rally([serve]).near  # zu schnell: derselbe Schlag doppelt erkannt


def test_server_wins_more_points_and_the_far_player_misses_more_often():
    """Vorwissen aus einem ganzen Match, wenn sonst nichts bekannt ist: Hinten wird der letzte Schlag öfter übersehen als vorn."""
    assert fault_probability(shot(0, F))[0] > 2 * fault_probability(shot(0, N))[0]
    near_serves, far_serves = (judge_rally([shot(0, s, line=GOOD), shot(1, s.other), shot(2, s), shot(3, s.other)]) for s in (N, F))
    assert near_serves.winner is N and far_serves.near > 0.4
    assert judge_rally([shot(0, N, line=GOOD), shot(1, F, line=OUT)]).near > judge_rally([shot(0, F, line=GOOD), shot(1, N), shot(2, F, line=OUT)]).near


def test_rally_ends_with_a_long_pause():
    """In ungeschnittenen Videos wird der Ball nach dem Punkt noch zurückgespielt."""
    assert until_pause([10.0, 11.2, 14.9, 28.0, 29.1]) == 3  # hoher Lob, dann Pause
    assert until_pause([10.0, 11.2]) == 2
    assert until_pause([10.0, 120.0]) == 1
    assert until_pause([]) == 0


def test_ball_landed_in_front_of_the_player_who_returned_it():
    long = shot(0, N, landing=(1.0, 14.0), clearance=2.0)
    assert fault_probability(long)[0] > 0.5
    long.limit = 10.0
    assert fault_probability(long)[0] < 0.1
    unsure = shot(0, N, line=(-0.1, 0.8))
    assert fault_probability(unsure)[0] > 0.4
    unsure.limit = 9.0
    assert fault_probability(unsure)[0] < 0.1


def halves(n):
    return [A if k % 2 else D for k in range(n)]


def test_score_corrects_an_unsure_point():
    """Vier Punkte vorn, Seitenwechsel des Aufschlags: Der eine unsichere Punkt muss auch an vorn gegangen sein."""
    serving = [(F, h) for h in halves(4)] + [(N, D)]
    r = fit_score(serving, [0.9, 0.9, 0.4, 0.9, 0.5])
    assert [q.winner for q in r[:4]] == [N] * 4 and r[4].game == 1


def test_score_finds_a_hidden_game():
    """Nach einem ungeraden Spiel schlägt wieder dieselbe Seite auf. Zehn Punkte über Einstand, dann fünf."""
    near = [1, 1, 0, 0, 0, 1, 0, 1, 1, 1, 0, 0, 0, 1, 0]
    serving = [(F, h) for h in halves(10)] + [(F, h) for h in halves(5)] + [(N, D)]
    r = fit_score(serving, [0.8 if q else 0.2 for q in near] + [0.5])
    assert [int(q.winner is N) for q in r[:15]] == near
    assert [q.game for q in r] == [0] * 10 + [1] * 5 + [2]
    assert r[9].before == (3, 4) and r[14].before == (3, 1)


def test_missed_point_does_not_stop_the_count():
    """Zweimal dieselbe Hälfte ohne Spielende: Dazwischen fehlt ein Punkt, das Spiel geht weiter."""
    r = fit_score([(F, D), (F, A), (F, A), (F, D)], [0.9, 0.2, 0.8, 0.3])
    assert [q.winner for q in r] == [N, F, N, F] and [q.missed for q in r] == [0, 0, 1, 0]
    assert [q.game for q in r] == [0] * 4 and sum(r[2].before) == 3 and all(q.known and q.counts for q in r)
    assert fit_score([], []) == []


def test_lone_serve_from_the_other_side_is_no_point():
    """So stand es im ganzen Match nach 0:30 plötzlich 1:0: Im Spiel von hinten sah etwas wie ein Aufschlag von vorn aus."""
    serving = [(F, D), (F, A), (F, D), (N, A), (F, A), (F, D), (N, D)]
    near, phantom = [1, 1, 0, 0.01, 0.9, 0.9, 0.5], [0, 0, 0, 0.3, 0.01, 0.01, 0.01]
    r = fit_score(serving, near, (0, 0), None, phantom)
    assert [q.counts for q in r] == [True] * 3 + [False] + [True] * 3 and r[3].phantom > 0.95
    assert [q.before for q in r if q.counts] == [(0, 0), (0, 1), (0, 2), (1, 2), (1, 3), (0, 0)] and [q.game for q in r] == [0] * 6 + [1]
    assert not any(q.missed for q in r)
    # Hat der Nutzer bei ihm einen Gewinner angegeben, ist es ein Punkt, auch wenn dann andere fehlen müssen
    r = fit_score(serving, [1, 1, 0, 0.0, 0.9, 0.9, 0.5], (0, 0), None, [0, 0, 0, 0, 0.01, 0.01, 0.01])
    assert r[3].counts and r[3].phantom == 0 and sum(q.missed for q in r) > 0


def test_phantom_does_not_hide_a_side_change():
    """Wechseln die Spieler vor einem Fehlalarm die Seiten, gilt das für den nächsten echten Punkt."""
    serving = [(F, h) for h in halves(4)] + [(N, A)] + [(F, h) for h in halves(4)]
    changed = [False, False, False, True, False, False, False, False]
    r = fit_score(serving, [0.1] * 4 + [0.5] + [0.9] * 4, (0, 0), changed, [0.01] * 4 + [0.3] + [0.01] * 4)
    assert not r[4].counts and [q.game for q in r if q.counts] == [0] * 4 + [1] * 4 and not any(q.missed for q in r)


def test_confirmed_winner_is_never_overruled():
    """Vier Punkte, dann schlägt die andere Seite auf: Alle vier gingen an denselben. Widersprechen dem die Angaben des Nutzers,
    gelten sie trotzdem; dann fehlt eben ein Punkt, und mit dem neuen Aufschläger geht es bei 0:0 weiter."""
    serving = [(F, h) for h in halves(4)] + [(N, D), (N, A)]
    r = fit_score(serving, [0.6, 0.6, 0.0, 0.6, 0.8, 0.8])
    assert [q.winner for q in r[:4]] == [F] * 4  # passt, wenn auch die unsicheren an hinten gingen
    for sure in (0.9, 1):
        r = fit_score(serving, [sure, 0.9, 0, 0.9, 0.8, 0.8])
        assert [q.winner for q in r] == [N, N, F, N, N, N] and [q.missed for q in r] == [0, 0, 0, 0, 1, 0]
        assert [q.before for q in r[3:]] == [(1, 2), (0, 0), (1, 0)] and [q.game for q in r] == [0] * 4 + [1] * 2
        assert all(q.known for q in r)


def test_start_in_the_middle_of_a_game():
    """Das Video beginnt bei 30:30, danach schlägt die andere Seite auf: Beide Punkte gingen an denselben."""
    r = fit_score([(F, D), (F, A), (N, D)], [0.9, 0.4, 0.5], (2, 2))
    assert [q.winner for q in r[:2]] == [N, N] and [q.before for q in r] == [(2, 2), (2, 3), (0, 0)]
    assert all(q.known for q in r)
    r = fit_score([(F, A), (N, D)], [0.9, 0.5])  # 0:0 passt nicht zur Vorteilseite
    assert [q.known for q in r] == [False, True] and r[0].winner is N


def _image(points):
    return LOW.project(np.array(points, float))


def test_own_side_contact_and_net_stop():
    t = np.arange(0, 1.2, 1 / 30)
    # fliegt von vorn ins Netz, fällt davor herunter und springt auf
    x = np.where(t < 0.5, -3 + 6 * t, 0.0)
    y = np.where(t < 0.5, -10 + 19.6 * t, -0.2 - (t - 0.5))
    fall = 0.7 - 4.9 * (t - 0.5) ** 2
    hit = 0.5 + np.sqrt((0.7 - 0.03) / 4.9)
    up = 0.03 + 2.2 * (t - hit) - 4.9 * (t - hit) ** 2
    z = np.where(t < 0.5, 1.0 - 0.6 * t, np.where(t < hit, fall, up))
    uv = _image(np.c_[x, y, z])
    c = ground_contacts(LOW, t, uv, 0.55, 1.1)
    assert len(c) == 1 and abs(c[0][1]) < 0.2 and -1.1 < c[0][2] < -0.3
    assert stopped_by_net(_Net(LOW), t, uv, 0.2, 0.8)


@pytest.mark.parametrize("y", [4.0, 9.0])
def test_bounce_behind_the_net_is_no_net_stop(y):
    t = np.arange(0, 1.0, 1 / 30)
    z = np.where(t < 0.5, 0.03 + 5 * (0.5 - t) - 4.9 * (0.5 - t) ** 2, 0.03 + 4 * (t - 0.5) - 4.9 * (t - 0.5) ** 2)
    uv = _image(np.c_[-2 + 5 * t, y - 12 * (0.5 - t) * (t < 0.5) + 8 * (t - 0.5) * (t >= 0.5), np.maximum(z, 0.03)])
    assert not stopped_by_net(_Net(LOW), t, uv, 0.2, 0.9)
    assert all(c[2] > 0 for c in ground_contacts(LOW, t, uv, 0.2, 0.9))


def play(rng, lead, games, first=F):
    """Spiele mit Vorsprung: Aufschläge, Gewinner vorn, Spiel und Stand davor (Aufschläger, Rückschläger)."""
    serving, near, truth, side = [], [], [], first
    for g in range(games):
        a, b = lead if g % 2 == 0 else lead[::-1]
        while not (max(a, b) >= 4 and abs(a - b) >= 2):
            won = bool(rng.random() < 0.55)
            serving.append((side, D if (a + b) % 2 == 0 else A))
            near.append(0.9 if won == (side is N) else 0.1)
            truth.append((g, (a, b)))
            a, b = (a + 1, b) if won else (a, b + 1)
            if a == b and a >= 3:
                a = b = 3
        side = side if g % 2 == 0 else side.other
    return serving, near, truth


@pytest.mark.parametrize("lead", [(2, 0), (0, 2)])
def test_every_game_starts_with_a_head_start(lead):
    """Einer der beiden beginnt jedes Spiel mit 30:0. Wer aufschlägt, wechselt von Spiel zu Spiel, der Vorsprung bleibt bei ihm."""
    rng = np.random.default_rng(4)
    serving, near, truth = play(rng, lead, 7)
    r = fit_score(serving, near, lead, lead=lead, sure=True)
    assert [(q.game, q.before) for q in r] == truth and all(q.known and q.fitted > 0.8 or not q.server and q.fitted < 0.2 for q in r)
    # Ohne diese Angabe passt der Stand nicht zu dem, was zu sehen ist
    assert [(q.game, q.before) for q in fit_score(serving, near)] != truth
    # Es ist offen, wer zuerst aufschlägt: Das zeigt sich an den Punkten oder an einem Bild, auf dem Spieler 0 zu sehen ist
    # (den Vorsprung hat jetzt Spieler 1, also schlägt er in den geraden Spielen auf)
    true = [1 - g % 2 if s is N else g % 2 for (g, _), (s, _) in zip(truth, serving)]
    for front in ([None] * len(true), [f if k == 9 else None for k, f in enumerate(true)]):
        r = fit_score(serving, near, lead[::-1], lead=lead[::-1], front=front)
        assert [(q.game, q.before) for q in r] == truth
        assert [q.front for q in r] == true


def test_start_given_by_the_user_counts_even_if_a_point_is_missing():
    serving = [(F, A), (F, D), (F, A)]
    r = fit_score(serving, [0.1] * 3, (0, 2))
    assert not r[0].known
    r = fit_score(serving, [0.1] * 3, (0, 2), sure=True)
    assert r[0].known and r[0].missed == 1 and sum(r[0].before) == 3


def test_opponent_moving_afterwards_means_the_last_ball_was_good():
    """War vom letzten Ball weder Aufsprung noch Netz zu sehen, zählt, ob der Gegner danach noch etwas tat."""
    rally = [shot(0, F, line=GOOD), shot(1.2, N)]
    alone, moved = judge_rally(rally).near, judge_rally(rally + [shot(2.4, F, real=False)]).near
    assert moved > alone + 0.1
    known = [shot(0, F, line=GOOD), shot(1.2, N, line=GOOD)]  # dann entscheidet der Aufsprung
    assert judge_rally(known).near == judge_rally(known + [shot(2.4, F, real=False)]).near
    far = [shot(0, N, line=GOOD), shot(1.2, F)]  # hinten hilft es nicht
    assert judge_rally(far).near == judge_rally(far + [shot(2.4, N, real=False)]).near


def _hidden(cam, t, pos, until, noise=0.4):
    """Bild der Flugbahn; die Ballspur kennt sie nur bis until, die einzelnen Treffer ganz, dazu in jedem Bild einen falschen."""
    rng = np.random.default_rng(1)
    uv = cam.project(np.array(pos, float)) + rng.normal(0, noise, (len(t), 2))
    balls = [np.array([p, rng.uniform([0, 0], [1920, 300])]) for p in uv]
    track = uv.copy()
    track[t > until] = np.nan
    return uv, track, balls


def _far_flight(land, t, t_land=0.9):
    """Von (0, -11) nach land, dann springt er weiter; danach (x, y, z) je Zeit."""
    a, b = np.array([0.0, -11.0]), np.array(land)
    v = (b - a) / t_land
    up = 0.5 * 9.81 * t_land - 1.0 / t_land
    z = np.where(t < t_land, 1.03 + up * t - 4.905 * t**2, 0.03 + 4.0 * (t - t_land) - 4.905 * (t - t_land) ** 2)
    return np.c_[a + v * np.minimum(t, t_land)[:, None] + 0.6 * v * np.maximum(t - t_land, 0)[:, None], z]


HIGH = Camera.look_at([0, -HALF_LENGTH - 7.0, 3.5], [0, 2.0, 0], hfov_deg=70)


@pytest.mark.parametrize("fps", [30, 60, 120])
@pytest.mark.parametrize("land,distance", [((2.0, 9.0), 2.1), ((5.0, 8.0), -0.9)])
def test_raw_hits_show_where_the_last_ball_landed(fps, land, distance):
    t = np.arange(0, 1.4, 1 / fps)
    uv, track, balls = _hidden(HIGH, t, _far_flight(land, t), 0.45)
    longer = extend_track(t, track, balls, 0.0, 1.38, 1.0)
    assert np.nanmax(np.abs(longer - uv)[1:]) < 1e-9 and np.isnan(longer[0, 0])
    s = shot(0.0, N, real=False)
    _look_again(HIGH, t, track, balls, s, 5.0)
    assert s.real and not s.net and s.line[0] == pytest.approx(distance, abs=0.3) and s.line[1] < 0.6
    s = shot(0.0, N)
    _look_again(HIGH, t, track, [np.zeros((0, 2))] * len(t), s, 5.0)
    assert s.line is None and not s.net  # ohne Treffer bleibt es offen
    s = shot(0.0, N)
    _look_again(HIGH, t, track, balls, s, 0.8)
    assert s.line is None and not s.net  # da schlug schon der Gegner


def test_ball_falling_at_the_net_is_a_fault():
    t = np.arange(0, 1.6, 1 / 60)
    stop, drop = 0.6, 0.6 + np.sqrt((0.8 - 0.03) / 4.905)
    y = np.where(t < stop, -10 + 16.5 * t, -0.1 - 0.3 * (t - stop))
    z = np.where(t < stop, 1.0 + 1.5 * t - 3.05 * t**2, np.where(t < drop, 0.8 - 4.905 * (t - stop) ** 2, 0.03 + 2.0 * (t - drop) - 4.905 * (t - drop) ** 2))
    _, track, balls = _hidden(HIGH, t, np.c_[np.minimum(t, stop) * 2, y, np.maximum(z, 0.03)], 0.4)
    s = shot(0.0, N)
    _look_again(HIGH, t, track, balls, s, 5.0)
    assert s.net and s.line is None
    late = shot(0.0, N)
    _look_again(HIGH, t + 0.7, track, balls, late, 5.0)  # erst 1,7 s nach dem Schlag: Das war der Ball des Gegners
    assert not late.net


def test_one_unclear_serve_is_not_called_a_fault():
    """Mit einem einzelnen Fehlaufschlag endet kein Punkt: Entweder fehlt der zweite, oder der Ball war nach dem Netz nicht mehr zu
    sehen. Dann bleibt offen, wer gewonnen hat; vorher galt der Fehler als so gut wie sicher."""
    for serve in (shot(0, F), shot(0, F, net=True), shot(0, F, landing=(1.0, 9.0))):
        one, two = judge_rally([serve], 1), judge_rally([serve], 2)
        assert one.near < 0.55 and one.near < two.near - 0.03
    assert judge_rally([shot(0, F, net=True)], 2).near > 0.9
    # Wer den Aufschlag im Aus sah, weiß es besser; und nach einem Return zählt der Aufschlag kaum noch
    assert judge_rally([shot(0, F, line=OUT)], 1).near > 0.9
    rally = [shot(0, F, line=GOOD), shot(1, N, net=True)]
    assert judge_rally(rally, 1).near == judge_rally(rally, 2).near


def test_impossible_landing_says_nothing():
    """Aus wenigen Bildern berechnet flog ein Ball angeblich 40 m weit."""
    assert fault_probability(shot(0, F, landing=(1.0, 40.0))) == fault_probability(shot(0, F))
    assert "vorhergesagt" in fault_probability(shot(0, F, landing=(1.0, 20.0)))[1]
