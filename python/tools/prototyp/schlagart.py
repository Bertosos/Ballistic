#!/usr/bin/env python3
"""Vorhand, Rückhand und Volley aus den Messdaten der App, mit den Regeln aus `ballistic/strokes.py`.

    python tools/prototyp/schlagart.py "Messdaten halle.zip" [--truth pruefdaten/halle_9min_schlagart.json] [--left vorn|hinten ...]
"""
from __future__ import annotations

import argparse
import json

import messdaten as md
from ballistic.camera_motion import rotate_points
from ballistic.court import Side
from ballistic.trajectory import EventKind
from ballistic.players import plausible_box
from ballistic.strokes import ball_on_right, body_offset, feet_depth, is_volley, reaching_box, stroke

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


def striker_box(m: md.Measurements, boxes: list[dict], i: int, side: Side):
    """Kasten des Schlägers in Bild i, vorn auch mit weitem Schritt oder unten abgeschnitten, wie `Messdaten.schlaeger` in der App."""
    if not 0 <= i < len(boxes) or side in boxes[i] or side is Side.FAR:
        return boxes[i].get(side) if 0 <= i < len(boxes) else None

    def head(b):
        p = m.lens.undistort([[b[0] + b[2] / 2, b[1]]])
        if m.turn is not None:
            p = rotate_points(p, -m.turn[i], m.camera.focal_px, m.camera.width, m.camera.height)
        c, (d,) = m.camera.ray(p)
        s = (1.8 - c[2]) / d[2]
        x, y = c[:2] + s * d[:2]
        if s <= 0 or abs(x) > 9 or not -19 < y < -3:
            return None
        return float(m.camera.project([[x, y, 0.0]])[0, 1] - p[0, 1])

    return reaching_box(m.players[i], head, m.camera.height)


def volleys(m: md.Measurements, boxes: list[dict], events: list) -> list:
    """Die Schläge aus der Luft vorn am Netz, wie `Messdaten.werteAus` in der App. Zwischen den Punkten zählt nichts, soweit die
    Punkteliste dabei ist."""
    rallies = [(float(p["zeit_s"]), float(p["ende_s"])) for p in m.points or []]
    cal, out = md._calibration(m), []

    def depth(i: int, side: Side):
        if side not in boxes[i]:
            return None
        x, y, bw, bh = boxes[i][side]
        p = m.lens.undistort([[x + bw / 2, y + bh]])
        if m.turn is not None:
            p = rotate_points(p, -m.turn[i], m.camera.focal_px, m.camera.width, m.camera.height)
        return abs(float(cal.court.to_court(p)[0][1]))

    for k, e in enumerate(events):
        before = next((j for j in range(k - 1, -1, -1) if events[j].kind is EventKind.HIT), None)
        if e.kind is not EventKind.HIT or e.serve or before is None or rallies and not any(a < e.t < b + 0.05 for a, b in rallies):
            continue
        flight = None if events[before].serve or events[before].side is e.side else e.t - events[before].t
        d = feet_depth(lambda i: depth(i, e.side), len(boxes), e.t, m.fps)
        if d is None and e.pos is not None and e.pos[1] != 0:
            d = abs(float(e.pos[1]))
        if is_volley(any(b.side is e.side for b in events[before + 1 : k]), flight, d):
            out.append(e)
    return out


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
    found = [(h.t, name[h.side], o := body_offset(uv, lambda i, s=h.side: striker_box(m, boxes, i, s), h.t, m.fps),
              stroke(ball_on_right(o, h.side), name[h.side] in args.left))
             for h in res.hits if min((abs(h.t - s) for s in serves), default=9) > SAME]
    air = [(v.t, name[v.side]) for v in volleys(m, boxes, res.events)]
    if not args.truth:
        for t, s, o, k in found:
            print(f"{t:7.2f} s {s:6s} {k or '-':9s} {'' if o is None else f'{o:+.2f}':5s} {'Volley' if (t, s) in air else ''}")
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
            named_as = None if q is None else q[3]
            if named_as and "linkshaender" in w:  # steht je Schlag dabei, wenn die Spieler die Seiten wechseln
                named_as = stroke(ball_on_right(q[2], Side.NEAR if w["seite"] == "vorn" else Side.FAR), w["linkshaender"])
            k = 3 if q is None else 2 if named_as is None else 0 if named_as == w["art"] else 1
            count[w["seite"]][k] += 1
            if k == 1:
                print(f"  falsch: {t:7.2f} s {w['seite']} {named_as} statt {w['art']} ({q[2]:+.2f})")
    for s, (r, f, o, x) in count.items():
        print(f"{s:6s}: {r} richtig, {f} falsch, {o} offen, {x} Schläge nicht gefunden")
    print(f"{none} vermeintliche Schläge, bei denen niemand schlägt: {named} davon trotzdem benannt")
    wanted = [(v["frame"] / truth["fps"], v["seite"]) for v in truth.get("volleys", [])]
    hit = [w for w in wanted if any(a[1] == w[1] and abs(a[0] - w[0]) < SAME for a in air)]
    extra = [a for a in air if not any(a[1] == w[1] and abs(a[0] - w[0]) < SAME for w in wanted)]
    print(f"Volleys: {len(hit)} von {len(wanted)} erkannt, {len(extra)} zu viel" + "".join(f" ({t:.2f} s {s})" for t, s in extra))


if __name__ == "__main__":
    main()
