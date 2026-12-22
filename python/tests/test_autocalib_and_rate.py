import numpy as np
import pytest

from ballistic.autocalib import calibrate_from_lines, center_lines
from ballistic.camera import Camera
from ballistic.court import COURT_KEYPOINTS, HALF_LENGTH
from ballistic.lens import Lens
from ballistic.physics import propagate
from ballistic.synthetic import make_rally, observe
from ballistic.trajectory import analyze_track

CAM = Camera.look_at([0.3, -HALF_LENGTH - 7.0, 3.0], [0, 1.0, 0], hfov_deg=75)


def _render(cam, lens):
    """Platz mit 5 cm breiten Linien: jeder Pixel wird auf den Boden zurückgerechnet."""
    v, u = np.mgrid[0:cam.height, 0:cam.width].astype(float)
    uv = lens.undistort(np.c_[u.ravel(), v.ravel()])
    img = np.full(len(uv), 70.0)
    c, d = cam.ray(uv)
    ground = d[:, 2] < -1e-3
    s = -c[2] / d[ground, 2]
    xy = (c + s[:, None] * d[ground])[:, :2]
    white = np.zeros(len(xy), bool)
    for x0, y0, x1, y1 in center_lines().values():
        lo_x, hi_x = sorted((x0, x1))
        lo_y, hi_y = sorted((y0, y1))
        white |= ((xy[:, 0] > lo_x - 0.025) & (xy[:, 0] < hi_x + 0.025) & (xy[:, 1] > lo_y - 0.025) & (xy[:, 1] < hi_y + 0.025))
    g = np.where(ground)[0]
    img[g[white]] = 220.0
    return img.reshape(cam.height, cam.width)


@pytest.mark.parametrize("k1", [0.0, 0.2])
def test_calibration_from_rough_points(k1):
    lens = Lens(k1, 0.0, 1920, 1080)
    img = _render(CAM, lens) + np.random.default_rng(0).normal(0, 4, (1080, 1920))
    names = ["near_service_left", "near_service_right", "near_service_T", "far_left_singles", "far_right_singles", "near_left_singles"]
    uv = lens.distort(CAM.project([COURT_KEYPOINTS[n] for n in names]))
    rough = dict(zip(names, uv + np.random.default_rng(1).uniform(-5, 5, uv.shape)))
    fit = calibrate_from_lines(img, rough)
    assert fit.rms_px < 0.8 and fit.ok
    np.testing.assert_allclose(fit.camera.center, CAM.center, atol=0.12)
    # Platzpunkte landen auf dem Boden da, wo sie hingehören (Außenkante der Linie)
    test = np.array([[0.0, -11.0], [3.0, -5.0], [-4.0, 3.0], [2.0, 10.0]])
    back = fit.camera.backproject_to_height(fit.lens.undistort(lens.distort(CAM.project(test))), 0.0)
    np.testing.assert_allclose(back, test, atol=0.10)


def test_misplaced_calibration_is_reported():
    lens = Lens(0.0, 0.0, 1920, 1080)
    img = _render(CAM, lens) + np.random.default_rng(0).normal(0, 4, (1080, 1920))
    names = ["near_service_left", "near_service_right", "near_service_T", "far_left_singles", "far_right_singles", "near_left_singles"]
    rough = dict(zip(names, CAM.project([COURT_KEYPOINTS[n] for n in names]) + (45.0, -45.0)))
    try:
        assert not calibrate_from_lines(img, rough).ok
    except ValueError:
        pass  # zu wenige Linien gefunden: ebenfalls gemeldet


def test_step_size_is_accurate_enough():
    t = np.arange(1, 61) / 60
    v = (2.0, 52.0, -3.0)
    fine, _ = propagate((0, -12, 2.7), v, t, 0.2, max_dt=0.0005)
    np.testing.assert_allclose(propagate((0, -12, 2.7), v, t, 0.2)[0], fine, atol=1e-5)


def test_120_fps_finds_all_events_without_false_bounces():
    cam = Camera.look_at([0, -HALF_LENGTH - 7.0, 3.5], [0, 2.0, 0], hfov_deg=70)
    rally = make_rally([0.5, -11.9, 2.7], [((1.5, 5.0), 140, 0.15), ((-2.0, -10.0), 100, 0.2), ((4.4, 10.5), 125, 0.2)], fps=120)
    res = analyze_track(cam, rally.t, observe(cam, rally, noise_px=1.0, seed=2))
    assert len(res.bounces) == 3 and len(res.hits) == 3
    for s, b, h in zip(rally.shots, res.bounces, res.hits):
        assert np.linalg.norm(b.pos[:2] - s.bounce_pos[:2]) < 0.15
        assert h.speed_kmh == pytest.approx(s.launch_speed_kmh, rel=0.06)
