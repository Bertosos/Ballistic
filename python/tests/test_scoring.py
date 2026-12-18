import pytest

from ballistic.court import CourtHalf, Side
from ballistic.scoring import FinalSetMode, Match, MatchConfig, PointEnd


def win_game(m: Match, p: int):
    g = sum(m._s.games), len(m._s.sets)
    while (sum(m._s.games), len(m._s.sets)) == g and not m.is_over:
        m.point(p)


def test_simple_game_and_server_rotation():
    m = Match()
    assert m.server == 0 and m.serve_side is CourtHalf.DEUCE
    m.point(0)
    assert m.point_score_text() == "15-0" and m.serve_side is CourtHalf.AD
    m.point(0)
    m.point(0)
    assert m.point_score_text() == "40-0"
    m.point(0)
    assert m._s.games == [1, 0]
    assert m.server == 1
    assert m.games[-1].winner == 0 and m.games[-1].server == 0


def test_deuce_and_advantage():
    m = Match()
    for _ in range(3):
        m.point(0)
        m.point(1)
    assert m.point_score_text() == "Einstand"
    m.point(1)
    assert m.point_score_text() == "Vorteil Spieler 2"
    assert m.is_break_point
    m.point(0)
    assert m.point_score_text() == "Einstand"
    m.point(1)
    m.point(1)
    assert m._s.games == [0, 1]


def test_no_ad_deciding_point():
    m = Match(MatchConfig(no_ad=True))
    for _ in range(3):
        m.point(0)
        m.point(1)
    assert m.is_break_point  # Entscheidungspunkt ist Breakball
    m.point(1)
    assert m._s.games == [0, 1]


def test_fault_and_double_fault():
    m = Match()
    assert m.fault() is None
    assert m.serve_number == 2
    rec = m.fault()
    assert rec.end is PointEnd.DOUBLE_FAULT and rec.winner == 1 and rec.serve_number == 2
    assert m.serve_number == 1
    m.fault()
    rec = m.point(0, PointEnd.WINNER)
    assert rec.serve_number == 2 and rec.first_serve_shot is not None


def test_ace_must_be_server():
    m = Match()
    with pytest.raises(ValueError):
        m.point(1, PointEnd.ACE)


def test_undo_restores_everything():
    m = Match()
    m.point(0)
    m.fault()
    before = m.score_text(), m.serve_number
    m.point(1)
    assert m.undo()
    assert (m.score_text(), m.serve_number) == before
    assert m.undo()  # Fehler zurück
    assert m.serve_number == 1


def test_end_changes_after_odd_games():
    m = Match(MatchConfig(first_server=0, first_server_side=Side.NEAR))
    assert m.near_player == 0
    win_game(m, 0)  # 1:0 -> Seitenwechsel
    assert m.near_player == 1
    win_game(m, 1)  # 1:1 -> kein Wechsel
    assert m.near_player == 1
    win_game(m, 0)  # 2:1 -> Wechsel
    assert m.near_player == 0


def play_to_tiebreak(m: Match):
    for _ in range(12):
        win_game(m, m.server)  # jeder hält seinen Aufschlag
    assert m._s.games == [6, 6] and m.in_tiebreak


def test_tiebreak_serving_order_and_set_end():
    m = Match()
    play_to_tiebreak(m)
    first = m.server
    order = []
    for i in range(6):
        order.append(m.server)
        m.point(0 if i % 2 == 0 else 1)
    assert order == [first, 1 - first, 1 - first, first, first, 1 - first]
    # Nach 6 Punkten Seitenwechsel im Tiebreak
    near_before = m.near_player
    m.point(0)
    assert m.near_player == near_before
    for _ in range(3):
        m.point(0)
    assert m._s.sets == [[7, 6]]
    # Wer im Tiebreak zuerst rückschlug, schlägt im neuen Satz zuerst auf
    assert m.server == 1 - first


def test_tiebreak_side_change_every_six_points():
    m = Match()
    play_to_tiebreak(m)
    near = m.near_player
    for i in range(5):
        m.point(i % 2)
    assert m.near_player == near
    m.point(1)  # 6. Punkt (3:3)
    assert m.near_player == 1 - near


def test_best_of_three_with_match_tiebreak():
    m = Match(MatchConfig(best_of=3, final_set=FinalSetMode.MATCH_TIEBREAK))
    for _ in range(6):
        win_game(m, 0)
    assert m._s.sets == [[6, 0]]
    for _ in range(6):
        win_game(m, 1)
    assert m._s.sets == [[6, 0], [0, 6]]
    assert m.in_tiebreak and m.is_match_tiebreak
    for _ in range(9):
        m.point(0)
    assert not m.is_over
    assert m.is_match_point_for(0)
    m.point(0)
    assert m.is_over and m.winner == 0
    assert m.score_text() == "6-0 0-6 1-0"


def test_set_and_match_point_flags():
    m = Match(MatchConfig(best_of=1))
    for _ in range(5):
        win_game(m, 0)
    for _ in range(3):
        m.point(0)
    assert m.is_set_point_for(0) and m.is_match_point_for(0)
    rec = m.point(0)
    assert rec.is_match_point and m.is_over


def test_break_point_recorded():
    m = Match()
    for _ in range(3):
        m.point(1)
    rec = m.point(0)
    assert rec.is_break_point and rec.winner == 0  # abgewehrt


def test_advantage_final_set():
    m = Match(MatchConfig(best_of=1, final_set=FinalSetMode.ADVANTAGE))
    for _ in range(14):
        win_game(m, m.server)
    assert not m.in_tiebreak and m._s.games == [7, 7]
    win_game(m, 0)
    win_game(m, 0)
    assert m.is_over and m.score_text() == "9-7"
