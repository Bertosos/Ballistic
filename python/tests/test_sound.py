from types import SimpleNamespace

import numpy as np
import pytest

from ballistic.camera import Camera
from ballistic.court import HALF_LENGTH, Side
from ballistic.shots import _hear_serves, analyze_segments
from ballistic.sound import SPEED, Sound, contact, find_offset
from ballistic.synthetic import make_rally, observe

LOW = Camera.look_at([0, -HALF_LENGTH - 6.3, 1.3], [0, 2.0, 0.6], hfov_deg=74)
FAR, NEAR = 30.0, 6.8  # m bis zur Kamera


def _audio(claps, length, rate=16000, seed=0):
    """Rauschen mit Knallen (Zeit, Lautstärke): steiler Anstieg, 5 ms Abklingen, um 3 kHz."""
    rng = np.random.default_rng(seed)
    x = rng.normal(0, 0.003, int(length * rate))
    n = int(0.03 * rate)
    s = np.arange(n) / rate
    for t, loud in claps:
        k = int(round(t * rate))
        x[k : k + n] += (loud * np.exp(-s / 0.005) * np.sin(2 * np.pi * 3000 * s))[: max(0, len(x) - k)]
    return Sound.listen(x, rate)


@pytest.mark.parametrize("rate", [16000, 44100, 48000])
def test_claps_are_found_to_a_few_milliseconds(rate):
    s = _audio([(1.0, 0.2), (1.5, 0.05), (1.52, 0.03)], 3.0, rate)
    found = s.claps(0.5, 2.5)
    assert [round(t, 2) for t, _ in found] == [1.0, 1.5]  # der stärkste zuerst; 20 ms danach zählt nicht einzeln
    assert all(abs(t - q) < 0.005 for (t, _), q in zip(found, (1.0, 1.5)))
    assert s.claps(1.7, 2.5) == [] and s.claps(-1.0, 0.5) == [] and s.claps(5.0, 6.0) == []  # still, vor dem Anfang, nach dem Ende


def test_time_follows_the_frames():
    """Fehlt im Video ein Bild, springt die Zeit der Ballspur (Bildnummer durch Bildrate) gegen die echte."""
    times = np.arange(90) / 30 + 0.4  # erstes Bild 0,4 s nach Beginn des Tons
    times[60:] += 1 / 30
    t = _audio([(1.0, 0.2), (3.0, 0.2)], 4.0).on_frames(times, 30.0).t
    assert abs(t[0] - 0.6) < 0.005 and abs(t[1] - (2.6 - 1 / 30)) < 0.005


def _serves(offset, n=8, late=(), seed=1):
    """Aufschläge abwechselnd von hinten und vorn: Treffer im Bild (auf 10 ms genau, `late` zu spät gesehen) und Ton dazu."""
    rng = np.random.default_rng(seed)
    true = [(3.0 + 5 * k + rng.uniform(0, 1), FAR if k % 2 else NEAR) for k in range(n)]
    seen = [(t + rng.normal(0, 0.01) + (0.13 if k in late else 0.0), d) for k, (t, d) in enumerate(true)]
    claps = [(t + d / SPEED + offset, 0.2) for t, d in true]
    claps += [(t + d / SPEED + offset + rng.uniform(0.5, 0.8), 0.15) for t, d in true]  # Aufsprung danach
    return true, seen, _audio(claps, 5.0 * n + 5)


@pytest.mark.parametrize("offset", [-0.05, 0.0, 0.11, 0.3])
def test_offset_and_contact_even_if_some_serves_are_seen_late(offset):
    true, seen, sound = _serves(offset, late=(1, 4, 5))
    o = find_offset(sound, seen)
    assert o is not None and abs(o.seconds - offset) < 0.012 and o.of == 8 and o.witnesses >= 5
    for (t, d), (q, _) in zip(true, seen):
        assert abs(contact(sound, o, q, d) - t) < 0.015


def test_no_offset_without_agreement():
    true, seen, sound = _serves(0.1)
    assert find_offset(sound, seen[:3]) is None  # zu wenige Zeugen
    assert find_offset(_audio([], 45.0), seen) is None  # stumm
    rng = np.random.default_rng(3)
    noise = _audio([(t + rng.uniform(-0.1, 0.4), 0.2) for t, _ in true], 45.0)
    assert find_offset(noise, seen) is None  # irgendwelche Geräusche


def test_contact_needs_a_clap_nearby():
    true, seen, sound = _serves(0.1)
    o = find_offset(sound, seen)
    assert contact(sound, o, true[0][0] + 1.5, NEAR) is None


def test_sound_repairs_the_speed_of_serves_seen_late():
    """Fehlen die ersten Bilder nach dem Treffen, liegt der Treffer im Bild zu spät und das Tempo ist zu hoch."""
    fps, tracks, truth, claps = 30.0, [], [], []
    for k, (x, target, speed) in enumerate([(-0.8, (2.0, -5.0), 125), (0.9, (-2.2, -5.4), 118), (-0.9, (0.8, -5.2), 130),
                                               (0.8, (-1.0, -5.6), 122), (-1.0, (2.4, -5.3), 115), (0.9, (-2.0, -5.0), 121)]):
        r = make_rally([x, HALF_LENGTH - 0.3, 2.75], [(target, speed, 0.05)], fps=fps)
        uv = observe(LOW, r, noise_px=0.5, seed=k, outliers=0, drop_rate=0.0)
        start = len(np.concatenate(tracks)) / fps if tracks else 0.0
        if k >= 4:
            uv[:5] = np.nan  # 0,17 s
        t = start + 4.0
        tracks += [np.full((int(4 * fps), 2), np.nan), uv, np.full((int(4 * fps), 2), np.nan)]
        truth.append((t, speed))
        claps.append((t + 0.11 + float(np.linalg.norm(r.pos[0] - LOW.center)) / SPEED, 0.2))
    uv = np.concatenate(tracks)
    segments, sound = [(int((t - 0.1) * fps), int((t + 3) * fps)) for t, _ in truth], _audio(claps, len(uv) / fps)

    def errors(**k):
        res = analyze_segments(LOW, uv, fps, segments, **k)
        serves = [e for e in res.hits if e.serve]
        assert len(serves) == len(truth) and all(e.side is Side.FAR for e in serves)
        return res, np.array([e.t - t for e, (t, _) in zip(serves, truth)]), np.array([e.speed_kmh - v for e, (_, v) in zip(serves, truth)])

    _, dt, dv = errors()
    res, dt_sound, dv_sound = errors(sound=sound)
    assert res.sound is not None and abs(res.sound.seconds - 0.11) < 0.02
    assert dt[4:].min() > 0.05 and np.abs(dt_sound).max() < 0.03
    assert np.abs(dv_sound[4:]).max() < 0.5 * np.abs(dv[4:]).min()


def test_a_shot_overtaken_by_the_serve_is_no_return():
    """Im echten Match stand ein falscher Schlag des Rückschlägers 50 ms vor dem Aufschlag im Bild; gehört wurde der 24 ms vor ihm."""
    pos = np.array([0.0, HALF_LENGTH, 2.7])
    d = float(np.linalg.norm(pos - LOW.center))
    serves = [SimpleNamespace(t=10.0 * k, side=Side.FAR, pos=pos) for k in range(1, 7)]
    early = [0.0, 0.0, 0.0, 0.0, 0.0, 0.074]  # so viel früher als im Bild knallt es
    sound = Sound([s.t - e + d / SPEED + 0.12 for s, e in zip(serves, early)], [20.0] * 6)
    shots = [(59.0, -1), (59.95, -1), (59.97, 1), (60.8, -1)]
    found = [SimpleNamespace(t=t, side=side) for t, side in shots]
    assert _hear_serves(LOW, np.arange(2100) / 30, np.full((2100, 2), np.nan), serves, sound, found) is not None
    assert abs(serves[5].t - 59.926) < 0.005
    assert [(h.t, h.side) for h in found] == [shots[0], *shots[2:]]
