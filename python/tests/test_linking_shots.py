import numpy as np
import pytest

from ballistic.camera import Camera
from ballistic.court import HALF_LENGTH, Side
from ballistic.linking import fuse_candidates, gravity_px, link_track, split_segments
from ballistic.shots import analyze_segments
from ballistic.synthetic import make_rally, observe

CAM = Camera.look_at([0, -HALF_LENGTH - 7.0, 3.5], [0, 2.0, 0], hfov_deg=70)


def _detections(uv, seed, clutter=1.0, miss=0.1):
    """Echte Ballbilder + stehendes Objekt + zufällige Fehltreffer, ein Teil der Bälle fehlt."""
    rng = np.random.default_rng(seed)
    out = []
    for p in uv:
        c = [(900.0 + rng.normal(0, 0.3), 300.0 + rng.normal(0, 0.3))]
        if not np.isnan(p[0]) and rng.random() > miss:
            c.append(tuple(p))
        c += [tuple(q) for q in rng.uniform([0, 0], [1920, 1080], (rng.poisson(clutter), 2))]
        out.append(c)
    return out


@pytest.mark.parametrize("fps", [60.0, 120.0])
def test_link_finds_ball_among_clutter(fps):
    rally = make_rally([0.5, -11.9, 2.7], [((1.5, 5.0), 140, 0.15), ((-2.0, -10.0), 100, 0.2)], fps=fps)
    uv = observe(CAM, rally, noise_px=0.7, seed=1)
    track = link_track(fuse_candidates(_detections(uv, 0)), fps, min_gravity_px=gravity_px(CAM))
    vis, got = ~np.isnan(uv[:, 0]), ~np.isnan(track[:, 0])
    err = np.linalg.norm(track - uv, axis=1)
    assert (err[vis & got] < 3).sum() > 0.75 * vis.sum()
    assert (got & ~(err < 3)).sum() <= 0.03 * vis.sum()


def test_link_does_not_cross_cuts():
    pts = [[(100.0 + 10 * i, 200.0)] for i in range(40)]
    uv = link_track(fuse_candidates(pts), 60.0, cuts=[20])
    assert (~np.isnan(uv[:, 0])).all()
    assert split_segments(uv, 60.0, cuts=[20], min_len_s=0.1) == [(0, 20), (20, 40)]


def test_fuse_prefers_full_resolution_position():
    f = fuse_candidates([[(100, 100)], []], [[(103, 101), (500, 500)], [(7, 8)]])
    np.testing.assert_allclose(f[0], [[103, 101, 1, 0], [500, 500, 0, 0]])
    np.testing.assert_allclose(f[1], [[7, 8, 0, 0]])


def test_analyze_segments_gives_shot_with_bounce():
    fps = 60.0
    rally = make_rally([0.5, -11.9, 2.7], [((-1.5, 5.0), 140, 0.15), ((-2.0, -10.0), 100, 0.2)], fps=fps)
    uv = observe(CAM, rally, noise_px=0.7, seed=3)
    assert rally.t[0] == pytest.approx(0)
    res = analyze_segments(CAM, uv, fps, [(0, len(uv))])
    assert len(res.bounces) == 2
    hit, bounce = res.shots()[0]
    assert hit.side is Side.NEAR and bounce.side is Side.FAR and bounce.call.is_in
    assert np.linalg.norm(bounce.pos[:2] - rally.shots[0].bounce_pos[:2]) < 0.25
    assert hit.speed_kmh == pytest.approx(rally.shots[0].launch_speed_kmh, rel=0.08)


def test_cap_on_running_player_is_not_the_ball():
    cap = [[(400.0 + 5 * i, 465.0)] for i in range(60)]
    boxes = [[(380.0 + 5 * i, 460.0, 40.0, 90.0)] for i in range(60)]
    assert np.isnan(link_track(fuse_candidates(cap, players=boxes), 60.0)).all()
    assert not np.isnan(link_track(fuse_candidates(cap), 60.0)).any()
    # auch ohne Spieler-Box: gleitet ohne Schwerkraft
    assert np.isnan(link_track(fuse_candidates(cap), 60.0, min_gravity_px=gravity_px(CAM))).all()


def test_line_call_reports_uncertainty():
    from ballistic.court import half_court
    from ballistic.shots import call_text, call_uncertainty
    from ballistic.court import call_ball

    far, near = half_court(Side.FAR), half_court(Side.NEAR)
    long_far = call_uncertainty(CAM, 0.0, 11.8, far)
    assert long_far > 3 * call_uncertainty(CAM, 0.0, -11.8, near)  # hinten längs ist die Schwachstelle
    assert call_text(call_ball(0.0, 11.8, far, long_far)) == "ZU KNAPP"
    assert call_text(call_ball(0.0, 8.0, far, call_uncertainty(CAM, 0.0, 8.0, far))) == "IN"
    assert call_text(call_ball(4.6, -8.0, near, call_uncertainty(CAM, 4.6, -8.0, near))) == "OUT"


def test_lob_flying_away_over_camera_is_kept():
    # sinkt im Bild schnell und fast gleichmäßig -> darf nicht als "Kappe" gelten
    lob = [[(1500.0 - 12 * i, 20.0 + 11.0 * i)] for i in range(40)]
    uv = link_track(fuse_candidates(lob), 30.0, min_gravity_px=gravity_px(CAM))
    assert not np.isnan(uv).any()


def test_three_frames_between_occlusion_and_bounce_are_used():
    # 30 fps: Spieler verdeckt den Ball bis kurz vor dem Aufsprung
    down = [(1580.0, 552.0), (1618.0, 599.0), (1657.0, 650.0)]
    up = [(1691.0, 626.0), (1728.0, 597.0), (1769.0, 567.0), (1810.0, 540.0), (1857.0, 508.0)]
    before = [(960.0 + 18 * i, 434.0 - 5 * i) for i in range(12)]
    uv = link_track(fuse_candidates([[p] for p in before] + [[]] * 9 + [[p] for p in down + up]), 30.0)
    np.testing.assert_allclose(uv[21:24], down)


@pytest.mark.parametrize("seed", [0, 1])
def test_30_fps_rally_finds_bounces(seed):
    from ballistic.trajectory import analyze_track

    rally = make_rally([0.5, -11.9, 2.7], [((-1.5, 5.0), 140, 0.15), ((-2.0, -10.0), 100, 0.2)], fps=30.0)
    res = analyze_track(CAM, rally.t, observe(CAM, rally, noise_px=0.7, seed=seed))
    assert len(res.bounces) == 2
    for b, s in zip(res.bounces, rally.shots):
        assert np.linalg.norm(b.pos[:2] - s.bounce_pos[:2]) < 0.4
