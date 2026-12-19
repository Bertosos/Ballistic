import numpy as np
import pytest

from ballistic.camera import Camera
from ballistic.physics import propagate, solve_shot, solve_shot_no_drag, time_to_ground
from ballistic.synthetic import make_rally, observe, shot_for_speed
from ballistic.trajectory import EventKind, Flight, analyze_track, net_height_at, shot_metrics


def test_serve_loses_speed_and_parabola_underestimates():
    p0 = np.array([0.3, -11.9, 2.75])
    v0, T = shot_for_speed(p0, (-0.5, 5.8), 180.0)
    assert abs(np.linalg.norm(v0) * 3.6 - 180) < 0.5
    _, V = propagate(p0, v0, [T])
    ratio = np.linalg.norm(V[0]) * 3.6 / 180
    assert 0.6 < ratio < 0.8  # ~30 % Verlust bis zum Aufsprung
    est = solve_shot(p0, (-0.5, 5.8), T)
    assert abs(est.launch_speed_kmh - 180) < 1.0
    assert solve_shot_no_drag(p0, (-0.5, 5.8), T) < 160  # naive Parabel: deutlich zu wenig


def test_topspin_dips():
    p0 = [0.0, -12.0, 1.0]
    v0 = [0.0, 25.0, 4.0]
    flat = time_to_ground(p0, v0, 0.0)
    top = time_to_ground(p0, v0, 0.25)
    assert top < flat


@pytest.fixture(scope="module")
def rally_result():
    cam = Camera.look_at([0, -19.0, 3.5], [0, 2.0, 0], hfov_deg=70)
    rally = make_rally(
        [0.4, -11.9, 2.7],
        [((-1.0, 5.5), 170, 0.0), ((1.5, -9.0), 110, 0.2), ((-3.0, 9.5), 120, 0.25), ((0.5, -8.0), 80, -0.15)],
        fps=60,
    )
    uv = observe(cam, rally, noise_px=1.0, seed=1)
    return rally, analyze_track(cam, rally.t, uv)


def test_rally_bounces(rally_result):
    rally, res = rally_result
    bounces = res.bounces
    assert len(bounces) == len(rally.shots)
    for b, s in zip(bounces, rally.shots):
        assert abs(b.t - s.bounce_time) < 0.02
        assert np.linalg.norm(b.pos[:2] - s.bounce_pos[:2]) < 0.20


def test_rally_hits_speed_and_spin(rally_result):
    rally, res = rally_result
    hits = res.hits
    assert len(hits) == len(rally.shots)
    for h, s in zip(hits, rally.shots):
        assert abs(h.speed_kmh - s.launch_speed_kmh) / s.launch_speed_kmh < 0.08
        if s.spin_cl > 0.1:
            assert h.spin_cl > 0.08
        if s.spin_cl < -0.1:
            assert h.spin_cl < -0.08
    assert all(e.kind in (EventKind.HIT, EventKind.BOUNCE) for e in res.events)


def test_shot_metrics_exact_flight():
    # Grundschlag: Treffpunkt 1 m hoch, 0,5 m hinter der Grundlinie
    p0 = np.array([0.0, -12.4, 1.0])
    v0, T = shot_for_speed(p0, (1.0, 8.0), 120.0, spin_cl=0.2)
    f = Flight(0.0, p0, v0, 0.2, 0.0, T)
    m = shot_metrics(f, 0.0, T)
    P, V = propagate(p0, v0, np.linspace(0, T, 400), 0.2)
    assert abs(m.launch_kmh - 120) < 0.5
    assert abs(m.landing_kmh - np.linalg.norm(V[-1]) * 3.6) < 0.5
    assert m.landing_kmh < m.mean_kmh < m.launch_kmh
    assert abs(m.hit_height_m - 1.0) < 1e-6 and abs(m.behind_baseline_m - 0.515) < 1e-3
    assert abs(m.distance_m - np.hypot(1.0, 20.4)) < 0.05
    i = int(np.argmin(np.abs(P[:, 1])))
    assert m.net_clearance_m is not None and abs(m.net_clearance_m - (P[i, 2] - net_height_at(P[i, 0]))) < 0.03
    assert m.spin_label == "Topspin" and m.apex_height_m >= 1.0


def test_rally_hits_carry_metrics(rally_result):
    rally, res = rally_result
    for h, s in zip(res.hits, rally.shots):
        m = h.metrics
        assert m is not None
        assert abs(m.launch_kmh - s.launch_speed_kmh) / s.launch_speed_kmh < 0.08
        assert m.landing_kmh < m.launch_kmh
        assert abs(m.flight_time_s - (s.bounce_time - s.hit_time)) < 0.05
        assert m.net_clearance_m is not None and m.net_clearance_m > 0  # alle Bälle gingen übers Netz


CAM2 = Camera.look_at([0, -18.9, 3.5], [0, 2.0, 0], hfov_deg=70)


def _interpret(spec, x0, half, seed):
    from ballistic.court import CourtHalf, Side
    from ballistic.rally import interpret_rally

    rally = make_rally([x0, -11.9, 2.7], spec, fps=60)
    res = analyze_track(CAM2, rally.t, observe(CAM2, rally, noise_px=1.0, seed=seed))
    return interpret_rally(res.events, Side.NEAR, CourtHalf(half), {Side.NEAR: 0, Side.FAR: 1})


def test_ace_with_outliers_next_to_bounce():
    from ballistic.rally import RallyOutcome
    from ballistic.scoring import PointEnd

    rr = _interpret([((-3.6, 5.6), 190, 0.0)], 0.5, "deuce", seed=3)  # 2 Ausreißer am Aufsprung
    assert rr.outcome is RallyOutcome.POINT and rr.end is PointEnd.ACE
    assert abs(rr.shots[0].speed_kmh - 190) < 8


def test_long_serve_is_fault():
    from ballistic.rally import RallyOutcome

    rr = _interpret([((1.2, 6.6), 185, 0.0)], -0.5, "ad", seed=1)
    assert rr.outcome is RallyOutcome.FAULT
    assert rr.shots[0].result == "out"


def test_ball_wide_loses_point():
    from ballistic.court import Side
    from ballistic.rally import RallyOutcome

    rr = _interpret([((1.5, 5.0), 140, 0.15), ((-2.0, -10.0), 100, 0.2), ((4.4, 10.5), 125, 0.2)], -0.5, "ad", seed=2)
    assert rr.outcome is RallyOutcome.POINT and rr.winner_side is Side.FAR
    assert [s.result for s in rr.shots] == ["in", "in", "out"]
