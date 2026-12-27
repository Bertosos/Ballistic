"""Ball-Kandidaten mehrerer Erkenner zu einer Ballspur verknüpfen.

Je Bild gibt es 0..n Kandidaten (neuronales Netz + klassische Erkennung). Der Ball ist der
Kandidat, der sich über mehrere Bilder mit fast gleichbleibender Geschwindigkeit bewegt; stehende
Objekte und Einzeltreffer fallen heraus. Alle Schwellen gelten für 60 Bilder/s und werden auf die
tatsächliche Bildrate umgerechnet. Nur numpy (Vorlage für den Kotlin-Port).
"""
from __future__ import annotations

import bisect

import numpy as np

REF_FPS = 60.0
NEAR_FACTOR = 1.7  # so viel genauer muss ein Fleck am nahen Spieler auf der Bahn liegen
MAX_SLOWING = 0.3  # um diesen Anteil wird der Weg eines wegfliegenden Balls von Bild zu Bild höchstens kürzer (Aufschlag bei 30 Bildern/s)


def fuse_candidates(net: list, classic: list | None = None, merge_px: float = 9.0, players: list | None = None) -> list[np.ndarray]:
    """net/classic: je Bild Liste von (u, v), players: je Bild Boxen (x, y, w, h).
    Ergebnis je Bild: Array (k, 4) mit u, v, Netz-Treffer (0/1), liegt im Kopfbereich eines fernen Spielers (0/1).

    Liegen beide Erkenner beieinander, gilt die Lage der klassischen Erkennung: sie misst in voller
    Auflösung, das Netz nur in 512x288."""
    out = []
    for i in range(len(net)):
        pts = [[float(p[0]), float(p[1]), 1.0] for p in net[i]]
        merged = [False] * len(pts)
        for c in (classic[i] if classic is not None and i < len(classic) else []):
            d = [float(np.hypot(c[0] - p[0], c[1] - p[1])) for p in pts]
            k = int(np.argmin(d)) if d else -1
            if k >= 0 and d[k] <= merge_px:
                if pts[k][2] and not merged[k]:
                    pts[k][:2] = [float(c[0]), float(c[1])]
                    merged[k] = True
            else:
                pts.append([float(c[0]), float(c[1]), 0.0])
        boxes = players[i] if players is not None and i < len(players) else []
        boxes = [b for b in boxes if b[3] < 200]  # nah: Box samt Schläger zu groß, Ball fliegt mittendurch
        for p in pts:
            p.append(float(any(x - 4 <= p[0] <= x + w + 4 and y - 4 <= p[1] <= y + 0.25 * h for x, y, w, h in boxes)))
        out.append(np.array(pts, float).reshape(-1, 4))
    return out


def gravity_px(cam, far_y: float = 20.0) -> float:
    """Bildbeschleunigung [px/s²] der Schwerkraft für einen Ball weit hinten (dort ist sie am kleinsten)."""
    p = cam.project([[0.0, far_y, 1.0], [0.0, far_y, 2.0]])
    return 9.81 * float(np.linalg.norm(p[1] - p[0]))


def _glides(t: np.ndarray, v: np.ndarray, limit: float, window_s: float = 0.28, max_speed: float = 100.0) -> bool:
    """True, wenn die Spur überwiegend auf fast gleicher Bildhöhe dahingleitet, ohne zu fallen (kein freier
    Flug). Schnell und gleichmäßig sinken kann ein Ball dagegen: ein Lob, der über die Kamera wegfliegt."""
    flat = total = 0
    for a in np.arange(t[0], t[-1] - window_s + 1e-9, window_s / 4):
        sel = (t >= a - 1e-9) & (t <= a + window_s + 1e-9)
        if sel.sum() < 8:
            continue
        total += 1
        c = np.polyfit(t[sel] - t[sel].mean(), v[sel], 2)
        flat += abs(2 * c[0]) < limit and abs(c[1]) < max_speed
    return total > 0 and flat > 0.5 * total


def link_track(
    cands: list[np.ndarray],
    fps: float,
    cuts: tuple[int, ...] | list[int] = (),
    max_step_px: float = 90.0,
    min_step_px: float = 1.5,
    tol_px: float = 4.5,
    min_mean_step_px: float = 2.2,
    min_len: int = 5,
    max_gap: int = 4,
    min_gravity_px: float = 0.0,
    near: list | None = None,
) -> np.ndarray:
    """Ballspur (N, 2) mit NaN, wo kein Ball gefunden wurde. cuts: erste Bilder nach einem Schnitt.

    min_gravity_px: kleinste Bildbeschleunigung [px/s²], die ein frei fliegender Ball haben kann (siehe
    `gravity_px`). Längere Spuren, die fast ohne Beschleunigung dahingleiten, sind Kappen oder Schuhe.

    near: je Bild Flecken (u, v) aus dem Kasten des nahen Spielers. Dort bewegen sich auch Arme und Schläger, deshalb
    beginnt mit ihnen nie eine Spur. Sie verlängern nur eine, die schon da ist, und müssen dafür genauer passen."""
    n = len(cands)
    r = REF_FPS / fps  # Weg pro Bild relativ zu 60 fps
    vmax, vmin, mean_min = max_step_px * r, min_step_px * r, min_mean_step_px * r
    lmin, gap = max(3, int(round(min_len / r))), max(2, int(round(max_gap / r)))
    tol_px *= max(1.0, r)  # unter 60 fps krümmt sich die Bahn von Bild zu Bild stärker
    cut = sorted(cuts)

    def crosses(a: int, b: int) -> bool:  # Schnitt in (a, b]?
        k = bisect.bisect_right(cut, a)
        return k < len(cut) and cut[k] <= b

    def flies_away(v: np.ndarray, w: np.ndarray, side: float) -> bool:
        """Ein schneller Ball, der von der Kamera wegfliegt, wird im Bild von Bild zu Bild langsamer, weicht zur Seite aber kaum ab."""
        s = float(np.linalg.norm(v))
        return s > 0 and abs(v[0] * w[1] - v[1] * w[0]) / s < side and (1 - MAX_SLOWING) * s <= (v @ w) / s <= s

    P = [c[:, :2] if len(c) else np.zeros((0, 2)) for c in cands]
    own = [len(p) for p in P]  # ab hier folgen die Flecken am nahen Spieler
    if near is not None:
        P = [np.vstack([p, np.asarray(near[t], float).reshape(-1, 2)]) if t < len(near) and len(near[t]) else p for t, p in enumerate(P)]
    seen: set[tuple[int, int, int, int]] = set()  # Bildpaare, die schon in einer Spur stecken
    tracks: dict[tuple, list[tuple[int, int]]] = {}

    def extend(tr, d):
        while True:
            (t1, i1), (t2, i2) = (tr[-2], tr[-1]) if d > 0 else (tr[1], tr[0])
            v = (P[t2][i2] - P[t1][i1]) / (t2 - t1)
            for s in range(1, gap + 1):
                t = t2 + d * s
                if t < 0 or t >= n or crosses(min(t, t2), max(t, t2)):
                    return tr
                if not len(P[t]):
                    continue
                e = np.linalg.norm(P[t] - (P[t2][i2] + v * d * s), axis=1)
                e[own[t] :] *= NEAR_FACTOR
                k = int(np.argmin(e))
                if e[k] < tol_px + 2.0 * s * r + 0.08 * np.linalg.norm(v) * s:
                    if d > 0:
                        tr.append((t, k))
                    else:
                        tr.insert(0, (t, k))
                    break
            else:
                return tr

    for t in range(1, n - 1):
        if not (own[t - 1] and own[t] and own[t + 1]) or crosses(t - 1, t + 1):
            continue
        for j, b in enumerate(P[t][: own[t]]):
            da = np.linalg.norm(P[t - 1][: own[t - 1]] - b, axis=1)
            for i in np.nonzero(da < vmax)[0]:
                e = np.linalg.norm(P[t + 1][: own[t + 1]] - (2 * b - P[t - 1][i]), axis=1)
                k = int(np.argmin(e))
                ball = cands[t - 1][i, 2] and cands[t][j, 2] and cands[t + 1][k, 2]  # das Netz sah ihn in allen drei Bildern
                if e[k] >= tol_px and not (ball and flies_away(b - P[t - 1][i], P[t + 1][k] - b, tol_px / 3)):
                    continue
                if max(da[i], np.linalg.norm(P[t + 1][k] - b)) <= vmin:
                    continue
                if (t, int(i), j, k) in seen:
                    continue  # steckt schon in einer längeren Spur
                tr = extend(extend([(t - 1, int(i)), (t, j), (t + 1, k)], 1), -1)
                for a, m, c in zip(tr, tr[1:], tr[2:]):
                    if c[0] - a[0] == 2:
                        seen.add((m[0], a[1], m[1], c[1]))
                tracks[(tr[0], tr[-1], len(tr))] = tr

    def score(tr):
        # Nur echte Kandidaten entscheiden, ob es ein Ball ist: Flecken am Spieler dürfen eine gute Spur nicht verderben.
        eig = [(t, i) for t, i in tr if i < own[t]]
        pts = np.array([P[t][i] for t, i in eig])
        step = np.linalg.norm(np.diff(pts, axis=0), axis=1).sum() / (eig[-1][0] - eig[0][0])
        if step < mean_min:
            return 0.0
        info = np.array([cands[t][i, 2:4] for t, i in eig])
        if info[:, 1].mean() > 0.5:
            return 0.0  # wandert mit einem Spieler mit: Kappe
        if min_gravity_px and _glides(np.array([t for t, _ in eig]) / fps, pts[:, 1], 0.4 * min_gravity_px):
            return 0.0
        net = info[:, 0].sum()
        size = len(eig) + min(len(tr) - len(eig), net)  # ohne Netz-Treffer war es eher ein Schuh des Spielers
        return (size + 0.5 * net) * r * min(1.0, step / (3.0 * r))

    pool = sorted((tr for tr in tracks.values()), key=lambda tr: (tr[0][0], tr[-1][0]))
    scored = [(score(tr), tr) for tr in pool if len(tr) >= lmin]
    uv = np.full((n, 2), np.nan)
    for tr in _best_chain([(s, tr) for s, tr in scored if s >= 4], P, r, crosses):
        for t, i in tr:
            uv[t] = P[t][i]
    return uv


def fill_near_player(uv: np.ndarray, near: list, fps: float, cuts=(), max_gap: int = 4) -> np.ndarray:
    """Verlängert die fertige Spur in ihre Lücken hinein, mit Flecken aus dem Kasten des nahen Spielers.

    near: je Bild Liste von (u, v). Dort bewegen sich auch Arme, Beine und Schläger, deshalb beginnt mit diesen
    Flecken nie eine Spur, und sie müssen genau auf die verlängerte Kurve der letzten Punkte passen."""
    uv, n, r = uv.copy(), len(uv), REF_FPS / fps
    gap, tol, window = max(2, int(round(max_gap / r))), 4.5 * max(1.0, r), max(7, int(round(14 / r)))
    cut = set(cuts)
    ok = ~np.isnan(uv[:, 0])
    for d in (1, -1):
        for i in [i for i in range(n) if ok[i] and 0 <= i + d < n and not ok[i + d]]:
            tr = [i]
            while len(tr) < window and 0 <= tr[-1] - d < n and any(ok[k] for k in (tr[-1] - d, tr[-1] - 2 * d) if 0 <= k < n):
                k = tr[-1] - d if ok[tr[-1] - d] else tr[-1] - 2 * d
                if any(q in cut for q in range(min(k, tr[-1]) + 1, max(k, tr[-1]) + 1)):
                    break
                tr.append(k)
            tr.reverse()
            while len(tr) >= 4:
                x = np.array(tr[-window:]) - tr[-1]
                c = np.polyfit(x, uv[tr[-window:]], 2 if len(x) >= 5 else 1)
                speed = float(np.linalg.norm(c[-2]))
                for s in range(1, gap + 1):
                    t = tr[-1] + d * s
                    if not 0 <= t < n or ok[t] or (t if d > 0 else t + 1) in cut:
                        s = 0
                        break
                    if t >= len(near) or not len(near[t]):
                        continue
                    p = np.asarray(near[t], float).reshape(-1, 2)
                    e = np.linalg.norm(p - sum(q * (d * s) ** m for m, q in enumerate(c[::-1])), axis=1)
                    k = int(np.argmin(e))
                    if NEAR_FACTOR * e[k] < tol + 2.0 * s * r + 0.08 * speed * s:
                        uv[t], ok[t] = p[k], True
                        tr.append(t)
                        break
                else:
                    s = 0
                if not s:
                    break
    return uv


JUMP_PENALTY = 14.0  # so viele Ballbilder muss eine Spur wert sein, um einen Sprung zu rechtfertigen


def _best_chain(scored, P, r, crosses):
    """Folge zeitlich getrennter Spurstücke mit der größten Gesamtwertung (dynamische Programmierung).

    Aneinandergrenzende Stücke gehören zum selben Ball, wenn sich ihre geradlinig verlängerten Enden in
    der Lücke treffen (Aufsprung, Schlag). Ein Sprung an eine andere Stelle kostet JUMP_PENALTY."""
    m = len(scored)
    if not m:
        return []
    horizon, trim = int(round(40 / r)), int(round(3 / r))
    pts = [np.array([P[t][i] for t, i in tr]) for _, tr in scored]
    tms = [np.array([t for t, _ in tr]) for _, tr in scored]

    def velocity(k, a, b):
        t, p = tms[k][a:b], pts[k][a:b]
        return (p[-1] - p[0]) / (t[-1] - t[0])

    def penalty(j, k, cut):  # von Ende j nach Anfang von k (ohne die ersten `cut` Punkte)
        t0, t1 = tms[j][-1], tms[k][cut]
        if crosses(t0, t1):
            return 0.0
        g = t1 - t0
        s = np.linspace(0, g, 2 * g + 1)[:, None]
        w = max(2, int(round(3 / r))) + 1
        f = pts[j][-1] + velocity(j, -w, None) * s
        b = pts[k][cut] - velocity(k, cut, cut + w) * (g - s)
        miss = np.linalg.norm(f - b, axis=1).min()
        return float(np.clip((miss - 8.0 - 3.0 * g * r) / 3.0, 0.0, JUMP_PENALTY))

    ends = np.array([t[-1] for t in tms])
    order = np.argsort(ends, kind="stable")
    best = np.zeros(m)
    prev = [(-1, 0)] * m
    done: list[int] = []  # nach Ende sortiert
    done_end: list[int] = []
    prefix: list[tuple[float, int]] = []  # beste Wertung unter done[: i + 1]
    for k in order:
        k = int(k)
        s0, tr = scored[k]
        start, length = tms[k][0], len(tr)
        best[k] = s0
        far = bisect.bisect_left(done_end, start - horizon)
        if far and prefix[far - 1][0] > 0:
            best[k], prev[k] = s0 + prefix[far - 1][0], (prefix[far - 1][1], 0)
        for q in range(far, bisect.bisect_right(done_end, start + trim)):
            j = done[q]
            cut = int(np.searchsorted(tms[k], ends[j], side="right"))
            if (cut and length - cut < max(4, length // 2)) or tms[j][0] >= start:
                continue
            val = best[j] + s0 * (length - cut) / length
            if val > best[k]:
                val -= penalty(j, k, cut)
            if val > best[k]:
                best[k], prev[k] = val, (j, cut)
        done.append(k)
        done_end.append(int(ends[k]))
        prefix.append(max(prefix[-1], (best[k], k)) if prefix else (best[k], k))
    out, k = [], int(np.argmax(best))
    while k >= 0:
        j, cut = prev[k]
        out.append(scored[k][1][cut:])
        k = j
    return out


def split_segments(uv: np.ndarray, fps: float, cuts=(), max_gap_s: float = 1.5, min_len_s: float = 1 / 3) -> list[tuple[int, int]]:
    """Abschnitte [start, ende) ohne Schnitt und ohne lange Lücke."""
    have = np.nonzero(~np.isnan(uv[:, 0]))[0]
    if not len(have):
        return []
    cut = sorted(cuts)
    out, s0, prev = [], int(have[0]), int(have[0])
    for f in have[1:]:
        f = int(f)
        if f - prev > max_gap_s * fps or bisect.bisect_right(cut, f) != bisect.bisect_right(cut, prev):
            out.append((s0, prev + 1))
            s0 = f
        prev = f
    out.append((s0, prev + 1))
    return [(a, b) for a, b in out if b - a >= min_len_s * fps]
