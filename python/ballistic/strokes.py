"""Vorhand oder Rückhand: Auf welcher Körperseite ist der Ball kurz vor dem Treffer? Volley: Trifft ihn der Spieler vorn am Netz aus der Luft?

Der vordere Spieler ist von hinten zu sehen: Beim Rechtshänder liegt der Ball bei der Vorhand rechts vom Körper. Der hintere schaut
zur Kamera, dort ist es umgekehrt. Gemessen wird der Abstand Ball - Mitte des Spielerkastens in Körperhöhen in den letzten Bildern
mit Ball vor dem Treffer. Oft kreuzt der Ball dabei noch vor dem Körper zur anderen Seite, deshalb zählt, wo er gleich darauf wäre.
Nach dem Treffer zählt nichts mehr, da ist der Ball schon unterwegs. Ist der Abstand zu klein oder
fehlt der Ball, entscheidet die Körperhaltung: Holt die Schlaghand auf ihrer Seite aus oder vor dem Körper auf der anderen? Fehlt der
Spieler oder ist auch sie nicht eindeutig, bleibt die Schlagart offen (None). Ergebnisse an echten Videos: docs/UEBERGABE.md.

Volley (auch ein Schmetterball): Seit dem Schlag des Gegners gab es auf der eigenen Seite keinen Aufsprung, und der Spieler steht nah
am Netz. Weiter hinten wird fast jeder zweite Aufsprung übersehen, dort sagt sein Fehlen nichts.
"""
from __future__ import annotations

from typing import Callable, Optional

import numpy as np

from .court import Side

BEFORE = 10 / 30  # s vor dem Treffer, in denen der Ball gesucht wird
BOX_GAP = 6 / 30  # s, so weit darf der nächste Spielerkasten vom Ballbild entfernt sein
TREND, AHEAD = 4 / 30, 2 / 30  # s; so lange zählt die Flugrichtung, und so weit wird sie verlängert
LAST = 2  # so viele Ballorte vor dem Treffer, wenn es für die Richtung zu wenige sind
MIN_OFFSET = 0.12  # Körperhöhen
CUT_OFF, MIN_VISIBLE = 0.0075, 0.046  # Bildhöhen; so nah am unteren Rand ist der Spieler abgeschnitten, und so viel von ihm muss zu sehen sein

HANDS_BEFORE = range(2, 7)  # Bilder vor dem Treffer bei 30 Bildern je Sekunde, in denen die Hände zählen
HAND_LIMIT, HAND_DOUBT = 0.03, 0.05  # Körperhöhen, an 89 von Hand bestimmten Schlägen gewählt

FEET_GAP = 0.6  # s um den Treffer, in denen die Füße gesucht werden; am Netz verdeckt der vordere Spieler oft den hinteren
VOLLEY_DEPTH = 9.5  # m vom Netz; in den Prüfvideos standen Volleyspieler bis 8,7 m, alle anderen ab 10,4 m
VOLLEY_FLIGHT = 2.0  # s seit dem Schlag des Gegners; länger bleibt kaum ein Ball in der Luft

FOREHAND, BACKHAND = "vorhand", "rueckhand"


def body_offset(uv: np.ndarray, box: Callable[[int], Optional[tuple]], t: float, fps: float) -> Optional[float]:
    """Abstand des Balls von der Körpermitte beim Treffer in Körperhöhen, positiv = rechts im Bild.

    uv: Ballspur je Bild (NaN = nicht gesehen); box(i): Kasten (x, y, Breite, Höhe) des Spielers in Bild i oder None. Beides in
    denselben Pixeln.
    """
    hit, before, gap, trend = round(t * fps), round(BEFORE * fps), round(BOX_GAP * fps), round(TREND * fps)
    frames, offsets = [], []
    for i in range(min(hit, len(uv) - 1), max(-1, hit - before - 1), -1):
        if np.isnan(uv[i, 0]):
            continue
        if frames and frames[0] - i > trend:
            break
        near = sorted((abs(j - i), j) for j in range(max(0, i - gap), min(len(uv), i + gap + 1)))
        b = next((b for _, j in near if (b := box(j)) is not None), None)
        if b is not None:
            frames.append(i)
            offsets.append((uv[i, 0] - b[0] - b[2] / 2) / b[3])
    if len(offsets) <= LAST:
        return float(np.median(offsets)) if offsets else None
    x = (np.array(frames) - np.mean(frames)) / fps
    return float(np.mean(offsets) + np.dot(x, offsets) / np.dot(x, x) * ((frames[0] - np.mean(frames)) / fps + AHEAD))


def reaching_box(boxes, head: Callable[[tuple], Optional[float]], height: int) -> Optional[tuple]:
    """Der vordere Spieler, wenn kein ganzer Mensch zu sehen ist: mit weitem Ausfallschritt, oder die Beine ragen unten aus dem Bild. Für
    die Körperseite des Balls genügt das, für seinen Standort nicht. Der Kasten (x, y, Breite, Höhe) reicht bis zu den Füßen.
    head: Höhe in Pixeln, die jemand mit 1,80 m hätte, dessen Kopf oben in diesem Kasten ist; None: Der stünde nicht vorn auf dem Platz."""
    found = []
    for x, y, w, h in boxes:
        full = head((x, y, w, h))
        if full is None:
            continue
        if y + h > (1 - CUT_OFF) * height:
            ok, tall = h > MIN_VISIBLE * height, max(h, full)
        else:
            ok, tall = 0.6 * full < h < 1.45 * full, h
        if ok and w < 1.1 * tall:
            found.append((w * h, (x, y, w, tall)))
    return max(found)[1] if found else None


def ball_on_right(offset: Optional[float], side: Side) -> Optional[bool]:
    """Ist der Ball rechts vom Körper, vom Spieler aus gesehen? None = nicht zu entscheiden."""
    if offset is None or abs(offset) < MIN_OFFSET:
        return None
    return (offset > 0) == (side is Side.NEAR)


def stroke(right: Optional[bool], left_handed: bool = False) -> Optional[str]:
    """Aus der Körperseite des Balls wird erst mit der Schlaghand Vorhand oder Rückhand."""
    return None if right is None else FOREHAND if right != left_handed else BACKHAND


def hand_offset(offsets: list[Optional[float]], side: Side) -> Optional[float]:
    """Waagrechter Abstand einer Hand von der Mitte aus Schultern und Hüfte in Körperhöhen, positiv = rechts, vom Spieler aus.
    offsets: je Bild aus HANDS_BEFORE, positiv = rechts im Bild, None = nicht erkannt. Einzelne Bilder liegen daneben, daher der Median."""
    seen = [o for o in offsets if o is not None]
    return float(np.median(seen)) * (1 if side is Side.NEAR else -1) if len(seen) >= 2 else None


def stroke_by_hands(right_hand: Optional[float], left_hand: Optional[float], left_handed: bool = False) -> Optional[str]:
    """Vorhand oder Rückhand an der Schlaghand kurz vor dem Treffer, nur für Schläge, bei denen `stroke` nichts sagt."""
    hand = right_hand if not left_handed else None if left_hand is None else -left_hand
    return None if hand is None or abs(hand - HAND_LIMIT) < HAND_DOUBT else FOREHAND if hand > HAND_LIMIT else BACKHAND


def feet_depth(depth: Callable[[int], Optional[float]], n: int, t: float, fps: float) -> Optional[float]:
    """Abstand der Füße vom Netz [m] beim Treffer: Median über das Zeitfenster, denn einzelne Spielerkästen liegen daneben.
    depth(i): Abstand in Bild i oder None; n: Bilder."""
    hit, gap = round(t * fps), round(FEET_GAP * fps)
    found = [d for i in range(max(0, hit - gap), min(n, hit + gap + 1)) if (d := depth(i)) is not None]
    return float(np.median(found)) if found else None


def is_volley(bounced: bool, flight: Optional[float], depth: Optional[float]) -> bool:
    """bounced: Aufsprung auf der eigenen Seite seit dem letzten Schlag; flight: Zeit seit dem Schlag des Gegners [s], None nach einem
    Aufschlag (der Return ist nie ein Volley) oder wenn der Schlag davor nicht vom Gegner kam; depth: Abstand des Spielers vom Netz [m]."""
    return not bounced and flight is not None and flight <= VOLLEY_FLIGHT and depth is not None and depth <= VOLLEY_DEPTH
