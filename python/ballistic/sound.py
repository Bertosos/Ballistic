"""Schlagton: Wann genau wurde getroffen?

Der Treffer ist als scharfer Knall zu hören, auf wenige Millisekunden genau. Im Bild (30 je Sekunde) fehlen beim Aufschlag dagegen
oft die ersten Bilder, und schon ein Bild Verspätung macht rund 8 % beim Tempo aus.

Der Ton liegt je Video um einen festen Betrag neben dem Bild (Aufnahme, Schnittprogramm). Dieser Versatz ergibt sich aus den
Aufschlägen selbst: Er ist die Verschiebung, bei der zu möglichst vielen Treffern im Bild ein Knall passt. Dazu kommt die Laufzeit des
Schalls (30 m bis zum hinteren Aufschläger: fast 90 ms). Passt es nicht oft genug zusammen, bleibt der Ton außen vor.

Ob überhaupt geschlagen wurde, sagt der Ton nicht: Aufspringende Bälle und Schuhe knallen auch.
Nur numpy (Vorlage für den Kotlin-Port).
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Optional, Sequence

import numpy as np

SPEED = 343.0  # m/s; Schall bei 20 °C
BAND = (1500.0, 6000.0)  # Hz; darin hebt sich der Knall am besten von Stimmen und Hallenbrummen ab
STEP = 0.002  # s
BEFORE = 10  # Schritte; lauter als das Mittel davor
SILENCE = 1e-9  # Leistung (-90 dB); leiser ist keine Halle, sondern eine stumme Stelle
MIN_RISE = 12.0  # dB; Aufschläge 13 bis 28, anderes gleich daneben höchstens 12
APART = 0.04  # s zwischen zwei Knallen
OFFSETS = (-0.1, 0.4)  # s; so weit darf der Ton neben dem Bild liegen
WIDTH = 0.02  # s; so genau ist die Trefferzeit im Bild (Bildraster und Flugbahn), der Ton selbst streut um 5 bis 10 ms
SEEN_LATE = 0.2  # s; so viel zu spät wird ein Treffer im Bild gesehen, wenn die ersten Bilder fehlen; so viel zu früh dagegen nicht
ON_TIME, DELAYED, STRAY = 0.6, 0.35, 0.05  # Anteile: rechtzeitig gesehen, zu spät gesehen, fremdes Geräusch
CLOSE = 0.03  # s; so nah am Versatz zählt ein Aufschlag als Zeuge
MIN_WITNESSES, MIN_SHARE, MIN_EXPLAINED = 4, 0.25, 0.7
EARLY, LATE = 0.25, 0.1  # s; so viel früher bzw. später als im Bild darf getroffen worden sein (die App lag bis 63 ms zu spät, bis 59 zu früh)


class Sound:
    """Tonspur eines Videos (eine Spur, Werte von -1 bis 1, beliebige Abtastrate). start: Zeit des ersten Werts im Video."""

    def __init__(self, samples: np.ndarray, rate: float, start: float = 0.0):
        self.x, self.rate, self.start = samples, float(rate), start
        self.hop = max(1, round(STEP * rate))
        n = np.arange(-self.hop, self.hop + 1)
        low = lambda f: 2 * f / rate * np.sinc(2 * f / rate * n)  # noqa: E731
        self.band = (low(min(BAND[1], 0.45 * rate)) - low(BAND[0])) * np.hamming(len(n))

    def claps(self, lo: float, hi: float) -> list[tuple[float, float]]:
        """Knalle zwischen lo und hi [s]: (Zeit, Anstieg in dB gegenüber den 20 ms davor), der stärkste zuerst."""
        h, pad = self.hop, BEFORE + 3
        first = int(np.floor((lo - self.start) * self.rate / h)) - pad
        n = int(np.ceil((hi - lo) * self.rate / h)) + 2 * pad
        a = first * h - h
        part = np.zeros((n + 2) * h)  # vor dem Anfang und nach dem Ende ist es still
        i, j = max(a, 0), min(a + len(part), len(self.x))
        if j <= i:
            return []
        part[i - a : j - a] = self.x[i:j]
        y = np.convolve(part, self.band, "same")[h : (n + 1) * h]
        loud = 10 * np.log10((y.reshape(n, h) ** 2).mean(1) + SILENCE)
        loud = (loud[:-2] + loud[1:-1] + loud[2:]) / 3  # gehört zu Schritt 1 bis n - 2
        total = np.cumsum(np.r_[0.0, loud])
        rise = loud[BEFORE:] - (total[BEFORE:-1] - total[: -BEFORE - 1]) / BEFORE
        t = self.start + (first + 1 + BEFORE + np.arange(len(rise))) * h / self.rate
        out: list[tuple[float, float]] = []
        lo = max(lo, self.start + (BEFORE + 2) * h / self.rate)  # davor gibt es nichts zum Vergleichen
        for k in np.argsort(-rise, kind="stable"):
            if rise[k] < MIN_RISE:
                break
            if lo <= t[k] <= hi and all(abs(t[k] - q) >= APART for q, _ in out):
                out.append((float(t[k]), float(rise[k])))
        return out


@dataclass
class Offset:
    seconds: float  # so viel später als im Bild ist etwas zu hören, ohne die Laufzeit des Schalls
    spread: float  # s; mittlere Abweichung der Zeugen
    witnesses: int
    of: int


def find_offset(sound: Sound, hits: Sequence[tuple[float, float]]) -> Optional[Offset]:
    """Versatz zwischen Ton und Bild. hits: Treffer im Bild als (Zeit, Entfernung zur Kamera [m]).

    Fehlen nach dem Treffen Bilder, erscheint er im Bild zu spät, deutlich zu früh dagegen selten. Gesucht ist deshalb nicht die mittlere
    Verschiebung, sondern eine, bei der viele Treffer genau passen und die übrigen nur auf dieser einen Seite daneben liegen."""
    if len(hits) < MIN_WITNESSES:
        return None
    grid = np.arange(OFFSETS[0], OFFSETS[1] + STEP / 2, STEP)
    score, late = np.zeros(len(grid)), []
    for t, d in hits:
        seen = t + d / SPEED
        gaps = np.array([q - seen for q, _ in sound.claps(seen + OFFSETS[0] - SEEN_LATE, seen + OFFSETS[1])])
        if len(gaps):
            r = grid[:, None] - gaps  # so viel zu spät wäre der Treffer im Bild gesehen
            p = ON_TIME * np.exp(-0.5 * (r / WIDTH) ** 2) / (WIDTH * np.sqrt(2 * np.pi)) + DELAYED * ((r > 0) & (r < SEEN_LATE)) / SEEN_LATE
            score += np.log(p.max(1) + STRAY / (OFFSETS[1] - OFFSETS[0] + SEEN_LATE))
            late.append(r)
    if not late:
        return None
    k = int(np.argmax(score))
    miss = np.array([np.abs(r[k]).min() for r in late])
    near = miss[miss <= CLOSE]
    explained = sum(bool(np.any((r[k] > -CLOSE) & (r[k] < SEEN_LATE))) for r in late)
    if len(near) < max(MIN_WITNESSES, MIN_SHARE * len(hits)) or explained < MIN_EXPLAINED * len(hits):
        return None
    return Offset(float(grid[k]), float(near.mean()), len(near), len(hits))


def contact(sound: Sound, offset: Offset, t: float, distance: float) -> Optional[float]:
    """Genaue Zeit des Treffers, der im Bild etwa bei t liegt; None, wenn dort nichts knallt."""
    shift = offset.seconds + distance / SPEED
    found = sound.claps(t + shift - EARLY, t + shift + LATE)
    return found[0][0] - shift if found else None
