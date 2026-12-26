"""Wer hat den Punkt gewonnen? Vorschlag aus den Schlägen eines Ballwechsels und aus dem Spielstand.

Zwei Stufen:
1. Für jeden Schlag wird geschätzt, wie wahrscheinlich er ein Fehler war (Aufsprung im Aus, Netz, vorhergesagte Landung).
   Der Punkt endet mit dem ersten Fehler oder mit einem Ball, der nicht zurückkommt. Weil nach dem Punktende oft noch
   gespielt wird, zählt ein späterer Schlag nicht als Beweis, dass der Ball davor gut war.
2. Alle Punkte zusammen müssen einen gültigen Spielstand ergeben: Ein Spiel endet erst mit vier Punkten und zwei Vorsprung,
   und an der Aufschlagseite ist zu sehen, wann spätestens ein Spiel zu Ende war. Das korrigiert unsichere Punkte.

Nur numpy (Vorlage für den Kotlin-Port).
"""
from __future__ import annotations

import math
from dataclasses import dataclass
from functools import lru_cache
from math import erf, sqrt
from typing import Callable, Optional, Sequence

import numpy as np

from .arcs import DirectionHit
from .camera import Camera
from .court import BALL_RADIUS, HALF_LENGTH, SINGLES_HALF_WIDTH, CourtHalf, Side, call_ball, half_court
from .shots import HIT_DEPTH, VideoAnalysis, VideoEvent, _follow, call_uncertainty, flight_from_player, image_bounce
from .trajectory import net_height_at

# Anteil der Schläge, die ein Fehler sind, wenn sonst nichts bekannt ist, je Seite des Schlägers. Von hinten ist es mehr: Dort sind
# Ball und Spieler klein, und oft fehlt der letzte Schlag. An 106 Punkten eines Matches eingestellt.
FAULT = {"near": 0.12, "far": 0.45}
SERVER = 0.6  # so oft gewinnt der Aufschläger den Punkt, wenn sonst nichts bekannt ist (in dem Match 67 von 106)
RETURNED_GOOD = 0.85  # so oft kommt ein guter Ball zurück
AFTER_FAULT = 0.35  # so oft wird ein Ball noch geschlagen, der schon im Aus war
AFTER_NET = 0.1  # nach einem Ball ins Netz viel seltener: Beim Gegner kommt er nicht an. Folgt doch ein Schlag, war es meist kein Netzball
AFTER_WINNER = 0.15  # so oft wird ein Ball noch geschlagen, der schon zweimal aufgesprungen ist
AFTER_MORE = 0.3  # und so oft danach noch einmal
# Kam der letzte Ball von vorn an? Rührt sich der Gegner danach noch, war er so viel seltener ein Fehler, sonst so viel häufiger.
# An drei Matches geprüft (226 Punkte): Zwischen 1,25 und 1,75 wird jedes davon besser.
REACTION = 1.5
# Mit einem einzelnen Fehlaufschlag endet kein Punkt. Nur ein Aufschlag erkannt, und niemand sah ihn im Aus aufkommen: Dann wurde
# eher der Ball nach dem Netz übersehen als der 1. Aufschlag. An fünf Videos gewann der Aufschläger 19 von 24 solcher Punkte, mit
# zwei erkannten Aufschlägen 3 von 12.
LONE_SERVE = 0.3
# In Videos, die zwischen den Punkten geschnitten sind, kommt der Schnitt fast immer gleich lange nach dem Ende (in vier Videos meist nach
# 1,7 bis 4,5 s). Liegt ein mögliches Ende weit davor oder dicht dran, war es wohl keines.
TAIL_SD, TAIL_FLOOR = 0.35, 0.05  # Streuung (logarithmisch); so viel zählt ein Ende mindestens noch, das gar nicht passt
TAIL_LEAST, TAIL_SHARE = 5, 0.75  # so viele deutliche Punkte müssen den üblichen Nachlauf zeigen, und nach diesem Anteil aller Punkte muss geschnitten sein
UNSEEN = 1.65  # Vergeht vom letzten Schlag bis zum Schnitt so viel mehr als üblich, fehlt wohl noch einer: Dann ist offen, wer gewonnen hat
DOUBTFUL = 0.3  # so oft waren auch die zweifelhaften Schläge echt
FARTHEST = 2 * HALF_LENGTH  # m hinter dem Netz; weiter fliegt kein Ball, da stimmt die Bahn nicht
SURE = 0.03  # sicherer wird kein einzelnes Merkmal
UNSURE = 0.3  # m; ab dieser Unsicherheit zählt mehr, wo der Gegner den Ball zurückschlug
DOUBT = 0.03  # m; im Zweifel gilt der Ball als gut, so zählen auch die Spieler
# Vorhergesagte Landung gegen gesehene Aufsprünge gemessen (Streuung quer, Streuung längs, längs zu kurz vorhergesagt) in m
LANDING = {"far": (0.35, 2.5, 0.0), "near": (0.35, 4.0, 2.5)}  # nach Seite des Schlägers
NET_SD = 0.35  # m; Streuung der vorhergesagten Höhe über dem Netz


def _phi(x: float) -> float:
    return 0.5 * (1 + erf(x / sqrt(2)))


def _bounded(p: float) -> float:
    return min(1 - SURE, max(SURE, p))


@dataclass
class ShotEvidence:
    """Was über einen Schlag bekannt ist. Alle Abstände in Metern."""

    t: float
    side: Side
    real: bool = True  # Flugbahn oder Spieler passen zu einem Schlag (sonst Ausrollen, zweiter Aufsprung ...)
    line: Optional[tuple[float, float]] = None  # gesehener Aufsprung: Abstand zur Linie (+ = drin) und Unsicherheit
    net: bool = False  # am Netz hängen geblieben
    landing: Optional[tuple[float, float]] = None  # vorhergesagte Landung: |x| und Abstand hinter dem Netz
    clearance: Optional[float] = None  # vorhergesagte Höhe über der Netzkante
    limit: Optional[float] = None  # so weit hinter dem Netz stand der Gegner, als er zurückschlug: Davor ist der Ball gelandet


def fault_probability(s: ShotEvidence) -> tuple[float, str]:
    if s.net:
        return 1 - SURE, "Netz"
    if s.line is not None:
        d, sd = s.line
        if sd > UNSURE and s.limit is not None and s.limit < HALF_LENGTH:
            return 2 * SURE, "gut"  # vor der Grundlinie zurückgeschlagen: Längs war er sicher drin
        p = _bounded(_phi(-(d + DOUBT) / max(sd, 0.03)))
        return p, "aus" if p > 0.5 else "gut"
    if s.landing is None or s.landing[1] >= FARTHEST:
        return FAULT[s.side.value], "unbekannt"
    sd_x, sd_y, short = LANDING[s.side.value]
    x, y = s.landing[0], s.landing[1] + short
    deep = _phi((HALF_LENGTH - y) / sd_y)
    if s.limit is not None:
        deep = 1.0 if s.limit <= HALF_LENGTH else min(1.0, deep / max(_phi((s.limit - y) / sd_y), 1e-3))
    good = _phi((SINGLES_HALF_WIDTH - x) / sd_x) * deep
    over = 1.0 if s.clearance is None else _phi(s.clearance / NET_SD)
    usual = FAULT[s.side.value]
    # Vorhersage gegen Vorwissen abwägen: Eine Landung mitten im Feld macht den Fehler seltener, nicht unmöglich
    odds = usual / (1 - usual) * (1 - good * over + 0.1) / (good * over + 0.1) / ((0.3 + 0.1) / (0.7 + 0.1))
    p = _bounded(odds / (1 + odds))
    return p, ("Netz" if over < good else "aus") + " (vorhergesagt)" if p > 0.5 else "wohl gut"


@dataclass
class Ending:
    """So endete der Punkt, falls eine bestimmte Seite gewonnen hat."""

    t: float  # letzter gültiger Schlag
    reason: str
    strokes: int
    winner: float  # Wahrscheinlichkeit, dass der Gewinner den letzten Ball schlug und der andere ihn nicht erreichte; sonst Fehler des anderen


@dataclass
class PointEnd:
    near: float  # Wahrscheinlichkeit, dass der vordere Spieler gewonnen hat
    t: float  # letzter gültiger Schlag
    reason: str
    strokes: int = 0  # Länge des Ballwechsels mit Aufschlag und letztem Schlag, auch wenn der ein Fehler war; 0: unbekannt
    if_near: Optional[Ending] = None  # so endete er, falls der vordere Spieler gewonnen hat
    if_far: Optional[Ending] = None

    @property
    def winner(self) -> Side:
        return Side.NEAR if self.near > 0.5 else Side.FAR


def was_winner(end: Ending, side: Side) -> Optional[bool]:
    """War der letzte Ball ein Winner des Gewinners (side) oder ein Fehler des anderen? None: unklar.

    Kommt ein Ball nicht zurück, war er ein Winner, oder der letzte Schlag des anderen wurde übersehen. Hinten sind Spieler und
    Ball klein: Dort fehlten an zwei Videos 3 von 13 Fehlern am Ende, vorn 0 von 15."""
    if end.winner <= 0.5:
        return False
    return True if side is Side.FAR else None


@dataclass
class Tail:
    """Der Schnitt nach dem Punkt."""

    cut: float  # s
    usual: float  # s vom Ende eines Punkts bis zum Schnitt, in diesem Video üblich

    def fits(self, t: float) -> float:
        """Wie gut passt ein Ende zur Zeit t? 1: genau wie üblich."""
        return TAIL_FLOOR + math.exp(-0.5 * (math.log(max(self.cut - t, 0.2) / self.usual) / TAIL_SD) ** 2)


def _chain(shots: Sequence[ShotEvidence], doubtful: bool) -> list[ShotEvidence]:
    """Die Schläge des Ballwechsels, abwechselnd von beiden Seiten. doubtful: auch die, bei denen nicht sicher jemand geschlagen hat."""
    chain: list[ShotEvidence] = []
    for s in (s for i, s in enumerate(shots) if doubtful or s.real or i == 0):
        if not chain or chain[-1].side is not s.side:
            chain.append(s)
        elif len(chain) > 1:  # zweimal derselbe Spieler: der erste Schlag war keiner oder der Gegner fehlt; der spätere zählt
            chain[-1] = s
        elif s.t - chain[-1].t > BOTH_WAYS:  # Der Aufschläger schlägt wieder, also kam der Aufschlag zurück: Der Return wurde übersehen
            chain += [ShotEvidence((chain[-1].t + s.t) / 2, s.side.other), s]
    return chain


def _endings(shots: Sequence[ShotEvidence], serves: int, tail: Optional[Tail], doubtful: bool) -> tuple[list[tuple], float]:
    """Alle möglichen Enden als (Gewicht, Gewinner, sein Ball war unerreichbar, Zeit, Grund, Zahl der Schläge) und das Gewicht dafür,
    dass nach dem letzten Schlag noch einer fehlt."""
    chain = _chain(shots, doubtful)
    last = chain[-1]
    unseen = last.side is Side.NEAR and last.line is None and not last.net
    reacted = any(s.side is not last.side for s in shots if s.t > last.t)

    def later(m: int, some: float) -> float:
        """Wahrscheinlichkeit, dass nach dem Punktende noch m Schläge folgen."""
        return 1 - some if m == 0 else some * (1 - AFTER_MORE) * AFTER_MORE ** (m - 1)

    ends, alive = [], 1.0
    for k, s in enumerate(chain):
        f, why = fault_probability(s)
        if s is last and unseen:
            odds = f / (1 - f) * (1 / REACTION if reacted else REACTION)
            f = odds / (1 + odds)
        if k == 0 and serves < 2 and s.line is None:
            odds = min(1.0, f / (1 - f)) * LONE_SERVE
            f = odds / (1 + odds)
        m, who, fits = len(chain) - 1 - k, "vorn" if s.side is Side.NEAR else "hinten", 1.0 if tail is None else tail.fits(s.t)
        # Kein Schlag danach macht den Netzball nicht sicherer, einer danach aber viel unwahrscheinlicher
        ends.append((alive * f * later(m, AFTER_NET if s.net and m else AFTER_FAULT) * fits, s.side.other, False, s.t, f"Fehler {who}: {why}" if f > 0.5 else f"Fehler {who} vermutet, nicht gesehen", k + 1))
        ends.append((alive * (1 - f) * (1 - RETURNED_GOOD) * later(m, AFTER_WINNER) * fits, s.side, True, s.t, f"Ball von {who} kommt nicht zurück", k + 1))
        alive *= (1 - f) * RETURNED_GOOD
    return ends, alive if tail is not None and tail.cut - last.t > UNSEEN * tail.usual else 0.0


def judge_rally(shots: Sequence[ShotEvidence], serves: int = 2, tail: Optional[Tail] = None) -> PointEnd:
    """shots: zeitlich sortiert ab dem letzten Aufschlag des Punkts; serves: so viele waren es. tail: Schnitt danach, falls zwischen den
    Punkten geschnitten ist. Dann verrät er, ob ein mögliches Ende zu früh kommt und ob am Schluss noch Schläge fehlen."""
    ends, open_end = _endings(shots, serves, tail, False)
    if tail is not None:
        more, open_too = _endings(shots, serves, tail, True)
        ends = [(w * share, *rest) for share, e in ((1 - DOUBTFUL, ends), (DOUBTFUL, more)) for w, *rest in e]
        open_end = (1 - DOUBTFUL) * open_end + DOUBTFUL * open_too
    near = (sum(e[0] for e in ends if e[1] is Side.NEAR) + open_end / 2) / (sum(e[0] for e in ends) + open_end)
    usual = SERVER if shots[0].side is Side.NEAR else 1 - SERVER
    near = near * usual / (near * usual + (1 - near) * (1 - usual))

    def if_won(side: Side) -> Ending:
        """Erst Winner oder Fehler, dann der wahrscheinlichste Schlag dazu."""
        own = [e for e in ends if e[1] is side]
        winner = sum(e[0] for e in own if e[2]) / sum(e[0] for e in own)
        return Ending(*max((e for e in own if e[2] is (winner > 0.5)), key=lambda e: e[0])[3:], winner)

    n, f = if_won(Side.NEAR), if_won(Side.FAR)
    e = n if near > 0.5 else f
    return PointEnd(near, e.t, e.reason, e.strokes, n, f)


CLEARLY = 0.8  # ab dieser Wahrscheinlichkeit gilt ein Gewinner nur aus dem Ball als deutlich


def judge_all(rallies: Sequence[tuple[Sequence[ShotEvidence], int, Optional[float]]]) -> list[PointEnd]:
    """Je Punkt Schläge, Zahl der Aufschläge und der Schnitt danach (None: keiner). Wie lange nach dem Ende geschnitten wird, zeigen die
    deutlichen Punkte. Wo oft kein Schnitt folgt, etwa in eigenen Aufnahmen, sagt er nichts."""
    ends = [judge_rally(shots, n) for shots, n, _ in rallies]
    tails = [cut - e.t for e, (_, _, cut) in zip(ends, rallies) if cut is not None and max(e.near, 1 - e.near) >= CLEARLY]
    if len(tails) < TAIL_LEAST or sum(cut is not None for _, _, cut in rallies) < TAIL_SHARE * len(rallies):
        return ends
    usual = max(0.5, float(np.median(tails)))
    return [e if cut is None else judge_rally(shots, n, Tail(cut, usual)) for e, (shots, n, cut) in zip(ends, rallies)]


@dataclass
class ScoredPoint:
    """Ein Punkt mit dem Vorschlag nach dem Abgleich mit dem Spielstand."""

    side: Side  # Aufschlagseite
    server: bool  # hat der Aufschläger gewonnen?
    p: float  # Wahrscheinlichkeit dafür
    game: int  # laufende Nummer des Spiels ab 0
    before: tuple[int, int]  # Punkte Aufschläger : Rückschläger vor diesem Punkt
    known: bool = True  # sonst ist before nur einer von mehreren möglichen Spielständen
    fitted: float = 0.5  # Wahrscheinlichkeit, dass der Aufschläger gewonnen hat, über alle möglichen Spielstände
    counts: bool = True  # sonst war es wohl kein Punkt, sondern ein Fehlalarm der Aufschlagerkennung
    phantom: float = 0.0  # Wahrscheinlichkeit für einen Fehlalarm
    missed: int = 0  # so viele Punkte fehlen wohl direkt davor
    front: Optional[int] = None  # welcher Spieler nach dem Spielstand vorn steht; nur, wenn fit_score nach Spielern zählt

    @property
    def winner(self) -> Side:
        return self.side if self.server else self.side.other


def _over(a: int, b: int) -> bool:
    return max(a, b) >= 4 and abs(a - b) >= 2


def _step(a: int, b: int, server: bool) -> tuple[int, int]:
    a, b = (a + 1, b) if server else (a, b + 1)
    if min(a, b) >= 3 and a == b:  # Einstand: 3:3, danach zählt nur noch der Vorsprung
        a = b = 3
    return a, b


P_MISSED = 0.03  # so oft wird ein Punkt übersehen
P_RULE = 0.02  # so oft wechseln die Seiten anders als nach jedem ungeraden Spiel, etwa am Satzende
P_CLOTHES = 1e-3  # so oft irrt sich die Kleidung, wenn sie sich festlegt
P_TOLD = 1e-9  # der Nutzer dagegen praktisch nie
P_LONE = 0.3  # so oft ist ein einzelner Aufschlag, auf den kein Schlag folgt, ein Fehlalarm
P_PHANTOM = 0.01  # sonst
MISSED_IN_A_ROW = 6  # mehr fehlen nie am Stück; das reicht von jedem Spielstand bis in jede Hälfte des nächsten Spiels

STANDS = [(a, b) for a in range(5) for b in range(5) if not _over(a, b) and (max(a, b) < 4 or min(a, b) == 3) and (a, b) != (4, 4)]
# Zustand vor einem Punkt: Spielstand, seit dem letzten Wechsel der Aufschlagseite schon ein Spiel?, Aufschlagseite (0 vorn),
# müssten die Spieler seit dem letzten gezählten Punkt die Seiten gewechselt haben?, welcher Spieler schlägt auf (0 oder 1; immer 0,
# wenn das egal ist)?
_State = tuple[int, bool, int, bool, int]


@lru_cache(maxsize=None)
def _after(state: _State, server: bool, lead: Optional[tuple[int, int]], players: bool) -> list[tuple[_State, float, int]]:
    """Mögliche Zustände nach einem Punkt: Zustand, Wahrscheinlichkeit, beendete Spiele. Nach einem ungeraden Spiel wechseln
    Aufschläger und Seiten zugleich: Von der Kamera aus schlägt weiter dieselbe Seite auf. Nach einem geraden Spiel wechselt
    die Aufschlagseite. lead, players: siehe fit_score."""
    k, hidden, side, turned, who = state
    a, b = _step(*STANDS[k], server)
    if not _over(a, b):
        return [((STANDS.index((a, b)), hidden, side, turned, who), 1.0, 0)]
    who = 1 - who if players else 0
    k = 0 if lead is None else STANDS.index((lead[who], lead[1 - who]))
    return [((k, same, side if same else 1 - side, turned ^ same, who), P_RULE if hidden is same else 1 - P_RULE, 1) for same in (False, True)]


def _cost(p: float) -> int:
    """Als ganze Zahl, damit gleich gute Folgen wirklich gleich gut sind und Python und Kotlin dieselbe wählen."""
    return round(-math.log(p) * 1e6)


def fit_score(serving: Sequence[tuple[Side, CourtHalf]], near: Sequence[float], start: Optional[tuple[int, int]] = (0, 0),
              changed: Optional[Sequence[Optional[bool]]] = None, phantom: Optional[Sequence[float]] = None,
              told: Optional[Sequence[bool]] = None, lead: Optional[tuple[int, int]] = None, sure: bool = False,
              front: Optional[Sequence[Optional[int]]] = None) -> list[ScoredPoint]:
    """Wahrscheinlichste Folge von Punktgewinnern, die einen gültigen Spielstand ergibt. Einzelne Punkte dürfen dabei Fehlalarme
    sein oder fehlen: Ein vermeintlicher Aufschlag von der anderen Seite beendet kein Spiel, wenn er nicht dazu passt.

    serving: je Punkt Seite und Hälfte des Aufschlags. near: Wahrscheinlichkeit, dass der vordere Spieler gewonnen hat; 0 oder 1
    steht fest und wird nie überstimmt. start: Spielstand beim ersten Punkt (Spieler 0, Spieler 1); None, wenn er unbekannt ist
    oder nicht zur Hälfte passt. changed: je Lücke zwischen zwei Punkten, ob die Spieler die Seiten gewechselt haben (siehe
    players.py); None, wenn unklar. phantom: je Punkt, wie wahrscheinlich er ein Fehlalarm ist, bevor der Spielstand mitredet.
    told: je Lücke, ob changed dort vom Nutzer kommt. lead: Punkte (Spieler 0, Spieler 1), mit denen jedes Spiel
    beginnt. sure: start hat der Nutzer angegeben. Passt er nicht zur Hälfte, fehlt ein Punkt davor. front: je Punkt, welcher
    Spieler vorn steht, etwa auf Bildern gezeigt; None, wo es offen ist. Ohne front ist Spieler 0, wer den ersten Aufschlag schlägt."""
    n = len(serving)
    if not n:
        return []
    changed = [*([None] * (n - 1) if changed is None else (None if c is None else bool(c) for c in changed)), None]
    phantom = [0.0] * n if phantom is None else phantom
    if start is not None and (tuple(start) not in STANDS or not sure and (sum(start) % 2 == 0) != (serving[0][1] is CourtHalf.DEUCE)):
        start = None
    players = lead is not None or front is not None  # sonst ist nur wichtig, dass der Aufschläger wechselt
    lead = None if lead is None else tuple(lead)
    begins = []
    for s in (0, 1):
        # War der erste Aufschlag ein Fehlalarm von der anderen Seite, schlägt Spieler 1 auf
        for who in (0, 1) if front is not None else (int(s != (0 if serving[0][0] is Side.NEAR else 1)),):
            begins += [(k, s, who if players else 0) for k, ab in enumerate(STANDS) if start is None or ab == (start[who], start[1 - who])]
    # Knoten: Zustand und ob die Spieler laut Kleidung seit dem letzten gezählten Punkt gewechselt haben (False, True, None: unklar)
    key = lambda v: (v[0][4], v[0], 2 if v[1] is None else int(v[1]))  # noqa: E731
    first = {((k, h, s, False, who), False): (0, None) for k, s, who in begins for h in (False, True)}

    def missed(v):
        return [((z, v[1]), P_MISSED / 2 * p, (won, games)) for won in (False, True) for z, p, games in _after(v[0], won, lead, players)]

    def point(k):
        side, deuce = 0 if serving[k][0] is Side.NEAR else 1, serving[k][1] is CourtHalf.DEUCE
        wrong = P_TOLD if told is not None and k and told[k - 1] else P_CLOTHES
        p = float(near[k]) if side == 0 else 1 - float(near[k])
        if 0 < p < 1:
            p = min(1 - 1e-3, max(1e-3, p))

        def edges(v):
            (stand, hidden, serves, turned, who), seen = v
            fits = 1.0 if front is None or front[k] is None or front[k] == who ^ serves else P_TOLD
            out = [((v[0], None if seen is None or changed[k] is None else seen ^ changed[k]), phantom[k] * fits, None)]
            if serves == side and (sum(STANDS[stand]) % 2 == 0) == deuce:
                q = (1 - phantom[k]) * fits * (1.0 if seen is None or seen == turned else wrong)
                for won in (False, True):
                    out += [((z, changed[k]), q * (p if won else 1 - p) * r, (won, games)) for z, r, games in _after((stand, hidden, serves, False, who), won, lead, players)]
            return [e for e in out if e[1] > 0]

        return edges

    def move(best, total, edges):
        new, summed = {}, {}
        for v in sorted(best, key=key):
            for to, p, info in edges(v):
                c = best[v][0] + _cost(p)
                if to not in new or c < new[to][0]:
                    new[to] = (c, (v, info))
                summed[to] = summed.get(to, 0.0) + total[v] * p
        return new, summed

    best, total, trellis = first, dict.fromkeys(first, 1.0), []
    for k in range(n):
        rounds = [(best, total)]  # Runde m: davor fehlen m Punkte
        for _ in range(MISSED_IN_A_ROW):
            rounds.append(move(*rounds[-1], missed))
        best, total = {}, {}
        for m, r in enumerate(rounds):
            new, summed = move(*r, point(k))
            for v, (c, back) in new.items():
                if v not in best or c < best[v][0]:
                    best[v] = (c, (m, *back))
            for v, p in summed.items():
                total[v] = total.get(v, 0.0) + p
        scale = sum(total.values())
        total = {v: p / scale for v, p in total.items()}
        trellis.append((rounds, best))

    # Zurück: der beste Weg, und über alle Wege, wie wahrscheinlich jeder Punkt ein Fehlalarm oder gewonnen war
    v = min(sorted(best, key=key), key=lambda q: best[q][0])
    ahead, path = dict.fromkeys(best, 1.0), []
    for k in range(n - 1, -1, -1):
        rounds, best = trellis[k]
        _, (m, v, info) = best[v]
        node, games = v, 0
        for r in range(m, 0, -1):
            _, (v, (_, g)) = rounds[r][0][v]
            games += g
        won = lost = none = 0.0
        reach: list[dict] = [{} for _ in rounds]
        edges = point(k)
        for m_, (_, total) in enumerate(rounds):
            for q in total:
                for to, p, i in edges(q):
                    x = p * ahead.get(to, 0.0)
                    reach[m_][q] = reach[m_].get(q, 0.0) + x
                    if i is None:
                        none += total[q] * x
                    elif i[0]:
                        won += total[q] * x
                    else:
                        lost += total[q] * x
        for m_ in range(len(rounds) - 1, 0, -1):
            for q in rounds[m_ - 1][1]:
                reach[m_ - 1][q] = reach[m_ - 1].get(q, 0.0) + sum(p * reach[m_].get(to, 0.0) for to, p, _ in missed(q))
        top = max(reach[0].values())
        ahead = {q: x / top for q, x in reach[0].items()}
        path.append((node[0], info, m, games, won / (won + lost) if won + lost else 0.5, none / (won + lost + none)))

    out, game, known, last = [], 0, start is not None, None
    for k, (state, info, m, games, fitted, none) in enumerate(reversed(path)):
        side, counts = serving[k][0], info is not None
        p = float(near[k]) if side is Side.NEAR else 1 - float(near[k])
        game += games
        if counts:
            known = known or last is not None and serving[last][0] is not side  # neues Spiel, also 0:0
            last = k
        out.append(ScoredPoint(side, info[0] if counts else p > 0.5, p, game, STANDS[state[0]], known, fitted, counts, none, m, state[4] ^ state[2] if players else None))
        game += info[1] if counts else 0
    return out


# ------------------------------------------------------------------ Merkmale aus der Ballspur

# (Zeit, Seite) -> kleinster Abstand Ball - Spieler in Körperhöhen (None: Spieler oder Ball nicht zu sehen), |y| der Füße
PlayerAt = Callable[[float, Side], tuple[Optional[float], Optional[float]]]
CERTAIN = 0.9  # ab dieser Wahrscheinlichkeit gilt ein Gewinner als sicher
AT_BALL = 0.7  # Körperhöhen; so nah ist der Spieler beim Schlag am Ball
AWAY = 1.5  # so weit weg kann er ihn nicht getroffen haben
MIN_FLIGHT = 0.25  # s; kürzer gesehene Bahnen beweisen keinen Schlag
OWN_SIDE = 0.25  # m; so weit vor dem Netz liegt ein Aufsprung sicher auf der eigenen Seite
CLEAR = 0.7  # m über dem Netz: Dann hängt der Ball nicht im Netz, nur die Spur fehlt
BOTH_WAYS = 1.5  # s; so lange braucht der Ball mindestens hin und zurück
MAX_GAP = 5.0  # s; länger dauert es im Ballwechsel nie bis zum nächsten Schlag, auch nicht bei einem hohen Lob und einem übersehenen Schlag
EXTEND_GAP = 0.24  # s; so lange darf der Ball beim Verlängern der Spur fehlen
LANDS_WITHIN = 1.4  # s nach dem Schlag; was später am Netz herunterfällt, kam schon vom Gegner zurück
AT_NET = 1.0  # m; wer so kurz hinter dem Netz aufkommt, fiel am Netz herunter
STOP_PX = 200.0  # px/s bei 1920 px Bildbreite; so schnell war der Ball quer, bevor ihn das Netz stoppt


class _Net:
    """Lage des Netzes im Bild."""

    def __init__(self, cam: Camera):
        x = np.linspace(-5.4, 5.4, 60)
        self.top = cam.project(np.array([[q, 0.0, net_height_at(q)] for q in x]))
        self.bottom = cam.project(np.array([[q, 0.0, 0.0] for q in x]))
        self.px = cam.width / 1920

    def foot(self, u: float) -> float:
        return float(np.interp(u, self.bottom[:, 0], self.bottom[:, 1]))

    def covers(self, p) -> bool:
        m = 5 * self.px
        return bool(self.top[0, 0] - m < p[0] < self.top[-1, 0] + m
                    and np.interp(p[0], self.top[:, 0], self.top[:, 1]) - m <= p[1] <= self.foot(p[0]) + m)


def _slope(t: np.ndarray, uv: np.ndarray) -> np.ndarray:
    x = t - t.mean()
    return (x @ (uv - uv.mean(axis=0))) / (x @ x)


def stopped_by_net(net: _Net, t: np.ndarray, uv: np.ndarray, lo: float, hi: float) -> bool:
    """Verliert der Ball vor oder hinter dem Netz schlagartig sein Tempo quer? Beim Aufsprung bliebe es erhalten."""
    ok = np.nonzero(~np.isnan(uv[:, 0]))[0]
    for i in ok[(t[ok] >= lo) & (t[ok] <= hi)]:
        if not net.covers(uv[i]):
            continue
        a, b = ok[(ok <= i) & (t[ok] > t[i] - 0.18)], ok[(ok >= i) & (t[ok] < t[i] + 0.21)]
        if len(a) < 4 or len(b) < 4:
            continue
        va, vb = _slope(t[a], uv[a]), _slope(t[b], uv[b])
        if (va[1] > 0 and abs(va[0]) > STOP_PX * net.px and abs(vb[0]) < 0.4 * abs(va[0])
                and np.hypot(*vb) < 0.5 * np.hypot(*va)):
            return True
    return False


def ground_contacts(cam: Camera, t: np.ndarray, uv: np.ndarray, lo: float, hi: float) -> list[tuple[float, float, float]]:
    """Stellen (Zeit, x, y), an denen der Ball im Bild fällt und gleich wieder steigt, als Punkt auf dem Boden."""
    ok, out, back, px = np.nonzero(~np.isnan(uv[:, 0]))[0], [], np.linalg.inv(cam.K), cam.width / 1920
    for i in ok[(t[ok] >= lo) & (t[ok] <= hi)]:
        a, b = ok[(ok < i) & (t[ok] > t[i] - 0.18)], ok[(ok > i) & (t[ok] < t[i] + 0.18)]
        if len(a) < 3 or len(b) < 2:
            continue
        v = uv[i, 1]
        if v < max(uv[a, 1].max(), uv[b, 1].max()) or min(v - uv[a[0], 1], v - uv[b[-1], 1]) <= 6 * px:
            continue
        if np.abs(np.diff(uv[np.r_[a, i, b], 0])).max() > 60 * px:
            continue
        ray = cam.R.T @ (back @ np.array([uv[i, 0], v, 1.0]))
        if ray[2] < 0:
            p = cam.center + (BALL_RADIUS - cam.center[2]) / ray[2] * ray
            out.append((float(t[i]), float(p[0]), float(p[1])))
    return out


def extend_track(t: np.ndarray, uv: np.ndarray, balls: Sequence, lo: float, hi: float, px: float) -> np.ndarray:
    """Ballspur nach einem Schlag (lo bis hi), am Ende mit den einzelnen Treffern des Netzes verlängert. Beim Verknüpfen
    fehlt oft gerade das Ende: Wo der Ball ins Netz geht oder weit hinten aufspringt, knickt seine Bahn, danach ist er langsam.

    balls: je Bild Array (k, 2) wie uv, ohne Verzeichnung und Kamerabewegung. Außerhalb von lo bis hi ist das Ergebnis leer."""
    out, inside = np.full_like(uv, np.nan), (t > lo) & (t <= hi)
    out[inside] = uv[inside]
    have = [int(i) for i in np.nonzero(~np.isnan(out[:, 0]))[0]]
    if len(have) < 4:
        return out
    while True:
        f, k = have[-1], np.array(have[-6:])
        speed = _slope(t[k], out[k])
        for i in range(f + 1, min(len(uv), len(balls))):
            g = t[i] - t[f]
            if g > EXTEND_GAP + 1e-6 or t[i] > hi:
                return out
            if not len(balls[i]):
                continue
            miss = np.linalg.norm(np.asarray(balls[i], float) - (out[f] + speed * g), axis=1)
            j = int(np.argmin(miss))
            if miss[j] < (8 + 90 * g) * px + 1.2 * float(np.linalg.norm(speed)) * g:  # auch ein Knick auf dem Weg ist erlaubt
                out[i] = balls[i][j]
                have.append(i)
                break
        else:
            return out


def _look_again(cam: Camera, t: np.ndarray, uv: np.ndarray, balls: Sequence, s: ShotEvidence, until: float) -> None:
    """Ergänzt beim letzten Schlag den Aufsprung oder das Netz, wenn die Ballspur vorher abbricht."""
    side, hi = 1 if s.side is Side.NEAR else -1, min(until, s.t + LANDS_WITHIN) - 0.02
    seen = image_bounce(cam, t, extend_track(t, uv, balls, s.t, hi, cam.width / 1920), s.t + 0.15, hi, side)
    if seen is None:
        return
    _, (x, y, _), error_px = seen
    s.real = True
    if side * y < AT_NET:
        s.net = True
    else:
        area = half_court(s.side.other)
        error = call_uncertainty(cam, x, y, area, error_px)
        s.line = (float(call_ball(x, y, area, error).distance_m), float(error))


def _predict(cam: Camera, t: np.ndarray, uv: np.ndarray, h: VideoEvent, until: float, depth: Optional[float]):
    """Landung ohne gesehenen Aufsprung: (|x|, Abstand hinter dem Netz), Höhe über der Netzkante, gesehene Flugzeit."""
    ok = np.nonzero(~np.isnan(uv[:, 0]) & (t > h.t + 0.05) & (t < until))[0]
    if len(ok) < 5:
        return None
    side = 1 if h.side is Side.FAR else -1
    end = min(_follow(t, uv, float(t[ok[4]]), cam.height / 720, 1), until)
    hit = DirectionHit(h.t, side, None, [], None)
    f = flight_from_player(cam, t, uv, hit, depth or HIT_DEPTH, h.serve, end)
    if f is None:
        return None
    p, _ = f.state_at(np.arange(h.t + 0.1, h.t + 3, 0.005))
    down, over = np.nonzero(p[:, 2] <= BALL_RADIUS)[0], np.nonzero(side * p[:, 1] <= 0)[0]
    if not len(down):
        return None
    q = p[down[0]]
    clear = float(p[over[0], 2]) - net_height_at(float(p[over[0], 0])) if len(over) else None
    return (abs(float(q[0])), -side * float(q[1])), clear, end - h.t


def shot_evidence(cam: Camera, t: np.ndarray, uv: np.ndarray, h: VideoEvent, bounce: Optional[VideoEvent],
                  following: Optional[VideoEvent], end: float, player_at: Optional[PlayerAt] = None) -> ShotEvidence:
    """end: Beginn des nächsten Punkts (oder Ende des Videos)."""
    at = player_at or (lambda *_: (None, None))
    net, far, side = _Net(cam), h.side is Side.FAR, 1 if h.side is Side.FAR else -1
    until = min(following.t if following else end, end)
    near_ball, depth = at(h.t, h.side)
    s = ShotEvidence(h.t, h.side)
    if bounce is not None and bounce.call is not None and bounce.t <= until and bounce.pos[1] * side < 0:
        s.line = (float(bounce.call.distance_m), float(bounce.call.uncertainty_m))
    else:
        s.net = stopped_by_net(net, t, uv, h.t + 0.2, until + 0.4)
    flight = _predict(cam, t, uv, h, until, depth)
    if flight is not None:
        s.landing, s.clearance, seen = flight
        s.real = seen > MIN_FLIGHT and (s.clearance is None or s.clearance > -0.6 or s.net)
    else:
        s.real = s.line is not None or s.net
    back = False
    if following is not None and following.side is not h.side:
        d, y = at(following.t, following.side)
        back = d is not None and d < AT_BALL
        s.limit = y if back else None
    if s.line is None and not s.net:
        own = [c for c in ground_contacts(cam, t, uv, h.t + 0.25, min(until - 0.1, h.t + 3)) if c[2] * side > OWN_SIDE and abs(c[1]) < 6]
        if own:
            s.net = s.real = True
        elif far and not back and not (s.clearance is not None and s.clearance > CLEAR):
            # Vorn ist der Ball groß und immer zu sehen: Kommt er dort nie an, blieb er im Netz
            ok = np.nonzero(~np.isnan(uv[:, 0]) & (t >= h.t) & (t < until + 0.5))[0]
            came = any(uv[i, 1] > net.foot(uv[i, 0]) + 12 * net.px for i in ok)
            hitter = near_ball is not None and near_ball < AT_BALL
            if not came and (hitter or until - h.t > 2.5):
                s.net, s.real = True, s.real or hitter
    if not far and not h.serve and near_ball is not None and near_ball > AWAY:
        s.real = False
    return s


@dataclass
class PointResult:
    t: float  # 1. Aufschlag
    end: PointEnd  # Urteil allein aus dem Ball
    scored: ScoredPoint  # nach dem Abgleich mit dem Spielstand
    shots: list[ShotEvidence]

    @property
    def winner(self) -> Side:
        return self.scored.winner

    @property
    def sure(self) -> bool:
        """Über alle möglichen Spielstände ist dieser Gewinner deutlich der wahrscheinlichste, oder ein Fehlalarm. Muss der
        Spielstand irgendeinen Punkt eines Spiels umdrehen, werden damit alle unsicher, die es gewesen sein können."""
        q = self.scored
        return (q.phantom if not q.counts else (1 - q.phantom) * (q.fitted if q.server else 1 - q.fitted)) > CERTAIN - 1e-9


def until_pause(times: Sequence[float]) -> int:
    """So viele Schläge gehören zum Ballwechsel. Danach wird der Ball oft noch zurückgespielt oder eingesammelt."""
    return next((i for i in range(1, len(times)) if times[i] - times[i - 1] > MAX_GAP), len(times))


def find_winners(cam: Camera, t: np.ndarray, uv: np.ndarray, res: VideoAnalysis, player_at: Optional[PlayerAt] = None,
                 start: Optional[tuple[int, int]] = (0, 0), changed: Optional[Sequence[Optional[bool]]] = None,
                 balls: Optional[Sequence] = None) -> list[PointResult]:
    """Vorschlag für den Gewinner jedes Punkts. uv: dieselbe Ballspur wie für `analyze_segments`. balls: siehe `extend_track`."""
    points, shots, out, after = res.points, res.shots(), [], []  # after: Schnitt nach dem Punkt
    for n, p in enumerate(points):
        a, next_t = p.serves[-1].t, points[n + 1].t if n + 1 < len(points) else float(t[-1])
        b = min([next_t, *(c for c in res.cuts if c > a)])  # herausgeschnitten wird zwischen den Punkten; dahinter läuft schon der nächste
        own = [(h, q) for h, q in shots if a - 0.05 <= h.t < b - 0.05]
        own = own[: until_pause([h.t for h, _ in own])]
        b = min(b, own[-1][0].t + MAX_GAP) if own else b
        seen = [shot_evidence(cam, t, uv, h, q, own[i + 1][0] if i + 1 < len(own) else None, b, player_at) for i, (h, q) in enumerate(own)]
        last = max((i for i, s in enumerate(seen) if s.real), default=0)
        if balls is not None and last and seen[last].line is None and not seen[last].net:
            _look_again(cam, t, uv, balls, seen[last], seen[last + 1].t if last + 1 < len(seen) else b)
        out.append(seen or [ShotEvidence(a, p.side)])
        after.append(min((c for c in res.cuts if a < c <= next_t), default=None))
    ends = judge_all([(e, len(p.serves), c) for p, e, c in zip(points, out, after)])
    doubt = [P_LONE if len(p.serves) == 1 and e.strokes == 1 else P_PHANTOM for p, e in zip(points, ends)]
    score = fit_score([(p.side, p.half) for p in points], [e.near for e in ends], start, changed, doubt)
    return [PointResult(p.t, e, q, s) for p, e, q, s in zip(points, ends, score, out)]
