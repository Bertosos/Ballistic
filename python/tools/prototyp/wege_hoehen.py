#!/usr/bin/env python3
"""Lassen sich Laufwege und Treffhöhen aus den Messdaten ablesen? Vorversuch, die App zeigt davon noch nichts.

    python tools/prototyp/wege_hoehen.py "Messdaten match.zip"

Laufweg: Fußpunkt des Spielerkastens (alle vier Bilder neu) auf dem Platz, geglättet, vom Aufschlag bis 1 s nach dem letzten Schlag. Wie gut das
ist, zeigen zwei Proben: der Unterschied zwischen geraden und ungeraden Kästen und ein Nachbau, der den geglätteten Weg mit demselben Rauschen
noch einmal misst. Treffhöhe: Sehstrahl zum Ball im Augenblick des Treffens, geschnitten mit der Tiefe des Spielers, beim Aufschlag mit der
Grundlinie. Der Wert, den die App für das Tempo nimmt, taugt dafür nicht: Beim Aufschlag ist er mit 2,7 m angenommen."""
from __future__ import annotations

import os
import sys

import numpy as np

_h = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [_h, os.path.join(_h, "..", "..")]

import messdaten  # noqa: E402
from pipeline import player_locator  # noqa: E402

from ballistic.camera_motion import stabilize  # noqa: E402
from ballistic.court import Side  # noqa: E402
from ballistic.players import plausible_box  # noqa: E402

BEFORE, AFTER = 0.3, 1.0  # s vor dem Aufschlag und nach dem letzten Schlag
SMOOTH_X, SMOOTH_Y = 0.25, 0.35  # s; in der Tiefe ist ein Bildpunkt viel mehr Meter
STEP = 0.1  # s
SERVE_Y = 11.75  # m; hier wird der Aufschlag getroffen
NEAR_HIT = 0.16  # s um das Treffen, aus denen der Ort des Balls kommt


class Ways:
    def __init__(self, m):
        self.m, self.cal = m, messdaten._calibration(m)
        boxes = [(i, *b) for i, f in enumerate(m.players) if i == 0 or f != m.players[i - 1] for b in f]
        a = np.array(boxes, float)
        frame, b = a[:, 0].astype(int), a[:, 1:]
        top, foot = m.lens.undistort(b[:, :2]), m.lens.undistort(b[:, :2] + b[:, 2:])
        if m.turn is not None:
            top, foot = (stabilize(q, np.asarray(m.turn)[frame], m.camera.focal_px, m.camera.width, m.camera.height) for q in (top, foot))
        p = self.cal.court.to_court(np.c_[(top[:, 0] + foot[:, 0]) / 2, foot[:, 1]])
        tall = foot[:, 1] - m.camera.project(np.c_[p, np.full(len(p), 1.8)])[:, 1]
        ok = [abs(x) <= 9 and 1 < abs(y) < 19 and plausible_box(b[i, 2], b[i, 3], tall[i]) for i, (x, y) in enumerate(p)]
        self.frame, self.p, self.size = frame[ok], p[ok], b[ok][:, 3]

    def track(self, side: Side, t0: float, t1: float) -> np.ndarray:
        """Zeit, x, y: je Bild der Kasten, der an die bisherige Bahn anschließt; zu Beginn der größte."""
        fps, s = self.m.fps, 1 if side is Side.FAR else -1
        k = np.nonzero((self.frame >= t0 * fps) & (self.frame <= t1 * fps) & (self.p[:, 1] * s > 0))[0]
        out = []
        for f in np.unique(self.frame[k]):
            c = k[self.frame[k] == f]
            if not out:
                j = c[np.argmax(self.size[c])]
            else:
                d = np.hypot(self.p[c, 0] - out[-1][1], (self.p[c, 1] - out[-1][2]) * 0.5)
                j = c[np.argmin(d)]
                if d.min() > 1.0 + 8 * (f / fps - out[-1][0]):
                    continue
            out.append((f / fps, *self.p[j]))
        return np.array(out).reshape(-1, 3)


def smooth(t: np.ndarray, x: np.ndarray, sigma: float, at: np.ndarray) -> np.ndarray:
    """Örtlich gerade angepasst, damit am Rand nichts verzogen wird; davor fällt jeder einzelne Ausreißer weg."""
    x = np.array([np.median(x[max(0, i - 1) : i + 2]) for i in range(len(x))])
    d = t[None] - at[:, None]
    w = np.exp(-0.5 * (d / sigma) ** 2)
    s0, s1, s2, y0, y1 = w.sum(1), (w * d).sum(1), (w * d * d).sum(1), (w * x).sum(1), (w * d * x).sum(1)
    q = s0 * s2 - s1 * s1
    return np.where(q > 1e-9 * s0 * s0, (s2 * y0 - s1 * y1) / np.maximum(q, 1e-12), y0 / s0)


def path(track: np.ndarray):
    at = np.arange(track[0, 0], track[-1, 0], STEP) if len(track) > 3 else np.zeros(0)
    return None if len(at) < 3 else (at, smooth(track[:, 0], track[:, 1], SMOOTH_X, at), smooth(track[:, 0], track[:, 2], SMOOTH_Y, at))


def metres(track: np.ndarray) -> float:
    q = path(track)
    return float("nan") if q is None else float(np.hypot(np.diff(q[1]), np.diff(q[2])).sum())


def rebuilt(w: Ways, track: np.ndarray, rng) -> float:
    q, cam = path(track), w.m.camera
    if q is None:
        return float("nan")
    floor = np.zeros(len(track))
    true = cam.project(np.c_[np.interp(track[:, 0], q[0], q[1]), np.interp(track[:, 0], q[0], q[2]), floor])
    noise = cam.project(np.c_[track[:, 1:], floor]) - true
    return metres(np.c_[track[:, 0], w.cal.court.to_court(true + noise[rng.permutation(len(noise))])])


def ways(m, res) -> None:
    w, rng, hits = Ways(m), np.random.default_rng(1), [e.t for e in res.hits]
    rows = {Side.NEAR: [], Side.FAR: []}
    for i, p in enumerate(res.points):
        until, last = res.points[i + 1].t - 3 if i + 1 < len(res.points) else float("inf"), p.t
        for t in hits:
            if p.t <= t < until and t - last < 3:
                last = t
        for side, r in rows.items():
            q = w.track(side, p.t - BEFORE, last + AFTER)
            if len(q) * 4 / m.fps > 0.7 * (last + AFTER - p.t + BEFORE):  # sonst war der Spieler zu oft nicht zu sehen
                a, b = metres(q[::2]), metres(q[1::2])
                r.append((metres(q), abs(a - b) / max(1.0, (a + b) / 2), rebuilt(w, q, rng)))
    for side, r in rows.items():
        r = np.array(r).reshape(-1, 3)
        r = r[~np.isnan(r).any(1)]
        print(f"Laufweg {'vorn  ' if side is Side.NEAR else 'hinten'}: {len(r)} von {len(res.points)} Punkten gut zu sehen" + ("" if len(r) < 3 else
              f", je Punkt im Mittel {r[:, 0].mean():.1f} m (Median {np.median(r[:, 0]):.1f}, höchstens {r[:, 0].max():.0f}); gerade/ungerade {100 * np.median(r[:, 1]):.0f} % auseinander, "
              f"Nachbau {100 * (r[:, 2].sum() / r[:, 0].sum() - 1):+.0f} % ± {100 * np.std((r[:, 2] - r[:, 0]) / np.maximum(2, r[:, 0])):.0f} %"))


def heights(m, flat: np.ndarray, res) -> None:
    cam, fps = m.camera, m.fps
    depth = player_locator(m.players, messdaten._calibration(m), m.lens, fps, turn=m.turn)
    inferred = [s.t for s in res.serves if s.inferred]
    rows: dict = {}

    def seen(t: float) -> list[np.ndarray]:
        """Ort des Balls im Augenblick des Treffens, verlängert von davor und von danach."""
        k = np.arange(max(0, int((t - NEAR_HIT) * fps)), min(len(flat), int((t + NEAR_HIT) * fps) + 2))
        k, out = k[~np.isnan(flat[k, 0])], []
        for q in (k[k / fps <= t + 0.25 / fps], k[k / fps >= t - 0.25 / fps]):
            if len(q) >= 3 and np.abs(q / fps - t).min() < 2.6 / fps:
                c = np.polynomial.polynomial.polyfit(q / fps - t, flat[q], 1 if len(q) < 5 else 2)
                if np.abs(np.polynomial.polynomial.polyval(q / fps - t, c).T - flat[q]).max() < cam.height / 60:
                    out.append(c[0])
        return out

    for e in res.hits:
        if any(abs(e.t - t) < 0.05 for t in inferred):
            continue
        s = 1 if e.side is Side.FAR else -1
        r = rows.setdefault(("Aufschlag" if e.serve else "Schlag   ", e.side), [0, []])
        r[0] += 1
        y = None if e.serve else depth(e.t, e.side)
        y = s * SERVE_Y if e.serve else None if y is None else y - s * 0.5
        if y is None:
            continue
        z = []
        for p in seen(e.t):
            d = cam.R.T @ np.linalg.solve(cam.K, [p[0], p[1], 1.0])
            z.append(cam.center[2] + (y - cam.center[1]) / d[1] * d[2])
        if z and max(z) - min(z) < 0.4 and (1.8 if e.serve else 0.0) < np.mean(z) < (3.6 if e.serve else 3.2):
            r[1].append(float(np.mean(z)))
    for (what, side), (n, z) in sorted(rows.items(), key=lambda q: (q[0][0], q[0][1].name)):
        print(f"Treffhöhe {what} {'vorn  ' if side is Side.NEAR else 'hinten'}: {len(z)} von {n} messbar" + ("" if len(z) < 3 else f", im Mittel {np.mean(z):.2f} m, Streuung {np.std(z):.2f} m"))


def main() -> None:
    m = messdaten.read(sys.argv[1])
    print(f"Kamera {m.camera.center[2]:.1f} m hoch, {m.fps:.0f} Bilder/s")
    _, flat, res = messdaten.analyze(m, m.sound)
    ways(m, res)
    heights(m, flat, res)


if __name__ == "__main__":
    main()
