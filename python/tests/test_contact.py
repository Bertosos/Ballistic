"""Abschlaghöhe aus künstlichen Aufschlägen, deren Höhe bekannt ist."""
import numpy as np
import pytest

from ballistic.camera import Camera
from ballistic.contact import serve_height
from ballistic.court import HALF_LENGTH, Side
from ballistic.synthetic import tossed_serve


def camera(height: float) -> Camera:
    return Camera.look_at([0.2, -HALF_LENGTH - 6.5, height], [0, 1.0, 0], hfov_deg=73)


@pytest.mark.parametrize("height,fps", [(1.4, 30.0), (3.2, 30.0), (3.2, 120.0)])
@pytest.mark.parametrize("side", list(Side))
def test_height_of_known_serves(height, fps, side):
    cam, y = camera(height), 1 if side is Side.FAR else -1
    off = []
    for seed, z in enumerate((2.3, 2.5, 2.7, 2.9, 3.1)):
        _, uv, t = tossed_serve(cam, fps, [0.8 - 0.4 * seed, y * 11.75, z], (2.0, -y * 5.5), 160, seed)
        off.append(serve_height(uv, fps, cam, t, side) - z)
    assert np.abs(off).max() < 0.1 and abs(np.mean(off)) < 0.05


@pytest.mark.parametrize("side,most", [(Side.FAR, 0.05), (Side.NEAR, 0.12)])
def test_standing_elsewhere_changes_little(side, most):
    """Niemand weiß, wie weit vor der Grundlinie getroffen wurde: Hinten ist das fast egal, vorn macht ein halber Meter bis zu 12 cm aus."""
    cam, y = camera(1.4), 1 if side is Side.FAR else -1
    for d in (-0.45, 0.45):
        _, uv, t = tossed_serve(cam, 60.0, [0.5, y * (11.75 + d), 2.7], (2.0, -y * 5.5), 160)
        assert abs(serve_height(uv, 60.0, cam, t, side) - 2.7) < most


def test_nothing_without_the_ball_at_contact():
    cam = camera(3.2)
    _, uv, t = tossed_serve(cam, 60.0, [0.5, 11.75, 2.7], (2.0, -5.5), 160)
    x = np.arange(len(uv)) / 60.0 - t
    hidden = uv.copy()
    hidden[np.abs(x) < 0.08] = np.nan
    assert serve_height(hidden, 60.0, cam, t, Side.FAR) is None
    only_after = uv.copy()
    only_after[x < -1e-6] = np.nan
    assert abs(serve_height(only_after, 60.0, cam, t, Side.FAR) - 2.7) < 0.15
    assert serve_height(np.full_like(uv, np.nan), 60.0, cam, t, Side.FAR) is None
    # Ein Ball, der dort viel zu tief ist, wurde nicht aufgeschlagen
    assert serve_height(uv + [0, 80], 60.0, cam, t, Side.FAR) is None
