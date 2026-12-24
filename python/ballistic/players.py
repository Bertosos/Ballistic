"""Welcher der beiden Spieler steht bei welchem Punkt vorn? Unterschieden werden sie an der Farbe des Oberteils.

Nach einem ungeraden Spiel wechseln Aufschläger und Seiten zugleich: Von der Kamera aus schlägt weiter dieselbe Seite auf. Nur
an den Spielern selbst ist zu sehen, dass ein neues Spiel begonnen hat.
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Optional, Sequence

import numpy as np

from ballistic.camera_motion import _rot

# Farben als Y, U, V. So stark schwankt derselbe Spieler auf derselben Seite mindestens (Haltung, Schatten, Rauschen)
FLOOR = np.array([12.0, 4.0, 4.0])
CAP = 4.0  # höchstens so viel zählt eine Messung: Ein verrutschter Ausschnitt soll nichts entscheiden
WINDOW = 6  # so viele gemessene Punkte davor und danach werden verglichen; über ein ganzes Match ändert sich das Licht
CLEAR = 9.0  # so viel muss ein Wechsel erklären: mehr als zwei Messungen
DOUBT = 4.000001  # ab hier ist auch "kein Wechsel" nicht mehr sicher
CLOSE = 2.000001  # liegt eine Lücke daneben höchstens so weit zurück, kann der Wechsel auch dort gewesen sein
APART = 4.0  # Streuungen; so weit müssen die Farben vor und nach dem Wechsel auseinanderliegen
MIRROR = 0.2  # was hinten heller wird, muss vorn dunkler werden, mindestens um diesen Anteil; sonst war es das Licht oder ein neues Hemd
SHORTEST = 4  # Punkte; so lange bleibt jeder mindestens auf seiner Seite
DIFFERENT = np.array([20, 8, 8])  # so weit weicht ein Pixel ab, das nicht zum leeren Platz gehört
UNLIKE = np.array([75.0, 15.0, 15.0])  # so verschieden müssen beide aussehen, damit auch "kein Wechsel" etwas aussagt


def clothing(frame, empty, box, turn=(0.0, 0.0, 0.0), focal: float = 1000.0) -> Optional[np.ndarray]:
    """Farbe des Oberteils aus einem Spielerkasten (x, y, Breite, Höhe): Median zwischen Schultern und Hüfte, aber nur dort, wo
    sich das Bild vom leeren Platz unterscheidet. Sonst zählt bei ausgestrecktem Schläger oder Bein die Wand daneben.

    frame, empty: Ebenen (Y, U, V), Farbe in halber Auflösung (4:2:0). turn: Kameradrehung vom leeren Platz zu diesem Bild."""
    x, top, w, h = box
    hh, ww = frame[1].shape
    r0, r1 = max(0, int((top + 0.2 * h) / 2)), min(hh, int((top + 0.45 * h) / 2))
    c0, c1 = max(0, int(x / 2)), min(ww, int((x + w) / 2))
    if r1 <= r0 or c1 <= c0:
        return None
    rows, cols = np.mgrid[r0:r1, c0:c1]
    R, f = _rot(-np.asarray(turn, float)), focal / 2
    X = np.stack([(cols - ww / 2) / f, (rows - hh / 2) / f, np.ones(rows.shape)], axis=-1) @ R.T
    gc = np.floor(f * X[..., 0] / X[..., 2] + ww / 2 + 0.5).astype(int)
    gr = np.floor(f * X[..., 1] / X[..., 2] + hh / 2 + 0.5).astype(int)
    known = (gc >= 0) & (gc < ww) & (gr >= 0) & (gr < hh)

    def pick(planes, r, c):
        return np.stack([planes[0][2 * r, 2 * c], planes[1][r, c], planes[2][r, c]], axis=-1).astype(int)

    here = pick(frame, rows, cols)
    there = pick(empty, np.clip(gr, 0, hh - 1), np.clip(gc, 0, ww - 1))
    differs = known & (np.abs(here - there) > DIFFERENT).any(axis=-1)
    if differs.sum() < max(20, 0.1 * differs.size):
        return None
    return np.median(here[differs], axis=0)


def plausible_box(w: float, h: float, expected_h: float) -> bool:
    """Ist das ein ganzer Mensch? expected_h: Höhe in Pixeln, die jemand mit 1,80 m an dieser Stelle hätte."""
    return 0.75 * expected_h < h < 1.45 * expected_h and 1.3 * w < h < 4.5 * w


def _spread(x: np.ndarray) -> np.ndarray:
    """Streuung aus den Unterschieden aufeinanderfolgender Punkte: Seitenwechsel sind selten und zählen im Median nicht."""
    seen = x[~np.isnan(x[:, 0])]
    if len(seen) < 3:
        return FLOOR
    return np.maximum(FLOOR, 1.05 * np.median(np.abs(np.diff(seen, axis=0)), axis=0))


def _gain(far: np.ndarray, near: np.ndarray, spreads, k: int, lo: int, hi: int) -> tuple[float, bool]:
    """Wie viel besser zwei verschiedene Farben vor und ab Punkt k passen als eine, und ob dabei beide Spieler getauscht haben.
    Verglichen werden die Punkte lo bis k mit den Punkten k bis hi (jeweils ausschließlich)."""
    gain, apart, moved = 0.0, 0.0, []
    for x, spread, sign in ((far, spreads[0], 1), (near, spreads[1], -1)):
        a, b = (y[~np.isnan(y[:, 0])] for y in (x[lo:k], x[k:hi]))
        if not len(a) or not len(b):
            continue

        def cost(y, center):
            return float(np.minimum(CAP, 0.5 * (((y - center) / spread) ** 2).sum(axis=1)).sum())

        ma, mb = np.median(a, axis=0), np.median(b, axis=0)
        both = np.concatenate([a, b])
        gain += min(cost(both, ma), cost(both, mb)) - cost(a, ma) - cost(b, mb)
        apart = max(apart, float(np.linalg.norm((mb - ma) / spread)))
        moved.append(sign * (mb - ma) / FLOOR)
    swapped = apart >= APART
    if len(moved) == 2:  # Wer vorher vorn war, ist jetzt hinten: Beide Unterschiede zeigen in dieselbe Richtung
        small, big = sorted(moved, key=np.linalg.norm)
        swapped = swapped and float(big @ small) >= MIRROR * float(big @ big)
    return gain, swapped


@dataclass(frozen=True)
class Sides:
    """Wer bei welchem Punkt vorn steht, soweit es an der Kleidung zu sehen ist."""

    front: list[Optional[int]]  # je Punkt 0 oder 1; 0 steht beim ersten Punkt vorn. None: nicht zu erkennen
    changed: list[Optional[bool]]  # je Lücke zwischen Punkt k und k+1: Seiten gewechselt? None: unklar


def sides(
    far: Sequence[Optional[Sequence[float]]], near: Sequence[Optional[Sequence[float]]], game_can_start: Optional[Sequence[bool]] = None,
    shown: Optional[Sequence[Optional[bool]]] = None,
) -> Sides:
    """far, near: Farbe des Oberteils (Y, U, V) des Spielers hinten und vorn, None wenn nicht zu sehen. game_can_start: Kann mit
    diesem Punkt ein Spiel beginnen (Aufschlag von der Einstandseite)? Entscheidet, wenn Punkte am Wechsel nicht messbar sind.
    shown: Der Nutzer hat auf Bildern gezeigt, ob Spieler A bei diesem Punkt vorn steht. Das gilt immer, auch gegen die Farbe."""
    n = len(far)
    F, N = (np.array([[np.nan] * 3 if c is None else c for c in x], float).reshape(n, 3) for x in (far, near))
    fits = [True] * n if game_can_start is None else game_can_start
    told = [] if shown is None else [k for k, a in enumerate(shown) if a is not None]
    spreads = _spread(F), _spread(N)
    found: list[int] = []
    seen = np.nonzero(~np.isnan(F[:, 0]) | ~np.isnan(N[:, 0]))[0]  # nur Punkte, bei denen jemand gemessen ist, sagen etwas

    def around(k: int) -> tuple[int, int]:
        """Vergleichspunkte um Lücke k; hinter dem nächsten Wechsel sind die Farben wieder andere."""
        a, b = seen[seen < k][-WINDOW:], seen[seen >= k][:WINDOW]
        return max([0, *a[:1], *(g for g in found if g < k)]), min([n, *(b[-1:] + 1), *(g for g in found if g > k)])

    def gain(k: int) -> float:
        return _gain(F, N, spreads, k, *around(k))[0]

    while True:
        best, at = CLEAR, 0
        for k in range(1, n):
            if any(abs(k - g) < SHORTEST for g in found):
                continue
            g, swapped = _gain(F, N, spreads, k, *around(k))
            if swapped and g > best:
                best, at = g, k
        if not at:
            break
        found = sorted(found + [at])
    if not found:
        f, m = (np.nanmedian(x, axis=0) if (~np.isnan(x[:, 0])).any() else None for x in (F, N))
        if f is None or m is None or not (np.abs(f - m) > UNLIKE).any():  # an der Farbe nicht zu unterscheiden: Es gilt nur, was gezeigt ist
            return Sides([int(shown[k] != shown[told[0]]) if k in told else None for k in range(n)], [None] * max(0, n - 1))
    for a, b in zip(told, told[1:]):  # Stimmt die Zahl der Wechsel zwischen zwei gezeigten Punkten nicht, fehlt einer oder ist einer zu viel
        between = [g for g in found if a < g <= b]
        if len(between) % 2 == (shown[a] != shown[b]):
            continue
        free = [k for k in range(a + 1, b + 1) if all(abs(k - g) >= SHORTEST for g in found)] or [k for k in range(a + 1, b + 1) if k not in found]
        add = max(free, key=lambda k: (gain(k), fits[k]), default=None)
        drop = min(between, key=gain, default=None)
        if drop is not None and (add is None or gain(drop) < CLEAR - gain(add)):
            found.remove(drop)
        else:
            found = sorted(found + [add])
    ends = sorted([*seen[:1], *seen[-1:], *told])
    inside = lambda k: ends[0] < k <= ends[-1]  # noqa: E731  # vor dem ersten und nach dem letzten gemessenen Punkt ist alles möglich
    changed: list[Optional[bool]] = [None if not inside(k) or gain(k) > DOUBT else False for k in range(1, n)]
    front: list[Optional[int]] = [sum(g <= i for g in found) % 2 if ends[0] <= i <= ends[-1] else None for i in range(n)]
    for k in found:  # Lag der Wechsel genau hier, oder passt er daneben fast genauso gut?
        lo, hi = around(k)
        # Beginnt mit diesem Punkt kein Spiel, ist er vielleicht nur schlecht gemessen, oder der Punkt davor wurde übersehen
        least = _gain(F, N, spreads, k, lo, hi)[0] - (CLOSE if fits[k] else CAP + 1e-6)
        first = last = k
        while first - 1 > lo and first - 1 not in told and _gain(F, N, spreads, first - 1, lo, hi)[0] >= least:
            first -= 1
        while last + 1 < hi and last not in told and _gain(F, N, spreads, last + 1, lo, hi)[0] >= least:
            last += 1
        can = [g for g in range(first, last + 1) if fits[g]] if last > first else [k]
        for g in range(first, last + 1):
            changed[g - 1] = g == can[0] if len(can) == 1 else None
        for i in range(first, last):
            front[i] = None if len(can) != 1 else front[first - 1] if i < can[0] else front[last]
    return Sides(front, changed)
