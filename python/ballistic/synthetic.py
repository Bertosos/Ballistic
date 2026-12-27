"""Synthetische Ballwechsel mit bekannter Wahrheit — zum Testen der
Analysekette, bevor echte Videos vorliegen."""
from __future__ import annotations

from dataclasses import dataclass, field

import numpy as np

from .physics import propagate, simulate, solve_shot


@dataclass
class SynthShot:
    hit_time: float
    hit_pos: np.ndarray
    v0: np.ndarray
    spin_cl: float
    bounce_time: float
    bounce_pos: np.ndarray

    @property
    def launch_speed_kmh(self) -> float:
        return float(np.linalg.norm(self.v0) * 3.6)


@dataclass
class SynthRally:
    t: np.ndarray
    pos: np.ndarray  # (N,3) wahre Ballposition je Frame
    shots: list[SynthShot] = field(default_factory=list)


def shot_for_speed(hit_pos, target_xy, speed_kmh: float, spin_cl: float = 0.0) -> tuple[np.ndarray, float]:
    """Startgeschwindigkeit, mit der der Ball mit `speed_kmh` in target_xy landet."""
    lo, hi = 0.15, 3.0  # Flugzeit
    for _ in range(50):
        mid = 0.5 * (lo + hi)
        s = solve_shot(hit_pos, target_xy, mid, spin_cl).launch_speed_kmh
        if s > speed_kmh:
            lo = mid
        else:
            hi = mid
    T = 0.5 * (lo + hi)
    return solve_shot(hit_pos, target_xy, T, spin_cl).v0, T


def make_rally(
    first_hit_pos,
    shots: list[tuple[tuple[float, float], float, float]],
    fps: float = 60.0,
    receiver_depth: float = 12.5,
    tail_s: float = 0.4,
    t_start: float = 0.0,
) -> SynthRally:
    """shots: Liste von (Ziel-Aufsprung xy, Tempo km/h, Spin-Beiwert).

    Der nächste Spieler trifft den Ball, wenn er nach dem Aufsprung die Linie
    |y| = receiver_depth erreicht.
    """
    p = np.asarray(first_hit_pos, float)
    t_hit = t_start
    hi_t, hi_p, out = [], [], []
    for k, (target, speed, spin) in enumerate(shots):
        v0, T = shot_for_speed(p, target, speed, spin)
        last = k == len(shots) - 1
        traj = simulate(p, v0, duration=3.0, fps=1000, spin_cl=spin, t0=t_hit, max_bounces=2)
        bt = traj.bounce_times[0]
        out.append(SynthShot(t_hit, p.copy(), v0, spin, bt, traj.bounce_points[0]))
        side = -np.sign(p[1])  # Zielseite
        if last:
            end_idx = np.searchsorted(traj.t, bt + tail_s)
        else:
            after = np.where((traj.t > bt) & (side * traj.pos[:, 1] >= receiver_depth))[0]
            if len(after) == 0:
                raise ValueError(f"Schlag {k}: Ball erreicht den nächsten Spieler nicht")
            end_idx = after[0]
        hi_t.append(traj.t[: end_idx + 1])
        hi_p.append(traj.pos[: end_idx + 1])
        t_hit = float(traj.t[end_idx])
        p = traj.pos[end_idx].copy()
    t_all = np.concatenate(hi_t)
    p_all = np.concatenate(hi_p)
    t_frames = np.arange(t_start, t_all[-1], 1.0 / fps)
    pos = np.c_[[np.interp(t_frames, t_all, p_all[:, k]) for k in range(3)]].T
    return SynthRally(t_frames, pos, out)


def observe(cam, rally: SynthRally, noise_px: float = 1.0, drop_rate: float = 0.03, outliers: int = 2, seed: int = 0):
    """Projektion in die Kamera + Pixelrauschen + Aussetzer + Fehldetektionen."""
    rng = np.random.default_rng(seed)
    uv = cam.project(rally.pos) + rng.normal(0, noise_px, (len(rally.t), 2))
    vis = cam.is_visible(rally.pos)
    uv[~vis] = np.nan
    drop = rng.random(len(uv)) < drop_rate
    uv[drop] = np.nan
    for i in rng.choice(len(uv), size=outliers, replace=False):
        uv[i] = rng.uniform([0, 0], [cam.width, cam.height])
    return uv


def slice_serve(cam, speed: float, target: tuple[float, float], drift: float, toss_s: float, seed: int = 0, fps: float = 30, before: int = 40):
    """Aufschlag von hinten mit Drall zur Seite, dazu das Ende des Ballwurfs. drift: seitliche Beschleunigung [m/s²]; gelandet
    wird trotzdem in target. Getroffen wird in Bild before. Ergebnis: Zeiten, Bildspur."""
    r = make_rally([-1.3, 11.7, 2.75], [(target, speed, 0.1)], fps=fps)
    s = r.shots[0]
    k = r.t <= s.bounce_time + 0.25
    pos, x = r.pos[k].copy(), np.minimum(r.t[k], s.bounce_time)
    pos[:, 0] += 0.5 * drift * x * (x - s.bounce_time)
    n = int(toss_s * fps)
    u = 0.15 - np.arange(n, 0, -1) / fps  # Scheitel des Ballwurfs 0,15 s vor dem Treffen
    toss = np.c_[np.full(n, pos[0, 0]), np.full(n, pos[0, 1]), pos[0, 2] - 0.5 * 9.81 * (u * u - 0.15**2)]
    uv = cam.project(np.vstack([toss, pos]))
    uv += np.random.default_rng(seed).normal(0, 0.5, uv.shape)
    uv = np.vstack([np.full((before - n, 2), np.nan), uv])
    return np.arange(len(uv)) / fps, uv


def tossed_serve(cam, fps: float, start, target: tuple[float, float], speed: float, seed: int = 0):
    """Aufschlag mit hohem Ballwurf: 0,36 s fällt der Ball vor dem Treffen, 0,45 s vorher ist er zum ersten Mal zu sehen.
    Ergebnis: Zeiten, Bildspur, Zeit des Treffens."""
    r = make_rally(start, [(target, speed, 0.05)], fps=fps)
    n, hit = int(0.45 * fps), int(1.5 * fps)
    back = np.arange(n, 0, -1) / fps
    toss = np.c_[np.full((n, 2), start[:2]), start[2] + 9.81 * 0.36 * back - 4.905 * back**2]
    uv = np.vstack([np.full((hit - n, 2), np.nan), cam.project(np.vstack([toss, r.pos]))])
    return np.arange(len(uv)) / fps, uv + np.random.default_rng(seed).normal(0, 0.6, uv.shape), hit / fps


__all__ = ["make_rally", "observe", "slice_serve", "tossed_serve", "shot_for_speed", "SynthRally", "SynthShot", "propagate"]
