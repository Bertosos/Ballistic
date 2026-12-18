from ballistic.scoring import Match, PointEnd, Shot, Spin, Stroke
from ballistic.stats import compute_stats, format_stats


def test_serve_and_return_stats():
    m = Match()
    # Spiel 1, Aufschlag Spieler 0
    m.point(0, PointEnd.ACE, shots=[Shot(0, Stroke.SERVE, speed_kmh=185, bounce_xy=(-0.3, 6.0), result="in")])
    m.fault(Shot(0, Stroke.SERVE, speed_kmh=190))
    m.point(1, PointEnd.WINNER, rally_length=6)  # 2. Aufschlag verloren
    m.fault()
    m.fault()  # Doppelfehler
    m.point(0, PointEnd.UNFORCED_ERROR, rally_length=10, net_approach=(True, False))
    m.point(0, PointEnd.SERVICE_WINNER)
    m.point(0, PointEnd.WINNER, rally_length=3)  # 4:2 -> Spiel
    s = compute_stats(m.points, m.games)
    p0, p1 = s[0], s[1]
    assert p0.aces == 1 and p0.double_faults == 1
    assert (p0.first_serve_in.num, p0.first_serve_in.den) == (4, 6)
    assert (p0.first_serve_points_won.num, p0.first_serve_points_won.den) == (4, 4)
    assert (p0.second_serve_points_won.num, p0.second_serve_points_won.den) == (0, 2)
    assert (p1.second_serve_return_points_won.num, p1.second_serve_return_points_won.den) == (2, 2)
    assert (p0.service_games_won.num, p0.service_games_won.den) == (1, 1)
    assert (p1.return_games_won.num, p1.return_games_won.den) == (0, 1)
    assert p1.winners == 1 and p0.winners == 1
    assert p1.unforced_errors == 1
    assert (p0.net_points_won.num, p0.net_points_won.den) == (1, 1)
    assert p0.first_serve_speed.max == 190
    assert p0.fastest_serve_kmh == 190
    assert p0.serve_placement[("deuce", "T")] == 1
    assert p0.rally_points_won["9+"].num == 1
    assert s.longest_rally == 10
    assert p0.max_points_in_row == 3
    text = format_stats(s)
    assert "Asse" in text and "Doppelfehler" in text


def test_break_points():
    m = Match()
    for _ in range(3):
        m.point(1)
    m.point(0)  # BP abgewehrt
    m.point(1)  # BP genutzt
    s = compute_stats(m.points, m.games)
    assert (s[0].break_points_saved.num, s[0].break_points_saved.den) == (1, 2)
    assert (s[1].break_points_converted.num, s[1].break_points_converted.den) == (1, 2)


def test_stroke_counts_and_speeds():
    m = Match()
    shots = [
        Shot(0, Stroke.SERVE, speed_kmh=160),
        Shot(1, Stroke.FOREHAND, Spin.TOPSPIN, speed_kmh=110),
        Shot(0, Stroke.BACKHAND, Spin.SLICE, speed_kmh=80),
        Shot(1, Stroke.FOREHAND, Spin.TOPSPIN, speed_kmh=130),
    ]
    m.point(1, PointEnd.WINNER, shots=shots)
    s = compute_stats(m.points, m.games)
    assert s[1].forehand_speed.avg == 120 and s[1].forehand_speed.max == 130
    assert s[0].strokes[("backhand", "slice")] == 1
    assert s[1].strokes[("forehand", "topspin")] == 2
