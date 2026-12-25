"""Welcher der beiden Spieler steht bei welchem Punkt vorn? Unterschieden werden sie an der Farbe des Oberteils.

Nach einem ungeraden Spiel wechseln Aufschläger und Seiten zugleich: Von der Kamera aus schlägt weiter dieselbe Seite auf. Nur
an den Spielern selbst ist zu sehen, dass ein neues Spiel begonnen hat.
"""
from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Optional, Sequence

import numpy as np

from ballistic.camera_motion import _rot

# Farben als Y, U, V. So stark schwankt derselbe Spieler auf derselben Seite mindestens (Haltung, Schatten, Rauschen)
FLOOR = np.array([12.0, 4.0, 4.0])
CAP = 4.0  # höchstens so viel zählt eine Messung: Ein verrutschter Ausschnitt soll nichts entscheiden
NEW = 3.0  # so viel kostet die erste Messung eines Spielers auf einer Seite: Womit sie zu vergleichen wäre, fehlt noch
RECENT = 3  # so viele Messungen davor oder danach zeigen, wie ein Spieler auf einer Seite gerade aussieht; das Licht ändert sich
WINDOW = 6  # so viele gemessene Punkte vor und nach einem Wechsel werden verglichen, ob wirklich beide getauscht haben
APART = 3.0  # Streuungen; so weit müssen die Farben vor und nach dem Wechsel auseinanderliegen
SAME = 1.0  # Streuungen; so nah beieinander sehen beide gleich aus
MIRROR = 0.2  # was hinten heller wird, muss vorn dunkler werden, mindestens um diesen Anteil; sonst war es das Licht oder ein neues Hemd
# Kosten vor einem Punkt für (bleiben, wechseln): wo ein neues Spiel beginnen kann und sonst (ein Punkt fehlt, Tiebreak)
MAYBE, RARELY = (-math.log(0.8), -math.log(0.2)), (0.0, 6.0)
SHORTEST = 4  # Punkte; so lange bleibt jeder mindestens auf seiner Seite
SURE = 0.95  # so wahrscheinlich muss sein, wer vorn steht und ob gewechselt wurde, sonst bleibt es offen
FIXED = 1000.0  # was der Nutzer gezeigt hat, wiegt schwerer als alle Farben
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


def _cost(measured, switch, who: np.ndarray, told) -> float:
    """Wie schlecht passen die Farben dazu, dass who[k] bei Punkt k vorn steht? Jede wird aus den letzten desselben Spielers auf
    derselben Seite vorhergesagt. So kostet ein Wechsel wenig, wenn danach alles wieder aussieht wie schon einmal."""
    total = FIXED * sum(who[k] != a for k, a in told)
    for k in range(1, len(who)):
        total += switch[k][int(who[k] != who[k - 1])]
    for points, colors in measured:
        before: tuple[list, list] = ([], [])
        for k, c in zip(points, colors):
            known = before[who[k]]
            total += min(CAP, 0.5 * float(((c - np.median(known[-RECENT:], axis=0)) ** 2).sum())) if known else NEW
            known.append(c)
    return total


def _both_moved(far: np.ndarray, near: np.ndarray, who: np.ndarray, k: int) -> bool:
    """Haben beide getauscht, als vor Punkt k gewechselt wurde? Sonst war es das Licht oder ein neues Hemd."""
    at = [g for g in range(1, len(who)) if who[g] != who[g - 1]]
    lo, hi = max([0, *(g for g in at if g < k)]), min([len(who), *(g for g in at if g > k)])
    moved = []
    for x, sign in ((far, 1), (near, -1)):
        a, b = (y[~np.isnan(y[:, 0])] for y in (x[lo:k], x[k:hi]))
        if len(a) and len(b):
            moved.append(sign * (np.median(b[:WINDOW], axis=0) - np.median(a[-WINDOW:], axis=0)))
    if not moved:
        return True
    small, big = min(moved, key=np.linalg.norm), max(moved, key=np.linalg.norm)
    # Wer vorher vorn war, ist jetzt hinten: Beide Unterschiede zeigen in dieselbe Richtung
    return np.linalg.norm(big) >= APART and (len(moved) < 2 or float(big @ small) >= MIRROR * float(big @ big))


def _guesses(far: np.ndarray, near: np.ndarray) -> list[np.ndarray]:
    """Womit die Suche beginnt: alle Punkte gleich, oder nach der Richtung geteilt, in der sich die Farben am meisten unterscheiden."""
    n = len(far)
    out = [np.zeros(n, int)]
    x = [sign * (c - np.nanmedian(c, axis=0)) if (~np.isnan(c[:, 0])).any() else c for c, sign in ((far, 1), (near, -1))]
    both = np.concatenate([c[~np.isnan(c[:, 0])] for c in x])
    if len(both) < 2:
        return out
    v = np.ones(3)
    for _ in range(50):  # Hauptrichtung
        v = both.T @ (both @ v)
        length = np.linalg.norm(v)
        if length < 1e-12:
            return out
        v = v / length
    score = [[float(c[k] @ v) for c in x if not np.isnan(c[k, 0])] for k in range(n)]
    value = np.array([np.mean(q) if q else np.nan for q in score])
    s = np.sort(value[~np.isnan(value)])
    if len(s) < 2:
        return out
    cut = min(range(1, len(s)), key=lambda i: ((s[:i] - s[:i].mean()) ** 2).sum() + ((s[i:] - s[i:].mean()) ** 2).sum())
    who, last = np.zeros(n, int), 0
    for k in range(n):
        last = last if np.isnan(value[k]) else int(value[k] > (s[cut - 1] + s[cut]) / 2)
        who[k] = last
    return out + [who]


def _evidence(xs, who: np.ndarray, told) -> np.ndarray:
    """Je Punkt, wie schlecht seine Farben zu Spieler 0 und 1 vorn passen, verglichen mit denselben kurz davor und kurz danach."""
    out = np.zeros((len(who), 2))
    for x in xs:
        seen = ~np.isnan(x[:, 0])
        for k in np.nonzero(seen)[0]:
            for g in (0, 1):
                i = np.nonzero(seen & (who == g))[0]
                near = [np.median(x[q], axis=0) for q in (i[i < k][-RECENT:], i[i > k][:RECENT]) if len(q)]
                out[k, g] += min([CAP, *(0.5 * float(((x[k] - m) ** 2).sum()) for m in near)]) if near else NEW
    for k, a in told:
        out[k, 1 - a] += FIXED
    return out


def _probabilities(cost: np.ndarray, switch) -> tuple[np.ndarray, np.ndarray]:
    """Über alle Möglichkeiten: je Punkt, wie wahrscheinlich 1 vorn steht, und je Lücke, wie wahrscheinlich gewechselt wurde."""
    n = len(cost)
    ahead, back = -cost, np.zeros((n, 2))
    for k in range(1, n):
        ahead[k] += [np.logaddexp(ahead[k - 1, g] - switch[k][0], ahead[k - 1, 1 - g] - switch[k][1]) for g in (0, 1)]
    for k in range(n - 2, -1, -1):
        r = back[k + 1] - cost[k + 1]
        back[k] = [np.logaddexp(r[g] - switch[k + 1][0], r[1 - g] - switch[k + 1][1]) for g in (0, 1)]

    def share(a: float, b: float) -> float:  # von b
        return 1 / (1 + math.exp(max(-700.0, min(700.0, a - b))))

    one = np.array([share(*(ahead[k] + back[k])) for k in range(n)])
    changed = []
    for k in range(n - 1):
        r = back[k + 1] - cost[k + 1]
        changed.append(share(*(np.logaddexp(ahead[k, 0] + r[g] - switch[k + 1][g], ahead[k, 1] + r[1 - g] - switch[k + 1][g]) for g in (0, 1))))
    return one, np.array(changed)


def _search(far: np.ndarray, near: np.ndarray, switch, told, so_far: Optional[np.ndarray] = None) -> np.ndarray:
    """Wer bei welchem Punkt vorn steht (0 oder 1), damit die Farben am besten passen. so_far: So sah es ohne die Bilder aus."""
    n = len(far)
    measured = [(np.nonzero(~np.isnan(x[:, 0]))[0], x[~np.isnan(x[:, 0])]) for x in (far, near)]
    best, least = np.zeros(n, int), math.inf
    for who in ([] if so_far is None else [so_far]) + _guesses(far, near):
        banned: set[int] = set()
        free = switch
        while True:
            cost = math.inf
            while True:  # Punkte neu zuordnen, dann alles ab einem Punkt vertauschen, solange es besser passt
                other = (_probabilities(_evidence((far, near), who, told), free)[0] > 0.5).astype(int)
                tries = [who, other, *(np.concatenate([who[:k], 1 - who[k:]]) for k in range(n))]
                costs = [round(_cost(measured, free, w, told), 6) for w in tries]
                i = min(range(n + 2), key=lambda j: costs[j])
                if costs[i] >= cost - 1e-6:
                    break
                who, cost = tries[i], costs[i]
            wrong = [] if told else [k for k in range(1, n) if who[k] != who[k - 1] and k not in banned and not _both_moved(far, near, who, k)]
            if not wrong:
                break
            banned.add(wrong[0])
            free = [(0.0, FIXED) if k in banned else s for k, s in enumerate(switch)]
            who = np.concatenate([who[: wrong[0]], 1 - who[wrong[0] :]])
        if cost < least - 1e-6:
            best, least = who, cost
    return best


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
    if not n:
        return Sides([], [])
    F, N = (np.array([[np.nan] * 3 if c is None else c for c in x], float).reshape(n, 3) for x in (far, near))
    told = [] if shown is None else [(k, int(a)) for k, a in enumerate(shown) if a is not None]
    switch = [MAYBE if game_can_start is None or game_can_start[k] else RARELY for k in range(n)]
    f, v = F / _spread(F), N / _spread(N)
    who = _search(f, v, switch, [])
    if (who == who[0]).all():  # Kein Wechsel zu sehen: Das sagt nur etwas aus, wenn beide deutlich verschieden aussehen
        a, b = (np.nanmedian(x, axis=0) if (~np.isnan(x[:, 0])).any() else None for x in (F, N))
        if a is None or b is None or not (np.abs(a - b) > UNLIKE).any():
            answers = dict(told)  # an der Farbe nicht zu unterscheiden: Es gilt nur, was gezeigt ist
            return Sides([int(answers[k] != told[0][1]) if k in answers else None for k in range(n)], [None] * (n - 1))
    if told:
        who = _search(f, v, switch, told, who)
        looks = [[np.median(q, axis=0) for q in (x[seen & (who == 0)], x[seen & (who == 1)]) if len(q)] for x in (f, v) for seen in [~np.isnan(x[:, 0])]]
        if all(np.linalg.norm(q[0] - q[1]) < SAME for q in looks if len(q) == 2):
            switch = [RARELY] * n  # Die Farben zeigen nichts von dem, was der Nutzer sagt: Gewechselt wurde nur, wo er es zeigt
    one, changed = _probabilities(_evidence((f, v), who, told), switch)
    front: list[Optional[int]] = [None if 1 - SURE < p < SURE else int(p > 0.5) for p in one]
    change: list[Optional[bool]] = [None if 1 - SURE < p < SURE else bool(p > 0.5) for p in changed]
    known = [k for k in range(n) if not (np.isnan(F[k, 0]) and np.isnan(N[k, 0])) or k in dict(told)]
    for a, b in zip(known, known[1:]):  # dazwischen ist niemand gemessen
        if b == a + 1 or front[a] is None or front[b] is None:
            continue
        if front[a] == front[b] and b - a <= SHORTEST:
            front[a:b], change[a:b] = [front[a]] * (b - a), [False] * (b - a)
        elif front[a] != front[b] and True not in change[a:b]:  # irgendwo hier, aber wo?
            front[a + 1 : b], change[a:b] = [None] * (b - a - 1), [None] * (b - a)
    # Vor dem ersten und nach dem letzten Punkt, von dem man etwas weiß, ist alles möglich
    front = [q if known[0] <= k <= known[-1] else None for k, q in enumerate(front)]
    first = next((q for q in front if q is not None), 0)
    return Sides([None if q is None else q ^ first for q in front], [q if known[0] <= k < known[-1] else None for k, q in enumerate(change)])
