import numpy as np
import pytest

from ballistic.arcs import find_hits, fit_arc, level_rays
from ballistic.camera import Camera
from ballistic.court import HALF_LENGTH, Side
from ballistic.shots import analyze_segments
from ballistic.synthetic import make_rally, observe
from ballistic.trajectory import clean_track

LOW = Camera.look_at([0.3, -HALF_LENGTH - 6.3, 1.8], [0, 1.0, 0], hfov_deg=74)
SHOTS = [((1.5, 5.0), 140, 0.15), ((-2.0, -9.0), 90, 0.2), ((3.0, 8.5), 105, 0.1), ((-1.0, -8.0), 85, -0.1), ((0.5, 9.0), 100, 0.2)]


def _rally(fps, seed, hide=0.0):
    r = make_rally([0.5, -11.9, 2.7], SHOTS, fps=fps)
    uv = observe(LOW, r, noise_px=0.7, seed=seed)
    for s in r.shots:  # Ball rund um den Aufsprung hinten nicht zu sehen
        if s.bounce_pos[1] > 0:
            uv[np.abs(r.t - s.bounce_time) < hide] = np.nan
    return r, uv


@pytest.mark.parametrize("fps,seed", [(30.0, 0), (30.0, 1), (60.0, 2)])
def test_every_shot_is_found_even_without_far_bounces(fps, seed):
    r, uv = _rally(fps, seed, hide=0.12)
    hits = find_hits(LOW, r.t, clean_track(r.t, uv))
    assert [h.side for h in hits] == [-1 if s.hit_pos[1] < 0 else 1 for s in r.shots]
    assert max(abs(h.t - s.hit_time) for h, s in zip(hits, r.shots)) < 0.3


def test_speed_without_visible_bounce_is_close():
    r, uv = _rally(30.0, 3, hide=0.12)
    near = [s for s in r.shots if s.hit_pos[1] < 0]
    res = analyze_segments(LOW, uv, 30.0, [(0, len(uv))])
    got = [h for h in res.hits if h.side is Side.NEAR]
    assert len(got) == len(near)
    err = []
    for h, s in zip(got, near):
        if h.metrics is not None:
            mean = np.linalg.norm(s.bounce_pos - s.hit_pos) / (s.bounce_time - s.hit_time) * 3.6
            err.append(abs(h.metrics.mean_kmh / mean - 1))
    assert len(err) >= 2 and np.median(err) < 0.15


def test_direction_of_a_short_piece():
    r, uv = _rally(60.0, 4)
    U, W = level_rays(LOW, uv)
    for s in r.shots:
        k = (r.t > s.hit_time + 0.05) & (r.t < s.hit_time + 0.4) & ~np.isnan(U)
        cost = {d: fit_arc(r.t[k], U[k], W[k], LOW.focal_px, 1.0, LOW.center, d).cost for d in (1, -1)}
        away = 1 if s.hit_pos[1] < 0 else -1
        assert cost[away] < cost[-away] - 3


def test_ball_toss_is_not_a_shot():
    t = np.arange(0, 1.2, 1 / 30)
    pos = np.c_[np.full_like(t, 0.4), np.full_like(t, -12.0), 1.0 + 5.5 * t - 4.905 * t * t]
    assert find_hits(LOW, t, LOW.project(pos)) == []


def test_single_misplaced_point_is_dropped_but_kinks_stay():
    t = np.arange(16) / 30
    k = np.arange(16.0)
    serve = np.c_[594 + 1.2 * k + 0.12 * k**2, 245 + 1.5 * k + 0.42 * k**2]  # Aufschlag fliegt vor dem Kopf vorbei
    seen = serve + np.random.default_rng(1).normal(0, 0.2, serve.shape)
    seen[6] += (-3.0, 3.8)
    lost = np.isnan(clean_track(t, seen)[:, 0])
    assert lost[6] and lost.sum() == 1
    for x0 in np.linspace(7.5, 8.5, 11):  # Aufsprung zwischen zwei Bildern: kein Punkt darf fehlen
        bounce = np.c_[600 + 5 * k, 360 + np.where(k < x0, 12.0, -8.0) * (k - x0)]
        assert not np.isnan(clean_track(t, bounce + np.random.default_rng(2).normal(0, 0.2, bounce.shape))).any()
