"""Tennis-Zählung als Zustandsmaschine.

Kann manuell (Tap/Uhr/Bluetooth-Knopf) oder von der Bildanalyse gefüttert
werden. Jede Aktion ist per `undo()` rücknehmbar — automatische Erkennung wird
Fehler machen, die Korrektur muss ein Klick sein.

Spieler sind 0 und 1. Seiten (near/far) beziehen sich auf die feste Kamera;
Seitenwechsel werden automatisch nach den ITF-Regeln mitgeführt.
"""
from __future__ import annotations

import copy
from dataclasses import dataclass, field
from enum import Enum
from typing import Optional

from .court import CourtHalf, Side


class FinalSetMode(str, Enum):
    TIEBREAK = "tiebreak"  # 6:6 -> Tiebreak bis 7 (Grand Slams: bis 10)
    MATCH_TIEBREAK = "match_tiebreak"  # entscheidender Satz = Match-Tiebreak bis 10
    ADVANTAGE = "advantage"  # kein Tiebreak im letzten Satz


class PointEnd(str, Enum):
    ACE = "ace"
    DOUBLE_FAULT = "double_fault"
    SERVICE_WINNER = "service_winner"  # Aufschlag berührt, aber nicht zurück
    WINNER = "winner"  # Gewinner des Punkts schlägt Winner
    UNFORCED_ERROR = "unforced_error"  # Verlierer macht leichten Fehler
    FORCED_ERROR = "forced_error"  # Verlierer unter Druck
    UNKNOWN = "unknown"


class Stroke(str, Enum):
    SERVE = "serve"
    FOREHAND = "forehand"
    BACKHAND = "backhand"
    VOLLEY = "volley"
    SMASH = "smash"
    UNKNOWN = "unknown"


class Spin(str, Enum):
    TOPSPIN = "topspin"
    SLICE = "slice"
    FLAT = "flat"
    UNKNOWN = "unknown"


@dataclass
class Shot:
    player: int
    stroke: Stroke = Stroke.UNKNOWN
    spin: Spin = Spin.UNKNOWN
    speed_kmh: Optional[float] = None
    bounce_xy: Optional[tuple[float, float]] = None
    result: Optional[str] = None  # "in", "out", "net"
    time_s: Optional[float] = None


@dataclass
class MatchConfig:
    best_of: int = 3
    games_per_set: int = 6
    tiebreak_at: int = 6  # Tiebreak bei games_per_set:games_per_set
    tiebreak_points: int = 7
    final_set: FinalSetMode = FinalSetMode.TIEBREAK
    final_set_tiebreak_points: int = 10  # Match-Tiebreak (z. B. Champions-Tiebreak bis 10)
    no_ad: bool = False
    first_server: int = 0
    first_server_side: Side = Side.NEAR  # wo steht der erste Aufschläger
    player_names: tuple[str, str] = ("Spieler 1", "Spieler 2")


@dataclass
class PointRecord:
    index: int
    set_no: int  # 1-basiert
    game_no: int  # 1-basiert innerhalb des Satzes
    server: int
    serve_number: int  # 1 oder 2 (Doppelfehler: 2)
    serve_side: CourtHalf
    server_side: Side  # auf welcher Platzseite stand der Aufschläger
    winner: int
    end: PointEnd
    is_tiebreak: bool
    is_break_point: bool  # vor dem Punkt: Rückschläger hätte mit Punktgewinn gebreakt
    is_set_point: bool
    is_match_point: bool
    score_before: str
    rally_length: int  # Anzahl Schläge inkl. gültigem Aufschlag
    shots: list[Shot] = field(default_factory=list)
    first_serve_shot: Optional[Shot] = None  # Fehler-Aufschlag (falls 2. Aufschlag)
    net_approach: tuple[bool, bool] = (False, False)  # Spieler war am Netz
    start_time_s: Optional[float] = None
    end_time_s: Optional[float] = None

    @property
    def receiver(self) -> int:
        return 1 - self.server


@dataclass
class GameRecord:
    set_no: int
    game_no: int
    server: int
    winner: int
    is_tiebreak: bool


@dataclass
class _State:
    sets: list[list[int]]  # abgeschlossene Sätze [g0, g1]
    games: list[int]
    points: list[int]
    in_tiebreak: bool
    tiebreak_first_server: int
    game_server: int  # Aufschläger des aktuellen (Nicht-Tiebreak-)Spiels
    serve_number: int
    pending_fault: Optional[Shot]
    near_player: int
    winner: Optional[int]
    points_log: list[PointRecord]
    games_log: list[GameRecord]
    sets_won: list[int]


_POINT_NAMES = ["0", "15", "30", "40"]


class Match:
    def __init__(self, config: MatchConfig | None = None):
        self.config = config or MatchConfig()
        c = self.config
        near = c.first_server if c.first_server_side is Side.NEAR else 1 - c.first_server
        self._s = _State(
            sets=[],
            games=[0, 0],
            points=[0, 0],
            in_tiebreak=False,
            tiebreak_first_server=c.first_server,
            game_server=c.first_server,
            serve_number=1,
            pending_fault=None,
            near_player=near,
            winner=None,
            points_log=[],
            games_log=[],
            sets_won=[0, 0],
        )
        self._history: list[_State] = []
        if self.is_match_tiebreak:  # best_of=1 mit Match-Tiebreak
            self._s.in_tiebreak = True

    # ------------------------------------------------------------------ Status
    @property
    def points(self) -> list[PointRecord]:
        return self._s.points_log

    @property
    def games(self) -> list[GameRecord]:
        return self._s.games_log

    @property
    def is_over(self) -> bool:
        return self._s.winner is not None

    @property
    def winner(self) -> Optional[int]:
        return self._s.winner

    @property
    def set_no(self) -> int:
        return len(self._s.sets) + 1

    @property
    def is_final_set(self) -> bool:
        return self.set_no == self.config.best_of

    @property
    def is_match_tiebreak(self) -> bool:
        return self.is_final_set and self.config.final_set is FinalSetMode.MATCH_TIEBREAK

    @property
    def in_tiebreak(self) -> bool:
        return self._s.in_tiebreak

    @property
    def serve_number(self) -> int:
        return self._s.serve_number

    @property
    def near_player(self) -> int:
        return self._s.near_player

    def side_of(self, player: int) -> Side:
        return Side.NEAR if player == self._s.near_player else Side.FAR

    @property
    def server(self) -> int:
        s = self._s
        if not s.in_tiebreak:
            return s.game_server
        n = sum(s.points)
        return s.tiebreak_first_server if ((n + 1) // 2) % 2 == 0 else 1 - s.tiebreak_first_server

    @property
    def receiver(self) -> int:
        return 1 - self.server

    @property
    def serve_side(self) -> CourtHalf:
        """Von welcher Hälfte aufgeschlagen wird (= Zielfeld beim Rückschläger)."""
        # No-Ad-Entscheidungspunkt: eigentlich wählt der Rückschläger die Seite;
        # die App nimmt die Standardseite, der Nutzer kann per Undo korrigieren.
        n = sum(self._s.points)
        return CourtHalf.DEUCE if n % 2 == 0 else CourtHalf.AD

    @property
    def target_side(self) -> Side:
        """Platzseite, auf der der Aufschlag landen muss."""
        return self.side_of(self.receiver)

    # --------------------------------------------------------- Punktsituation
    def _wins_game_with_next_point(self, p: int) -> bool:
        s = self._s
        a, b = s.points[p] + 1, s.points[1 - p]
        if s.in_tiebreak:
            target = self._tiebreak_target()
            return a >= target and a - b >= 2
        if self.config.no_ad:
            return a >= 4
        return a >= 4 and a - b >= 2

    def _tiebreak_target(self) -> int:
        if self.is_match_tiebreak:
            return self.config.final_set_tiebreak_points
        return self.config.tiebreak_points

    def _wins_set_with_game(self, p: int, games: list[int]) -> bool:
        a, b = games[p] + 1, games[1 - p]
        n = self.config.games_per_set
        if self._s.in_tiebreak:
            return True
        if self.is_match_tiebreak:
            return True
        return a >= n and a - b >= 2

    def is_game_point_for(self, p: int) -> bool:
        return not self.is_over and self._wins_game_with_next_point(p)

    @property
    def is_break_point(self) -> bool:
        return not self._s.in_tiebreak and self.is_game_point_for(self.receiver)

    def is_set_point_for(self, p: int) -> bool:
        return self.is_game_point_for(p) and self._wins_set_with_game(p, self._s.games)

    def is_match_point_for(self, p: int) -> bool:
        sets_needed = self.config.best_of // 2 + 1
        return self.is_set_point_for(p) and self._s.sets_won[p] + 1 >= sets_needed

    # ------------------------------------------------------------- Anzeige
    def point_score_text(self) -> str:
        s = self._s
        a, b = s.points
        if s.in_tiebreak:
            return f"{a}-{b}"
        if a >= 3 and b >= 3:
            if a == b:
                return "Einstand" if not self.config.no_ad else "40-40"
            leader = 0 if a > b else 1
            return f"Vorteil {self.config.player_names[leader]}"
        return f"{_POINT_NAMES[min(a, 3)]}-{_POINT_NAMES[min(b, 3)]}"

    def score_text(self) -> str:
        parts = [f"{g0}-{g1}" for g0, g1 in self._s.sets]
        if self.is_over:
            return " ".join(parts)
        parts.append(f"{self._s.games[0]}-{self._s.games[1]}")
        parts.append(self.point_score_text())
        return " | ".join([" ".join(parts[:-1]), parts[-1]])

    # ------------------------------------------------------------- Aktionen
    def _snapshot(self):
        self._history.append(copy.deepcopy(self._s))

    def undo(self) -> bool:
        if not self._history:
            return False
        self._s = self._history.pop()
        return True

    def let_serve(self) -> None:
        """Netzaufschlag (Let): Aufschlag wird wiederholt, nichts ändert sich."""

    def fault(self, shot: Optional[Shot] = None, time_s: Optional[float] = None) -> Optional[PointRecord]:
        """Fehlaufschlag. Beim zweiten: Doppelfehler -> Punkt Rückschläger."""
        self._require_running()
        if self._s.serve_number == 1:
            self._snapshot()
            self._s.serve_number = 2
            self._s.pending_fault = shot or Shot(self.server, Stroke.SERVE)
            return None
        return self.point(self.receiver, PointEnd.DOUBLE_FAULT, rally_length=0, end_time_s=time_s)

    def point(
        self,
        winner: int,
        end: PointEnd = PointEnd.UNKNOWN,
        rally_length: Optional[int] = None,
        shots: Optional[list[Shot]] = None,
        net_approach: tuple[bool, bool] = (False, False),
        start_time_s: Optional[float] = None,
        end_time_s: Optional[float] = None,
    ) -> PointRecord:
        self._require_running()
        if winner not in (0, 1):
            raise ValueError("winner muss 0 oder 1 sein")
        server = self.server
        if end in (PointEnd.ACE, PointEnd.SERVICE_WINNER) and winner != server:
            raise ValueError("Ass/Service-Winner gewinnt immer der Aufschläger")
        if end is PointEnd.DOUBLE_FAULT and winner == server:
            raise ValueError("Doppelfehler gewinnt immer der Rückschläger")
        self._snapshot()
        s = self._s
        shots = list(shots or [])
        if rally_length is None:
            if shots:
                rally_length = len(shots)
            elif end in (PointEnd.ACE,):
                rally_length = 1
            elif end is PointEnd.DOUBLE_FAULT:
                rally_length = 0
            else:
                rally_length = 0  # unbekannt
        rec = PointRecord(
            index=len(s.points_log),
            set_no=self.set_no,
            game_no=sum(s.games) + 1,
            server=server,
            serve_number=s.serve_number if end is not PointEnd.DOUBLE_FAULT else 2,
            serve_side=self.serve_side,
            server_side=self.side_of(server),
            winner=winner,
            end=end,
            is_tiebreak=s.in_tiebreak,
            is_break_point=self.is_break_point,
            is_set_point=self.is_set_point_for(winner) or self.is_set_point_for(1 - winner),
            is_match_point=self.is_match_point_for(0) or self.is_match_point_for(1),
            score_before=self.score_text(),
            rally_length=rally_length,
            shots=shots,
            first_serve_shot=s.pending_fault,
            net_approach=net_approach,
            start_time_s=start_time_s,
            end_time_s=end_time_s,
        )
        s.points_log.append(rec)
        s.serve_number = 1
        s.pending_fault = None
        self._award_point(winner)
        return rec

    # ------------------------------------------------------------- intern
    def _require_running(self):
        if self.is_over:
            raise RuntimeError("Match ist beendet")

    def _swap_ends(self):
        self._s.near_player = 1 - self._s.near_player

    def _award_point(self, p: int):
        s = self._s
        game_won = self._wins_game_with_next_point(p)
        s.points[p] += 1
        if not game_won:
            if s.in_tiebreak and sum(s.points) % 6 == 0:
                self._swap_ends()
            return
        # Spiel gewonnen
        server_of_game = s.tiebreak_first_server if s.in_tiebreak else s.game_server
        set_won = self._wins_set_with_game(p, s.games)
        s.games_log.append(
            GameRecord(self.set_no, sum(s.games) + 1, server_of_game, p, s.in_tiebreak)
        )
        s.games[p] += 1
        s.points = [0, 0]
        was_tiebreak = s.in_tiebreak
        if was_tiebreak:
            # Wer im Tiebreak zuerst rückschlug, schlägt im nächsten Spiel auf
            s.game_server = 1 - s.tiebreak_first_server
            s.in_tiebreak = False
        else:
            s.game_server = 1 - s.game_server
        games_in_set = sum(s.games)
        if set_won:
            s.sets.append(list(s.games))
            s.sets_won[p] += 1
            s.games = [0, 0]
            if games_in_set % 2 == 1:
                self._swap_ends()
            if s.sets_won[p] >= self.config.best_of // 2 + 1:
                s.winner = p
                return
            if self.is_match_tiebreak:
                s.in_tiebreak = True
                s.tiebreak_first_server = s.game_server
            return
        if games_in_set % 2 == 1:
            self._swap_ends()
        tb = self.config.tiebreak_at
        if s.games[0] == tb and s.games[1] == tb:
            if not (self.is_final_set and self.config.final_set is FinalSetMode.ADVANTAGE):
                s.in_tiebreak = True
                s.tiebreak_first_server = s.game_server
