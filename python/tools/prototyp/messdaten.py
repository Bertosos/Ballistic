#!/usr/bin/env python3
"""Messdaten aus der App (Bericht -> Teilen -> Messdaten) am PC nachrechnen.

    python tools/prototyp/messdaten.py "Messdaten halle.zip" [--serves pruefdaten/halle_5min_aufschlaege.json] [--winners gewinner.csv] [--video halle.mp4]

Die Datei enthält alles, was die Bildverarbeitung am Handy gemessen hat (Bälle, Spielerkästen, Schnitte, Kameradrehung),
aber keine Bilder. Daraus entstehen hier dieselben Schläge, Aufsprünge und Aufschläge wie am Handy. Mit --serves wird gegen
die von Hand markierten Aufschläge gezählt. Ab App 0.7.0 liegt auch die Punkteliste dabei: Was der Nutzer dort bestätigt oder
berichtigt hat, wird mit dem Vorschlag verglichen, wie er ohne diese Angaben ausfällt. Ab 0.8.0 steht in spieler.csv die Farbe
der Oberteile an jedem Punkt, daraus ergeben sich die Seitenwechsel. Mit --video wird zusätzlich gezeigt, was der Schlagton an Zeit und
Tempo der Aufschläge ändert (braucht ffmpeg). Ab 0.21.0 stehen die Zeiten der Knalle selbst in den Messdaten. Format: siehe Messdaten.kt.
"""
from __future__ import annotations

import argparse
import csv
import io
import json
import os
import sys
import zipfile
from dataclasses import dataclass, field

import numpy as np

_h = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [_h, os.path.join(_h, "..", "..")]

from ballistic.camera import Camera  # noqa: E402
from ballistic.camera_motion import stabilize  # noqa: E402
from ballistic.court import COURT_KEYPOINTS, CourtHalf, Side  # noqa: E402
from ballistic.io import Calibration  # noqa: E402
from ballistic.lens import Lens  # noqa: E402
from ballistic.linking import fill_near_player, fuse_candidates, gravity_px, link_track, split_segments  # noqa: E402
from ballistic.players import Sides, sides  # noqa: E402
from ballistic.points import PointResult, find_winners, was_winner  # noqa: E402
from ballistic.shots import analyze_segments  # noqa: E402
from ballistic.sound import Sound  # noqa: E402

MAGIC = "ballistic-messdaten 1"
MAX_BYTES = 200_000_000  # entpackt; ein Zweistundenvideo liegt weit darunter
SAME_SERVE = 1.5  # s; wie DERSELBE in Punktetafel.kt


@dataclass
class Measurements:
    fps: float
    camera: Camera
    lens: Lens
    net: list
    motion: list
    near: list
    players: list
    turn: np.ndarray | None
    cuts: list[int]
    suspected: list[int]
    mismatch: list[tuple[int, int]]  # Bilder von..bis, in denen die Linien nicht zum Platz passen
    sound: Sound | None = None  # Knalle im Ton; None: Video ohne Ton oder Messdaten von vor 0.21.0
    report: str = ""
    points: list[dict] = field(default_factory=list)  # Punkteliste mit den Angaben des Nutzers (punkte.csv)
    clothes: list[dict] = field(default_factory=list)  # Farbe der Oberteile je Punkt (spieler.csv)


def read(path: str) -> Measurements:
    if not zipfile.is_zipfile(path):
        with open(path, encoding="utf-8") as fh:
            return parse(fh.read())
    with zipfile.ZipFile(path) as z:
        if sum(i.file_size for i in z.infolist()) > MAX_BYTES:
            raise ValueError("Datei ist ungewöhnlich groß")
        m = parse(z.read("messdaten.txt").decode("utf-8"))
        m.report = z.read("bericht.txt").decode("utf-8") if "bericht.txt" in z.namelist() else ""
        if "punkte.csv" in z.namelist():
            m.points = list(csv.DictReader(io.StringIO(z.read("punkte.csv").decode("utf-8")), delimiter=";", quoting=csv.QUOTE_NONE))
        if "spieler.csv" in z.namelist():
            m.clothes = list(csv.DictReader(io.StringIO(z.read("spieler.csv").decode("utf-8")), delimiter=";", quoting=csv.QUOTE_NONE))
        return m


def parse(text: str) -> Measurements:
    lines = iter(text.split("\n"))
    if next(lines) != MAGIC:
        raise ValueError("keine Messdaten dieser Fassung")

    def head(name: str) -> list[str]:
        key, *rest = next(lines).split()
        if key != name:
            raise ValueError(f"{name} fehlt")
        return rest

    def points(s: str, scale: float) -> list[list[float]]:
        return [[int(x) / scale for x in p.split(",")] for p in s.split()]

    fps, w, h, _doubles = head("video")
    w, h = int(w), int(h)
    c = np.array(head("kamera"), float)
    k1, k2 = map(float, head("linse"))
    cuts, suspected = [int(x) for x in head("schnitte")], [int(x) for x in head("vermutet")]
    head("rucke")
    mismatch = [tuple(int(x) for x in p.split(",")) for p in head("daneben")]
    key, *rest = next(lines).split()
    sound = None
    if key == "knalle":
        least = 12.0  # dB; 0.21.0 merkte sich nur die lauten
        if rest and rest[0].startswith("ab"):
            least, rest = int(rest[0][2:]) / 10, rest[1:]
        claps = np.array([x.split(",") for x in rest], float).reshape(-1, 2)
        key, *rest = next(lines).split()
        heard = None
        if key == "gehoert":
            heard = [(int(a) / 1e4, int(b) / 1e4) for a, b in (x.split(",") for x in rest)]
            key, *rest = next(lines).split()
        sound = Sound(claps[:, 0] / 1e4, claps[:, 1] / 10, least, heard)
    while key in ("haltung", "schultern"):  # Körperhaltung bei den Schlägen, bis 0.31 die Hände; hier nicht gebraucht
        key, *rest = next(lines).split()
    if key != "bilder":
        raise ValueError("bilder fehlt")
    n = int(rest[0])
    rows = [next(lines).split(";") for _ in range(n)]
    turn = [points(r[4], 1e6) for r in rows]
    K = np.array([[c[0], 0, w / 2], [0, c[0], h / 2], [0, 0, 1.0]])
    return Measurements(
        float(fps), Camera(K, c[1:10].reshape(3, 3), c[10:13], w, h), Lens(k1, k2, w, h),
        *([points(r[k], 1000.0) for r in rows] for k in range(3)), [points(r[3], 1.0) for r in rows],
        np.array([t[0] for t in turn]) if n and turn[0] else None, cuts, suspected, mismatch, sound,
    )


def analyze(m: Measurements, sound=None):
    from pipeline import player_locator, player_stands

    uv = link_track(fuse_candidates(m.net, m.motion, players=m.players), m.fps, m.cuts, min_gravity_px=gravity_px(m.camera), near=m.near)
    uv = fill_near_player(uv, m.near, m.fps, m.cuts)
    flat, ok = uv.copy(), ~np.isnan(uv[:, 0])
    flat[ok] = m.lens.undistort(uv[ok])
    if m.turn is not None:
        flat = stabilize(flat, m.turn, m.camera.focal_px, m.camera.width, m.camera.height)
    for lo, hi in m.mismatch:
        flat[lo : hi + 1] = np.nan
    res = analyze_segments(m.camera, flat, m.fps, split_segments(flat, m.fps, m.cuts), player_locator(m.players, _calibration(m), m.lens, m.fps, turn=m.turn),
                           cuts=m.cuts, suspected=m.suspected, sound=sound, stands=player_stands(m.players, _calibration(m), m.lens, m.fps, m.turn))
    return uv, flat, res


def compare_sound(m: Measurements, sound: Sound | None) -> list[str]:
    """Aufschläge ohne und mit Schlagton nebeneinander."""
    if sound is None:
        return ["Ton: keiner im Video, oder ffmpeg fehlt"]
    seen, heard = analyze(m)[2], analyze(m, sound)[2]
    out = [next(line for line in heard.log if line.startswith("Ton:"))]
    if heard.sound is None:
        return out
    kmh = lambda e: "    -" if e.metrics is None else f"{e.speed_kmh:5.0f}"  # noqa: E731
    pairs = [(a, min((b for b in heard.hits if b.serve and b.side is a.side), key=lambda b: abs(b.t - a.t), default=None)) for a in seen.hits if a.serve]
    for a, b in pairs:
        if b is not None and abs(b.t - a.t) < 0.5:
            out.append(f"  {a.t:7.2f} s {'hinten' if a.side is Side.FAR else 'vorn  '}  Treffer {1000 * (b.t - a.t):+5.0f} ms   {kmh(a)} -> {kmh(b)} km/h")
    return out


def _calibration(m: Measurements) -> Calibration:
    corners = m.camera.project([[x, y, 0.0] for x, y in COURT_KEYPOINTS.values()])
    return Calibration.from_points({n: tuple(p) for n, p in zip(COURT_KEYPOINTS, corners)}, m.camera.width, m.camera.height)


def who_stands_where(m: Measurements, points) -> Sides:
    """Seitenwechsel aus den gemessenen Farben. points: Punktanfänge der Auswertung."""
    seen = {"hinten": [None] * len(points), "vorn": [None] * len(points)}
    for r in m.clothes:
        k = next((k for k, p in enumerate(points) if abs(p.t - float(r["zeit_s"])) < SAME_SERVE), None)
        if k is not None and r["seite"] in seen:
            seen[r["seite"]][k] = [float(r[c]) for c in "yuv"]
    return sides(seen["hinten"], seen["vorn"], [p.half is CourtHalf.DEUCE and (k == 0 or p.side is points[k - 1].side) for k, p in enumerate(points)])


def winners(m: Measurements, flat: np.ndarray, res) -> list[PointResult]:
    from pipeline import player_reach, straight_balls

    start = (0, 0)
    if m.points:  # Stand am Anfang des Videos, den der Nutzer eingestellt hat
        first = next((r for r in m.points if r["gewertet"]), None)
        start = tuple(int(x) for x in first["vorher"].split(":")) if first and first["vorher"] else None
    return find_winners(m.camera, np.arange(len(flat)) / m.fps, flat, res, player_reach(m.players, _calibration(m), m.lens, m.fps, flat, m.turn), start,
                        who_stands_where(m, res.points).changed if m.clothes else None, straight_balls(m.net, m.lens, m.turn, m.camera, m.mismatch))


def compare(points: list[dict], proposed: list[PointResult]) -> list[str]:
    """Vorschläge gegen die Angaben des Nutzers. Punkte ohne Angabe zählen nicht mit."""
    side = {"vorn": Side.NEAR, "hinten": Side.FAR}
    out, right, ball, sure, sure_right, n = [], 0, 0, 0, 0, 0
    for r in points:
        if r["angabe"] not in side:
            continue
        t, truth = float(r["zeit_s"]), side[r["angabe"]]
        q = next((p for p in proposed if abs(p.t - t) < SAME_SERVE and p.scored.side is side[r["aufschlag"]]), None)
        if q is None:
            continue
        n += 1
        ok = q.scored.counts and q.winner is truth
        right, ball = right + ok, ball + (q.end.winner is truth)
        sure, sure_right = sure + q.sure, sure_right + (q.sure and ok)
        if not ok:
            out.append(f"  falsch: {t:7.2f} s, Vorschlag {q.winner.value if q.scored.counts else 'kein Punkt'} ({q.end.reason}), richtig {truth.value}{', als sicher gemeldet' if q.sure else ''}")
    none = [float(r["zeit_s"]) for r in points if r["angabe"] == "zählt nicht"]
    alarm = sum(any(abs(p.t - t) < SAME_SERVE and not p.scored.counts for p in proposed) for t in none)
    own = sum(r["eigen"] == "1" for r in points)
    return [f"Angaben zu {n} von {len(proposed)} erkannten Punkten: Gewinner {right} richtig, nur aus dem Ball {ball}, als sicher gemeldet {sure_right} von {sure}",
            *out, f"  {len(none)} Punkte zählen nicht (davon {alarm} selbst als Fehlalarm erkannt), {own} von Hand hinzugefügt"]


def compare_endings(truth: list[dict], proposed: list[PointResult]) -> list[str]:
    """Winner oder Fehler? Gegen von Hand notierte Enden, jeweils für den, der den Punkt wirklich gewonnen hat."""
    word, out, right, n = {True: "winner", False: "fehler", None: "offen"}, [], 0, 0
    proposed = [p for p in proposed if p.scored.counts]
    for r in truth:
        if r["ende"] not in ("winner", "fehler") or r["punkt"] > len(proposed):
            continue
        q, side = proposed[r["punkt"] - 1], Side(r["seite"])
        end = q.end.if_near if side is Side.NEAR else q.end.if_far
        found = word[was_winner(end, side)]
        n, right = n + 1, right + (found == r["ende"])
        if found != r["ende"]:
            out.append(f"  Punkt {r['punkt']} ({q.t:.1f} s): {found} statt {r['ende']} ({end.winner:.2f}, {end.reason})")
    return [f"Winner oder Fehler: {right} von {n} richtig", *out]


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("file")
    ap.add_argument("--serves", help="Markierte Aufschläge (JSON) zum Vergleich")
    ap.add_argument("--winners", help="Gewinner je Punkt hierhin schreiben (CSV für eval_points.py)")
    ap.add_argument("--endings", help="Von Hand notierte Punkte (halle_5min_punkte.json): Winner oder Fehler vergleichen")
    ap.add_argument("--video", help="Das Video dazu: Aufschläge ohne und mit Schlagton vergleichen")
    args = ap.parse_args()
    m = read(args.file)
    uv, flat, res = analyze(m, m.sound)
    print(f"{len(uv)} Bilder, {np.sum(~np.isnan(uv[:, 0]))} mit Ball, {len(res.hits)} Schläge, {len(res.bounces)} Aufsprünge, {len(res.points)} Punktanfänge")
    for s in res.serves:
        print(f"  Aufschlag {s.t:7.2f} s {s.side.value} {s.half.value} (Kosten {s.cost:.1f})")
    if args.serves:
        with open(args.serves, encoding="utf-8") as fh:
            true = [s["frame"] / m.fps for s in json.load(fh)["serves"]]
        got = [s.t for s in res.serves]
        missed = [t for t in true if min((abs(t - g) for g in got), default=9) > 0.35]
        wrong = [g for g in got if min((abs(t - g) for t in true), default=9) > 0.35]
        print(f"{len(true) - len(missed)} von {len(true)} Aufschlägen gefunden; verpasst: {[round(t, 1) for t in missed]}, falsch: {[round(g, 1) for g in wrong]}")
    if args.video:
        from pipeline import read_sound

        print("\n".join(compare_sound(m, read_sound(args.video, m.fps))))

    if args.winners or args.endings or m.points:
        proposed = winners(m, flat, res)
        if args.winners:
            from pipeline import write_winners

            write_winners(args.winners, proposed)
        if m.clothes:
            print("Seitenwechsel vor Punkt", [k + 2 for k, c in enumerate(who_stands_where(m, res.points).changed) if c])
        if m.points:
            print("\n".join(compare(m.points, proposed)))
        if args.endings:
            with open(args.endings, encoding="utf-8") as fh:
                print("\n".join(compare_endings(json.load(fh)["punkte"], proposed)))


if __name__ == "__main__":
    main()
