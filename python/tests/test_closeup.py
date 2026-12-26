"""Knapper Ball als Animation: Ablauf und Urteil."""
import numpy as np
import pytest

from ballistic.camera import Camera
from ballistic.closeup import CLOSE, DURATION, FADE, REAL, RIDE, CloseUp, at_sideline, centimetres, is_close, is_exact, mark_size
from ballistic.court import HALF_LENGTH, Side
from ballistic.trajectory import Flight

CAM = Camera.look_at([0.3, -HALF_LENGTH - 6.3, 1.6], [0, 1.0, 0], hfov_deg=74)


def film(x=4.21, y=-9.32, v=(2.5, -19.5, -5.5), distance=-0.095, uncertainty=0.041, call="OUT", cam=CAM):
    p = np.array([x, y, 0.0334])
    after = Flight(5.0, p, np.array([v[0] * 0.7, v[1] * 0.6, -v[2] * 0.7]), 0.0, 5.0, 5.4)
    return CloseUp(Flight(5.0, p, np.array(v, float), 0.1, 4.6, 5.0), after, cam, distance, uncertainty, call)


def view(shot, cam=CAM):
    return Camera(cam.K, shot.R, -shot.R @ shot.C, cam.width, cam.height)


def test_change_to_the_drawn_court_keeps_the_view():
    f = film()
    for s in (0, REAL - 0.01, REAL + 0.01, REAL + FADE - 0.001, REAL + FADE + 1e-6):
        shot = f.at(s)
        assert np.allclose(shot.C, CAM.center, atol=1e-6) and np.allclose(shot.R, CAM.R, atol=1e-6) and shot.lens == pytest.approx(1)
    assert f.at(REAL - 0.01).drawn == 0 and f.at(REAL + FADE + 1e-6).drawn == 1 and f.at(REAL + FADE + 1e-6).video_t is None


@pytest.mark.parametrize("cam", [CAM, Camera.look_at([-2, -HALF_LENGTH - 9, 4], [0, 0, 0], hfov_deg=50)])
@pytest.mark.parametrize("x,y", [(4.2, -9), (-4.2, -2), (0.5, -11.9), (0.0, -6.4)])
def test_ride_is_smooth_and_ends_above_the_mark(cam, x, y):
    f = film(x, y, cam=cam)
    shots = [f.at(s) for s in np.arange(REAL + FADE, DURATION, 1 / 60)]
    turns = [np.degrees(np.arccos(np.clip((np.trace(b.R @ a.R.T) - 1) / 2, -1, 1))) for a, b in zip(shots, shots[1:])]
    assert max(turns) < 3
    # Je näher am Ziel, desto langsamer: nie mehr als ein kleiner Teil des Abstands je Bild
    away = [np.linalg.norm(q.C - [x, y, 0]) for q in shots]
    assert max(np.linalg.norm(b.C - a.C) / d for a, b, d in zip(shots, shots[1:], away)) < 0.09
    assert min(q.C[2] for q in shots) > 0.4
    end = view(shots[-1], cam)
    uv, corner = end.project([[x, y, 0]])[0], end.project([[x + 0.57, y, 0]])[0]
    assert np.allclose(uv, [cam.width / 2, cam.height / 2], atol=2)
    assert np.hypot(*(corner - uv)) == pytest.approx(cam.width / 2, rel=0.1)  # bei jedem Objektiv gleich viel Platz im Bild


def test_ball_lands_where_the_mark_is():
    f = film()
    landing = REAL + FADE + RIDE
    assert f.at(landing - 0.02).mark == 0 and f.at(landing + 0.1).mark == 1
    assert np.allclose(f.at(landing).ball, [4.21, -9.32, 0.0334], atol=1e-3)
    assert f.at(landing + CLOSE).ball[2] > 0.3 and f.at(landing + CLOSE).shadow == 0
    assert f.at(DURATION).sign == 1 and f.at(landing).sign == 0


def test_no_trail_before_the_ball_was_hit():
    f = film()  # gesehen ab 4,6 s
    a, b, strength = f.at(0).trail
    assert strength == 0
    for s in np.arange(0, DURATION, 0.05):
        a, b, strength = f.at(s).trail
        assert strength == 0 or 4.6 <= a < b <= 5.0


def test_verdict_fits_the_picture():
    out = film()
    assert (out.call, out.title, out.detail) == ("OUT", "KNAPPER BALL", "7 cm Abstand, ± 4 cm")  # 9,5 cm bis zur Ballmitte
    # Fast längs zur Grundlinie hin geschlagen: Der Abdruck ist lang und berührt sie noch
    touching = film(0.6, -HALF_LENGTH - 0.05, (0.4, -28, -6), -0.05, 0.045)
    assert touching.gap < 0.005 and touching.call == "ZU KNAPP" and touching.detail == "Messung auf ± 5 cm genau"
    assert film(distance=0.118, uncertainty=0.038, call="IN").detail == "12 cm im Feld, ± 4 cm"
    assert film(distance=1.3, call="IN").detail == "1,3 m im Feld, ± 4 cm" and film(distance=1.3, call="IN").title == "AUFSPRUNG"


def test_which_line_and_which_balls():
    assert at_sideline(4.21, -9.32, -0.095) and at_sideline(0.2, -3, 0.2) and at_sideline(5.6, -3, -0.115)
    assert not at_sideline(1, -11.8, 0.085) and not at_sideline(1.4, -6.5, -0.1)
    assert is_close(Side.NEAR, -0.3, 0.1) and not is_close(Side.NEAR, 0.31, 0.05) and not is_close(Side.FAR, 0.05, 0.05)
    assert is_exact(Side.NEAR, 0.1) and not is_exact(Side.NEAR, 0.11)
    assert centimetres(0.004) == "1 cm" and centimetres(-0.996) == "1,0 m" and centimetres(0.994) == "99 cm"
    assert mark_size(20)[0] > mark_size(10)[0] > mark_size(0)[1]
