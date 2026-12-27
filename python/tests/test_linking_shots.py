import numpy as np
import pytest

from ballistic.camera import Camera
from ballistic.court import BALL_RADIUS, HALF_LENGTH, Side
from ballistic.linking import fill_near_player, fuse_candidates, gravity_px, link_track, split_segments
from ballistic.physics import propagate
from ballistic.shots import _dropped_by_hand, analyze_segments, image_bounce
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
    assert call_text(call_ball(0.0, 11.8, far, 1.5)) == "UNKLAR"  # Aufsprung kaum gesehen: nicht so tun, als wäre es eng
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


def test_near_player_blobs_only_extend_the_track():
    i = np.arange(40)
    ball = np.c_[600.0 + 9 * i, 300.0 + 0.15 * (i - 20.0) ** 2]
    uv = ball.copy()
    uv[25:33] = np.nan
    junk = [(620.0, 420.0), (655.0, 390.0)]  # Arm und Schläger, immer an derselben Stelle
    near = [junk + ([tuple(ball[k] + 0.4)] if 25 <= k < 33 else []) for k in range(40)]
    out = fill_near_player(uv, near, 60.0)
    assert np.linalg.norm(out - ball, axis=1).max() < 1
    np.testing.assert_array_equal(out[:25], uv[:25])  # vorhandene Punkte bleiben
    empty = np.full_like(uv, np.nan)
    assert np.isnan(fill_near_player(empty, near, 60.0)).all()  # allein ergeben sie keine Spur


def _rising_past_player():
    """Ball steigt am nahen Spieler vorbei; das Netz sieht ihn dort nur ab und zu, die Flecken am Spieler immer."""
    i = np.arange(24)
    ball = np.c_[600.0 - 4 * i, 460.0 - 26 * i + 0.7 * i**2]
    seen = {6, 7, 11, 12, 13}
    return ball, [[tuple(ball[k])] if k in seen else [] for k in i], [[tuple(ball[k] + 0.4)] for k in i]


def test_near_player_blobs_help_against_wrong_track():
    ball, net, near = _rising_past_player()
    k = np.arange(24)
    racket = np.c_[690.0 - 5 * k, 320.0 - 9 * k + 0.6 * k**2]  # hinterer Spieler: bewegt sich ähnlich, aber nie vom Netz gesehen
    moving = [[tuple(racket[j])] if 9 <= j < 18 else [] for j in k]
    assert np.isnan(link_track(fuse_candidates(net, moving), 30.0)[7, 0])  # ohne die Flecken gewinnt der Schläger
    uv = link_track(fuse_candidates(net, moving), 30.0, near=near)
    assert np.linalg.norm(uv[4:18] - ball[4:18], axis=1).max() < 1


def test_shoe_does_not_become_the_ball():
    k = np.arange(30)
    ball = np.c_[300.0 + 12 * k, 200.0 + 0.7 * (k - 6.0) ** 2]
    shoe = np.c_[1100.0 - 20 * k, 770.0 + 0.3 * (k - 20.0) ** 2]
    net = [[tuple(ball[j])] if j < 12 else [] for j in k]
    moving = [[tuple(shoe[j])] if 15 <= j < 18 else [] for j in k]
    near = [[tuple(shoe[j])] if j >= 18 else [] for j in k]
    uv = link_track(fuse_candidates(net, moving), 30.0, near=near)
    assert not np.isnan(uv[:12]).any() and np.isnan(uv[13:]).all()


def test_slow_blobs_do_not_spoil_a_good_track():
    v = [244.0, None, 246, 248, 250, 254, 257, 262, 266, 272, 279, 289]  # Ball kommt hinter dem Spieler hervor
    net = [[(666.0, y)] if j >= 3 else [] for j, y in enumerate(v)]
    near = [[(666.0, y)] if j in (0, 2) else [] for j, y in enumerate(v)]
    uv = link_track(fuse_candidates(net), 30.0, near=near)
    np.testing.assert_allclose(uv[3:, 1], v[3:])


def test_ball_that_keeps_falling_did_not_bounce():
    from ballistic.shots import _keeps_falling

    t = np.arange(20) / 30
    falling = np.c_[500.0 - 90 * t, 100.0 + 900 * t]
    assert _keeps_falling(t, falling, 0.35)
    assert not _keeps_falling(t, falling, t[-1])  # danach nichts mehr zu sehen
    bounce = falling.copy()
    bounce[11:, 1] = bounce[10, 1] - 600 * (t[11:] - t[10])
    assert not _keeps_falling(t, bounce, 0.35)


def _bounce_track(cam, pos, v_in, v_out, fps=30.0, noise=0.5, seed=0, late=0.01):
    """Bildspur von 0,3 s vor bis 0,3 s nach einem Aufsprung bei t = 1 s."""
    t = np.arange(int(2 * fps)) / fps + late
    d = t - 1.0
    v = np.where(d[:, None] < 0, v_in, v_out)
    p = np.c_[pos[0] + v[:, 0] * d, pos[1] + v[:, 1] * d, BALL_RADIUS + v[:, 2] * d - 4.905 * d * d]
    uv = cam.project(p) + np.random.default_rng(seed).normal(0, noise, (len(t), 2)) * cam.height / 720
    uv[np.abs(d) > 0.3] = np.nan
    return t, uv


@pytest.mark.parametrize("fps", [30.0, 60.0, 120.0])
def test_ball_tapped_before_the_serve_is_not_a_bounce(fps):
    """Der Aufschläger tippt den Ball an der Grundlinie auf; die Suche hielt das für einen knappen Ball des Gegners."""
    pos = np.array([-1.6, -HALF_LENGTH + 0.2, BALL_RADIUS])
    for seed in range(5):
        t, uv = _bounce_track(CAM, pos, (0.3, 0.2, -4.6), (0.2, -0.2, 3.4), fps, seed=seed)
        assert _dropped_by_hand(CAM, t, uv, 1.0, pos)
        for v_in, v_out in (((1.0, -15.0, -6.5), (0.8, -10.0, 4.5)), ((0.5, -8.0, -9.0), (0.4, -5.0, 5.5)), ((-4.0, -13.0, -6.0), (-3.0, -9.0, 4.0))):
            t, uv = _bounce_track(CAM, pos, v_in, v_out, fps, seed=seed)
            assert not _dropped_by_hand(CAM, t, uv, 1.0, pos)


def test_tapped_ball_needs_a_clear_view_and_the_baseline():
    pos = np.array([-1.6, -HALF_LENGTH + 0.2, BALL_RADIUS])
    t, uv = _bounce_track(CAM, pos, (0.0, 0.0, -4.5), (0.0, 0.0, 3.5))
    assert _dropped_by_hand(CAM, t, uv, 1.0, pos)
    hidden = uv.copy()
    hidden[(t > 0.88) & (t < 1.0)] = np.nan  # kurz davor nichts zu sehen: im Zweifel bleibt es ein Aufsprung
    assert not _dropped_by_hand(CAM, t, hidden, 1.0, pos)
    for y in (-6.0, HALF_LENGTH - 0.2):  # mitten im Feld, hinten
        p = np.array([-1.6, y, BALL_RADIUS])
        assert not _dropped_by_hand(CAM, *_bounce_track(CAM, p, (0.0, 0.0, -4.5), (0.0, 0.0, 3.5)), 1.0, p)


@pytest.mark.parametrize("hide", [0.0, 0.1])
def test_far_bounce_from_image_kink(hide):
    """Hinten entspricht ein Bild Verspätung Metern; der Knick im Bild trifft es auch durch eine Lücke."""
    rally = make_rally([0.5, -11.9, 1.2], [((1.5, 8.0), 95, 0.1), ((-2.0, -9.0), 90, 0.1)], fps=30.0)
    s = rally.shots[0]
    uv = observe(CAM, rally, noise_px=0.5, seed=2)
    uv[np.abs(rally.t - s.bounce_time) < hide] = np.nan
    t, pos, err = image_bounce(CAM, rally.t, uv, 0.2, s.bounce_time + 0.6, 1)
    assert t == pytest.approx(s.bounce_time, abs=0.02)
    assert abs(pos[1] - s.bounce_pos[1]) < (0.8 if hide == 0 else 1.5) and abs(pos[0] - s.bounce_pos[0]) < 0.2
    assert (err > 5) == (hide > 0)


def test_ball_dropping_into_net_is_no_bounce():
    t = np.arange(40) / 60
    v = np.where(t < 0.33, 500 + 300 * (t - 0.33), 500 - 20 * (t - 0.33))  # bleibt im Netz hängen
    assert image_bounce(CAM, t, np.c_[960 + 40 * t, v], 0.0, 0.66, 1) is None


def test_speed_of_near_shot_without_visible_bounce():
    """Aufsprung hinten verdeckt: Das Tempo kommt aus der Bahn ab dem Spieler und darf nicht systematisch zu klein sein.
    Der erste Schlag gilt immer als Aufschlag, deshalb wird der zweite geprüft."""
    ratio = []
    for seed, (y, kmh) in enumerate([(7.0, 80), (8.5, 95), (8.0, 110), (5.0, 70)]):
        rally = make_rally([0.5, 11.9, 2.7], [((-1.5, -5.0), 150, 0.05), ((1.5, y), kmh, 0.1), ((-2.0, -9.0), 90, 0.1)], fps=30.0)
        s = rally.shots[1]
        uv = observe(CAM, rally, noise_px=0.5, seed=seed)
        uv[np.abs(rally.t - s.bounce_time) < 0.12] = np.nan
        feet = {Side.NEAR: s.hit_pos[1] - 0.6, Side.FAR: 12.5}
        hits = analyze_segments(CAM, uv, 30.0, [(0, len(uv))], player_y=lambda t, side: feet[side]).hits
        ratio.append(next(h for h in hits if abs(h.t - s.hit_time) < 0.1).speed_kmh / s.launch_speed_kmh)
    assert np.mean(ratio) == pytest.approx(1, abs=0.04) and max(np.abs(np.array(ratio) - 1)) < 0.08


@pytest.mark.parametrize("kmh", [170, 190, 210])
def test_fast_serve_at_30_fps_is_kept_when_one_frame_is_missing(kmh):
    """Er fliegt von der Kamera weg und wird im Bild schnell langsamer; vor dem hinteren Spieler fehlt er in einem Bild."""
    cam = Camera.look_at((0.4, -20.6, 2.4), (0, 0, 0.5), 63, 1920, 1080)
    v = np.array([-4.5, 16.0, -2.7])
    uv = cam.project(propagate([0.6, -11.5, 2.85], v * kmh / 3.6 / np.linalg.norm(v), np.arange(1, 8) / 30 - 0.003)[0])
    seen = [i != 4 for i in range(7)]
    net = [[tuple(p)] if s else [] for p, s in zip(uv, seen)]
    got = link_track(fuse_candidates(net + [[]] * 4), 30.0, min_gravity_px=gravity_px(cam))
    assert (~np.isnan(got[:7, 0])).tolist() == seen
    motion = link_track(fuse_candidates([[]] * 11, net + [[]] * 4), 30.0, min_gravity_px=gravity_px(cam))
    assert np.isnan(motion).all()  # was nur die Bewegungserkennung sah, muss weiter genau passen
