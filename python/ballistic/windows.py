"""Welche Bilder sieht sich das Ballnetz an? Spart Durchläufe, wo kein Ball fliegt.

Das Netz nimmt Fenster aus drei Bildern im Abstand `stride` und findet den Ball in jedem davon. Einmal über alles sind das N/3
Fenster. Zwei Dinge kosten mehr oder weniger, als sie bringen:

- Pausen: Zwischen den Ballwechseln ist kein Ball zu sehen. Dort genügt eine Stichprobe, jedes `every`-te Fenster. Zeigt eines einen
  Ball, der nicht nur daliegt, kommen alle Fenster im Umkreis von `AROUND_S` dazu, auch die davor. So wächst der gerechnete Bereich
  an jedem Fund weiter, bis der Ball weg ist.
- Lücken: Fehlt der Ball in einzelnen Bildern, findet ihn das Netz oft in anderer Gesellschaft (versetztes Fenster). Das lohnt nur, wo
  davor und danach ein bewegter Ball zu sehen war (`GAP_S`), oder gleich am Ende einer Bahn (`TAIL_S`). An liegenden Bällen, Linien
  und lange nach dem letzten Ballbild ist es vergeblich.

Bei einer Lücke ist bekannt, wo der Ball sein müsste. Dafür genügt dem Netz ein kleiner Ausschnitt um diese Stelle, ein Fünftel des Bildes.

Alles wird entschieden, während die Bilder kommen, und hängt nur von ihrer Reihenfolge ab. Vorlage für `Fensterwahl.kt`.
"""
from __future__ import annotations

import math

from .court import HALF_LENGTH

GAP_S = 0.33  # so weit weg darf der nächste Ball davor und danach sein
TAIL_S = 0.07  # so lange nach dem letzten oder vor dem ersten Ballbild lohnt es noch
AROUND_S = 0.35  # um jeden Fund herum wird alles gerechnet
SLOWEST = 45.0  # px/s bei 1920 Spalten; langsamer fliegt kein Ball
FASTEST = 5400.0
LIES_PX, LIES_FROM_S, LIES_TO_S = 4.0, 0.4, 1.2  # War vor so langer Zeit an derselben Stelle ein Ball, liegt er dort
SMALL = 192, 144  # Ausschnitt für Lücken im 512 Spalten breiten Netzbild
ROOM = [(s - 40) * 1920 / 512 for s in SMALL]  # so weit dürfen die erwarteten Orte darin auseinanderliegen
TRIES = 2  # so oft wird ein Bild ohne Ball noch einmal angesehen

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

    def __init__(self, fps: float, width: int, run, every: int = 3, gaps: bool = True):
        self.fps, self.run, self.every, self.gaps = fps, run, max(1, every), gaps
        self.stride = max(1, round(fps / 30))
        self.px = width / 1920
        self.gap, self.tail, self.around = round(GAP_S * fps), max(1, round(TAIL_S * fps)), round(AROUND_S * fps)
        self.wait = self.around + 4 * self.stride + (self.gap if gaps else 0)
        self.n = self.once = self.done = self.checked = 0  # once: so weit reicht der erste Durchgang, checked: so weit sind die Lücken geprüft
        self.hits: dict[int, list] = {}
        self.ran: set[int] = set()  # gerechnete Fenster
        self.skipped: list[int] = []  # Fenster des ersten Durchgangs, die noch dazukommen könnten
        self.tried: dict[int, int] = {}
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
            self._first(self.once + o)
        self.once = self.n
        self._wake()
        self._gaps(self.once - self.wait)

    def finish(self) -> None:
        self._gaps(self.n - 2 * self.stride)
        self.done = self.n

    # ---- erster Durchgang

    def _first(self, a: int) -> None:
        nr = a // (3 * self.stride) * self.stride + a % (3 * self.stride)  # laufende Nummer des Fensters
        if nr % self.every:
            self.skipped.append(a)
        else:
            self._run(a)

    def _run(self, a: int, where=None) -> None:
        self.ran.add(a)
        self.count += 1
        self.run(a, where)

    def _flies(self, a: int) -> bool:
        """Ist im Fenster ab a ein Ball, der nicht nur daliegt?"""
        return any(not self._lies(i, p) for i in range(a, a + 3 * self.stride, self.stride) for p in self.hits.get(i, ()))

    def _lies(self, i: int, p) -> bool:
        d = LIES_PX * self.px
        lo, hi = i - round(LIES_TO_S * self.fps), i - round(LIES_FROM_S * self.fps)
        return any(abs(p[0] - q[0]) < d and abs(p[1] - q[1]) < d for j in range(max(0, lo), hi + 1) for q in self.hits.get(j, ()))

    def _wake(self) -> None:
        """Ausgelassene Fenster nachholen, solange in ihrer Nähe ein Ball fliegt."""
        self.skipped = [a for a in self.skipped if a >= self.checked]
        reach = self.around + 2 * self.stride
        again = bool(self.skipped)
        while again:
            again = False
            near = [a for a in sorted(self.ran) if a >= self.checked - reach and self._first_pass(a) and self._flies(a)]
            for a in [a for a in self.skipped if any(abs(a - b) <= reach for b in near)]:
                self.skipped.remove(a)
                self._run(a)
                again = True

    def _first_pass(self, a: int) -> bool:
        return a % (3 * self.stride) < self.stride

    # ---- Lücken

    def _gaps(self, to: int) -> None:
        while self.checked < to:
            a = self.checked
            self.checked += 1
            if not self.gaps or self._first_pass(a):
                continue
            ids = range(a, a + 3 * self.stride, self.stride)
            if any(self._worth(i) for i in ids):
                for i in ids:
                    self.tried[i] = self.tried.get(i, 0) + 1
                self._run(a, self._where(ids))
        self.done = max(self.done, self.checked)

    def _seen(self, i: int) -> bool:
        """Hat der erste Durchgang Bild i angesehen? Sonst fehlt dort nichts, es war nur nicht dran."""
        block = i // (3 * self.stride) * 3 * self.stride
        return block + (i - block) % self.stride in self.ran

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
                spots.append(self.hits[before if before is not None else after][0])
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

    def _speed(self, i: int, j: int) -> float:
        """Kleinster Weg zwischen den Bällen zweier Bilder in px/s."""
        return min(((p[0] - q[0]) ** 2 + (p[1] - q[1]) ** 2) ** 0.5 for p in self.hits[i] for q in self.hits[j]) / abs(i - j) * self.fps / self.px

    def _worth(self, i: int) -> bool:
        if i in self.hits or self.tried.get(i, 0) >= TRIES or not self._seen(i):
            return False
        before, after = self._next(i, -1), self._next(i, 1)
        if before is not None and after is not None:
            return self._speed(before, after) >= SLOWEST
        j, d = (before, -1) if before is not None else (after, 1)
        if j is None or abs(i - j) > self.tail:
            return False
        k = next((j + d * k for k in range(1, round(0.12 * self.fps) + 2) if j + d * k in self.hits), None)
        return k is not None and SLOWEST <= self._speed(j, k) <= FASTEST
