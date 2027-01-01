"""Vorhand oder Rückhand: Wohin sind die Schultern beim Ausholen gedreht, auf welcher Körperseite ist der Ball? Volley: Trifft ihn der
Spieler vorn am Netz aus der Luft?

Beim Rechtshänder geht zur Vorhand die rechte Schulter nach hinten, zur Rückhand die linke. Das zeigt sich 0,4 bis 0,2 s vor dem Treffer
und verträgt eine ungenaue Trefferzeit; das Gelenknetz (MediaPipe Pose) liefert es. Ist die Drehung nicht deutlich, muss der Ball dazu
passen, und ist niemand zu erkennen, entscheidet er allein: Der vordere Spieler ist von hinten zu sehen, beim Rechtshänder liegt der Ball
bei der Vorhand rechts vom Körper. Der hintere schaut zur Kamera, dort ist es umgekehrt. Gemessen wird der Abstand Ball - Mitte des
Spielerkastens in Körperhöhen in den letzten Bildern mit Ball vor dem Treffer. Oft kreuzt der Ball dabei noch vor dem Körper zur anderen
Seite, deshalb zählt, wo er gleich darauf wäre. Nach dem Treffer zählt nichts mehr, da ist der Ball schon unterwegs. Sagt beides nichts,
bleibt die Schlagart offen (None). Fehlt der Spielerkasten, wird der Spieler neben dem Ball gesucht (`ball_box`). Hilft auch das nicht,
sucht hinten ein Personenfinder auf der ganzen Platzbreite (`Strip`). Bis App 0.31 entschied
zuerst der Ball und sonst die Schlaghand (`stroke_by_hands`); so bleibt es bei alten Auswertungen, deren Video weg ist.
Ergebnisse an echten Videos: docs/UEBERGABE.md.

Volley (auch ein Schmetterball): Seit dem Schlag des Gegners gab es auf der eigenen Seite keinen Aufsprung, und der Spieler steht nah
am Netz. Weiter hinten wird fast jeder zweite Aufsprung übersehen, dort sagt sein Fehlen nichts.
"""
from __future__ import annotations

from typing import Callable, NamedTuple, Optional

import numpy as np

from .court import Side

BEFORE = 10 / 30  # s vor dem Treffer, in denen der Ball gesucht wird
BOX_GAP = 6 / 30  # s, so weit darf der nächste Spielerkasten vom Ballbild entfernt sein
TREND, AHEAD = 4 / 30, 2 / 30  # s; so lange zählt die Flugrichtung, und so weit wird sie verlängert
LAST = 2  # so viele Ballorte vor dem Treffer, wenn es für die Richtung zu wenige sind
MIN_OFFSET = 0.12  # Körperhöhen
CUT_OFF, MIN_VISIBLE = 0.0075, 0.046  # Bildhöhen; so nah am unteren Rand ist der Spieler abgeschnitten, und so viel von ihm muss zu sehen sein

TURN_BEFORE = (12, 9, 6)  # Bilder vor dem Treffer bei 30 Bildern je Sekunde, in denen die Schultern zählen
MIN_TURN = 0.15  # Körperhöhen; an 539 von Hand bestimmten Schlägen aus fünf Videos gewählt, von 0,1 bis 0,2 kaum ein Unterschied
MIN_FRAMES = 2  # so viele Bilder mit erkanntem Menschen

HAND_LIMIT, HAND_DOUBT = 0.03, 0.05  # Körperhöhen; nur für Auswertungen bis App 0.31, die statt der Schultern die Hände kennen

BALL_NEAR = 0.25  # s; so nah am Treffer muss der Ball zu sehen sein, damit der Spieler neben ihm gesucht wird
AT_BASELINE = 12.5  # m vom Netz, wenn der Treffpunkt unbekannt ist
TRIES = ((0.0, 2.0), (-0.6, 1.7), (0.6, 1.7))  # Ausschnitte um den Ball: Versatz zur Seite und Kantenlänge in Körperhöhen
CROP, BODY = 1.5, 1.12  # Kante des Ausschnitts in Körperhöhen; Körperhöhe, gemessen an der Strecke Nase - Fuß
PLAUSIBLE = (0.6, 1.5)  # so groß darf der gefundene Mensch sein, gemessen an der erwarteten Körperhöhe

STRIP_HALF = 10.0  # m; so weit links und rechts der Platzmitte wird hinten gesucht
TILE, TILE_STEP = 8.0, 0.75  # Kante der Kacheln in Körperhöhen und ihr Abstand in Kanten
TALL, BESIDE = (0.55, 1.5), 0.2  # Körperhöhen; so groß muss ein Mensch im Streifen sein, so weit darf er daneben stehen
ABOVE = 1.5  # Körperhöhen über oder unter der Grundlinie, am Netz sind es 0,8; der vordere Spieler, am Rand der Kachel halb zu sehen, steht 3 tiefer
SAME = 0.5  # Breiten und Höhen; näher beieinander ist es derselbe Mensch
PACE = (1.0, 0.6)  # Körperhöhen quer und hoch; so weit kommt ein Mensch von einem Bild zum nächsten
MAX_WAY, BALL_COST, BALL_FAR = 0.6, 0.25, 4.0  # Wer sich bewegt und nah am Ball steht, ist eher der, der schlägt

FEET_GAP = 0.6  # s um den Treffer, in denen die Füße gesucht werden; am Netz verdeckt der vordere Spieler oft den hinteren
VOLLEY_DEPTH = 9.5  # m vom Netz; in den Prüfvideos standen Volleyspieler bis 8,7 m, alle anderen ab 10,4 m
VOLLEY_FLIGHT = 1.8  # s seit dem Schlag des Gegners; länger bleibt kaum ein Ball in der Luft
MIN_FALL = 0.3  # Körperhöhen; so weit muss der Ball gefallen sein, damit er unter den Füßen des hinteren Spielers als Aufsprung zählt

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


def shoulder_turn(turns: list[Optional[float]], side: Side) -> Optional[float]:
    """Wie weit ist die rechte Schulter weiter hinten als die linke, vom Spieler aus, in Körperhöhen? turns: je Bild aus TURN_BEFORE Tiefe
    der rechten minus Tiefe der linken Schulter, positiv = weiter weg von der Kamera, None = nicht erkannt. Einzelne Bilder liegen
    daneben, daher der Median."""
    seen = [t for t in turns if t is not None]
    return float(np.median(seen)) * (-1 if side is Side.NEAR else 1) if len(seen) >= MIN_FRAMES else None


def stroke_by_hands(right_hand: Optional[float], left_hand: Optional[float], left_handed: bool = False) -> Optional[str]:
    """Vorhand oder Rückhand an der Schlaghand kurz vor dem Treffer: Abstand der Hände von der Körpermitte in Körperhöhen, positiv = rechts,
    vom Spieler aus. Regel der App bis 0.31 für Schläge, bei denen `stroke` nichts sagt."""
    hand = right_hand if not left_handed else None if left_hand is None else -left_hand
    return None if hand is None or abs(hand - HAND_LIMIT) < HAND_DOUBT else FOREHAND if hand > HAND_LIMIT else BACKHAND


def stroke_by_body(turn: Optional[float], right: Optional[bool], left_handed: bool = False, hands: tuple[Optional[float], Optional[float]] = (None, None)) -> Optional[str]:
    """Vorhand oder Rückhand aus der Schulterdrehung und der Körperseite des Balls (`ball_on_right`). turn: None = niemand erkannt oder nicht
    angesehen. hands: nur wenn nach den Schultern niemand gesehen hat; dann gilt die Regel der App 0.31. Ist niemand zu erkennen, bleiben die
    Hände außen vor: Im Video NTRP 4.0 brachten sie da einen richtigen und zwei falsche Schläge."""
    ball = stroke(right, left_handed)
    if turn is None:
        return ball or stroke_by_hands(*hands, left_handed)
    body = stroke(turn > 0, left_handed)
    return body if abs(turn) >= MIN_TURN or ball == body else None


def is_unsure(turn: Optional[float], looked: bool, right: Optional[bool]) -> bool:
    """Steht die Schlagart aus `stroke_by_body` auf schwachen Füßen? Kaum gedreht und nur vom Ball gestützt, angesehen und niemand erkannt, oder
    nur an den Händen erkannt. looked: Hat das Gelenknetz nach den Schultern gesehen? Wenn nicht, gilt der Ball wie in App 0.31 als sicher."""
    return abs(turn) < MIN_TURN if turn is not None else looked or right is None


class Person(NamedTuple):
    """Ein Mensch laut Personenfinder: wie sicher, Mitte und Größe in Pixeln des Videobilds."""
    sure: float
    x: float
    y: float
    w: float
    h: float


class Strip(NamedTuple):
    """Hier steht der hintere Spieler irgendwo: von x1 bis x2, Körpermitte auf der Höhe y, h: Körperhöhe; alles in Pixeln des Videobilds."""
    x1: float
    x2: float
    y: float
    h: float

    def tiles(self) -> list[tuple[float, float, float]]:
        """Quadrate (Mitte x, Mitte y, Kante), die den Streifen mit Überlappung bedecken: Im ganzen Bild wäre er für den Finder zu klein."""
        edge = TILE * self.h
        n = max(1, int(np.ceil((self.x2 - self.x1 - edge) / (TILE_STEP * edge))) + 1)
        a, b = (self.x1 + edge / 2, self.x2 - edge / 2) if n > 1 else [(self.x1 + self.x2) / 2] * 2
        return [(a + (b - a) * i / max(1, n - 1), self.y, edge) for i in range(n)]

    def people(self, found: list[Person]) -> list[Person]:
        """Aus allen Kacheln: jeder nur einmal, und nur, wer auf dem Platz die richtige Größe hätte. Die sichersten zuerst."""
        out = []
        for p in sorted(found, key=lambda p: -p.sure):
            if all(max(abs(p.x - q.x) / max(p.w, q.w), abs(p.y - q.y) / max(p.h, q.h)) > SAME for q in out):
                out.append(p)
        return [p for p in out if TALL[0] * self.h < p.h < TALL[1] * self.h and abs(p.y - self.y) < ABOVE * self.h
                and self.x1 - BESIDE * self.h <= p.x <= self.x2 + BESIDE * self.h]


def follow(frames: list[list[Person]], strip: Strip, ball: Optional[float]) -> Optional[list[Optional[int]]]:
    """Derselbe Mensch in den Bildern vor dem Schlag: je Bild seine Nummer in frames oder None. Gibt es mehrere, zählt, wer sicher erkannt ist,
    sich bewegt und nah am Ball steht. ball: x des Balls beim Treffer; außerhalb des Streifens ist er auf dem Nachbarplatz und zählt nicht.
    None: In keinen MIN_FRAMES Bildern steht derselbe."""
    best, h = None, strip.h
    for s, l in enumerate(frames):
        for i in range(len(l)):
            way = [None] * len(frames)
            way[s] = i
            for a in (*range(s + 1, len(frames)), *range(s - 1, -1, -1)):
                last = next(frames[b][way[b]] for b in (range(a - 1, s - 1, -1) if a > s else range(a + 1, s + 1)) if way[b] is not None)
                j = min(range(len(frames[a])), key=lambda j: abs(frames[a][j].x - last.x) + abs(frames[a][j].y - last.y), default=None)
                if j is not None and abs(frames[a][j].x - last.x) < PACE[0] * h and abs(frames[a][j].y - last.y) < PACE[1] * h:
                    way[a] = j
            seen = [frames[a][j] for a, j in enumerate(way) if j is not None]
            if len(seen) < MIN_FRAMES:
                continue
            score = sum(p.sure for p in seen) / len(frames) + min(MAX_WAY, (max(p.x for p in seen) - min(p.x for p in seen)) / h)
            if ball is not None and strip.x1 <= ball <= strip.x2:
                score -= BALL_COST * min(BALL_FAR, abs(sum(p.x for p in seen) / len(seen) - ball) / h)
            if best is None or score > best[0]:
                best = score, way
    return best and best[1]


class Look:
    """Sieht einen Spieler kurz vor seinem Schlag an, Bild für Bild in der Reihenfolge des Videos. boxes: je Bild aus TURN_BEFORE der Kasten
    (x, y, Breite, Höhe) oder None. near_ball: (x, y, Körperhöhe) der Stelle neben dem Ball, an der er sonst gesucht wird, oder None; alles
    in Pixeln des Videobilds. net(x, y, Kante): die 33 Körperpunkte (x, y, z) im quadratischen Ausschnitt um (x, y), Maße in Anteilen seiner
    Kante; None: kein Mensch zu erkennen. strip: Ist so niemand zu finden, sieht finder(strip) hier nach allen Menschen, siehe `Strip.people`."""

    def __init__(self, side: Side, boxes: list[Optional[tuple]], near_ball: Optional[tuple[float, float, float]] = None, strip: Optional[Strip] = None):
        self.side, self.boxes, self.place, self.found, self.turns = side, boxes, near_ball, False, [None] * len(boxes)
        self.strip, self.ball, self.people = strip, near_ball and near_ball[0], [[] for _ in boxes]

    def see(self, k: int, net, finder=None) -> None:
        self._see(k, net)
        if self.turns[k] is None and self.strip is not None and finder is not None:
            # Welcher der Schläger ist, zeigt sich erst nach allen Bildern; dann ist dieses nicht mehr da
            self.people[k] = [(q, None if p is None else CROP * float(p[12][2] - p[11][2])) for q in finder(self.strip) for p in [net(q.x, q.y, CROP * q.h)]]

    def _see(self, k: int, net) -> None:
        p = None
        if self.boxes[k] is not None:
            x, y, w, h = self.boxes[k]
            p = net(x + w / 2, y + h / 2, CROP * h)
        if p is not None:
            self.turns[k] = CROP * float(p[12][2] - p[11][2])
        elif self.place is not None:
            self.turns[k] = self._search(net)

    def _search(self, net) -> Optional[float]:
        x, y, h = self.place
        for aside, edge in ((0.0, CROP),) if self.found else TRIES:
            u, side = x + aside * h, edge * h
            p = net(u, y, side)
            if p is None:
                continue
            top, foot = y + (p[0][1] - 0.5) * side, y + (max(q[1] for q in p[27:33]) - 0.5) * side
            tall = BODY * (foot - top)
            if not PLAUSIBLE[0] * h < tall < PLAUSIBLE[1] * h:
                continue
            u += (sum(p[i][0] for i in (11, 12, 23, 24)) / 4 - 0.5) * side
            if not self.found and (again := net(u, (top + foot) / 2 - 0.04 * tall, CROP * tall)) is not None:  # noch einmal, genau auf ihn
                p, side = again, CROP * tall
            self.place, self.found = (u, (top + foot) / 2, min(max(tall, 0.75 * h), 1.3 * h)), True
            return float(p[12][2] - p[11][2]) * side / tall
        return None

    def turn(self) -> Optional[float]:
        t = shoulder_turn(self.turns, self.side)
        if t is None and self.strip is not None and (way := follow([[q for q, _ in l] for l in self.people], self.strip, self.ball)):
            t = shoulder_turn([None if j is None else self.people[a][j][1] for a, j in enumerate(way)], self.side)
        return t


def ball_box(cam, ball: np.ndarray, side: Side, y: float) -> Optional[tuple[float, float]]:
    """Der Ball beim Treffer, wenn der Spieler keinen Kasten hat: Wie hoch ist im Bild ein Mensch mit 1,80 m neben ihm, und wie weit unter dem
    Ball ist seine Mitte? Beides in Pixeln. ball: Ort im entzerrten Bild; y: Längsposition des Treffpunkts [m], 0 = unbekannt."""
    sign = 1 if side is Side.FAR else -1
    if not (6 < sign * y < 17):
        y = sign * AT_BASELINE
    c, (d,) = cam.ray(np.asarray(ball, float)[None])
    s = (y - c[1]) / d[1]
    if s <= 0:
        return None
    x = c[0] + s * d[0]
    foot, head = cam.project([[x, y, 0.0], [x, y, 1.8]])[:, 1]
    return float(foot - head), float((foot + head) / 2 - ball[1])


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


def fell_below_feet(heights: list[tuple[float, float]], flight: float, side: Side) -> bool:
    """Ist der Ball vor dem hinteren Spieler aufgesprungen, ohne dass der Aufsprung erkannt wurde? Er fiel und war dann im Bild tiefer als dessen
    Füße, also kurz über dem Boden vor ihm. Vorn geht das nicht: Dort liegt der Boden vor dem Spieler im Bild höher als seine Füße.
    heights: (Zeit zum Treffer [s], Höhe des Balls über den Füßen in Körperhöhen), nach der Zeit geordnet."""
    top = None
    for t, z in heights:
        if side is Side.FAR and -flight + 0.1 <= t <= -0.1:
            top = z if top is None else max(top, z)
            if top - z > MIN_FALL and z < 0:
                return True
    return False
