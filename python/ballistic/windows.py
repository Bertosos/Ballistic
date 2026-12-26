"""Welche Bilder sieht sich das Ballnetz an, und welchen Teil davon?

Das Netz nimmt Fenster aus drei Bildern im Abstand `stride` und findet den Ball in jedem davon. Einmal über alles sind das N/3
Fenster. Fehlt der Ball danach in einzelnen Bildern, findet ihn das Netz oft in anderer Gesellschaft (versetztes Fenster).
Nachgesehen wird, wo kurz davor oder danach (`GAP_S`) ein Ball war. Das kostet noch einmal rund zwei Drittel so viele Durchläufe,
aber dabei ist bekannt, wo der Ball sein müsste: Dem Netz genügt ein kleiner Ausschnitt um diese Stelle, ein Fünftel des Bildes.
Sind mehrere Bälle in der Nähe, die nicht zusammen hineinpassen, sieht es alles an: Um den falschen herum fehlte sonst der echte.

Zwei Wege, Durchläufe ganz zu sparen, kosteten echte Punkte und sind deshalb nicht dabei: strengere Regeln für die Lücken (nur bewegte
Bälle, nur kurz nach dem Ende einer Bahn) und in den Pausen nur jedes zweite Fenster. Zahlen in docs/strang_1.md.

Alles wird entschieden, während die Bilder kommen, und hängt nur von ihrer Reihenfolge ab. Vorlage für `Fensterwahl.kt`.
"""
from __future__ import annotations

import math

from .court import HALF_LENGTH

GAP_S = 0.33  # so nahe an einem gefundenen Ball lohnt es, noch einmal hinzusehen
AROUND_S = 0.1  # so weit ringsum müssen alle Bälle in den Ausschnitt passen
SMALL = 192, 144  # Ausschnitt für Lücken im 512 Spalten breiten Netzbild
ROOM = [(s - 40) * 1920 / 512 for s in SMALL]  # so weit dürfen die Bälle darin auseinanderliegen

# Zeilen des Netzbilds, für die es eine eigene Fassung des Netzes gibt; durch 8 teilbar, weil es dreimal halbiert. Am S23 12,0 statt rund
# 14,2 ms je Durchlauf; 224 Zeilen brächten mit 13,6 ms fast nichts.
STRIP = 192
HIGH, ABOVE = 6.0, 20  # [m] über dem Netz; so viele Zeilen darüber beginnt der Streifen


def strip(cam) -> tuple[int, int]:
    """Oberste Zeile und Höhe des Streifens im 512 x 288 großen Netzbild, in dem der Ball fast immer fliegt: vom hohen Ball über dem
    Netz bis zur vorderen Grundlinie. In fünf Videos lagen darin 99,3 bis 99,8 % der Ballspur."""
    s = 512 / max(cam.width, cam.height)
    row = lambda y, z: float(cam.project([[0.0, y, z]])[0, 1] - cam.height / 2) * s + 144  # noqa: E731
    top, bottom = max(0.0, row(0.0, HIGH) - ABOVE), row(-HALF_LENGTH, 0.0)
    return (8 * math.floor(min(top, 288 - STRIP) / 8), STRIP) if bottom - top <= STRIP else (0, 288)


class WindowChooser:
    """add(i) für jedes Bild der Reihe nach, finish() am Ende; run(a, where) rechnet das Fenster a, a + stride, a + 2 stride und ruft
    found(i, Punkte) für jedes Bild mit Treffern. where: Mitte (u, v) des Ausschnitts, der genügt; None: das ganze Bild. done: Bilder
    davor braucht kein Fenster mehr."""

    def __init__(self, fps: float, width: int, run, gaps: bool = True):
        self.run, self.gaps = run, gaps
        self.stride = max(1, round(fps / 30))
        self.px = width / 1920
        self.gap, self.around = round(GAP_S * fps), round(AROUND_S * fps)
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
        """Mitte des Ausschnitts, in dem der Ball in diesen Bildern sein müsste. Es zählen alle Bälle davor, danach und ringsum: Liegt am
        Rand noch einer, ist nicht zu entscheiden, welcher fehlt. None: Sie passen nicht alle hinein."""
        spots = []
        for i in ids:
            near = [i] if i in self.hits else [j for j in (self._next(i, -1), self._next(i, 1), *range(i - self.around, i + self.around + 1)) if j in self.hits]
            spots += [p for j in near for p in self.hits[j]]
        lo, hi = [min(p[c] for p in spots) for c in (0, 1)], [max(p[c] for p in spots) for c in (0, 1)]
        if any(b - a > ROOM[c] * self.px for c, (a, b) in enumerate(zip(lo, hi))):
            return None
        return (lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2

    def _worth(self, i: int) -> bool:
        return i < self.once and i not in self.hits and (self._next(i, -1) is not None or self._next(i, 1) is not None)
