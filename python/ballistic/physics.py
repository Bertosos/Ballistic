"""Ballflug-Physik: Schwerkraft + Luftwiderstand + Magnus-Effekt (Spin).

Wichtig für die Geschwindigkeitsmessung: Ein Tennisball verliert durch den
Luftwiderstand auf dem Weg zum Aufsprung 25-40 % seiner Geschwindigkeit. Eine
reine Wurfparabel (nur Schwerkraft) unterschätzt die Abschlaggeschwindigkeit
deshalb um ~15-25 %. Radar-Werte (ATP-Anzeige) messen die Geschwindigkeit
direkt nach dem Treffpunkt — das liefert hier `ShotEstimate.launch_speed_kmh`.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Callable, Sequence

import numpy as np

from .court import BALL_RADIUS

G = 9.81
RHO_AIR = 1.21  # kg/m^3, ~20 °C Meereshöhe
BALL_MASS = 0.0577  # kg
BALL_AREA = np.pi * BALL_RADIUS**2
CD = 0.55  # Widerstandsbeiwert Tennisball (Literatur: 0,5-0,6)
K_AIR = 0.5 * RHO_AIR * BALL_AREA / BALL_MASS  # 1/m; a_drag = K_AIR*CD*|v|*v

# Aufsprung (ITF: aus 254 cm fallen gelassen -> 135-147 cm Rücksprung)
RESTITUTION_Z = 0.75
HORIZONTAL_RETENTION = 0.65

# RK4-Schrittweite. Die Flugbahn ist sehr glatt: 20 ms weichen < 0,001 mm von 0,5 ms ab
# (bis 270 km/h, inkl. Spin). Kleinere Schritte kosten nur Rechenzeit.
MAX_DT = 0.02


def _accel(v: np.ndarray, spin_cl: float, cd: float) -> np.ndarray:
    return np.array(_accel_f(float(v[0]), float(v[1]), float(v[2]), spin_cl, cd))


def _accel_f(vx: float, vy: float, vz: float, cl: float, cd: float):
    """Beschleunigung mit reinen floats (schnell, leicht nach Kotlin portierbar).

    Drag:   a = -K*Cd*|v|*v
    Magnus: a =  K*Cl*|v|*(axis × v), axis = z × v_h/|v_h|  (Topspin: Cl > 0)
    """
    speed = (vx * vx + vy * vy + vz * vz) ** 0.5
    kd = K_AIR * cd * speed
    ax = -kd * vx
    ay = -kd * vy
    az = -G - kd * vz
    if cl != 0.0:
        nh = (vx * vx + vy * vy) ** 0.5
        if nh > 1e-9:
            # axis = (-vy/nh, vx/nh, 0); axis × v
            bx, by = -vy / nh, vx / nh
            km = K_AIR * cl * speed
            ax += km * (by * vz)
            ay += km * (-bx * vz)
            az += km * (bx * vy - by * vx)
    return ax, ay, az


def _rk4_f(px, py, pz, vx, vy, vz, h, cl, cd):
    a1 = _accel_f(vx, vy, vz, cl, cd)
    h2 = 0.5 * h
    v2x, v2y, v2z = vx + h2 * a1[0], vy + h2 * a1[1], vz + h2 * a1[2]
    a2 = _accel_f(v2x, v2y, v2z, cl, cd)
    v3x, v3y, v3z = vx + h2 * a2[0], vy + h2 * a2[1], vz + h2 * a2[2]
    a3 = _accel_f(v3x, v3y, v3z, cl, cd)
    v4x, v4y, v4z = vx + h * a3[0], vy + h * a3[1], vz + h * a3[2]
    a4 = _accel_f(v4x, v4y, v4z, cl, cd)
    h6 = h / 6.0
    px += h6 * (vx + 2 * v2x + 2 * v3x + v4x)
    py += h6 * (vy + 2 * v2y + 2 * v3y + v4y)
    pz += h6 * (vz + 2 * v2z + 2 * v3z + v4z)
    vx += h6 * (a1[0] + 2 * a2[0] + 2 * a3[0] + a4[0])
    vy += h6 * (a1[1] + 2 * a2[1] + 2 * a3[1] + a4[1])
    vz += h6 * (a1[2] + 2 * a2[2] + 2 * a3[2] + a4[2])
    return px, py, pz, vx, vy, vz


def _rk4_step(p, v, h, spin_cl, cd):
    r = _rk4_f(p[0], p[1], p[2], v[0], v[1], v[2], h, spin_cl, cd)
    return np.array(r[:3]), np.array(r[3:])


def propagate(
    p0: Sequence[float],
    v0: Sequence[float],
    times: Sequence[float],
    spin_cl: float = 0.0,
    cd: float = CD,
    max_dt: float = MAX_DT,
) -> tuple[np.ndarray, np.ndarray]:
    """Position/Geschwindigkeit zu den (aufsteigenden, >= 0) Zeitpunkten
    `times` relativ zum Abflug. Ohne Aufsprung."""
    st = [float(p0[0]), float(p0[1]), float(p0[2]), float(v0[0]), float(v0[1]), float(v0[2])]
    t = 0.0
    out = np.empty((len(times), 6))
    for k, tq in enumerate(times):
        span = float(tq) - t
        if span < -1e-12:
            raise ValueError("times müssen aufsteigend sein")
        if span > 0:
            n = max(1, int(np.ceil(span / max_dt)))
            h = span / n
            for _ in range(n):
                st = _rk4_f(*st, h, spin_cl, cd)
                if abs(st[3]) + abs(st[4]) + abs(st[5]) > 1e4:  # divergiert
                    out[k:] = np.nan
                    return out[:, :3], out[:, 3:]
        t = float(tq)
        out[k] = st
    return out[:, :3].copy(), out[:, 3:].copy()


def time_to_ground(p0, v0, spin_cl: float = 0.0, cd: float = CD, dt: float = 0.001) -> float:
    """Zeit bis die Ballmitte die Höhe BALL_RADIUS erreicht (Aufsprung)."""
    p = np.asarray(p0, float).copy()
    v = np.asarray(v0, float).copy()
    t = 0.0
    while t < 10.0:
        p2, v2 = _rk4_step(p, v, dt, spin_cl, cd)
        if p2[2] <= BALL_RADIUS and v2[2] < 0:
            # linear interpolieren
            frac = (p[2] - BALL_RADIUS) / (p[2] - p2[2])
            return t + frac * dt
        p, v, t = p2, v2, t + dt
    raise ValueError("Ball landet nicht")


@dataclass
class Trajectory:
    t: np.ndarray
    pos: np.ndarray
    vel: np.ndarray
    bounce_times: list[float] = field(default_factory=list)
    bounce_points: list[np.ndarray] = field(default_factory=list)


def simulate(
    p0,
    v0,
    duration: float,
    fps: float = 1000.0,
    spin_cl: float = 0.0,
    cd: float = CD,
    t0: float = 0.0,
    max_bounces: int = 2,
) -> Trajectory:
    """Simulation inkl. Aufsprüngen, abgetastet mit `fps`. Für synthetische
    Tests und zur Visualisierung."""
    dt_out = 1.0 / fps
    h = min(0.001, dt_out)
    p = np.asarray(p0, float).copy()
    v = np.asarray(v0, float).copy()
    t = 0.0
    T, Pp, Vv = [t0], [p.copy()], [v.copy()]
    b_times: list[float] = []
    b_points: list[np.ndarray] = []
    next_out = dt_out
    cl = spin_cl
    while t < duration - 1e-12:
        step = min(h, next_out - t)
        p2, v2 = _rk4_step(p, v, step, cl, cd)
        if p2[2] < BALL_RADIUS and v2[2] < 0 and len(b_times) < max_bounces:
            # exakter Aufsprung innerhalb des Schritts (linear)
            frac = (p[2] - BALL_RADIUS) / (p[2] - p2[2])
            sub = step * frac
            p2, v2 = _rk4_step(p, v, sub, cl, cd)
            v2 = np.array([v2[0] * HORIZONTAL_RETENTION, v2[1] * HORIZONTAL_RETENTION, -v2[2] * RESTITUTION_Z])
            p2[2] = BALL_RADIUS
            step = sub
            cl *= 0.5  # Spin wird beim Aufsprung reduziert
            b_times.append(t0 + t + step)
            b_points.append(p2.copy())
        p, v, t = p2, v2, t + step
        if t >= next_out - 1e-12:
            T.append(t0 + t)
            Pp.append(p.copy())
            Vv.append(v.copy())
            next_out += dt_out
    return Trajectory(np.array(T), np.array(Pp), np.array(Vv), b_times, b_points)


# --- Schätzung der Schlaggeschwindigkeit ------------------------------------
@dataclass
class ShotEstimate:
    v0: np.ndarray
    spin_cl: float
    flight_time: float
    launch_speed_kmh: float
    bounce_speed_kmh: float
    mean_speed_kmh: float
    rms_px: float | None = None

    @property
    def spin_label(self) -> str:
        if self.spin_cl > 0.06:
            return "topspin"
        if self.spin_cl < -0.06:
            return "slice"
        return "flat"


def _levenberg_marquardt(
    fun: Callable[[np.ndarray], np.ndarray], x0: np.ndarray, iters: int = 50, eps: float = 1e-5, ftol: float = 0.0
) -> np.ndarray:
    """ftol > 0: aufhören, sobald ein Schritt die Fehlersumme relativ um weniger als ftol senkt."""
    x = np.asarray(x0, float).copy()
    r = fun(x)
    lam = 1e-3
    for _ in range(iters):
        J = np.empty((len(r), len(x)))
        for k in range(len(x)):
            dx = np.zeros_like(x)
            dx[k] = eps * max(1.0, abs(x[k]))
            J[:, k] = (fun(x + dx) - r) / dx[k]
        A = J.T @ J
        g = J.T @ r
        improved = False
        old_cost = float(r @ r)
        for _ in range(10):
            step = np.linalg.solve(A + lam * np.diag(np.diag(A) + 1e-12), -g)
            r_new = fun(x + step)
            if np.all(np.isfinite(r_new)) and r_new @ r_new < r @ r:
                x, r = x + step, r_new
                lam = max(lam / 3, 1e-9)
                improved = True
                break
            lam *= 4
        if not improved or np.linalg.norm(step) < 1e-9 * (1 + np.linalg.norm(x)):
            break
        if ftol and old_cost - float(r @ r) < ftol * old_cost:
            break
    return x


def _make_estimate(p0, v0, spin_cl, T, cd, rms_px=None) -> ShotEstimate:
    ts = np.linspace(0, T, 50)
    P, V = propagate(p0, v0, ts, spin_cl, cd)
    path = np.linalg.norm(np.diff(P, axis=0), axis=1).sum()
    return ShotEstimate(
        v0=np.asarray(v0),
        spin_cl=float(spin_cl),
        flight_time=float(T),
        launch_speed_kmh=float(np.linalg.norm(v0) * 3.6),
        bounce_speed_kmh=float(np.linalg.norm(V[-1]) * 3.6),
        mean_speed_kmh=float(path / T * 3.6),
        rms_px=rms_px,
    )


def solve_shot(
    hit_pos: Sequence[float],
    bounce_xy: Sequence[float],
    flight_time: float,
    spin_cl: float = 0.0,
    cd: float = CD,
    end_z: float = BALL_RADIUS,
) -> ShotEstimate:
    """Abschlaggeschwindigkeit aus Treffpunkt (3D), Aufsprungpunkt (Boden) und
    Flugzeit. 3 Gleichungen, 3 Unbekannte (v0). end_z: Höhe am Ende, falls der
    Ball vorher aus der Luft genommen wird."""
    p0 = np.asarray(hit_pos, float)
    target = np.array([bounce_xy[0], bounce_xy[1], end_z])
    T = float(flight_time)
    if T <= 0:
        raise ValueError("Flugzeit muss > 0 sein")
    # Startwert: Parabel ohne Luftwiderstand
    v_init = np.array(
        [
            (target[0] - p0[0]) / T,
            (target[1] - p0[1]) / T,
            (target[2] - p0[2] + 0.5 * G * T * T) / T,
        ]
    )

    def resid(v):
        P, _ = propagate(p0, v, [T], spin_cl, cd)
        return P[-1] - target

    v0 = _levenberg_marquardt(resid, v_init)
    return _make_estimate(p0, v0, spin_cl, T, cd)


def solve_shot_no_drag(hit_pos, bounce_xy, flight_time) -> float:
    """Naive Parabel (nur Schwerkraft) — nur zum Vergleich. Rückgabe km/h."""
    p0 = np.asarray(hit_pos, float)
    T = float(flight_time)
    v = np.array(
        [
            (bounce_xy[0] - p0[0]) / T,
            (bounce_xy[1] - p0[1]) / T,
            (BALL_RADIUS - p0[2] + 0.5 * G * T * T) / T,
        ]
    )
    return float(np.linalg.norm(v) * 3.6)


def fit_shot_to_track(
    project: Callable[[np.ndarray], np.ndarray],
    hit_pos: Sequence[float],
    hit_time: float,
    obs_times: Sequence[float],
    obs_uv: Sequence[Sequence[float]],
    bounce_xy: Sequence[float] | None = None,
    bounce_time: float | None = None,
    fit_spin: bool = True,
    fit_hit_height: bool = True,
    cd: float = CD,
    bounce_weight_px_per_m: float = 50.0,
) -> ShotEstimate:
    """Flugbahn an beobachtete 2D-Ballpositionen (Pixel) anpassen.

    Unbekannte: v0 (3), optional Spin-Auftriebsbeiwert (Topspin > 0, Slice < 0)
    und Treffhöhe. Der Aufsprungpunkt (falls bekannt) wird als weiche
    Bedingung mitgenommen. `project` bildet Nx3 Weltpunkte auf Nx2 Pixel ab.
    """
    p_hit = np.asarray(hit_pos, float)
    ts = np.asarray(obs_times, float) - hit_time
    order = np.argsort(ts)
    ts = ts[order]
    uv = np.asarray(obs_uv, float)[order]
    if np.any(ts < 0):
        raise ValueError("Beobachtungen müssen nach dem Treffpunkt liegen")

    # Startwert aus Aufsprung, sonst grob Richtung Platzmitte
    if bounce_xy is not None and bounce_time is not None:
        v_init = solve_shot(p_hit, bounce_xy, bounce_time - hit_time, 0.0, cd).v0
    else:
        v_init = np.array([0.0, -np.sign(p_hit[1]) * 25.0, 2.0])

    def unpack(x):
        v = x[:3]
        k = 3
        cl = 0.0
        if fit_spin:
            cl = x[k]
            k += 1
        p = p_hit.copy()
        if fit_hit_height:
            p[2] = x[k]
        return v, cl, p

    query = list(ts)
    tb = None
    if bounce_xy is not None and bounce_time is not None:
        tb = bounce_time - hit_time
        query = sorted(set(query) | {tb})

    def resid(x):
        v, cl, p = unpack(x)
        P, _ = propagate(p, v, query, cl, cd)
        idx = {q: i for i, q in enumerate(query)}
        pred = project(P[[idx[q] for q in ts]])
        r = (pred - uv).ravel()
        if tb is not None:
            pb = P[idx[tb]]
            rb = (pb - np.array([bounce_xy[0], bounce_xy[1], BALL_RADIUS])) * bounce_weight_px_per_m
            r = np.r_[r, rb]
        return r

    x0 = list(v_init)
    if fit_spin:
        x0.append(0.0)
    if fit_hit_height:
        x0.append(p_hit[2])
    x = _levenberg_marquardt(resid, np.array(x0), iters=80)
    v, cl, p = unpack(x)
    r = resid(x)[: 2 * len(ts)]
    rms = float(np.sqrt(np.mean(r**2)))
    T = tb if tb is not None else float(ts[-1])
    return _make_estimate(p, v, cl, T, cd, rms_px=rms)
