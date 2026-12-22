"""Referenz-Matches für den Kotlin-Port erzeugen.

Spielt zufällige (aber feste) Matches mit `ballistic.scoring` durch und schreibt zu
jeder Eingabe den erwarteten Stand sowie am Ende die Statistik. Der Kotlin-Test
`GoldenMatchTest` muss exakt dieselben Werte liefern.

    python tools/export_golden_matches.py            # Datei neu schreiben

Nach jeder Änderung an scoring.py/stats.py neu erzeugen; `tests/test_golden_matches.py`
schlägt sonst fehl.
"""
from __future__ import annotations

import json
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from ballistic.court import Side  # noqa: E402
from ballistic.scoring import FinalSetMode, Match, MatchConfig, PointEnd, Shot, Spin, Stroke  # noqa: E402
from ballistic.stats import compute_stats  # noqa: E402

OUT = Path(__file__).resolve().parents[2] / "android/core/src/test/resources/golden_matches.json"

RATIOS = [
    "first_serve_in", "first_serve_points_won", "second_serve_points_won", "break_points_saved",
    "service_games_won", "service_points_won", "first_serve_return_points_won",
    "second_serve_return_points_won", "break_points_converted", "return_games_won",
    "return_points_won", "total_points_won", "net_points_won",
]
COUNTS = ["aces", "double_faults", "winners", "unforced_errors", "forced_errors", "max_points_in_row"]
SPEEDS = ["first_serve_speed", "second_serve_speed", "forehand_speed", "backhand_speed"]


def configs() -> list[MatchConfig]:
    out = []
    for i, final in enumerate(FinalSetMode):
        for j, best_of in enumerate((1, 3, 5)):
            out.append(MatchConfig(
                best_of=best_of,
                final_set=final,
                no_ad=(i + j) % 2 == 1,
                first_server=j % 2,
                first_server_side=Side.FAR if i % 2 else Side.NEAR,
                player_names=("Anna", "Ben"),
            ))
    # Kurzsätze bis 4 mit Tiebreak bei 4:4
    out.append(MatchConfig(games_per_set=4, tiebreak_at=4, final_set=FinalSetMode.MATCH_TIEBREAK,
                           final_set_tiebreak_points=7, no_ad=True, player_names=("Anna", "Ben")))
    return out


def state(m: Match) -> str:
    """Kompakter Stand: Text | Aufschläger, Nr., Seite | Spieler vorn | Break-, Satz-, Matchball."""
    flags = "".join("1" if f else "0" for f in (
        m.is_break_point, m.is_set_point_for(0), m.is_set_point_for(1),
        m.is_match_point_for(0), m.is_match_point_for(1), m.in_tiebreak))
    # Nach Matchende ist "wer schlägt auf" ohne Bedeutung
    serve = "-" if m.is_over else f"{m.server}{m.serve_number}{m.serve_side.value[0]}"
    return f"{m.score_text()} # {serve} {m.near_player} {flags}"


def random_shots(rng: random.Random, server: int) -> list[Shot]:
    strokes, spins = (Stroke.FOREHAND, Stroke.BACKHAND, Stroke.VOLLEY), (Spin.TOPSPIN, Spin.SLICE, Spin.FLAT)
    shots = [Shot(server, Stroke.SERVE, Spin.FLAT, speed_kmh=float(120 + int(rng.random() * 80)),
                  bounce_xy=(round(rng.random() * 8 - 4, 2), 5.0), result="in")]
    for k in range(int(rng.random() * 11)):
        shots.append(Shot((server + k + 1) % 2, strokes[int(rng.random() * 3)], spins[int(rng.random() * 3)],
                          speed_kmh=float(60 + int(rng.random() * 80)) if rng.random() < 0.8 else None))
    return shots


def play(config: MatchConfig, seed: int) -> dict:
    # Nur rng.random() verwenden: das ist über Python-Versionen hinweg stabil.
    rng = random.Random(seed)
    m = Match(config)
    steps = []
    while not m.is_over:
        r = rng.random()
        if r < 0.03 and m.points:
            m.undo()
            steps.append({"do": "undo", "state": state(m)})
            continue
        if r < 0.30:
            m.fault()
            steps.append({"do": "fault", "state": state(m)})
            continue
        # Aufschläger gewinnt öfter; das ergibt auch Tiebreaks
        winner = m.server if rng.random() < 0.72 else m.receiver
        ends = [PointEnd.UNKNOWN, PointEnd.WINNER, PointEnd.UNFORCED_ERROR, PointEnd.FORCED_ERROR]
        if winner == m.server:
            ends += [PointEnd.ACE, PointEnd.SERVICE_WINNER]
        end = ends[int(rng.random() * len(ends))]
        shots = random_shots(rng, m.server) if rng.random() < 0.15 else []
        net = (rng.random() < 0.1, rng.random() < 0.1)
        m.point(winner, end, shots=shots, net_approach=net)
        step = {"do": "point", "winner": winner, "end": end.value, "state": state(m)}
        if shots:
            step["shots"] = [[s.player, s.stroke.value, s.spin.value, s.speed_kmh,
                              s.bounce_xy[0] if s.bounce_xy else None] for s in shots]
        if any(net):
            step["net"] = list(net)
        steps.append(step)

    stats = {}
    for key, set_no in [("match", None), ("set1", 1)]:
        ms = compute_stats(m.points, m.games, config.player_names, set_no)
        stats[key] = {"points": ms.points_played, "longest": ms.longest_rally, "players": [{
            **{n: [getattr(p, n).num, getattr(p, n).den] for n in RATIOS},
            **{n: getattr(p, n) for n in COUNTS},
            **{n: getattr(p, n).values for n in SPEEDS},
            "rally": [[r.num, r.den] for r in p.rally_points_won.values()],
            "strokes": {f"{a}/{b}": n for (a, b), n in sorted(p.strokes.items())},
            "placement": {f"{a}/{b}": n for (a, b), n in sorted(p.serve_placement.items())},
        } for p in ms.players]}
    return {
        "config": {
            "bestOf": config.best_of, "gamesPerSet": config.games_per_set, "tiebreakAt": config.tiebreak_at,
            "tiebreakPoints": config.tiebreak_points, "finalSet": config.final_set.value,
            "finalSetTiebreakPoints": config.final_set_tiebreak_points, "noAd": config.no_ad,
            "firstServer": config.first_server, "firstServerSide": config.first_server_side.value,
            "player1": config.player_names[0], "player2": config.player_names[1],
        },
        "winner": m.winner,
        "steps": steps,
        "stats": stats,
    }


def build() -> str:
    matches = [play(c, seed=100 * i + k) for i, c in enumerate(configs()) for k in range(2)]
    # Eine Zeile je Eingabe: Unterschiede bleiben im Diff lesbar.
    lines = []
    for m in matches:
        steps = ",\n".join(json.dumps(s, ensure_ascii=False, separators=(",", ":")) for s in m.pop("steps"))
        head = json.dumps(m, ensure_ascii=False, separators=(",", ":"))
        lines.append(f'{head[:-1]},"steps":[\n{steps}\n]}}')
    return "[\n" + ",\n".join(lines) + "\n]\n"


if __name__ == "__main__":
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(build(), encoding="utf-8", newline="\n")
    print(f"{OUT} geschrieben ({OUT.stat().st_size / 1024:.0f} KB)")
