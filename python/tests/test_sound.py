from types import SimpleNamespace

import numpy as np
import pytest

from ballistic.camera import Camera
from ballistic.court import HALF_LENGTH, Side
from ballistic.shots import _hear_serves, analyze_segments
from ballistic.sound import SPEED, Sound, audible, contact, find_offset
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
        assert abs(contact(sound, o, q, d)[0] - t) < 0.015


def test_no_offset_without_agreement():
    true, seen, sound = _serves(0.1)
    assert find_offset(sound, seen[:3]) is None  # zu wenige Zeugen
    assert find_offset(_audio([], 45.0), seen) is None  # stumm
    rng = np.random.default_rng(3)
    noise = _audio([(t + rng.uniform(-0.1, 0.4), 0.2) for t, _ in true], 45.0)
    assert find_offset(noise, seen) is None  # irgendwelche Geräusche


def test_no_offset_where_it_claps_all_the_time():
    """Sandplatz im Freien: 2,4 Knalle je Sekunde. Irgendein Versatz passt dann zufällig bei gut einem Drittel der Aufschläge."""
    for seed in range(5):
        rng = np.random.default_rng(seed)
        times = np.cumsum(rng.exponential(1 / 2.4, 2500))
        noise = Sound(times, rng.uniform(12, 22, len(times)))
        seen = [(5.0 + 12 * k, FAR if k % 2 else NEAR) for k in range(80)]
        assert find_offset(noise, seen) is None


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


def _heard(rises, shifts=None, fits=True, least=9.0, side=Side.FAR):
    """Sechs und mehr Aufschläge einer Seite im 10-s-Takt; rises: Lautstärke des Knalls [dB] (None: keiner), shifts: so viel früher als im Bild."""
    pos = np.array([0.0, HALF_LENGTH if side is Side.FAR else -HALF_LENGTH, 2.7])
    d = float(np.linalg.norm(pos - LOW.center))
    serves = [SimpleNamespace(t=10.0 * k, side=side, pos=pos, fits_from=lambda t: fits) for k in range(1, len(rises) + 1)]
    claps = [(s.t - e + d / SPEED + 0.12, r) for s, r, e in zip(serves, rises, shifts or [0.0] * len(rises)) if r is not None]
    return serves, Sound([t for t, _ in claps], [r for _, r in claps], least)


def _hear(serves, sound, found=()):
    found = list(found)
    choose = lambda accept: [s for s in serves if accept(s)]  # noqa: E731
    offset, kept, dropped = _hear_serves(LOW, np.arange(3600) / 30, np.full((3600, 2), np.nan), serves, sound, found, choose)
    assert offset is not None and dropped == len(serves) - len(kept)
    return [round(s.t / 10) for s in kept], found


def test_a_shot_overtaken_by_the_serve_is_no_return():
    """Im echten Match stand ein falscher Schlag des Rückschlägers 50 ms vor dem Aufschlag im Bild; gehört wurde der 24 ms vor ihm."""
    serves, sound = _heard([20.0] * 6, [0.0, 0.0, 0.0, 0.0, 0.0, 0.074])
    shots = [(59.0, -1), (59.95, -1), (59.97, 1), (60.8, -1)]
    _, found = _hear(serves, sound, [SimpleNamespace(t=t, side=side) for t, side in shots])
    assert abs(serves[5].t - 59.926) < 0.005
    assert [(h.t, h.side) for h in found] == [shots[0], *shots[2:]]


@pytest.mark.parametrize("side", list(Side))
def test_no_clap_no_serve(side):
    loud = [18.0, 21.0, 16.0, 19.0, 17.0, 20.0, 18.0]
    assert _hear(*_heard([*loud, None], side=side))[0] == [1, 2, 3, 4, 5, 6, 7]
    assert _hear(*_heard([*loud, 9.5], side=side))[0] == [1, 2, 3, 4, 5, 6, 7, 8]  # leise, aber da
    serves, sound = _heard([*loud, 9.5], [0.0] * 7 + [0.05], side=side)
    assert _hear(serves, sound)[0][-1] == 8 and serves[7].t == 80.0  # die Zeit eines so leisen Knalls zählt nicht


def test_an_early_clap_needs_a_flight_from_there():
    """Knallt es deutlich vor dem Bild, muss der Ball von dort aus geflogen sein. Sonst war es ein anderes Geräusch."""
    loud = [18.0, 21.0, 16.0, 19.0, 17.0, 20.0, 18.0, 13.0]
    serves, sound = _heard(loud, [0.0] * 7 + [0.15])
    assert _hear(serves, sound)[0][-1] == 8 and abs(serves[7].t - 79.85) < 0.005
    assert _hear(*_heard(loud, [0.0] * 7 + [0.15], fits=False))[0][-1] == 7
    assert _hear(*_heard(loud, [0.0] * 7 + [0.06], fits=False))[0][-1] == 8  # so viel ungenau ist das Bild


def test_the_track_may_start_long_after_the_contact():
    """Im ganzen Match setzte die Spur eines echten 2. Aufschlags 0,27 s nach dem Knall ein. Bei zwei Fehlalarmen knallte es genauso früh, doch von dort aus passte keine Bahn."""
    loud = [18.0, 21.0, 16.0, 19.0, 17.0, 20.0, 18.0, 15.0]
    serves, sound = _heard(loud, [0.0] * 7 + [0.27])
    assert _hear(serves, sound)[0][-1] == 8 and abs(serves[7].t - 79.73) < 0.005
    assert _hear(*_heard(loud, [0.0] * 7 + [0.27], fits=False))[0][-1] == 7
    assert _hear(*_heard(loud, [0.0] * 7 + [0.4]))[0][-1] == 7
    # Ein lauteres Geräusch so weit davor zählt nicht, wenn es auch beim Aufschlag knallt
    serves, sound = _heard(loud)
    k = np.argsort(t := np.r_[sound.t, sound.t[-1] - 0.3])
    _hear(serves, Sound(t[k], np.r_[sound.rise, 30.0][k]))
    assert abs(serves[7].t - 80.0) < 0.005


def test_missing_claps_say_nothing_if_serves_are_hard_to_hear():
    everyone = lambda *a, **k: len(_hear(*_heard(*a, **k))[0]) == len(a[0])  # noqa: E731
    assert everyone([13.0, 9.5, 17.0, 12.5, 16.0, 12.2, None])  # manche kaum lauter als die Schwelle
    assert audible([18.0, 21.0, 16.0, 19.0, 17.0, None, None]) and not audible([18.0, 21.0, 16.0, 19.0, 17.0, None, None, None])  # zu viele fehlen
    assert everyone([18.0, 21.0, 16.0, 19.0, 17.0, 20.0, 18.0, None], least=12.0)  # leisere wurden gar nicht aufgezeichnet
    # Vorn zu wenige gehört, um etwas zu sagen; hinten genug
    (far, a), (near, b) = _heard([18.0, 21.0, 16.0, 19.0, 17.0, None]), _heard([20.0, 21.0, 22.0, None], side=Side.NEAR)
    for s in near:
        s.t += 60.0
    both = Sound(np.r_[a.t, b.t + 60.0], np.r_[a.rise, b.rise])
    assert _hear([*far, *near], both)[0] == [1, 2, 3, 4, 5, 7, 8, 9, 10]


def test_serves_nobody_listened_to_do_not_count():
    """In v0.22.0 fielen am Handy viele Stellen als stumm aus; die übrigen passten, und doch hieß es, der Ton passe nicht zum Bild."""
    serves, sound = _heard([20.0] * 12)
    some = Sound(sound.t[::2], sound.rise[::2], heard=[(s.t - 0.7, s.t + 1.3) for s in serves[::2]])
    kept, _ = _hear(serves, some)
    assert kept == list(range(1, 13))
    assert _hear_offset(serves, some).of == 6
    assert _hear_offset(serves, Sound(some.t, some.rise)) is None  # sonst zählen die ohne Knall dagegen


def _hear_offset(serves, sound):
    return find_offset(sound, [(s.t, float(np.linalg.norm(s.pos - LOW.center))) for s in serves])
