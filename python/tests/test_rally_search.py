"""Globale Ereignissuche (tools/prototyp/rally_search.py) an simulierten Ballwechseln mit bekannter Wahrheit."""
import os
import sys

import numpy as np
import pytest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'tools', 'prototyp'))
import rally_events  # noqa: E402
import sim_rallies  # noqa: E402
from ballistic.camera import Camera  # noqa: E402

FPS = 29.96


@pytest.mark.parametrize('cam_name', ['sand', 'hart'])
def test_finds_bounces_and_hits(cam_name):
    cam = Camera.look_at(**sim_rallies.CAMS[cam_name]); tp = {'bounce': 0, 'hit': 0}; nt = dict(tp); np_ = dict(tp); off = []
    for seed in range(100, 104):  # andere Startwerte als beim Abstimmen (0–15)
        uv, truth, ignore = sim_rallies.make_clip(cam, FPS, seed)
        s, T, Q = sim_rallies.clip_score(rally_events.analyze(cam, uv, FPS)[0], truth, ignore, FPS)
        for k in tp: tp[k] += s[k]['tp']; nt[k] += s[k]['truth']; np_[k] += s[k]['pred']
        off += [Q[j][0] - T[i][0] for i, j in s['matches'] if T[i][1] == Q[j][1] == 'bounce' and truth[i][2] == 'near']
    for k in tp:
        assert tp[k] >= 0.85 * nt[k], (k, tp, nt)      # Trefferquote
        assert tp[k] >= 0.85 * np_[k], (k, tp, np_)    # Präzision
    assert abs(np.median(off)) <= 1  # kein Zeitversatz vorn


def test_events_alternate_between_sides():
    cam = Camera.look_at(**sim_rallies.CAMS['sand']); uv, truth, _ = sim_rallies.make_clip(cam, FPS, 101)
    ev = rally_events.analyze(cam, uv, FPS)[0]
    assert len(ev) >= 4 and all(a['t'] <= b['t'] for a, b in zip(ev, ev[1:]))
    for a, b in zip(ev, ev[1:]):
        if a['kind'] == 'hit' and b['kind'] == 'bounce': assert a['side'] != b['side']


def test_no_ball_no_events():
    cam = Camera.look_at(**sim_rallies.CAMS['sand'])
    assert rally_events.analyze(cam, np.full((300, 2), np.nan), FPS)[0] == []
    uv = np.full((300, 2), np.nan); uv[50:250] = [900.0, 500.0]  # liegender Ball
    assert rally_events.analyze(cam, uv, FPS)[0] == []
