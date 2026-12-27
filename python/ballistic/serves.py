"""Aufschläge in der Ballspur finden – und damit, wann ein Punkt beginnt und von welcher Seite.

Ein Aufschlag startet als einziger Schlag rund 2,8 m hoch über der Grundlinie und fliegt von dort fast ohne Anstieg ins
schräg gegenüberliegende Aufschlagfeld. Grundschläge starten tief und steigen erst. Deshalb wird für jedes Bild geprüft:
Lässt sich die Spur ab hier als Flug erklären, der über einer Grundlinie in Aufschlaghöhe beginnt und beim Aufschlagfeld
landet? Weil der Startpunkt längs bekannt ist, bleibt nur das Tempo offen; damit steht die Entfernung in jedem Bild fest,
und der Rest ist eine lineare Ausgleichsrechnung. Der Ballwurf muss dafür nicht zu sehen sein.

Nur numpy (Vorlage für den Kotlin-Port).
"""
from __future__ import annotations

from dataclasses import dataclass, replace
from typing import Callable, Optional, Sequence

import numpy as np

from .arcs import level_rays
from .camera import Camera
from .court import BALL_RADIUS, HALF_LENGTH, SERVICE_LINE_Y, SINGLES_HALF_WIDTH, CourtHalf, Side
from .physics import CD, G, K_AIR

CONTACT_IN = 0.3  # m; Treffpunkt so weit vor der Grundlinie
HEIGHT, HEIGHT_SD = 2.75, 0.25  # m; Treffhöhe
HEIGHT_RANGE = (2.1, 3.5)
MAX_X = 5.0  # m; weiter außen schlägt niemand auf
SPEEDS = np.arange(17.0, 64.0, 1.5)  # m/s längs beim Abflug
LATE = np.arange(0.0, 0.31, 1 / 30)  # s; so lange nach dem Treffen darf die Spur erst einsetzen
LATE_S = 0.1  # s; meist ist der Ball vom Treffen an zu sehen
SLOPE_SD = 0.12  # Abflugwinkel auf/ab (Tangens), Mittel aus Tempo und Landung im Aufschlagfeld
SPIN_SD = 0.35  # Auf-/Abtrieb in Vielfachen der Schwerkraft
SPAN = 0.55  # s Spur, die ohne Aufsprung höchstens angepasst wird
SPAN_BOUNCE = 1.1  # s; so spät springt ein langsamer Aufschlag auf
GROUND_SD = 0.25  # m
SLOW = 20.0  # m/s; langsamer schlägt kaum jemand auf
MIN_SPAN = 0.2  # s
MAX_GAP = 0.2  # s; vor dem Netzband verschwindet der Ball manchmal
MIN_POINTS = 6
MIN_MOVE = 25.0  # px
NOISE_PX = 1.2  # bei 1920 px Bildbreite
MAX_RMS = 2.2  # in NOISE_PX
TOSS = 1.0  # s; so lange vor dem Treffen verlässt der Ball die Hand
TOSS_SIDE = 1.6  # m; so weit neben dem Treffpunkt wird er hochgeworfen
TOSS_HIGH = 2.5  # m; höher über dem Treffpunkt ist kein Ballwurf, sondern ein Lob (echte Aufschläge: höchstens 1,2 m)
RUNNING, RUNNING_COST = 3.0, 10.0  # s seit dem letzten Schlag; Aufschlag auf die Kosten, wenn der Ballwechsel läuft
SIDESTEP = 4.0  # s; so schnell schlägt niemand von der anderen Hälfte noch einmal auf: Das war ein hoher Ball im Ballwechsel
APPROACH = 2.5  # s; so lange vor einem echten Schlag im Ballwechsel war der Ball schon zu sehen
SURE_TOSS = 8  # Bilder, gerechnet mit 30 je Sekunde
RUN_UP = 0.4  # s; so kurz nach einem Schnitt kann noch kein Ball angeflogen und zurückgeschlagen sein
AFTER_CUT, OPENING = 2.5, 0.3  # s nach einem Schnitt ist der erste Schlag meist der Aufschlag; so viel zählt ein Anflug dann noch
HIGH_TOSS = 1.7  # s; länger ist kein Ballwurf in der Luft
MIN_HIGH_TOSS = 0.7  # s; nur so lange Würfe verraten sich durch Steigen und Fallen
TOSS_RMS = 0.1  # m neben der Wurfparabel
TOSS_MISS = 0.8  # m; so weit über oder unter dem Treffpunkt darf sie enden
SMOOTH_PX = 2.6  # bei 1920 px Bildbreite; echte Aufschläge knicken beim Treffen um mehr ab
SMOOTH_COST = 4.0  # je Bild Anflug, wenn die Bahn glatt durch den Treffpunkt läuft (sonst 1)
MAX_COST = 11.0
NET_BALL = 1.2  # m; tiefer kommt am Netz nur ein Ball an, der hineingeht oder es streift
SAME_LANDING = 0.1215  # s; liegt absichtlich zwischen den Rasterpunkten, sonst entscheidet die Rundung
K = K_AIR * CD


@dataclass
class Serve:
    t: float
    side: Side  # Seite des Aufschlägers
    half: CourtHalf  # von welcher Hälfte aus aufgeschlagen wird
    pos: np.ndarray  # Treffpunkt
    landing: np.ndarray  # x, y der Landung ohne Netz
    t_landing: float
    speed_kmh: float  # Abflug
    cost: float  # kleiner = passt besser
    toss: int = 0  # Bilder (gerechnet mit 30 je Sekunde), in denen der Ballwurf zu sehen ist
    incoming: int = 0  # Bilder, in denen kurz davor ein Ball angeflogen kommt (dann war es kein Aufschlag)
    smooth: bool = False  # Bahn läuft ohne Knick durch den Treffpunkt: Der Ball war schon unterwegs
    high_toss: bool = False  # Der Ballwurf ist vom Steigen bis zum Fallen zu sehen
    at_net: float = np.nan  # m; Höhe der Bahn am Netz
    heard: bool = False  # t kommt aus dem Schlagton, genauer als im Bild
    inferred: bool = False  # Weder Flugbahn noch Schlag gemessen, nur aus Standort und Return erschlossen: kein Tempo, kein In/Out
    fits_from: Callable[[float], bool] = lambda _: False  # Passt die gesehene Bahn auch, wenn schon zu dieser Zeit getroffen wurde?


def half_of(x: float, side: Side) -> CourtHalf:
    """Hinter der Grundlinie rechts der Mitte (aus Sicht des Aufschlägers) = Einstand."""
    right = x > 0 if side is Side.NEAR else x < 0
    return CourtHalf.DEUCE if right else CourtHalf.AD


def _per_frame(t: np.ndarray) -> int:
    """So viele Bilder der Spur zählen wie eines bei 30 Bildern/s: Sonst sähe derselbe Ballwurf bei 60 Bildern/s doppelt so lang aus."""
    return 1 if len(t) < 2 else max(1, int((len(t) - 1) / (t[-1] - t[0]) / 30 + 0.5))


def _start(t: np.ndarray, uv: np.ndarray, idx: np.ndarray, m: int, px: float) -> bool:
    """Beginnt an idx[m] ein neues Flugstück? Falsch, wenn die Punkte davor auf derselben glatten Bahn liegen."""
    r = _per_frame(t)
    a, b = idx[max(0, m - 4 * r) : m], idx[m : m + 7 * r]
    a = a[t[a] > t[idx[m]] - 0.15]
    if len(a) < 2 or len(b) < 5:
        return True
    A = np.vander(t[b] - t[b[0]], 3)
    c, *_ = np.linalg.lstsq(A, uv[b], rcond=None)
    miss = np.linalg.norm(np.vander(t[a] - t[b[0]], 3) @ c - uv[a], axis=1)
    return float(np.median(miss)) > 6.0 * px


def _solve(A: np.ndarray, y: np.ndarray, w: np.ndarray, prior: np.ndarray, mean: np.ndarray) -> np.ndarray:
    """Gewichtete lineare Ausgleichsrechnung für viele Fälle zugleich; prior = 1/Streuung² je Unbekannter."""
    N = np.einsum("gni,gn,gnj->gij", A, w, A) + np.diag(prior)
    return np.linalg.solve(N, (np.einsum("gni,gn,gn->gi", A, w, y) + prior * mean)[..., None])[..., 0]


def _fit(cam: Camera, t: np.ndarray, U: np.ndarray, W: np.ndarray, s: int, noise: float, bounced: bool, lates=LATE) -> Optional[Serve]:
    """Beste Aufschlagbahn durch diese Punkte. s = +1: Aufschläger hinten. bounced: Der letzte Punkt ist der Aufsprung.
    lates: so lange nach dem Treffen kann die Spur einsetzen."""
    c, y0 = cam.center, s * (HALF_LENGTH - CONTACT_IN)
    v, late = (g.ravel() for g in np.meshgrid(SPEEDS, lates, indexing="ij"))
    x = t[None, :] - t[0] + late[:, None]
    run = np.log1p(K * v[:, None] * x) / K  # Weg längs mit Luftwiderstand
    depth = y0 - s * run - c[1]
    X, Z, w = U * depth + c[0], W * depth + c[2], 1 / (noise * depth) ** 2
    one = np.ones_like(run)
    qx = _solve(np.stack([one, run], -1), X, w, np.array([1e-4, 1e-4]), np.zeros(2))
    wz = w
    if bounced:  # dort ist der Ball am Boden; zwischen zwei Bildern fällt er bis zu 0,3 m
        Z, wz = Z.copy(), w.copy()
        Z[:, -1], wz[:, -1] = BALL_RADIUS, GROUND_SD**-2
    qz = _solve(np.stack([one, run, -0.5 * G * x * x], -1), Z, wz, np.array([HEIGHT_SD**-2, SLOPE_SD**-2, SPIN_SD**-2]), np.array([HEIGHT, -0.05, 1.0]))
    rx = X - qx[:, :1] - qx[:, 1:] * run
    rz = Z - qz[:, :1] - qz[:, 1:2] * run + 0.5 * G * qz[:, 2:] * x * x
    rms = np.sqrt((rx**2 * w + rz**2 * wz).mean(1) / 2)
    # Landung: Höhe 0 auf der Zeitachse suchen
    T = np.arange(0.2, 1.6, 0.02)
    R = np.log1p(K * v[:, None] * T) / K
    H = qz[:, :1] + qz[:, 1:2] * R - 0.5 * G * qz[:, 2:] * T * T
    k = np.where((H < 0).any(1), (H < 0).argmax(1), len(T) - 1)
    g = np.arange(len(v))
    lx, ly = qx[:, 0] + qx[:, 1] * R[g, k], s * (HALF_LENGTH - CONTACT_IN - R[g, k])  # s*ly < 0: hinter dem Netz
    out_y = np.maximum(-s * ly - SERVICE_LINE_Y, 0) + np.maximum(s * ly, 0)
    cross = -np.sign(qx[:, 0]) * lx  # > 0: andere Seite der Mitte
    out_x = np.maximum(cross - SINGLES_HALF_WIDTH, 0) + np.maximum(-cross, 0)
    cost = (
        (rms * rms - 1).clip(0) * 6
        + ((qz[:, 0] - HEIGHT) / HEIGHT_SD) ** 2
        + ((qz[:, 2] - 1) / SPIN_SD) ** 2
        + (out_x / 0.8) ** 2
        + (out_y / 1.0) ** 2
        + ((SLOW - v) / 2.5).clip(0) ** 2
    )
    choice = cost + late / LATE_S
    bad = (rms > MAX_RMS) | (qz[:, 0] < HEIGHT_RANGE[0]) | (qz[:, 0] > HEIGHT_RANGE[1]) | (np.abs(qx[:, 0]) > MAX_X)
    b = int(np.argmin(np.where(bad, np.inf, choice)))
    if bad[b]:
        return None
    side = Side.FAR if s > 0 else Side.NEAR
    t0 = float(t[0] - late[b])
    to_net = HALF_LENGTH - CONTACT_IN
    at_net = float(qz[b, 0] + qz[b, 1] * to_net - 0.5 * G * qz[b, 2] * (np.expm1(K * to_net) / (K * v[b])) ** 2)
    return Serve(t0, side, half_of(float(qx[b, 0]), side), np.array([qx[b, 0], y0, qz[b, 0]]),
                 np.array([lx[b], ly[b]]), t0 + float(T[k[b]]), float(v[b] * np.sqrt(1 + qx[b, 1] ** 2 + qz[b, 1] ** 2) * 3.6), float(cost[b]), at_net=at_net)


def _refit(cam: Camera, t: np.ndarray, U: np.ndarray, W: np.ndarray, s: int, noise: float, tries) -> Callable[[float], bool]:
    """tries: Stücke der Bahn und ob sie mit dem Aufsprung enden. Eines, das passt, genügt: Welches es ist, hängt von der Zeit des Treffens ab."""
    def fits(t0: float) -> bool:
        for q, down in tries:
            if len(q) < MIN_POINTS or t[q[-1]] - t[q[0]] < MIN_SPAN:
                return False
            f = _fit(cam, t[q], U[q], W[q], s, noise, down, np.array([t[q[0]] - t0]))
            if f is not None and f.cost <= MAX_COST:
                return True
        return False

    return fits


def _before(cam: Camera, t: np.ndarray, uv: np.ndarray, c: Serve, cuts) -> tuple[int, int]:
    """Was tat der Ball vor dem Treffen? Beim Aufschlag ist er in der letzten halben Sekunde über dem Treffpunkt (Wurf),
    beim Grundschlag kommt er angeflogen: von der Seite, von unten oder als Lob von weit oben. Ergebnis: Bilder dafür, Bilder dagegen."""
    cut = max((x for x in cuts if x <= c.t), default=-np.inf)
    k = np.nonzero((t > max(c.t - TOSS, cut)) & (t < c.t - 0.05) & ~np.isnan(uv[:, 0]))[0]
    if not len(k):
        return 0, 0
    metre = cam.focal_px / abs(c.pos[1] - cam.center[1])
    d = (uv[k] - cam.project(c.pos[None])[0]) / metre  # Meter neben / unter dem Treffpunkt
    late = t[k] > c.t - 0.6
    toss = (np.abs(d[:, 0]) < TOSS_SIDE) & (~late | (d[:, 1] < 0.4)) & (d[:, 1] > -TOSS_HIGH)
    moving = np.array([np.ptp(d[np.abs(t[k] - t[i]) < 0.1], axis=0).max() > 0.15 for i in k])  # sonst liegt da ein Ball
    other = k[~toss & moving]
    if len(other):  # der Ball muss es bis zum Schläger schaffen; sonst folgte die Spur einem anderen
        last = np.nonzero(k == other[-1])[0][0]
        if np.hypot(*d[last]) > 45.0 * (c.t - t[other[-1]]) + 0.5:
            other = other[:0]
    r = _per_frame(t)
    return int((toss & late).sum()) // r, (len(other) + r - 1) // r


def _high_toss(cam: Camera, t: np.ndarray, uv: np.ndarray, c: Serve, cuts) -> bool:
    """Steigt und fällt der Ball vor dem Treffen an derselben Stelle, und zwar mit der Erdbeschleunigung? Dann hat ihn der
    Aufschläger hochgeworfen, auch wenn er zwischendurch oben aus dem Bild fliegt. Bei hohen Würfen vergehen bis zum Treffen
    fast 1,5 s; das Hochwerfen selbst sieht dann wie ein Schlag aus. Die Bahn muss auch beim Treffpunkt ankommen, sonst war es
    ein hoher Ball im Ballwechsel."""
    cut = max((x for x in cuts if x <= c.t), default=-np.inf)
    k = np.nonzero((t > max(c.t - HIGH_TOSS, cut)) & (t < c.t - 0.02) & ~np.isnan(uv[:, 0]))[0]
    metre = cam.focal_px / abs(c.pos[1] - cam.center[1])
    d = (uv[k] - cam.project(c.pos[None])[0]) / metre  # Meter neben / unter dem Treffpunkt
    for m in range(len(k) - SURE_TOSS * _per_frame(t) + 1):  # davor kann er den Ball noch aufgetippt haben
        x = t[k[m:]] - t[k[m]]
        if c.t - t[k[m]] < MIN_HIGH_TOSS:
            return False
        if np.any(np.abs(d[m:, 0]) > TOSS_SIDE):
            continue
        f = np.polyfit(x, -d[m:, 1], 2)
        if f[1] < 1 or not 0.8 <= -2 * f[0] / G <= 1.2:  # steigt anfangs, fällt wie ein Ball in dieser Entfernung
            continue
        if abs(np.polyval(f, c.t - t[k[m]])) <= TOSS_MISS and np.sqrt(((np.polyval(f, x) + d[m:, 1]) ** 2).mean()) < TOSS_RMS:
            return True
    return False


def _smooth(cam: Camera, t: np.ndarray, uv: np.ndarray, t0: float) -> bool:
    """Läuft die Spur ohne Knick durch t0? Ein von unten kommender Grundschlag kreuzt irgendwann die Aufschlaghöhe und
    sieht ab dort wie ein Aufschlag aus; getroffen wurde er aber schon vorher."""
    k = np.nonzero((np.abs(t - t0) < 0.22) & ~np.isnan(uv[:, 0]))[0]
    n = int((t[k] < t0 - 0.01).sum())
    if n < 3 or len(k) - n < 3:
        return False
    A = np.vander(t[k] - t0, 4)
    c, *_ = np.linalg.lstsq(A, uv[k], rcond=None)
    return float(np.sqrt(((A @ c - uv[k]) ** 2).sum(1).mean())) < SMOOTH_PX * cam.width / 1920


def serve_candidates(cam: Camera, t: np.ndarray, uv: np.ndarray, cuts=(), max_cost: float = MAX_COST) -> list[Serve]:
    """Alle Stellen der Spur, die ein Aufschlag sein können, je Stelle nur die beste. cuts: Schnitte im Video (Zeit)."""
    t, uv = np.asarray(t, float), np.asarray(uv, float)
    idx = np.nonzero(~np.isnan(uv[:, 0]))[0]
    if len(idx) < MIN_POINTS:
        return []
    U, W = np.full(len(t), np.nan), np.full(len(t), np.nan)
    U[idx], W[idx] = level_rays(cam, uv[idx])
    px, noise = cam.width / 1920, NOISE_PX * cam.width / 1920 / cam.focal_px
    cuts, c, found = np.sort(np.asarray(cuts, float)), cam.center, []
    for m in range(len(idx) - MIN_POINTS + 1):
        i = idx[m]
        ends = []
        for s in (1, -1):
            d = s * (HALF_LENGTH - CONTACT_IN) - c[1]
            if d > 1 and HEIGHT_RANGE[0] - 1.6 < W[i] * d + c[2] < HEIGHT_RANGE[1] + 2.0 * (s < 0) and abs(U[i] * d + c[0]) < MAX_X + 1:
                ends.append(s)
        if not ends or not _start(t, uv, idx, m, px):
            continue
        n = m + 1
        while n < len(idx) and t[idx[n]] - t[idx[n - 1]] < MAX_GAP and t[idx[n]] - t[i] <= SPAN_BOUNCE + 0.15 and not np.any((cuts > t[i]) & (cuts <= t[idx[n]])):
            n += 1
        k = idx[m:n]
        low = int(np.argmax(uv[k, 1]))  # tiefster Punkt im Bild: danach ist er aufgesprungen
        after, k = k[low + 1 : low + 4], k[: low + 1]
        bounced = len(after) >= 2 and uv[after[-1], 1] < uv[k[-1], 1] - 4 * px and 0.3 < t[k[-1]] - t[i] <= SPAN_BOUNCE
        tries = [(k, True, 0.0), (k[:-1], True, 0.0)] if bounced else []  # aufgesprungen ist er dort oder kurz vorher
        for span in (SPAN, 0.4, 0.3):  # ein Ball ins Netz passt nur auf dem ersten Stück
            tries.append((k[t[k] - t[i] <= span + 1e-9], False, 6 * (1 - span / SPAN) + 3 * bounced))
        worse = False  # ein längeres Stück passte, aber zu schlecht
        for q, down, extra in tries:
            if len(q) < MIN_POINTS or t[q[-1]] - t[i] < MIN_SPAN:
                break
            if np.ptp(uv[q], axis=0).max() < MIN_MOVE * px:  # der hochgeworfene Ball steht fast still
                continue
            fits = [f for f in (_fit(cam, t[q], U[q], W[q], s, noise, down) for s in ends) if f]
            if fits:
                best = min(fits, key=lambda f: f.cost)
                best.fits_from = _refit(cam, t, U, W, 1 if best.side is Side.FAR else -1, noise, [x[:2] for x in tries])
                best.cost += extra
                if best.cost <= max_cost and (not worse or best.at_net < NET_BALL):
                    found.append(best)
                    break
                worse = True  # vielleicht, weil der Ball im Netz landete: Dann passt ein kürzeres Stück
    out: list[Serve] = []
    for f in sorted(found, key=lambda f: f.cost):
        if all(abs(f.t - o.t) > 1.0 for o in out):
            # Dieselbe Flugbahn passt oft auch ab einem späteren Bild. Getroffen wurde am Anfang der Spur.
            # Läuft sie glatt durch das spätere Bild, ist das sicher, auch wenn sie ab dem früheren schlechter passt.
            limit = MAX_COST if _smooth(cam, t, uv, f.t) else f.cost + 5
            same = [g for g in found if f.t - 0.35 < g.t < f.t and g.side is f.side and abs(g.t_landing - f.t_landing) < SAME_LANDING and g.cost < limit]
            f = min(same, key=lambda g: g.t, default=f)
            f.toss, f.incoming = _before(cam, t, uv, f, cuts)
            f.smooth = _smooth(cam, t, uv, f.t)
            f.high_toss = not f.smooth and _high_toss(cam, t, uv, f, cuts)  # glatt: Lobs steigen und fallen genauso
            out.append(f)
    return sorted(out, key=lambda f: f.t)


def _running(t: np.ndarray, seen: np.ndarray, serve: Serve, hit: float, side: Side, cut: float) -> bool:
    """Beweist ein Schlag zur Zeit hit, dass der Ballwechsel beim Aufschlag noch läuft? Zwischen den Punkten entstehen
    Scheinschläge, wenn jemand den Ball zuspielt oder auftippt. cut: letzter Schnitt vor dem Aufschlag."""
    if hit <= max(serve.t - RUNNING, cut + RUN_UP):
        return False
    # derselbe Spieler: Bis 1 s davor kann es der Ballwurf sein, der als Schlag gezählt wurde
    if hit >= serve.t - (1.0 if side is serve.side else 0.5):
        return False
    # Im Ballwechsel kam der Ball vor dem Schlag angeflogen; gleich nach einem Schnitt springt er nur
    return bool(np.any(seen & (t > max(hit - APPROACH, cut)) & (t < hit - 0.1)))


def find_serves(cam: Camera, t: np.ndarray, uv: np.ndarray, hits=(), cuts=(), suspected=()) -> list[Serve]:
    """Aufschläge der ganzen Spur. hits: alle Schläge als (Zeit, Seite); wurde eben erst geschlagen, läuft der
    Ballwechsel noch. suspected: mögliche Schnitte, an denen eine Pause fehlen kann (zerteilen die Spur nicht)."""
    return choose_serves(serve_candidates(cam, t, uv, cuts), t, uv, hits, cuts, suspected)


def choose_serves(candidates: list[Serve], t: np.ndarray, uv: np.ndarray, hits=(), cuts=(), suspected=(),
                  accept: Callable[[Serve], bool] = lambda _: True) -> list[Serve]:
    """Welche der Stellen sind Aufschläge? accept: weitere Bedingung, etwa dass der Treffer zu hören ist (shots.py). Was daran
    scheitert, verdrängt auch keinen Aufschlag kurz danach."""
    breaks = np.sort(np.r_[np.asarray(cuts, float), np.asarray(suspected, float)])
    t = np.asarray(t, float)
    seen = ~np.isnan(np.asarray(uv, float)[:, 0])
    out: list[Serve] = []
    for c in candidates:
        cut = max((b for b in breaks if b <= c.t), default=-np.inf)
        # Vor einem hohen Ballwurf wurde nicht eben noch geschlagen, das war der Wurf selbst
        running = not c.high_toss and any(_running(t, seen, c, h, side, cut) for h, side in hits)
        running |= any(max(c.t - RUNNING, cut) < o.t for o in out)  # so schnell folgt kein zweiter Aufschlag
        last = out[-1] if out else None
        if last and last.side is c.side and last.half is not c.half and last.t > max(c.t - SIDESTEP, cut):
            continue
        # Ballwurf lange gesehen: Der Schlag davor war wohl keiner. Ohne Knick beim Treffen war es aber kein Wurf, sondern ein Lob
        sure = c.toss >= SURE_TOSS and not c.incoming and not c.smooth
        # Kurz nach einem Schnitt kann noch kein Ball angeflogen kommen, wenn der Gegner seither keinen geschlagen hat: Das ist der Ballwurf
        hard = max((b for b in cuts if b <= c.t), default=-np.inf)
        opening = c.t - hard < AFTER_CUT and not any(side is not c.side and hard < h < c.t for h, side in hits)
        flying = c.incoming * (SMOOTH_COST if c.smooth else 1.0) * (OPENING if opening else 1.0)
        if c.cost + flying + RUNNING_COST * running * (0.4 if sure else 1.0) <= MAX_COST and accept(c):
            out.append(c)
    return out


JUMP, JUMP_AROUND = 1.4, 3  # Schwelle; Bilder davor und danach
JUMP_STRONG, JUMP_LOCAL = 0.002, 8.0  # Sockel: Anteil der Pixel, Helligkeitsstufen
OVERHEAD = 3.0  # m; so hoch über dem Boden hinter der Grundlinie gegenüber spielt sich noch etwas ab
LEADS, LEAD_SHARE = 5, 0.6  # in so vielen Stücken, und diesem Anteil davon, muss kurz nach dem Schnitt ein Aufschlag kommen
LEAD_MAX, LEAD_SLACK = 4.0, 1.1  # s; so spät höchstens, und so weit darf es vom üblichen Vorlauf abweichen
MIN_STRETCH = 2.5  # s; kürzere Stücke zwischen zwei Schnitten sagen nichts
RETURN = (0.6, 3.0)  # s nach dem Aufschlag schlägt der Gegner zurück
SERVE_SIDE, RETURN_SIDE = 0.3, 1.0  # m neben der Mitte; erst dann verrät der Ball beim Aufschlag oder beim Return die Hälfte


def _across(cam: Camera, t: np.ndarray, uv: np.ndarray, lo: float, hi: float, side: Side) -> float:
    """Wie weit rechts (x) war der Ball in dieser Zeit, wenn er über der Grundlinie dieser Seite war? nan: nicht zu sehen."""
    k = np.nonzero((t >= lo) & (t <= hi) & ~np.isnan(uv[:, 0]))[0]
    if not len(k):
        return np.nan
    y = (1 if side is Side.FAR else -1) * (HALF_LENGTH - CONTACT_IN)
    return float(np.median(level_rays(cam, uv[k])[0] * (y - cam.center[1]) + cam.center[0]))


def _serve_at(cam: Camera, t: np.ndarray, uv: np.ndarray, hit: float, side: Side, hits, last: Optional[Serve]) -> Serve:
    """Aufschlag, von dem nur der Schlag bekannt ist. Die Hälfte sagt der Ball beim Treffen, sonst der Return, sonst der Punkt davor."""
    x = _across(cam, t, uv, hit - 0.35, hit + 0.12, side)
    half = half_of(x, side) if abs(x) > SERVE_SIDE else None
    if half is None:
        back = next((h for h, s in hits if s is not side and hit + RETURN[0] < h < hit + RETURN[1]), None)
        z = np.nan if back is None else _across(cam, t, uv, back - 0.25, back + 0.05, side.other)
        half = half_of(-z, side) if abs(z) > RETURN_SIDE else CourtHalf.DEUCE if last is None or last.half is CourtHalf.AD else CourtHalf.AD
    pos = np.array([0.0 if np.isnan(x) else x, (1 if side is Side.FAR else -1) * (HALF_LENGTH - CONTACT_IN), HEIGHT])
    return Serve(hit, side, half, pos, np.zeros(2), hit, 0.0, MAX_COST)


# Standort beim Aufschlag, |x| [m] vor dem Treffen: Der Aufschläger steht nah an der Mitte, der Rückschläger weit außen, beide auf der Seite
# der Hälfte, von der aufgeschlagen wird. An vier geschnittenen Videos (356 Punkte) lagen dazwischen kaum welche.
SERVER_X, RECEIVER_X = (1.3, 0.6), (3.4, 0.5)
STRAY = 0.1  # so oft ist es jemand anderes, oder er steht woanders
WIDEST = 5.5  # m; weiter außen wartet niemand auf den Aufschlag
SAW_SERVE, SAW_MAYBE, SAW_RALLY, SAW_HALF = 2.5, 1.0, 0.7, 1.0  # so viel zählt der Ball: Aufschlag, unsichere Stelle, wer danach schlägt, Hälfte
NEXT_HALF, SAME_HALF = 0.8, 0.15  # von einem Stück zum nächsten bei gleicher Aufschlagseite; gleich bleibt die Hälfte beim 2. Aufschlag oder im neuen Spiel
NEW_SIDE, NEW_SIDE_AD = 0.1, 0.04  # die Aufschlagseite wechselt mit einem neuen Spiel, das auf der Einstandseite beginnt; im Tiebreak auch auf der anderen
CLEAR = 0.9  # so wahrscheinlich müssen Seite und Hälfte sein, damit sie gelten
STANDS_KNOWN = 0.5  # in so vielen Stücken muss mindestens ein Spieler zu sehen sein
Stands = Callable[[float, float, Side], Optional[float]]  # (von, bis, Seite) -> x der Füße [m], None: nicht zu sehen
OPENINGS = [(side, half) for side in (Side.NEAR, Side.FAR) for half in (CourtHalf.DEUCE, CourtHalf.AD)]


def stance(stands: Stands, lo: float, hi: float) -> dict:
    """Wie gut passt der Standort beider Spieler zu jeder Aufschlagseite und Hälfte? Logarithmus der Wahrscheinlichkeit, 0: nichts zu sehen."""
    def density(x, m, sd):
        return (1 - STRAY) * np.exp(-0.5 * ((x - m) / sd) ** 2) / (sd * np.sqrt(2 * np.pi)) + STRAY / (2 * WIDEST)

    out = dict.fromkeys(OPENINGS, 0.0)
    for at in Side:
        x = stands(lo, hi, at)
        if x is None or abs(x) > WIDEST:
            continue
        for side, half in OPENINGS:  # hinten ist die Einstandseite links im Bild, beim Aufschlagen wie beim Zurückschlagen
            away = x * (1 if (at is Side.NEAR) == (half is CourtHalf.DEUCE) else -1)
            out[side, half] += float(np.log(density(away, *(SERVER_X if at is side else RECEIVER_X))))
    return out


def _likely_order(seen: Sequence[dict]) -> list[dict]:
    """Aufschlagseite und Hälfte aller Stücke gemeinsam: je Stück die Wahrscheinlichkeit jeder Möglichkeit (vorwärts und rückwärts gerechnet)."""
    def step(a, b):
        if a[0] is b[0]:
            return NEXT_HALF if a[1] is not b[1] else SAME_HALF
        return NEW_SIDE if b[1] is CourtHalf.DEUCE else NEW_SIDE_AD

    def norm(d):
        total = sum(d.values())
        return {z: p / total for z, p in d.items()}

    own = [norm({z: float(np.exp(v - max(e.values()))) for z, v in e.items()}) for e in seen]
    ahead = [own[0]]
    for e in own[1:]:
        ahead.append(norm({z: e[z] * sum(ahead[-1][y] * step(y, z) for y in OPENINGS) for z in OPENINGS}))
    back, out = dict.fromkeys(OPENINGS, 1.0), []
    for e, f in zip(reversed(own), reversed(ahead)):
        out.append(norm({z: f[z] * back[z] for z in OPENINGS}))
        back = norm({y: sum(step(y, z) * e[z] * back[z] for z in OPENINGS) for y in OPENINGS})
    return out[::-1]


def _stretches(t: np.ndarray, serves: list[Serve], cuts: Sequence[float]):
    """Stücke zwischen den Schnitten, je Stück der erste Aufschlag, und der übliche Vorlauf vom Schnitt bis dahin. None: Hier ist nicht zwischen den
    Punkten geschnitten."""
    stretches = [(a, b) for a, b in zip(cuts, [*cuts[1:], float(t[-1])]) if b - a > MIN_STRETCH]
    first = [next((s for s in serves if a <= s.t < b), None) for a, b in stretches]
    leads = [s.t - a for s, (a, _) in zip(first, stretches) if s is not None and s.t - a < LEAD_MAX]
    if len(leads) < max(LEADS, LEAD_SHARE * len(stretches)):
        return None
    return stretches, first, float(np.median(leads))


def after_cuts(cam: Camera, t: np.ndarray, uv: np.ndarray, serves: list[Serve], candidates: list[Serve], hits=(), cuts=(),
               accept: Callable[[Serve], bool] = lambda _: True, stands: Optional[Stands] = None) -> list[Serve]:
    """In Videos, bei denen die Zeit zwischen den Punkten herausgeschnitten ist, kommt der Aufschlag nach jedem Schnitt etwa gleich
    spät. Diesen Vorlauf verraten die gefundenen Aufschläge. Fehlt in einem Stück einer, wird er dort gesucht, wo er sein müsste:
    erst unter den Stellen, die choose_serves zu unsicher waren, dann beim ersten Schlag dessen, der aufschlagen müsste. Was danach
    ohne neuen Schnitt von der anderen Seite kommt oder ein hoher Ball ist, war kein Aufschlag. Sonst bleibt alles, wie es war.
    stands: Wo stehen die Spieler? Damit steht je Stück fest, wer von welcher Hälfte aufschlägt, auch wenn der Ball fehlt."""
    cuts, t = sorted(float(c) for c in cuts), np.asarray(t, float)
    found_in = _stretches(t, serves, cuts)
    if found_in is None:
        return serves
    stretches, first, lead = found_in
    out = list(serves)
    order = _who_serves(stretches, serves, candidates, hits, lead, stands)
    # Kommt der erste Aufschlag später und hat der Gegner vorher schon geschlagen, wurde der richtige übersehen
    opening: list[Optional[Serve]] = [
        s if s is not None and (abs(s.t - a - lead) <= LEAD_SLACK or not any(side is not s.side and a + RUN_UP < h < s.t for h, side in hits)) else None
        for s, (a, _) in zip(first, stretches)]
    known = [z is not None for z in order]
    for k, z in enumerate(order):  # Der Rückschläger war es nicht
        if z is not None and (opening[k] is None or opening[k].side is not z[0]):
            # Stehen beide vor einem späteren Aufschlag noch wie am Anfang, war vorher kein Ballwechsel, nur Ball auftippen
            opening[k] = next((s for s in serves if stretches[k][0] <= s.t < stretches[k][1] and s.side is z[0] and _waiting(stands, s, stretches[k][0], z[1])), None)
    for k, (a, b) in enumerate(stretches):
        lo, hi = a + max(RUN_UP, lead - LEAD_SLACK), min(b, a + lead + LEAD_SLACK)
        if opening[k] is None:
            before = next((s for s in reversed(opening[:k]) if s is not None), None)
            after = next((s for s in opening[k + 1 :] if s is not None), None)
            agreed = known[k] or before is not None and after is not None and before.side is after.side  # dazwischen wechselt der Aufschläger nicht
            side = order[k][0] if known[k] else before.side if agreed else None if first[k] is None else first[k].side
            miss = lambda c: c.cost + OPENING * c.incoming  # noqa: E731
            found = [c for c in candidates if lo <= c.t <= hi and miss(c) <= MAX_COST and (side is None or c.side is side) and accept(c)]
            if found:
                opening[k] = min(found, key=lambda c: miss(c) + 2 * abs(c.t - a - lead))
            elif side is not None:
                own = [(h, s) for h, s in hits if a <= h < b]
                hit = next((h for h, s in own if s is side and (a + RUN_UP if agreed else lo) <= h <= hi
                            and any(s2 is not side and h + RETURN[0] < h2 < h + RETURN[1] for h2, s2 in own)), None)
                last = max((s for s in out if s.t < a), key=lambda s: s.t, default=None)
                new = None if hit is None else _serve_at(cam, t, uv, hit, side, own, last)
                opening[k] = new if new is not None and accept(new) else None
            if opening[k] is None and agreed and (first[k] is None or known[k]):
                # Diesmal ließ sich der Aufschläger Zeit. Seine Seite ist bekannt, also ist es die beste Stelle im ganzen Stück
                found = [c for c in candidates if a + RUN_UP <= c.t < b and miss(c) <= MAX_COST and c.side is side and accept(c)
                         and (not known[k] or _waiting(stands, c, a, order[k][1]))]
                opening[k] = min(found, key=miss, default=None)
            if opening[k] is None and known[k]:
                # Wer aufschlägt, ist sicher, der Schlag selbst aber nicht zu sehen: vor dem Return, sonst nach dem üblichen Vorlauf
                back = next((h for h, s in hits if a + RUN_UP + RETURN[0] < h < b and s is not side), None)
                if back is not None:
                    at = back - TO_RETURN if abs(back - TO_RETURN - a - lead) <= LEAD_SLACK else a + lead
                    last = max((s for s in out if s.t < a), key=lambda s: s.t, default=None)
                    opening[k] = replace(_serve_at(cam, t, uv, max(a + RUN_UP, at), side, hits, last), inferred=True)
            if opening[k] is not None and all(s is not opening[k] for s in out):
                out.append(opening[k])
        s = opening[k]
        if s is not None:
            if known[k]:
                # In einem langen Stück stecken vielleicht unbemerkte Schnitte, dann stammt der Standort noch von davor
                rally = lambda c: b - a < NEXT_SERVE and s.t < c.t < b and _moving(stands, c, a)  # noqa: B023, E731
                out = [c for c in out if not a <= c.t < s.t and not rally(c)]
                _, clear, likely = order[k]
                half = likely if s.speed_kmh == 0 else clear  # wo der Ball die Hälfte nicht gezeigt hat, entscheidet auch die Reihenfolge
                if half is not None and s.half is not half and s.t <= hi:
                    opening[k] = s = replace(s, half=half)
                    out = [s if c.t == s.t else c for c in out]
            # Vor einem Lob hat der Gegner geschlagen, vor einem zweiten Aufschlag nicht
            lob = lambda c: c.smooth and c.toss >= SURE_TOSS and any(side is not c.side and s.t < h < c.t for h, side in hits)  # noqa: B023, E731
            out = [c for c in out if not (s.t < c.t < b and (lob(c) or c.side is not s.side and c.t < s.t + NEXT_SERVE))]
    return sorted(out, key=lambda s: s.t)


STANDING = (1.5, 0.2)  # s vor dem Aufschlag, in denen beide an ihrem Platz stehen
WAITING = -1.6  # so gut muss der Standort dafür passen
MOVING = -5.4  # So schlecht passt er nur im Ballwechsel. Dafür müssen beide zu sehen sein, einer allein kommt nie unter -4,7
HALF_CLEAR = 3.0  # um so viel besser muss er zur anderen Hälfte passen


def _before_serve(stands: Stands, s: Serve, cut: float) -> dict:
    return stance(stands, max(s.t - STANDING[0], cut + 0.05), s.t - STANDING[1]) if s.t - STANDING[1] - cut > 0.3 else dict.fromkeys(OPENINGS, 0.0)


def _waiting(stands: Stands, s: Serve, cut: float, half: Optional[CourtHalf]) -> bool:
    """Stehen beide vor s noch wie beim Aufschlag, und zwar auf der Seite dieser Hälfte?"""
    e = _before_serve(stands, s, cut)
    return any(e.values()) and max(e[s.side, h] for h in CourtHalf if half in (h, None)) >= WAITING


def _moving(stands: Stands, s: Serve, cut: float) -> bool:
    e = _before_serve(stands, s, cut)
    return max(e[s.side, h] for h in CourtHalf) < MOVING


def stance_halves(serves: list[Serve], stands: Optional[Stands], cuts=()) -> list[Serve]:
    """Die Hälfte jedes Aufschlags am Standort beider Spieler prüfen: Der Ball verrät sie nicht immer, etwa wenn nahe der Mitte aufgeschlagen wird."""
    out = []
    for s in serves if stands is not None else ():
        e = _before_serve(stands, s, max((c for c in cuts if c <= s.t), default=0.0))
        other = CourtHalf.AD if s.half is CourtHalf.DEUCE else CourtHalf.DEUCE
        out.append(replace(s, half=other) if e[s.side, other] > e[s.side, s.half] + HALF_CLEAR and e[s.side, other] >= -HALF_CLEAR else s)
    return serves if stands is None else out


TO_RETURN = 1.2  # s vom Aufschlag bis zum Return


def _who_serves(stretches, serves: list[Serve], candidates: list[Serve], hits, lead: float, stands: Optional[Stands]) -> list[Optional[tuple[Side, Optional[CourtHalf], Optional[CourtHalf]]]]:
    """Wer schlägt in jedem Stück auf, und von welcher Hälfte? Aus Standort, Ball und der Reihenfolge der Punkte; None: nicht sicher genug.
    Die Hälfte zweimal: nur wenn der Standort selbst sie zeigt, und auch, wenn sie sich nur aus der Reihenfolge ergibt."""
    if stands is None:
        return [None] * len(stretches)
    seen = [stance(stands, a + 0.05, min(b, a + max(lead - 0.1, 0.5))) for a, b in stretches]
    if sum(any(e.values()) for e in seen) < STANDS_KNOWN * len(stretches):  # alte Messdaten ohne Spieler: Der Ball allein entscheidet wie bisher
        return [None] * len(stretches)
    standing = [dict(e) for e in seen]
    for e, (a, b) in zip(seen, stretches):
        lo, hi = a + max(RUN_UP, lead - LEAD_SLACK), min(b, a + lead + LEAD_SLACK)
        s = next((s for s in serves if lo <= s.t <= hi), None)
        value = SAW_SERVE
        if s is None:
            s = min((c for c in candidates if lo <= c.t <= hi and c.cost + OPENING * c.incoming <= MAX_COST), key=lambda c: c.cost, default=None)
            value = SAW_MAYBE
        own = [(h, side) for h, side in hits if lo <= h < b]
        for z in OPENINGS:
            if s is not None:
                e[z] += value * (z[0] is s.side) + SAW_HALF * (z == (s.side, s.half) and abs(s.pos[0]) > SERVE_SIDE)
            if own:  # der erste Schlag ist der Aufschlag oder, wenn der fehlt, der Return
                h, side = own[0]
                e[z] += SAW_RALLY * ((z[0] is side) == (h <= hi - RETURN[0]))
    out = []
    for p, e in zip(_likely_order(seen), standing):
        side = max(Side, key=lambda q: sum(p[q, h] for h in CourtHalf))
        half = max(CourtHalf, key=lambda h: p[side, h])
        other = CourtHalf.AD if half is CourtHalf.DEUCE else CourtHalf.DEUCE
        likely = half if p[side, half] >= CLEAR else None
        clear = likely if e[side, half] >= e[side, other] + HALF_CLEAR else None  # die Reihenfolge allein genügt nicht: Ein Punkt kann fehlen
        out.append((side, clear, likely) if p[side, CourtHalf.DEUCE] + p[side, CourtHalf.AD] >= CLEAR else None)
    return out


@dataclass
class Point:
    """Ein Punkt beginnt mit dem 1. Aufschlag. Weitere Aufschläge von derselben Seite gehören dazu (2. Aufschlag oder
    Wiederholung), denn nach jedem Punkt wechselt die Seite. Lag ein Ballwechsel dazwischen, wurde ein Punkt übersehen."""

    serves: list[Serve]

    @property
    def t(self) -> float:
        return self.serves[0].t

    @property
    def side(self) -> Side:
        return self.serves[0].side

    @property
    def half(self) -> CourtHalf:
        return self.serves[0].half


NEXT_SERVE = 35.0  # s; länger braucht niemand bis zum 2. Aufschlag. Danach ist es ein neuer Punkt, etwa nach dem Seitenwechsel
RALLY, RALLY_GAP = 4, 2.6  # so oft hin und her geht es nach einem Fehlaufschlag nicht (108 zweite Aufschläge: höchstens 3); s zwischen zwei Schlägen
RALLY_OVER = 5.0  # s ohne Schlag; früher war der „Aufschlag“ wohl ein Schlag im selben Ballwechsel


def _played_out(serve: Serve, then: Serve, hits: Sequence[tuple[float, Side]], cuts: Sequence[float]) -> bool:
    """Wurde der Punkt nach serve ausgespielt, bevor then kam? hits: Schläge ohne Aufschläge als (Zeit, Seite)."""
    n, last, side = 0, serve.t, serve.side
    for h, at in hits:
        if serve.t < h < then.t:
            if h - last > RALLY_GAP:
                break
            if at is not side:
                n, last, side = n + 1, h, at
    return n >= RALLY and (then.t - last > RALLY_OVER or any(last < c <= then.t for c in cuts))


def group_points(serves: list[Serve], hits: Sequence[tuple[float, Side]] = (), cuts: Sequence[float] = ()) -> list[Point]:
    out: list[Point] = []
    for s in serves:
        last = out[-1].serves[-1] if out else None
        third = last and len(out[-1].serves) >= 2 and any(last.t < c <= s.t for c in cuts)  # ein dritter Aufschlag, und davor ist geschnitten
        if last and last.side is s.side and last.half is s.half and s.t - last.t < NEXT_SERVE and not third and not _played_out(last, s, hits, cuts):
            out[-1].serves.append(s)
        else:
            out.append(Point([s]))
    return out


def jump_cuts(strong: np.ndarray, local: np.ndarray, step: np.ndarray | None = None) -> list[int]:
    """Schnitte bei gleicher Kamera, auch wenn sich im Bild gerade viel bewegt oder nur der kleine Spieler hinten springt: Ein
    einziges Bild ändert sich viel stärker als jedes seiner Nachbarn, und zwar im Anteil stark geänderter Pixel (strong) und
    am am stärksten geänderten Block (local) zusammen. Beides nur unterhalb von court_top gemessen, darüber stehen eingeblendete
    Spielstände. step: Zeit seit dem Bild davor; wo ein paar Bilder ausgelassen sind, springt es ebenso.
    In 21 Minuten ohne Schnitt kam das Maß nie über 1,1, an 230 Schnitten in vier Videos fast immer über 1,5."""
    if len(strong) == 0:
        return []

    def peak(x, floor):
        x = np.asarray(x, float)
        p = np.pad(x, JUMP_AROUND)
        around = np.max([p[JUMP_AROUND + j : JUMP_AROUND + j + len(x)] for j in range(-JUMP_AROUND, JUMP_AROUND + 1) if j], axis=0)
        return x / (around + floor)

    hit = peak(strong, JUMP_STRONG) * peak(local, JUMP_LOCAL) > JUMP
    if step is not None:
        usual = float(np.median(step))
        hit &= (step < 1.5 * usual) | (step > 10 * usual)
    return [int(k) for k in np.nonzero(hit)[0]]


def court_top(cam: Camera) -> float:
    """Oberste Bildzeile, in der noch ein Spieler hinter der Grundlinie gegenüber zu sehen ist."""
    return max(0.0, float(cam.project([0.0, HALF_LENGTH, OVERHEAD])[0, 1]))


def suspected_cuts(d: np.ndarray, local: np.ndarray, cuts: list[int]) -> list[int]:
    """Versteckte Schnitte bei gleicher Kamera und gleicher Szene: Nur die Spieler springen in einem einzigen Bild an eine
    andere Stelle. Nicht ganz sicher, deshalb zerschneiden sie keine Ballspur; sie sagen nur, dass eine Pause fehlen kann.
    d: mittlere Bildänderung je Bild, local: größte Änderung eines Bildblocks, cuts: schon sichere Schnitte."""

    def jump(x, floor):
        m = [np.median(np.r_[x[max(0, k - 4) : k], x[k + 1 : k + 5], x[k : k + 1]]) for k in range(len(x))]
        return x / (np.array(m) + floor)

    s = np.maximum(jump(d, 0.3) / 3.0, jump(local, 3.0) / 2.9)
    return [int(k) for k in np.nonzero(s > 1)[0] if s[k] == s[max(0, k - 5) : k + 6].max() and all(abs(k - c) > 5 for c in cuts)]
