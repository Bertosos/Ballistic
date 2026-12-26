"""Kamerabewegung: Drehung aus dem Bildinhalt, scharfes Standbild, Ballspur zurückrechnen, versetzte Kamera erkennen."""
import numpy as np

from ballistic.autocalib import center_lines
from ballistic.camera import Camera
from ballistic.camera_motion import (
    DOUBT, MATCH, MotionReference, MotionTracker, StillCheck, _warp, jumps, line_mismatch, lines_fit, relative, rotate_points, rotated, shift_px, stabilize, still_image)
from ballistic.court import HALF_LENGTH
from ballistic.lens import Lens

W, H = 960, 540
CAM = Camera.look_at([0.3, -HALF_LENGTH - 7, 3.0], [0, 1, 0], hfov_deg=74, width=W, height=H)
F = CAM.focal_px
SLIP = np.array([0.03, -0.006, 0.025])  # Neigung, Schwenk, Rollen in rad


def texture(seed=0):
    """Zufälliges Muster aus groben und feinen Flecken, wie Wände, Zäune und Linien."""
    rng, img = np.random.default_rng(seed), np.zeros((H, W))
    for s, a in ((60, 40), (20, 25), (6, 10)):
        g = rng.normal(0, a, (H // s + 3, W // s + 3))
        y, x = np.arange(H) / s, np.arange(W) / s
        j, i = y.astype(int), x.astype(int)
        p, q = (x - i)[None], (y - j)[:, None]
        img += (g[j][:, i] * (1 - p) + g[j][:, i + 1] * p) * (1 - q) + (g[j + 1][:, i] * (1 - p) + g[j + 1][:, i + 1] * p) * q
    return np.clip(img + 110, 0, 255).astype(np.uint8)


BASE = texture()


def view(w, seed=None):
    img = _warp(BASE, -np.asarray(w, float), F)
    if seed is not None:  # Rauschen und ein Spieler, der jedes Mal woanders steht
        rng = np.random.default_rng(seed)
        img = np.clip(img + rng.normal(0, 3, img.shape), 0, 255).astype(np.uint8)
        x = int(rng.integers(100, 800))
        img[250:480, x : x + 90] = 30
    return img


def test_rotation_is_exact_for_every_distance():
    pts = np.array([[1.0, -9, 0.5], [-3, 4, 2.0], [2, 11, 0.03]])
    moved = rotate_points(CAM.project(pts), SLIP, F, W, H)
    assert np.allclose(moved, rotated(CAM, SLIP).project(pts), atol=1e-6)
    assert np.allclose(rotated(CAM, SLIP).center, CAM.center)
    assert np.allclose(rotate_points(moved, -SLIP, F, W, H), CAM.project(pts), atol=1e-6)


def test_locates_small_and_large_slips():
    ref = MotionReference(BASE, F)
    for w in (np.zeros(3), SLIP * 0.05, SLIP, -1.5 * SLIP):
        got, score = ref.locate(view(w, seed=1))
        assert score >= MATCH
        assert shift_px(relative(w, got), F, W, H) < 0.7
    assert ref.locate(texture(seed=9))[1] < MATCH  # anderes Bild


def test_still_image_ignores_the_slip():
    ws = [np.zeros(3)] * 5 + [SLIP * (1 - 0.01 * i) for i in range(16)]
    frames = [view(w, seed=i) for i, w in enumerate(ws)]
    img, shift = still_image(frames, frames, focal=F)
    assert (shift[:5] > 15).all() and (shift[5:] < 5).all()
    got, _ = MotionReference(BASE, F).locate(img)
    inner = np.s_[60:-60, 60:-60]
    sharp = np.abs(img.astype(float) - view(got))[inner].mean()
    smeared = np.abs(np.median(np.stack(frames), 0) - view(got))[inner].mean()
    assert sharp < 2.5 and sharp < 0.6 * smeared


def test_tracker_follows_a_jump_and_brings_the_ball_back():
    fps, n = 30.0, 120
    true = np.array([np.zeros(3) if i < 60 else SLIP for i in range(n)])
    tr = MotionTracker(MotionReference(BASE, F), fps)
    for i in range(0, n, tr.every):
        tr.feed(i, view(true[i], seed=i))
    ws = tr.per_frame(n)
    # Gemessen wird nur jedes dritte Bild: Der Ruck darf ein Bild danebenliegen
    near = np.abs(np.arange(n) - 60) < tr.every
    assert max(shift_px(relative(a, b), F, W, H) for a, b, k in zip(true, ws, near) if not k) < 0.8
    ball = np.c_[np.linspace(-2, 2, n), np.linspace(-10, 10, n), np.full(n, 1.5)]
    seen = np.array([rotated(CAM, w).project(p[None])[0] for w, p in zip(true, ball)])
    seen[7] = np.nan
    back = stabilize(seen, ws, F, W, H)
    ok = (np.arange(n) != 7) & ~near
    assert np.linalg.norm(back[ok] - CAM.project(ball)[ok], axis=1).max() < 0.8 and np.isnan(back[7]).all()
    (frame, px),  = jumps(ws, F, W, H, fps)
    assert abs(frame - 60) <= 6 and abs(px - shift_px(SLIP, F, W, H)) < 1


def test_steady_camera_changes_nothing():
    tr = MotionTracker(MotionReference(BASE, F), 30.0)
    for i in range(0, 60, tr.every):
        tr.feed(i, view(np.zeros(3), seed=i))
    assert tr.per_frame(60) is None


def test_still_check_sees_every_slip():
    ref = MotionReference(BASE, F)
    chk = StillCheck(ref)
    assert not chk.still(BASE)  # noch nichts gemerkt
    for start in (np.zeros(3), SLIP):
        chk.remember(view(start, seed=1), start)
        assert all(chk.still(np.clip(view(start, seed=s) + 8.0, 0, 255)) for s in range(2, 6))  # Rauschen, Spieler, Belichtung
        for px in (0.4, 1, 3, 10, 30, 80):
            for axis in np.eye(3):
                assert not chk.still(view(start + axis * px / F, seed=7)), (px, axis)


def test_steady_camera_is_rarely_measured_and_a_slow_tilt_still_followed():
    fps, n = 10.0, 150
    for px_per_s in (0.0, 0.1, 0.4):
        true = np.outer(np.arange(n) / fps, [px_per_s / F, 0, 0]) + SLIP
        tr = MotionTracker(MotionReference(BASE, F), fps)
        for i in range(n):
            tr.feed(i, view(true[i], seed=i))
        assert len(tr.measured) == n
        if not px_per_s:
            assert tr.full <= 25, tr.full
        assert max(shift_px(relative(a, b), F, W, H) for a, b in zip(true, tr.per_frame(n))) < 0.9, px_per_s


def test_somebody_walking_past_the_camera_does_not_move_it():
    fps, n = 10.0, 80
    tr = MotionTracker(MotionReference(BASE, F), fps)
    for i in range(n):
        img = view(np.zeros(3), seed=i)
        if 30 <= i < 50:
            x = 45 * (i - 30)
            img[60:, x : x + 300] = 200  # so nah, dass er ein Drittel des Bildes verdeckt
        tr.feed(i, img)
    assert tr.per_frame(n) is None and tr.full < 45


def test_moved_camera_shows_at_the_lines():
    lines = [(30 * i, 0.2 if i == 12 else 0.8 if i < 40 else 0.25) for i in range(60)]
    assert line_mismatch(lines, 1800, 30.0) == [(1185, 1799)]
    assert line_mismatch([(30 * i, 0.3 if i < 40 else 0.05) for i in range(60)], 1800, 30.0) == []


def test_court_lines_decide_when_the_light_has_changed():
    """In einem Video gingen nach drei Minuten Flutlichter an und die Kamera kippte. Vorher war das Bild dem Standbild so unähnlich,
    dass die Stellung als unbekannt galt, und die ersten drei Minuten blieben unausgewertet."""
    lens = Lens(0.0, 0.0, W, H)
    court = BASE.astype(float)
    for x in center_lines().values():
        a, b = np.reshape(x, (2, 2))
        p = a + np.linspace(0, 1, 3000)[:, None] * (b - a)
        p = p[p[:, 1] > CAM.center[1] + 1]
        q = np.round(CAM.project(np.c_[p, np.zeros(len(p))])).astype(int)
        q = q[(q[:, 0] >= 1) & (q[:, 0] < W - 1) & (q[:, 1] >= 1) & (q[:, 1] < H - 1)]
        for d in (-1, 0, 1):
            court[q[:, 1] + d, q[:, 0]] = 230
    ref = MotionReference(court, F)
    evening = np.clip(0.3 * court + 0.9 * (texture(seed=3).astype(float) - 110) + 60, 0, 255)  # neue Schatten und Lichter
    evening[court == 230] = 200
    dark = _warp(evening, -SLIP, F)
    w, score = ref.locate(dark)
    assert DOUBT <= score < MATCH, score
    fits = lines_fit(CAM, lens, 0.9)
    assert shift_px(relative(SLIP, w), F, W, H) < 2.5 and fits(dark, SLIP)
    assert not fits(dark, SLIP + [15 / F, 0, 0]) and not fits(texture(seed=9), np.zeros(3))
    for lines, ok in ((None, False), (fits, True)):
        tr = MotionTracker(ref, 10.0, lines=lines)
        for i in range(12):
            tr.feed(i, dark)
        assert (len(tr.measured) > 0) == ok
    tr = MotionTracker(ref, 10.0, lines=fits)
    tr.feed(0, texture(seed=9))
    assert not tr.measured  # ein anderer Platz
