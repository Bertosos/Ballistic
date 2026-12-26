"""Welche Bilder sieht sich das Ballnetz an, und welchen Teil davon?

Das Netz nimmt Fenster aus drei Bildern im Abstand `stride` und findet den Ball in jedem davon. Einmal über alles sind das N/3
Fenster. Fehlt der Ball danach in einzelnen Bildern, findet ihn das Netz oft in anderer Gesellschaft (versetztes Fenster).
Nachgesehen wird, wo kurz davor oder danach (`GAP_S`) ein Ball war. Das kostet noch einmal rund zwei Drittel so viele Durchläufe,
aber dabei ist bekannt, wo der Ball sein müsste: Dem Netz genügt ein kleiner Ausschnitt um diese Stelle, ein Fünftel des Bildes.

Zwei Wege, Durchläufe ganz zu sparen, kosteten echte Punkte und sind deshalb nicht dabei: strengere Regeln für die Lücken (nur bewegte
Bälle, nur kurz nach dem Ende einer Bahn) und in den Pausen nur jedes zweite Fenster. Zahlen in docs/strang_1.md.

Alles wird entschieden, während die Bilder kommen, und hängt nur von ihrer Reihenfolge ab. Vorlage für `Fensterwahl.kt`.
"""
from __future__ import annotations

import math

from .court import HALF_LENGTH

GAP_S = 0.33  # so nahe an einem gefundenen Ball lohnt es, noch einmal hinzusehen
SMALL = 192, 144  # Ausschnitt für Lücken im 512 Spalten breiten Netzbild
ROOM = [(s - 40) * 1920 / 512 for s in SMALL]  # so weit dürfen die erwarteten Orte darin auseinanderliegen

STRIPS = 192, 224  # Zeilen des Netzbilds, für die es eigene Fassungen des Netzes gibt; durch 8 teilbar, weil es dreimal halbiert
HIGH, ABOVE = 6.0, 20  # [m] über dem Netz; so viele Zeilen darüber beginnt der Streifen


def strip(cam) -> tuple[int, int]:
    """Oberste Zeile und Höhe des Streifens im 512 x 288 großen Netzbild, in dem der Ball fast immer fliegt: vom hohen Ball über dem
    Netz bis zur vorderen Grundlinie. In fünf Videos lagen darin 99,3 bis 99,8 % der Ballspur."""
    s = 512 / max(cam.width, cam.height)
    row = lambda y, z: float(cam.project([[0.0, y, z]])[0, 1] - cam.height / 2) * s + 144  # noqa: E731
    top, bottom = max(0.0, row(0.0, HIGH) - ABOVE), row(-HALF_LENGTH, 0.0)
    for h in STRIPS:
        if bottom - top <= h:
            return 8 * math.floor(min(top, 288 - h) / 8), h
    return 0, 288


class WindowChooser:
    """add(i) für jedes Bild der Reihe nach, finish() am Ende; run(a, where) rechnet das Fenster a, a + stride, a + 2 stride und ruft
    found(i, Punkte) für jedes Bild mit Treffern. where: Mitte (u, v) des Ausschnitts, der genügt; None: das ganze Bild. done: Bilder
    davor braucht kein Fenster mehr."""

    def __init__(self, fps: float, width: int, run, gaps: bool = True):
        self.run, self.gaps = run, gaps
        self.stride = max(1, round(fps / 30))
        self.px = width / 1920
        self.gap = round(GAP_S * fps)
        self.wait = self.gap + 2 * self.stride if gaps else 0  # in Lücken muss die Spur davor und danach bekannt sein
        self.n = self.once = self.done = 0  # once: so weit reicht der erste Durchgang
        self.hits: dict[int, list] = {}
        self.count = 0

    @property
    def lookback(self) -> int:
        """So viele Bilder müssen höchstens bereitliegen."""
        return self.wait + 3 * self.stride

    def found(self, i: int, points: list) -> None:
        if points:
            self.hits.setdefault(i, []).extend(points)

    def add(self, i: int) -> None:
        self.n = i + 1
        if self.n - self.once < 3 * self.stride:
            return
        for o in range(self.stride):
            self._run(self.once + o)
        self.once = self.n
        self._gaps(self.once - self.wait)

    def finish(self) -> None:
        self._gaps(self.n - 2 * self.stride)
        self.done = self.n

    def _run(self, a: int, where=None) -> None:
        self.count += 1
        self.run(a, where)

    # ---- Lücken

    def _gaps(self, to: int) -> None:
        while self.done < to:
            a = self.done
            self.done += 1
            if not self.gaps or a % (3 * self.stride) < self.stride:  # schon im ersten Durchgang gerechnet
                continue
            ids = range(a, a + 3 * self.stride, self.stride)
            if any(self._worth(i) for i in ids):
                self._run(a, self._where(ids))

    def _next(self, i: int, d: int):
        return next((i + d * k for k in range(1, self.gap + 1) if i + d * k in self.hits), None)

    def _where(self, ids):
        """Mitte des Ausschnitts, in dem der Ball in diesen Bildern sein müsste; None: Dafür ist er zu weit unterwegs."""
        spots = []
        for i in ids:
            if i in self.hits:
                continue
            before, after = self._next(i, -1), self._next(i, 1)
            if before is not None and after is not None:
                _, p, q = min(((p[0] - q[0]) ** 2 + (p[1] - q[1]) ** 2, p, q) for p in self.hits[before] for q in self.hits[after])
                w = (i - before) / (after - before)
                spots.append((p[0] + w * (q[0] - p[0]), p[1] + w * (q[1] - p[1])))
            elif before is not None or after is not None:
                spots.append(self.hits[before if before is not None else after][0])  # weit kommt er in der kurzen Zeit nicht
        lo, hi = [min(p[c] for p in spots) for c in (0, 1)], [max(p[c] for p in spots) for c in (0, 1)]
        room = [ROOM[c] * self.px for c in (0, 1)]
        if any(b - a > r for a, b, r in zip(lo, hi, room)):
            return None
        for i in ids:  # Wo der Ball schon gefunden ist, soll er möglichst auch zu sehen sein
            mid = [(a + b) / 2 for a, b in zip(lo, hi)]
            for p in sorted(self.hits.get(i, ()), key=lambda p: (p[0] - mid[0]) ** 2 + (p[1] - mid[1]) ** 2)[:1]:
                lo2, hi2 = [min(a, p[c]) for c, a in enumerate(lo)], [max(b, p[c]) for c, b in enumerate(hi)]
                if all(b - a <= r for a, b, r in zip(lo2, hi2, room)):
                    lo, hi = lo2, hi2
        return (lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2

    def _worth(self, i: int) -> bool:
        return i < self.once and i not in self.hits and (self._next(i, -1) is not None or self._next(i, 1) is not None)
