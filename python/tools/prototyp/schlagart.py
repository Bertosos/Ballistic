#!/usr/bin/env python3
"""Vorhand oder Rückhand aus den Messdaten der App: Auf welcher Körperseite ist der Ball kurz vor dem Treffer?

    python tools/prototyp/schlagart.py "Messdaten halle.zip" [--truth pruefdaten/halle_9min_schlagart.json] [--left vorn|hinten ...]

Studie, noch nicht in der App. Der vordere Spieler ist von hinten zu sehen: Beim Rechtshänder liegt der Ball bei der Vorhand rechts
vom Körper. Der hintere Spieler schaut zur Kamera, dort ist es umgekehrt. Gemessen wird der Abstand Ball - Mitte des Spielerkastens in
Körperhöhen an den letzten zwei Bildern mit Ball vor dem Treffer. Nach dem Treffer zählt nichts mehr, da ist der Ball schon unterwegs.
Ist der Abstand zu klein oder fehlt Ball oder Spieler, bleibt die Schlagart offen (None).
"""
from __future__ import annotations

import argparse
import json

import numpy as np

import messdaten as md
from ballistic.camera_motion import rotate_points
from ballistic.court import Side
from ballistic.players import plausible_box

BEFORE = 10 / 30  # s vor dem Treffer, in denen der Ball gesucht wird
BOX_GAP = 6 / 30  # s, so weit darf der nächste Spielerkasten vom Ballbild entfernt sein
LAST = 2  # so viele Ballorte vor dem Treffer
MIN_OFFSET = 0.12  # Körperhöhen
SAME = 0.35  # s


def boxes_by_side(m: md.Measurements) -> list[dict]:
    """Je Bild und Seite der größte Kasten mit einem ganzen Menschen auf dem Platz (Pixel im Videobild), wie `Messdaten.spieler` in der App."""
    cal, out = md._calibration(m), []
    for i, frame in enumerate(m.players):
        row = {}
        for x, y, bw, bh in frame:
            p = m.lens.undistort([[x + bw / 2, y + bh]])
            if m.turn is not None:
                p = rotate_points(p, -m.turn[i], m.camera.focal_px, m.camera.width, m.camera.height)
            px, py = cal.court.to_court(p)[0]
            if abs(px) > 9 or not 3 < abs(py) < 19:
                continue
            if not plausible_box(bw, bh, p[0, 1] - m.camera.project([[px, py, 1.8]])[0, 1]):  # Arm, Schläger oder am Bildrand abgeschnitten
                continue
            side = Side.FAR if py > 0 else Side.NEAR
            if side not in row or bh > row[side][3]:
                row[side] = (x, y, bw, bh)
        out.append(row)
    return out


def body_side(uv: np.ndarray, boxes: list[dict], t: float, side: Side, fps: float) -> float | None:
    """Abstand des Balls von der Körpermitte kurz vor dem Treffer in Körperhöhen, positiv = rechts im Bild."""
    hit, offsets = round(t * fps), []
    for i in range(min(hit, len(uv) - 1), max(-1, hit - round(BEFORE * fps) - 1), -1):
        if np.isnan(uv[i, 0]):
            continue
        near = [j for j in range(max(0, i - round(BOX_GAP * fps)), min(len(boxes), i + round(BOX_GAP * fps) + 1)) if side in boxes[j]]
        if near:
            x, _, w, h = boxes[min(near, key=lambda j: abs(j - i))][side]
            offsets.append((uv[i, 0] - x - w / 2) / h)
            if len(offsets) == LAST:
                break
    return float(np.median(offsets)) if offsets else None


def stroke(offset: float | None, side: Side, left_handed: bool = False) -> str | None:
    if offset is None or abs(offset) < MIN_OFFSET:
        return None
    return "vorhand" if (offset > 0) == ((side is Side.NEAR) != left_handed) else "rueckhand"


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("file")
    ap.add_argument("--truth", help="Von Hand markierte Schlagarten (JSON)")
    ap.add_argument("--left", nargs="*", default=[], choices=["vorn", "hinten"], help="Hier steht ein Linkshänder (im ganzen Video)")
    args = ap.parse_args()
    m = md.read(args.file)
    uv, _, res = md.analyze(m)
    boxes, serves = boxes_by_side(m), [s.t for s in res.serves]
    name = {Side.NEAR: "vorn", Side.FAR: "hinten"}
    found = [(h.t, name[h.side], o := body_side(uv, boxes, h.t, h.side, m.fps), stroke(o, h.side, name[h.side] in args.left))
             for h in res.hits if min((abs(h.t - s) for s in serves), default=9) > SAME]
    if not args.truth:
        for t, s, o, k in found:
            print(f"{t:7.2f} s {s:6s} {k or '-':9s} {'' if o is None else f'{o:+.2f}'}")
        return
    with open(args.truth, encoding="utf-8") as fh:
        truth = json.load(fh)
    count = {"vorn": [0, 0, 0, 0], "hinten": [0, 0, 0, 0]}  # richtig, falsch, offen, Schlag nicht gefunden
    named = none = 0
    for w in truth["schlaege"]:
        t = w["frame"] / truth["fps"]
        q = min((f for f in found if f[1] == w["seite"] and abs(f[0] - t) < SAME), key=lambda f: abs(f[0] - t), default=None)
        if w["art"] == "keiner":
            none, named = none + 1, named + (q is not None and q[3] is not None)
        elif w["art"] in ("vorhand", "rueckhand"):
            k = 3 if q is None else 2 if q[3] is None else 0 if q[3] == w["art"] else 1
            count[w["seite"]][k] += 1
            if k == 1:
                print(f"  falsch: {t:7.2f} s {w['seite']} {q[3]} statt {w['art']} ({q[2]:+.2f})")
    for s, (r, f, o, x) in count.items():
        print(f"{s:6s}: {r} richtig, {f} falsch, {o} offen, {x} Schläge nicht gefunden")
    print(f"{none} vermeintliche Schläge, bei denen niemand schlägt: {named} davon trotzdem benannt")


if __name__ == "__main__":
    main()
