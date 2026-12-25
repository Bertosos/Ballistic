"""Schlagton: Wann genau wurde getroffen?

Der Treffer ist als scharfer Knall zu hören, auf wenige Millisekunden genau. Im Bild (30 je Sekunde) fehlen beim Aufschlag dagegen
oft die ersten Bilder, und schon ein Bild Verspätung macht rund 8 % beim Tempo aus.

Der Ton liegt je Video um einen festen Betrag neben dem Bild (Aufnahme, Schnittprogramm). Dieser Versatz ergibt sich aus den
Aufschlägen selbst: Er ist die Verschiebung, bei der zu möglichst vielen Treffern im Bild ein Knall passt. Dazu kommt die Laufzeit des
Schalls (30 m bis zum hinteren Aufschläger: fast 90 ms). Passt es nicht oft genug zusammen, bleibt der Ton außen vor.
Alle Zeiten hier sind die der Ballspur, also Bildnummer durch Bildrate (Sound.on_frames).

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
    """Alle Knalle eines Videos: Zeit [s] und Anstieg der Lautstärke [dB] gegenüber den 20 ms davor."""

    def __init__(self, t: Sequence[float], rise: Sequence[float]):
        self.t, self.rise = np.asarray(t, float), np.asarray(rise, float)

    @classmethod
    def listen(cls, samples: np.ndarray, rate: int, start: float = 0.0) -> Sound:
        """samples: eine Tonspur mit Werten von -1 bis 1, start: Zeit des ersten Werts."""
        skip = max(1, rate // 16000)  # der Filter lässt nur bis 6 kHz durch, mehr als 16000 Werte je Sekunde braucht es danach nicht
        hop = round(STEP * rate / skip)  # Werte je Schritt
        half = hop * skip
        n = np.arange(-half, half + 1)
        low = lambda f: 2 * f / rate * np.sinc(2 * f / rate * n)  # noqa: E731
        band = (low(min(BAND[1], 0.45 * rate)) - low(BAND[0])) * np.hamming(len(n))
        if len(samples) < len(band):
            return cls([], [])
        y = np.convolve(samples, band, "valid")[::skip]
        steps = len(y) // hop
        loud = 10 * np.log10((y[: steps * hop].reshape(steps, hop) ** 2).mean(1) + SILENCE)
        return cls(*_claps(loud, start + (half + 0.5 * half) / rate, half / rate))

    def on_frames(self, times: Sequence[float], fps: float) -> Sound:
        """Dieselben Knalle in der Zeit der Ballspur (Bildnummer durch Bildrate). Fehlt im Video ein Bild, läuft sie der echten Zeit
        um ein Bild davon. times: echte Zeit jedes Bilds."""
        times = np.asarray(times, float)
        k = np.clip(np.searchsorted(times, self.t) - 1, 0, len(times) - 2)
        return Sound((k + (self.t - times[k]) / (times[k + 1] - times[k])) / fps, self.rise)

    def claps(self, lo: float, hi: float) -> list[tuple[float, float]]:
        """Knalle zwischen lo und hi: (Zeit, Anstieg), der stärkste zuerst."""
        k = np.nonzero((self.t >= lo) & (self.t <= hi))[0]
        return [(float(self.t[i]), float(self.rise[i])) for i in k[np.argsort(-self.rise[k], kind="stable")]]


def _claps(loud: np.ndarray, start: float, step: float) -> tuple[np.ndarray, np.ndarray]:
    """Die stärksten Anstiege, keine zwei näher als APART. loud: Lautstärke je Schritt [dB], start: Mitte des ersten Schritts."""
    if len(loud) < BEFORE + 3:
        return np.zeros(0), np.zeros(0)
    smooth = (loud[:-2] + loud[1:-1] + loud[2:]) / 3  # gehört zu Schritt 1 bis n - 2
    total = np.cumsum(np.r_[0.0, smooth])
    rise = smooth[BEFORE:] - (total[BEFORE:-1] - total[: -BEFORE - 1]) / BEFORE
    apart, free, found = round(APART / step), np.ones(len(rise), bool), []
    for k in np.nonzero(rise >= MIN_RISE)[0][np.argsort(-rise[rise >= MIN_RISE], kind="stable")]:
        if free[k]:
            found.append(int(k))
            free[max(0, k - apart + 1) : k + apart] = False
    found.sort()
    return start + (np.array(found, float) + 1 + BEFORE) * step, rise[found]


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
