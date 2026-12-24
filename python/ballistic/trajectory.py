"""Von 2D-Balldetektionen (Pixel pro Frame) zu Ereignissen: Schlag, Aufsprung.

Kernidee ("Aufsprung-Anker"):
Aus einer einzelnen Kamera ist die Entfernung des Balls schlecht bestimmt —
eine kleine, nahe Flugbahn sieht fast aus wie eine große, ferne. Beim Aufsprung
kennen wir aber die Höhe (Ballmitte = Ballradius über dem Boden). Damit ist der
3D-Punkt des Aufsprungs eindeutig, und die Flugbahn davor/danach lässt sich mit
wenigen Unbekannten (Geschwindigkeit + Spin) sauber anpassen.

Ablauf:
1. Ausreißer entfernen.
2. Knick-Kandidaten in der 2D-Bahn finden (großzügig).
3. Jeden Kandidaten als Aufsprung testen: 3D-Flug davor und danach muss durch
   den Bodenpunkt passen, abwärts ankommen, aufwärts abspringen und die
   Flugrichtung längs des Platzes beibehalten.
4. Zwischen zwei Aufsprüngen auf verschiedenen Platzhälften liegt genau ein
   Schlag: dort, wo sich die Flugbahn nach dem ersten und die Flugbahn vor dem
   zweiten Aufsprung treffen. Das findet auch Schläge, deren Knick im Bild kaum
   sichtbar ist (ferner Spieler).
5. Abschlaggeschwindigkeit = Geschwindigkeit der eingehenden Bahn des nächsten
   Aufsprungs zum Schlagzeitpunkt (inkl. Luftwiderstand).

Bekannte Grenzen (bewusst): Volleys (Schlag ohne Aufsprung) und Netzbälle
werden hier noch nicht erkannt; dafür ist später ein gelernter
Ereignis-Klassifikator auf echten Videos vorgesehen.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from enum import Enum
from typing import Optional

import numpy as np

from .camera import Camera
from .court import BALL_RADIUS, HALF_LENGTH, NET_HEIGHT_CENTER, NET_HEIGHT_POST
from .physics import CD, _levenberg_marquardt, propagate


FIT_FTOL = 1e-4  # Fit beenden, wenn ein Schritt den Fehler um < 0,01 % senkt

# Alle Fensterlängen (w, sizes) sind für 60 Bilder/s angegeben und werden bei höherer
# Bildrate zeitlich gleich lang gehalten. Sonst wären sie bei 120 fps nur halb so lang:
# doppelt so viel Rauschen in der Steigung, viele falsche Knicke.
REF_FPS = 60.0
MIN_RATE_FACTOR = 0.6  # bei 30 fps mindestens 3 Bilder je Seite


def rate_factor(t: np.ndarray) -> float:
    dt = float(np.median(np.diff(t))) if len(t) > 1 else 1.0 / REF_FPS
    return max(MIN_RATE_FACTOR, 1.0 / (dt * REF_FPS))


# ----------------------------------------------------------------- Bereinigung
def _quad_fit_eval(t, y, t_eval):
    if len(t) < 3:
        A = np.c_[t - t_eval, np.ones(len(t))]
        c, *_ = np.linalg.lstsq(A, y, rcond=None)
        return c[1], c[0]
    A = np.c_[(t - t_eval) ** 2, t - t_eval, np.ones(len(t))]
    c, *_ = np.linalg.lstsq(A, y, rcond=None)
    return c[2], c[1]  # Wert, Ableitung bei t_eval


def clean_track(t: np.ndarray, uv: np.ndarray, outlier_px: float = 40.0, win: int = 3) -> np.ndarray:
    """Setzt Ausreißer auf NaN. uv: (N,2) mit NaN für fehlende Detektionen.

    Ein Punkt gilt als Ausreißer, wenn er weder zur Extrapolation von links
    noch von rechts passt (so bleiben echte Knicke erhalten). Pro Durchgang
    werden nur lokale Fehler-Maxima entfernt, damit ein Ausreißer nicht seine
    gültigen Nachbarn "mitreißt"."""
    uv = np.array(uv, float, copy=True)
    t = np.asarray(t, float)
    for _ in range(10):
        valid = ~np.isnan(uv[:, 0])
        err = np.zeros(len(t))
        for i in np.where(valid)[0]:
            lo, hi = max(0, i - win), min(len(t), i + win + 1)
            idx = [j for j in range(lo, hi) if j != i and valid[j]]
            if not idx:
                err[i] = np.inf  # isolierte Einzeldetektion
                continue
            # Robust: bestes Nachbarpaar auf einer Seite (linear extrapoliert).
            # Ein einzelner Ausreißer kann so seine Nachbarn nicht verdächtig machen.
            best = np.inf
            left, right = [j for j in idx if j < i], [j for j in idx if j > i]
            if left and right:  # kurze Stücke zwischen Lücken: auch zwischen den Nachbarn prüfen
                ja, jb = left[-1], right[0]
                f = (t[i] - t[ja]) / (t[jb] - t[ja])
                best = float(np.hypot(*(uv[ja] + f * (uv[jb] - uv[ja]) - uv[i])))
            for side in (left, right):
                for a in range(len(side)):
                    for b in range(a + 1, len(side)):
                        ja, jb = side[a], side[b]
                        f = (t[i] - t[ja]) / (t[jb] - t[ja])
                        pred = uv[ja] + f * (uv[jb] - uv[ja])
                        best = min(best, float(np.hypot(*(pred - uv[i]))))
            err[i] = best if np.isfinite(best) else 0.0
        bad = [
            i for i in np.where(err > outlier_px)[0]
            if err[i] >= err[max(0, i - win) : i + win + 1].max()
        ]
        if not bad:
            break
        uv[bad] = np.nan
    uv[_glitches(t, uv, win)] = np.nan
    return uv


def _glitches(t: np.ndarray, uv: np.ndarray, win: int, min_px: float = 3.0, factor: float = 10.0) -> list[int]:
    """Einzelne Punkte, die ein paar Pixel neben einer sonst glatten Bahn liegen, z. B. wenn der Ball vor dem Kopf eines
    Spielers vorbeifliegt. Schon ein solcher Punkt kann eine ganze Flugbahn zerreißen.

    factor: An einem echten Knick (Aufsprung, Schlag) streuen auch die Nachbarn um die Parabel. Dort weicht der Punkt
    höchstens 8,5-mal so weit ab wie sie, darüber ist es ein Fehler."""
    ok, out = ~np.isnan(uv[:, 0]), []
    for i in np.nonzero(ok)[0]:
        j = np.array([k for k in range(max(0, i - win), min(len(t), i + win + 1)) if k != i and ok[k]], int)
        k = int((j < i).sum())
        if len(j) < 5 or k < 2 or len(j) - k < 2:
            continue
        x = (t[j] - t[i]) / (t[j[-1]] - t[j[0]])
        A = np.c_[np.ones(len(j)), x, x**2]
        c, *_ = np.linalg.lstsq(A, uv[j], rcond=None)
        rms = np.sqrt(np.sum((A @ c - uv[j]) ** 2) / (2 * (len(j) - 3)))
        if np.hypot(*(uv[i] - c[0])) <= max(min_px, factor * rms):
            continue
        # Ein Knickpunkt liegt außerdem auf der Verlängerung einer Seite
        sides = (j[k - 2], j[k - 1]), (j[k + 1], j[k])
        if all(np.hypot(*(uv[b] + (uv[b] - uv[a]) * (t[i] - t[b]) / (t[b] - t[a]) - uv[i])) > min_px for a, b in sides):
            out.append(int(i))
    return out


def _lin_slope(t, y):
    A = np.c_[t - t.mean(), np.ones(len(t))]
    c, *_ = np.linalg.lstsq(A, y, rcond=None)
    return c[0]


def kink_scores(t: np.ndarray, uv: np.ndarray, w: int = 5) -> np.ndarray:
    """Sprung der Bildgeschwindigkeit [px je 1/60 s] zwischen den w Frames vor und
    nach jedem Frame (lineare Fits: robust gegen Pixelrauschen)."""
    t = np.asarray(t, float)
    valid = ~np.isnan(uv[:, 0])
    dt = np.median(np.diff(t)) * rate_factor(t)
    n = len(t)
    score = np.zeros(n)
    need = int(np.ceil(0.75 * w))  # so viele gültige Bilder je Seite (einzelne Aussetzer sind normal)
    for i in range(n):
        left = [j for j in range(max(0, i - w), i + 1) if valid[j]]
        right = [j for j in range(i, min(n, i + w + 1)) if valid[j]]
        # Spurbeginn/-ende/Lücken: nur mit (fast) vollen Fenstern bewerten
        if i - w < 0 or i + w >= n or len(left) < need or len(right) < need:
            continue
        dl = np.array([_lin_slope(t[left], uv[left, k]) for k in range(2)])
        dr = np.array([_lin_slope(t[right], uv[right, k]) for k in range(2)])
        score[i] = np.linalg.norm(dr - dl) * dt
    return score


def detect_kinks(
    t: np.ndarray, uv: np.ndarray, w: int = 5, min_jump: float = 1.0, noise_factor: float = 2.5
) -> list[int]:
    """Kandidaten für Ereignisse (lokale Maxima über einer Rausch-Schwelle)."""
    score = kink_scores(t, uv, w)
    nz = score[score > 0]
    if len(nz) == 0:
        return []
    thr = max(min_jump, noise_factor * np.median(nz))
    peaks: list[int] = []
    for i in np.argsort(-score):
        if score[i] < thr:
            break
        if all(abs(i - p) > w for p in peaks):
            peaks.append(int(i))
    return sorted(peaks)


def subframe_kink(t: np.ndarray, uv: np.ndarray, idx: int, w: int = 5) -> Optional[tuple[float, np.ndarray]]:
    """Schnitt der Bild-Parabeln vor/nach dem Knick -> (Zeit, Pixel)."""
    valid = ~np.isnan(uv[:, 0])
    left = [j for j in range(max(0, idx - w), idx + 1) if valid[j]]
    right = [j for j in range(idx, min(len(t), idx + w + 1)) if valid[j]]
    if len(left) < 3 or len(right) < 3:
        return None
    cl = [np.polyfit(t[left], uv[left, k], 2) for k in range(2)]
    cr = [np.polyfit(t[right], uv[right, k], 2) for k in range(2)]
    ts = np.linspace(t[left[-2]], t[right[1]], 200)
    d = sum((np.polyval(cl[k], ts) - np.polyval(cr[k], ts)) ** 2 for k in range(2))
    tb = float(ts[np.argmin(d)])
    pt = np.array([(np.polyval(cl[k], tb) + np.polyval(cr[k], tb)) / 2 for k in range(2)])
    return tb, pt


# ---------------------------------------------------------------- 3D-Anpassung
@dataclass
class Flight:
    """Flugbahn durch einen Ankerpunkt (p_anchor, t_anchor) mit Geschwindigkeit
    v_anchor dort. Gilt für Zeiten in [t_lo, t_hi]."""

    t_anchor: float
    p_anchor: np.ndarray
    v_anchor: np.ndarray
    spin_cl: float
    t_lo: float
    t_hi: float
    rms_px: float = 0.0
    n_obs: int = 0
    obs_t: Optional[np.ndarray] = None
    obs_uv: Optional[np.ndarray] = None

    def state_at(self, times) -> tuple[np.ndarray, np.ndarray]:
        times = np.atleast_1d(np.asarray(times, float))
        rel = times - self.t_anchor
        P = np.zeros((len(rel), 3))
        V = np.zeros((len(rel), 3))
        fwd = rel >= 0
        if fwd.any():
            o = np.argsort(rel[fwd])
            pf, vf = propagate(self.p_anchor, self.v_anchor, rel[fwd][o], self.spin_cl, CD)
            idx = np.where(fwd)[0][o]
            P[idx], V[idx] = pf, vf
        if (~fwd).any():
            # Zeitumkehr: v -> -v, Luftwiderstand wirkt dann "antreibend";
            # der Magnus-Term behält sein Vorzeichen.
            o = np.argsort(-rel[~fwd])
            pb, vb = propagate(self.p_anchor, -self.v_anchor, -rel[~fwd][o], self.spin_cl, -CD)
            idx = np.where(~fwd)[0][o]
            P[idx], V[idx] = pb, -vb
        return P, V


def _init_point(cam: Camera, uv, z_guess: float) -> np.ndarray:
    c, d = cam.ray([uv])
    d = d[0]
    s = (z_guess - c[2]) / d[2] if abs(d[2]) > 1e-6 else -1.0
    if not (0 < s < 60):
        s = 15.0
    return c + s * d


def fit_anchored(
    cam: Camera,
    t: np.ndarray,
    uv: np.ndarray,
    t_b: float,
    p_b,
    fit_spin: bool = True,
    spin_prior: float = 0.15,
    init: Optional["Flight"] = None,
) -> Optional[Flight]:
    """Flugbahn durch den bekannten 3D-Punkt p_b zur Zeit t_b anpassen.

    Die Beobachtungen liegen entweder alle vor t_b (eingehender Ball) oder alle
    danach (abspringender Ball). Unbekannt: Geschwindigkeit bei t_b (+ Spin).
    """
    valid = ~np.isnan(uv[:, 0])
    t, uv = np.asarray(t, float)[valid], np.asarray(uv, float)[valid]
    if len(t) < 4:
        return None
    before = t[-1] <= t_b + 1e-9
    p_b = np.asarray(p_b, float)
    n_par = 4 if fit_spin else 3
    big = np.full(3 * len(t) + (1 if fit_spin else 0), 1e4)

    def flight(x) -> Flight:
        return Flight(t_b, p_b, x[:3], x[3] if fit_spin else 0.0, float(t[0]), float(t[-1]))

    def resid(x):
        if np.linalg.norm(x[:3]) > 90 or (fit_spin and abs(x[3]) > 1.0):
            return big
        P, _ = flight(x).state_at(t)
        if not np.all(np.isfinite(P)) or np.any(cam.depth(P) < 0.5):
            return big
        r = (cam.project(P) - uv).ravel()
        # Physik: Ball bleibt über dem Boden (weiche Strafe, ~1 px je 2 cm)
        under = np.clip(BALL_RADIUS - 0.01 - P[:, 2], 0, None) * 50.0
        r = np.r_[r, under]
        if fit_spin:
            r = np.r_[r, x[3] / spin_prior]
        return r

    far_uv = uv[0] if before else uv[-1]
    tau = (t[0] if before else t[-1]) - t_b
    starts = []
    if init is not None:
        starts.append(np.r_[init.v_anchor, init.spin_cl][:n_par])
    for z_guess in (1.0, 2.5, 0.4):
        pe = _init_point(cam, far_uv, z_guess)
        v = (pe - p_b) / tau
        v[2] = (pe[2] - p_b[2] + 0.5 * 9.81 * tau * tau) / tau
        starts.append(np.r_[v, 0.0][:n_par])
    best = None
    for x0 in starts:
        x = _levenberg_marquardt(resid, x0, iters=30, ftol=FIT_FTOL)
        r = resid(x)
        cost = float(r @ r)
        if best is None or cost < best[0]:
            best = (cost, x)
        if cost / len(t) < 4.0:
            break
    f = flight(best[1])
    P, _ = f.state_at(t)
    f.rms_px = float(np.sqrt(np.mean((cam.project(P) - uv) ** 2)))
    f.n_obs = len(t)
    f.obs_t, f.obs_uv = t, uv
    if before:
        f.t_lo, f.t_hi = float(t[0]), t_b
    else:
        f.t_lo, f.t_hi = t_b, float(t[-1])
    return f


# ------------------------------------------------------------------ Ereignisse
class EventKind(str, Enum):
    HIT = "hit"
    BOUNCE = "bounce"


@dataclass
class BallEvent:
    kind: EventKind
    t: float
    pos: np.ndarray  # 3D (x, y, z) in Platzkoordinaten
    speed_kmh: Optional[float] = None  # HIT: Abschlag; BOUNCE: Aufprall
    spin_cl: Optional[float] = None  # HIT: Spin des Schlags (>0 Topspin, <0 Slice)
    fit_rms_px: Optional[float] = None
    frame: Optional[int] = None
    metrics: Optional["ShotMetrics"] = None  # nur HIT: Kennzahlen bis zum nächsten Aufsprung


@dataclass
class ShotMetrics:
    """Kennzahlen eines Schlags vom Treffpunkt bis zum ersten Aufsprung.

    `launch_kmh` ist die Höchstgeschwindigkeit direkt nach dem Schläger – so
    weisen Radar (Turnier-Anzeige) und Hawk-Eye das Tempo aus. Danach bremst
    die Luft den Ball; `landing_kmh` ist das Tempo kurz vor dem Aufsprung."""

    launch_kmh: float
    landing_kmh: float
    mean_kmh: float
    flight_time_s: float
    distance_m: float  # waagerecht vom Treffpunkt zum Aufsprung
    hit_height_m: float
    behind_baseline_m: float  # >0: hinter der Grundlinie, <0: im Feld
    apex_height_m: float
    net_clearance_m: Optional[float]  # Höhe über der Netzkante beim Überflug (None: kein Überflug)
    spin_cl: float

    @property
    def spin_label(self) -> str:
        """Nur Topspin ist verlässlich zu erkennen (siehe docs/UEBERGABE.md), alles andere bleibt leer."""
        return "Topspin" if self.spin_cl > 0.06 else ""


def net_height_at(x: float) -> float:
    """Netzhöhe über dem Boden (Mitte 0,914 m, an den Pfosten 1,07 m; Durchhang
    vereinfacht linear)."""
    return NET_HEIGHT_CENTER + (NET_HEIGHT_POST - NET_HEIGHT_CENTER) * min(abs(x), 6.4) / 6.4


def shot_metrics(flight: "Flight", t_hit: float, t_bounce: float, n: int = 120) -> ShotMetrics:
    """Kennzahlen aus der angepassten Flugbahn zwischen Treffpunkt und Aufsprung."""
    ts = np.linspace(t_hit, t_bounce, n)
    P, V = flight.state_at(ts)
    speed = np.linalg.norm(V, axis=1) * 3.6
    path = float(np.linalg.norm(np.diff(P, axis=0), axis=1).sum())
    T = max(t_bounce - t_hit, 1e-6)
    clearance = None
    sy = np.sign(P[:, 1])
    cross = np.nonzero(sy[:-1] * sy[1:] < 0)[0]
    if len(cross):
        i = int(cross[0])
        a = P[i, 1] / (P[i, 1] - P[i + 1, 1])
        pc = P[i] + a * (P[i + 1] - P[i])
        clearance = float(pc[2] - net_height_at(pc[0]))
    return ShotMetrics(
        launch_kmh=float(speed[0]),
        landing_kmh=float(speed[-1]),
        mean_kmh=float(path / T * 3.6),
        flight_time_s=float(T),
        distance_m=float(np.linalg.norm(P[-1, :2] - P[0, :2])),
        hit_height_m=float(P[0, 2]),
        behind_baseline_m=float(abs(P[0, 1]) - HALF_LENGTH),
        apex_height_m=float(P[:, 2].max()),
        net_clearance_m=clearance,
        spin_cl=float(flight.spin_cl),
    )


@dataclass
class BounceCandidate:
    frame: int
    t: float
    pos: np.ndarray
    incoming: Flight
    outgoing: Optional[Flight]
    ok: bool
    reason: str = ""


@dataclass
class TrackAnalysis:
    events: list[BallEvent]
    bounce_candidates: list[BounceCandidate] = field(default_factory=list)
    kinks: list[int] = field(default_factory=list)

    @property
    def bounces(self) -> list[BallEvent]:
        return [e for e in self.events if e.kind is EventKind.BOUNCE]

    @property
    def hits(self) -> list[BallEvent]:
        return [e for e in self.events if e.kind is EventKind.HIT]


def _window(t, uv, lo_idx, hi_idx):
    lo_idx, hi_idx = max(0, lo_idx), min(len(t) - 1, hi_idx)
    return t[lo_idx : hi_idx + 1], uv[lo_idx : hi_idx + 1]


MAX_BOUNCE_SPEED = 55.0  # m/s; selbst 230-km/h-Aufschläge kommen mit < 45 m/s auf


def _fit_adaptive(cam, t, uv, idx, tb, pb, direction: int, rms_limit_px: float,
                  sizes=(30, 20, 13, 8, 6)) -> Optional[Flight]:
    """Größtes Fenster, dessen Fit nicht schlechter ist als der eines kleinen
    Referenzfensters. Ein zu großes Fenster enthält evtl. schon den nächsten
    Schlag; ein zu kleines ist wegen der Tiefen-Mehrdeutigkeit ungenau."""
    fits: list[tuple[int, Flight]] = []
    rf = rate_factor(t)
    for n in sorted({max(4, int(round(x * rf))) for x in sizes}):
        if direction < 0:
            tw, uw = _window(t, uv, idx - n, idx)
            sel = tw < tb
        else:
            tw, uw = _window(t, uv, idx, idx + n)
            sel = tw > tb
        if np.sum(~np.isnan(uw[sel, 0])) < 4:
            continue
        # Kein Warmstart mit der Lösung des kleineren Fensters: spart ein Drittel der Zeit,
        # bleibt aber gelegentlich in der gespiegelten Tiefen-Lösung hängen.
        f = fit_anchored(cam, tw[sel], uw[sel], tb, pb)
        if f is None:
            continue
        if fits and f.n_obs == fits[-1][1].n_obs:
            continue  # Spur zu Ende, größeres Fenster bringt nichts Neues
        fits.append((n, f))
    if not fits:
        return None

    def noise(f: Flight) -> float:  # 4 freie Parameter: wenige Punkte passen sonst immer "zu gut"
        return f.rms_px * np.sqrt(2 * f.n_obs / max(2 * f.n_obs - 4, 1))

    ref = noise(fits[0][1])
    good = [
        f for _, f in fits
        if noise(f) <= max(1.25 * ref, ref + 0.25)
        and f.rms_px <= rms_limit_px
        and np.linalg.norm(f.v_anchor) <= MAX_BOUNCE_SPEED
    ]
    return good[-1] if good else fits[0][1]


# Was der Ball beim Aufsprung an Tempo behält (senkrecht, waagerecht): Mittel und Streuung über
# Beläge und Spin. Wirkt als schwaches Vorwissen (1 SD zählt wie 1 px), entscheidet also nur, wenn der
# Absprung kaum zu sehen ist. Echte Aufsprünge in den Testvideos: 0,72-1,05 / 0,27-1,00.
BOUNCE_KEEP = np.array([0.8, 0.65])
BOUNCE_KEEP_SD = np.array([0.15, 0.2])
BOUNCE_KEEP_MAX = np.array([1.4, 1.2])  # darüber kam Energie dazu: Schlag
MIN_FALL_SPEED = 1.5  # m/s; weniger hieße: aus < 12 cm Höhe gefallen
MAX_DEFLECTION_COS = np.cos(np.radians(35))  # so stark knickt ein Aufsprung seitlich nie ab


def _restitution(v_in, v_out) -> tuple[float, float]:
    """Anteil des Tempos nach dem Aufsprung: senkrecht, waagerecht in Anflugrichtung (< 0: Umkehr)."""
    h = max(float(np.hypot(v_in[0], v_in[1])), 0.5)
    return float(v_out[2] / max(-v_in[2], 0.3)), float((v_out[0] * v_in[0] + v_out[1] * v_in[1]) / (h * h))


def refine_bounce(cam: Camera, fin: Flight, fout: Flight, tb: float, pb: np.ndarray):
    """Gemeinsamer Fit; einzelne grobe Ausreißer am Aufsprung (Kompression lässt den Ball dort manchmal
    ein, zwei Bilder stehen) werden erkannt, weggelassen und der Fit wiederholt."""
    res = _refine_bounce(cam, fin, fout, tb, pb)
    a, b = res[2], res[3]
    if a.obs_t is None or b.obs_t is None or max(a.rms_px, b.rms_px) < 1.0:
        return res

    def err(f):
        return np.linalg.norm(cam.project(f.state_at(f.obs_t)[0]) - f.obs_uv, axis=1)

    ea, eb = err(a), err(b)
    limit = max(2.0, 3.0 * float(np.median(np.r_[ea, eb])))
    # nur direkt am Aufsprung und nur, wenn genug übrig bleibt
    ka, kb = np.ones(len(ea), bool), np.ones(len(eb), bool)
    ka[-2:], kb[:2] = ea[-2:] <= limit, eb[:2] <= limit
    best, best_noise = res, float(np.sqrt(np.mean(np.r_[ea, eb] ** 2)))
    options = [(ka, kb)] if not (ka.all() and kb.all()) else []
    for i, j in ((0, 1), (0, 2), (1, 0), (1, 1)):
        options.append((np.arange(len(ea)) < len(ea) - i, np.arange(len(eb)) >= j))
    for sa, sb in options:
        if sa.sum() < 5 or sb.sum() < 3:
            continue
        fa = Flight(a.t_anchor, a.p_anchor, a.v_anchor, a.spin_cl, a.t_lo, a.t_hi, obs_t=a.obs_t[sa], obs_uv=a.obs_uv[sa])
        fb = Flight(b.t_anchor, b.p_anchor, b.v_anchor, b.spin_cl, b.t_lo, b.t_hi, obs_t=b.obs_t[sb], obs_uv=b.obs_uv[sb])
        cand = _refine_bounce(cam, fa, fb, res[0], res[1])
        if cand[2].v_anchor is a.v_anchor:
            continue
        noise = float(np.sqrt(np.mean(np.r_[err(cand[2]), err(cand[3])] ** 2)))
        if noise < 0.5 * best_noise:
            best, best_noise = cand, noise
    return best


def _refine_bounce(cam: Camera, fin: Flight, fout: Flight, tb: float, pb: np.ndarray):
    """Aufsprungpunkt, -zeit, An- und Absprung gemeinsam anpassen.

    Der Bildknick allein ist bei schnellen Bällen nah an der Kamera um einige
    Zentimeter verschoben (Perspektive + Sub-Frame-Interpolation); beide
    Flugbahnen zusammen bestimmen den Punkt genauer."""
    ti, ui, to, uo = fin.obs_t, fin.obs_uv, fout.obs_t, fout.obs_uv
    if ti is None or to is None:
        return tb, pb, fin, fout
    big = np.full(3 * (len(ti) + len(to)) + 4, 1e4)

    def flights(x):
        p = np.array([x[0], x[1], BALL_RADIUS])
        a = Flight(x[2], p, x[3:6], x[6], float(ti[0]), x[2])
        b = Flight(x[2], p, x[7:10], x[10], x[2], float(to[-1]))
        return a, b

    def resid(x):
        if not (ti[-1] < x[2] < to[0]) or abs(x[6]) > 1 or abs(x[10]) > 1:
            return big
        a, b = flights(x)
        Pa, _ = a.state_at(ti)
        Pb, _ = b.state_at(to)
        if not (np.all(np.isfinite(Pa)) and np.all(np.isfinite(Pb))):
            return big
        r = np.r_[(cam.project(Pa) - ui).ravel(), (cam.project(Pb) - uo).ravel()]
        under = np.clip(BALL_RADIUS - 0.01 - np.r_[Pa[:, 2], Pb[:, 2]], 0, None) * 50.0
        return np.r_[r, under, x[6] / 0.15, x[10] / 0.15, (np.array(_restitution(x[3:6], x[7:10])) - BOUNCE_KEEP) / BOUNCE_KEEP_SD]

    x0 = np.r_[pb[0], pb[1], tb, fin.v_anchor, fin.spin_cl, fout.v_anchor, fout.spin_cl]
    starts = [x0]
    if np.dot(fin.v_anchor[:2], fout.v_anchor[:2]) < 0:
        # Bei tiefer Kamera sehen "fliegt weg" und "kommt zurück" fast gleich aus. Beide Deutungen
        # als Aufsprung (Absprung wie Anflug, Anflug wie Absprung) mitrechnen, die beste gewinnt.
        a, b = x0.copy(), x0.copy()
        a[7:9] = BOUNCE_KEEP[1] * x0[3:5]
        b[3:5] = x0[7:9] / BOUNCE_KEEP[1]
        starts += [a, b]
    fits = [_levenberg_marquardt(resid, s, iters=40, ftol=FIT_FTOL) for s in starts if np.all(np.isfinite(resid(s))) and resid(s)[-1] < 1e3]
    if not fits:
        return tb, pb, fin, fout
    x = min(fits, key=lambda q: float(np.sum(resid(q) ** 2)))
    a, b = flights(x)
    for f, tt, uu in ((a, ti, ui), (b, to, uo)):
        P, _ = f.state_at(tt)
        f.rms_px = float(np.sqrt(np.mean((cam.project(P) - uu) ** 2)))
        f.n_obs, f.obs_t, f.obs_uv = len(tt), tt, uu
    return float(x[2]), a.p_anchor, a, b


def test_bounce(
    cam: Camera,
    t: np.ndarray,
    uv: np.ndarray,
    idx: int,
    rms_limit_px: float = 2.5,
) -> Optional[BounceCandidate]:
    """Prüft, ob der Knick bei Frame idx ein Aufsprung ist."""
    sk = subframe_kink(t, uv, idx, w=int(round(5 * rate_factor(t))))
    if sk is None:
        return None
    tb, uvb = sk
    p = cam.backproject_to_height([uvb], BALL_RADIUS)[0]
    pb = np.array([p[0], p[1], BALL_RADIUS])
    # Größtmögliches Fenster, das zu einer Flugbahn passt (kurze Fenster sind
    # wegen der Tiefen-Mehrdeutigkeit ungenau, lange können einen Schlag enthalten)
    fin = _fit_adaptive(cam, t, uv, idx, tb, pb, -1, rms_limit_px)
    fout = _fit_adaptive(cam, t, uv, idx, tb, pb, +1, rms_limit_px)
    if fin is None:
        return None
    if fout is not None:
        tb, pb, fin, fout = refine_bounce(cam, fin, fout, tb, pb)
    reasons = []
    if abs(pb[0]) > 9 or abs(pb[1]) > HALF_LENGTH + 8:
        reasons.append("weit außerhalb des Platzes")
    if fin.rms_px > rms_limit_px:
        reasons.append(f"Anflug passt nicht ({fin.rms_px:.1f}px)")
    if np.linalg.norm(fin.v_anchor) > MAX_BOUNCE_SPEED:
        reasons.append("unmöglich schnell")
    if fin.v_anchor[2] > -MIN_FALL_SPEED:
        reasons.append("Ball kommt nicht von oben")
    if fout is not None:
        if fout.rms_px > rms_limit_px:
            reasons.append(f"Absprung passt nicht ({fout.rms_px:.1f}px)")
        if fout.v_anchor[2] <= 0:
            reasons.append("Ball springt nicht hoch")
        if np.sign(fout.v_anchor[1]) != np.sign(fin.v_anchor[1]):
            reasons.append("Richtung kehrt um (eher Schlag)")
        elif np.any(np.array(_restitution(fin.v_anchor, fout.v_anchor)) > BOUNCE_KEEP_MAX):
            reasons.append("Ball wird schneller (eher Schlag)")
        elif np.dot(fin.v_anchor[:2], fout.v_anchor[:2]) < MAX_DEFLECTION_COS * np.hypot(*fin.v_anchor[:2]) * np.hypot(*fout.v_anchor[:2]):
            reasons.append("seitlicher Knick (eher Schlag)")
    ts = np.linspace(fin.t_lo, tb - 0.02, 8) if tb - 0.02 > fin.t_lo else np.array([])
    if len(ts):
        P, _ = fin.state_at(ts)
        if np.any(P[:, 2] < -0.05):
            reasons.append("Anflug unter dem Boden")
    return BounceCandidate(idx, tb, pb, fin, fout, not reasons, "; ".join(reasons))


def _closest_approach(fa: Flight, fb: Flight, t_lo: float, t_hi: float, n: int = 120):
    ts = np.linspace(t_lo, t_hi, n)
    Pa, _ = fa.state_at(ts)
    Pb, Vb = fb.state_at(ts)
    d = np.linalg.norm(Pa - Pb, axis=1)
    k = int(np.argmin(d))
    return ts[k], (Pa[k] + Pb[k]) / 2, Vb[k], d[k]


def analyze_track(cam: Camera, t: np.ndarray, uv: np.ndarray) -> TrackAnalysis:
    t = np.asarray(t, float)
    uv = clean_track(t, uv)
    kinks = detect_kinks(t, uv, w=int(round(5 * rate_factor(t))))

    cands: list[BounceCandidate] = []
    for k, idx in enumerate(kinks):
        c = test_bounce(cam, t, uv, idx)
        if c is not None:
            cands.append(c)
    bounces = [c for c in cands if c.ok]
    bounce_frames = {c.frame for c in bounces}

    events: list[BallEvent] = []
    for b in bounces:
        speed = float(np.linalg.norm(b.incoming.v_anchor) * 3.6)
        events.append(BallEvent(EventKind.BOUNCE, b.t, b.pos, speed, None, b.incoming.rms_px, b.frame))

    valid_t = t[~np.isnan(uv[:, 0])]
    for k, b in enumerate(bounces):
        if k == 0:
            # Erster Schlag (meist Aufschlag): frühester Startpunkt, ab dem die
            # Flugbahn bis zum 1. Aufsprung noch zu einer Bahn passt.
            # Rauschniveau aus allen bestätigten Aufsprung-Fits schätzen
            sigma = float(np.median([c.incoming.rms_px for c in bounces]))
            limit = max(1.3 * sigma, sigma + 0.4)
            # auch hinter Lücken: davor war oft nur der Ballwurf oder ein Fehltreffer zu sehen
            resumed = valid_t[1:][np.diff(valid_t) > 0.12]
            starts = [int(np.searchsorted(t, valid_t[0]))] + sorted(
                {i for i in kinks if t[i] < b.t - 0.05 and i not in bounce_frames}
                | {int(np.searchsorted(t, x)) for x in resumed if x < b.t - 0.15}
            )
            chosen = None
            for st in starts:
                tw, uw = _window(t, uv, st, b.frame)
                sel = tw < b.t
                f = fit_anchored(cam, tw[sel], uw[sel], b.t, b.pos)
                if f is not None and f.rms_px <= limit:
                    chosen = (st, f)
                    break
            st, fin = chosen if chosen else (starts[-1], b.incoming)
            t_hit = float(t[st])
            P, V = fin.state_at([t_hit])
            events.append(BallEvent(
                EventKind.HIT, t_hit, P[0], float(np.linalg.norm(V[0]) * 3.6), fin.spin_cl, fin.rms_px, st,
                metrics=shot_metrics(fin, t_hit, b.t),
            ))
            continue
        prev = bounces[k - 1]
        if np.sign(prev.pos[1]) == np.sign(b.pos[1]) or prev.outgoing is None:
            continue  # zweiter Aufsprung auf derselben Seite -> Punktende
        # Schlagzeit: Frames zwischen den Aufsprüngen gehören entweder zur
        # Bahn nach dem 1. oder zur Bahn vor dem 2. Aufsprung -> bester Split.
        tw, uw = _window(t, uv, prev.frame, b.frame)
        sel = (tw > prev.t) & (tw < b.t) & ~np.isnan(uw[:, 0])
        ts_, us_ = tw[sel], uw[sel]
        if len(ts_) < 8:
            continue
        fa, fb = prev.outgoing, b.incoming
        s_idx = None
        for _ in range(8):  # Split und Fits abwechselnd verbessern, bis sich nichts mehr ändert
            Pa, _ = fa.state_at(ts_)
            Pb, _ = fb.state_at(ts_)
            ea = np.fmin(np.linalg.norm(cam.project(Pa) - us_, axis=1), 30.0) ** 2  # fmin: entgleiste Bahn (NaN) zählt voll
            eb = np.fmin(np.linalg.norm(cam.project(Pb) - us_, axis=1), 30.0) ** 2
            cost = np.r_[0.0, np.cumsum(ea)] + np.r_[np.cumsum(eb[::-1])[::-1], 0.0]
            new_idx = int(np.argmin(cost[2:-2])) + 2  # min. 2 Frames je Seite
            if new_idx == s_idx:
                break
            s_idx = new_idx
            fa = fit_anchored(cam, ts_[:s_idx], us_[:s_idx], prev.t, prev.pos, init=fa) or fa
            fb = fit_anchored(cam, ts_[s_idx:], us_[s_idx:], b.t, b.pos, init=fb) or fb
        dt_f = float(np.median(np.diff(t)))
        t_hit, p_hit, v_hit, _ = _closest_approach(
            fa, fb, ts_[s_idx - 1] - dt_f, ts_[s_idx] + dt_f, n=40
        )
        events.append(BallEvent(
            EventKind.HIT, float(t_hit), p_hit, float(np.linalg.norm(v_hit) * 3.6), fb.spin_cl, fb.rms_px,
            metrics=shot_metrics(fb, float(t_hit), b.t),
        ))
    events.sort(key=lambda e: e.t)
    return TrackAnalysis(events, cands, kinks)
