"""ATP-ähnliche Match-Statistik aus den Punkt-Protokollen der Zählung."""
from __future__ import annotations

from collections import Counter
from dataclasses import dataclass, field
from typing import Iterable, Optional

from .court import serve_zone
from .scoring import GameRecord, PointEnd, PointRecord, Spin, Stroke

RALLY_BUCKETS = ((0, 4, "0-4"), (5, 8, "5-8"), (9, 10_000, "9+"))


@dataclass
class Ratio:
    num: int = 0
    den: int = 0

    def add(self, hit: bool) -> None:
        self.den += 1
        self.num += int(hit)

    @property
    def pct(self) -> Optional[float]:
        return 100.0 * self.num / self.den if self.den else None

    def __str__(self) -> str:
        if not self.den:
            return "-"
        return f"{self.pct:.0f}% ({self.num}/{self.den})"


@dataclass
class SpeedStat:
    values: list[float] = field(default_factory=list)

    @property
    def max(self) -> Optional[float]:
        return max(self.values) if self.values else None

    @property
    def avg(self) -> Optional[float]:
        return sum(self.values) / len(self.values) if self.values else None

    def __str__(self) -> str:
        if not self.values:
            return "-"
        return f"Ø {self.avg:.0f} / max {self.max:.0f} km/h"


@dataclass
class PlayerStats:
    name: str
    # Aufschlag
    aces: int = 0
    double_faults: int = 0
    first_serve_in: Ratio = field(default_factory=Ratio)
    first_serve_points_won: Ratio = field(default_factory=Ratio)
    second_serve_points_won: Ratio = field(default_factory=Ratio)
    break_points_saved: Ratio = field(default_factory=Ratio)
    service_games_won: Ratio = field(default_factory=Ratio)
    service_points_won: Ratio = field(default_factory=Ratio)
    # Return
    first_serve_return_points_won: Ratio = field(default_factory=Ratio)
    second_serve_return_points_won: Ratio = field(default_factory=Ratio)
    break_points_converted: Ratio = field(default_factory=Ratio)
    return_games_won: Ratio = field(default_factory=Ratio)
    return_points_won: Ratio = field(default_factory=Ratio)
    # Allgemein
    total_points_won: Ratio = field(default_factory=Ratio)
    winners: int = 0
    unforced_errors: int = 0
    forced_errors: int = 0
    net_points_won: Ratio = field(default_factory=Ratio)
    rally_points_won: dict[str, Ratio] = field(
        default_factory=lambda: {b[2]: Ratio() for b in RALLY_BUCKETS}
    )
    max_points_in_row: int = 0
    # Geschwindigkeit / Schläge (aus der Bildanalyse)
    first_serve_speed: SpeedStat = field(default_factory=SpeedStat)
    second_serve_speed: SpeedStat = field(default_factory=SpeedStat)
    forehand_speed: SpeedStat = field(default_factory=SpeedStat)
    backhand_speed: SpeedStat = field(default_factory=SpeedStat)
    strokes: Counter = field(default_factory=Counter)  # (stroke, spin) -> n
    serve_placement: Counter = field(default_factory=Counter)  # (deuce/ad, zone) -> n

    @property
    def fastest_serve_kmh(self) -> Optional[float]:
        v = self.first_serve_speed.values + self.second_serve_speed.values
        return max(v) if v else None


@dataclass
class MatchStats:
    players: tuple[PlayerStats, PlayerStats]
    points_played: int
    longest_rally: int

    def __getitem__(self, i: int) -> PlayerStats:
        return self.players[i]


def _bucket(n: int) -> str:
    for lo, hi, name in RALLY_BUCKETS:
        if lo <= n <= hi:
            return name
    return RALLY_BUCKETS[-1][2]


def compute_stats(
    points: Iterable[PointRecord],
    games: Iterable[GameRecord],
    names: tuple[str, str] = ("Spieler 1", "Spieler 2"),
    set_no: Optional[int] = None,
) -> MatchStats:
    pts = [p for p in points if set_no is None or p.set_no == set_no]
    gms = [g for g in games if set_no is None or g.set_no == set_no]
    ps = (PlayerStats(names[0]), PlayerStats(names[1]))
    streak = [0, 0]
    longest = 0

    for pt in pts:
        srv, rcv, w = pt.server, pt.receiver, pt.winner
        S, R = ps[srv], ps[rcv]
        longest = max(longest, pt.rally_length)

        # Aufschlag / Return
        first = pt.serve_number == 1
        S.first_serve_in.add(first)
        S.service_points_won.add(w == srv)
        R.return_points_won.add(w == rcv)
        if first:
            S.first_serve_points_won.add(w == srv)
            R.first_serve_return_points_won.add(w == rcv)
        else:
            S.second_serve_points_won.add(w == srv)
            R.second_serve_return_points_won.add(w == rcv)
        if pt.end is PointEnd.ACE:
            S.aces += 1
        if pt.end is PointEnd.DOUBLE_FAULT:
            S.double_faults += 1
        if pt.is_break_point:
            S.break_points_saved.add(w == srv)
            R.break_points_converted.add(w == rcv)

        # Punkte, Winner, Fehler
        loser = 1 - w
        ps[w].total_points_won.add(True)
        ps[loser].total_points_won.add(False)
        if pt.end is PointEnd.WINNER:
            ps[w].winners += 1
        elif pt.end is PointEnd.UNFORCED_ERROR:
            ps[loser].unforced_errors += 1
        elif pt.end is PointEnd.FORCED_ERROR:
            ps[loser].forced_errors += 1
        for p in (0, 1):
            if pt.net_approach[p]:
                ps[p].net_points_won.add(w == p)
        b = _bucket(pt.rally_length)
        ps[w].rally_points_won[b].add(True)
        ps[loser].rally_points_won[b].add(False)

        streak[w] += 1
        streak[loser] = 0
        ps[w].max_points_in_row = max(ps[w].max_points_in_row, streak[w])

        # Schlagdaten aus der Bildanalyse
        if pt.first_serve_shot and pt.first_serve_shot.speed_kmh:
            S.first_serve_speed.values.append(pt.first_serve_shot.speed_kmh)
        for i, shot in enumerate(pt.shots):
            P = ps[shot.player]
            P.strokes[(shot.stroke.value, shot.spin.value)] += 1
            if i == 0 and shot.stroke is Stroke.SERVE:
                if shot.speed_kmh:
                    (S.first_serve_speed if first else S.second_serve_speed).values.append(
                        shot.speed_kmh
                    )
                if shot.bounce_xy and shot.result in (None, "in"):
                    S.serve_placement[(pt.serve_side.value, serve_zone(shot.bounce_xy[0]).value)] += 1
            elif shot.speed_kmh:
                if shot.stroke is Stroke.FOREHAND:
                    P.forehand_speed.values.append(shot.speed_kmh)
                elif shot.stroke is Stroke.BACKHAND:
                    P.backhand_speed.values.append(shot.speed_kmh)

    for g in gms:
        if g.is_tiebreak:
            continue  # ATP zählt Tiebreaks nicht als Aufschlagspiel
        ps[g.server].service_games_won.add(g.winner == g.server)
        ps[1 - g.server].return_games_won.add(g.winner != g.server)

    return MatchStats(ps, len(pts), longest)


def format_stats(ms: MatchStats) -> str:
    a, b = ms.players
    rows: list[tuple[str, str, str]] = [
        ("Asse", str(a.aces), str(b.aces)),
        ("Doppelfehler", str(a.double_faults), str(b.double_faults)),
        ("1. Aufschlag", str(a.first_serve_in), str(b.first_serve_in)),
        ("Punkte 1. Aufschlag", str(a.first_serve_points_won), str(b.first_serve_points_won)),
        ("Punkte 2. Aufschlag", str(a.second_serve_points_won), str(b.second_serve_points_won)),
        ("Breakbälle abgewehrt", str(a.break_points_saved), str(b.break_points_saved)),
        ("Aufschlagspiele gewonnen", str(a.service_games_won), str(b.service_games_won)),
        ("Return-Punkte 1. Aufschlag", str(a.first_serve_return_points_won), str(b.first_serve_return_points_won)),
        ("Return-Punkte 2. Aufschlag", str(a.second_serve_return_points_won), str(b.second_serve_return_points_won)),
        ("Breakbälle genutzt", str(a.break_points_converted), str(b.break_points_converted)),
        ("Returnspiele gewonnen", str(a.return_games_won), str(b.return_games_won)),
        ("Aufschlagpunkte gewonnen", str(a.service_points_won), str(b.service_points_won)),
        ("Returnpunkte gewonnen", str(a.return_points_won), str(b.return_points_won)),
        ("Punkte gesamt", str(a.total_points_won), str(b.total_points_won)),
        ("Winner", str(a.winners), str(b.winners)),
        ("Unforced Errors", str(a.unforced_errors), str(b.unforced_errors)),
        ("Forced Errors", str(a.forced_errors), str(b.forced_errors)),
        ("Netzpunkte", str(a.net_points_won), str(b.net_points_won)),
        ("Max. Punkte in Folge", str(a.max_points_in_row), str(b.max_points_in_row)),
    ]
    for _, _, name in RALLY_BUCKETS:
        rows.append((f"Ballwechsel {name} Schläge", str(a.rally_points_won[name]), str(b.rally_points_won[name])))
    rows += [
        ("Schnellster Aufschlag", _kmh(a.fastest_serve_kmh), _kmh(b.fastest_serve_kmh)),
        ("1. Aufschlag Tempo", str(a.first_serve_speed), str(b.first_serve_speed)),
        ("2. Aufschlag Tempo", str(a.second_serve_speed), str(b.second_serve_speed)),
        ("Vorhand Tempo", str(a.forehand_speed), str(b.forehand_speed)),
        ("Rückhand Tempo", str(a.backhand_speed), str(b.backhand_speed)),
    ]
    w0 = max(len(r[0]) for r in rows)
    w1 = max(len(r[1]) for r in rows + [("", a.name, "")])
    out = [f"{'':<{w0}}  {a.name:>{w1}}  {b.name}"]
    out += [f"{r[0]:<{w0}}  {r[1]:>{w1}}  {r[2]}" for r in rows]
    out.append(f"Gespielte Punkte: {ms.points_played}, längster Ballwechsel: {ms.longest_rally} Schläge")
    return "\n".join(out)


def _kmh(v: Optional[float]) -> str:
    return "-" if v is None else f"{v:.0f} km/h"


__all__ = ["compute_stats", "format_stats", "MatchStats", "PlayerStats", "Ratio", "Spin", "Stroke"]
