#!/usr/bin/env python3
"""Vom Video zur Schlagliste in einem Befehl.

    python tools/prototyp/pipeline.py video.mp4 --out ordner --wasb wasb.onnx --points punkte.json [--render]

punkte.json: mindestens 5 grob angetippte Linienkreuzungen {"near_left_singles": [u, v], ...}
(Namen siehe ballistic/court.py) und optional "overlay": [x0, y0, x1, y1] für eingeblendete Spielstände.

Schritte (Zwischenergebnisse im Ordner; vorhandene werden wiederverwendet, --fresh rechnet neu):
  1. Übersicht: Bildänderungen und Hintergrund ohne Spieler   -> scan.json, aenderung.npz, bg.png
  2. Kalibrierung: Kamera + Objektiv aus den Platzlinien     -> calib.json, lens.json
  3. Ballerkennung in EINEM Durchlauf: WASB + große Bälle    -> cands.json
  4. Spur, Schläge, Aufsprünge, In/Out                       -> spur.csv, schlaege.csv, punkte.csv, bericht.txt
  5. optional Kontrollvideo                                  -> kontrolle.mp4
"""
from __future__ import annotations

import argparse
import csv
import json
import os
import shutil
import subprocess
import sys
import time

import cv2
import numpy as np

_h = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [os.path.join(_h, "..", ".."), _h]

from ballistic.autocalib import calibrate_from_lines  # noqa: E402
from ballistic.camera_motion import MotionReference, MotionTracker, jumps, line_coverage, line_mismatch, lines_fit, relative, rotate_points, shift_px, stabilize, still_image  # noqa: E402
from ballistic.court import Side  # noqa: E402
from ballistic.io import Calibration, write_track_csv  # noqa: E402
from ballistic.lens import Lens  # noqa: E402
from ballistic.linking import fill_near_player, fuse_candidates, gravity_px, link_track, split_segments  # noqa: E402
from ballistic.players import plausible_box  # noqa: E402
from ballistic.points import find_winners  # noqa: E402
from ballistic.camera import Camera  # noqa: E402
from ballistic.serves import court_top, jump_cuts, suspected_cuts  # noqa: E402
from ballistic.shots import analyze_segments, call_text  # noqa: E402
from ballistic.sound import Sound  # noqa: E402
from detectors import MotionDetector, WasbDetector, refine  # noqa: E402


def scan(video: str, start: int, n_bg: int = 90):
    """Ein Durchlauf in klein: messen, wie stark sich jedes Bild gegenüber dem vorigen ändert (für all_cuts), und Bilder für den
    Hintergrund-Median sammeln."""
    cap = cv2.VideoCapture(video)
    n, fps = int(cap.get(cv2.CAP_PROP_FRAME_COUNT)), cap.get(cv2.CAP_PROP_FPS)
    want = set(np.linspace(start, max(start, n - 2), n_bg).astype(int).tolist())
    prev, diff, rows, blocks, times, keep, i = None, [], [], [], [], [], 0
    while cap.grab():
        ok, f = cap.retrieve()
        if not ok:
            break
        g = cv2.resize(cv2.cvtColor(f, cv2.COLOR_BGR2GRAY), (320, 180), interpolation=cv2.INTER_AREA)
        a = np.zeros_like(g) if prev is None else cv2.absdiff(g, prev)
        diff.append(float(a.mean()))
        rows.append((a > 25).sum(axis=1).astype(np.uint16))
        blocks.append(cv2.resize(a.astype(np.float32), (45, 26), interpolation=cv2.INTER_AREA).max(axis=1))
        times.append(cap.get(cv2.CAP_PROP_POS_MSEC))
        prev = g
        if i in want:
            keep.append(f)
        i += 1
    change = dict(diff=np.array(diff), rows=np.array(rows), blocks=np.array(blocks), step=np.diff(times, prepend=times[:1]))
    return dict(frames=i, fps=fps), change, background(keep)


def all_cuts(change, cam: Camera) -> tuple[list[int], list[int]]:
    """Sichere und vermutete Schnitte. change: je Bild mittlere Änderung, stark geänderte Pixel je Zeile, stärkster Block je
    Blockzeile und Zeit seit dem Bild davor (aus scan)."""
    d, rows, blocks = change["diff"], change["rows"] / 320 / 180, change["blocks"]
    cuts, top = find_cuts(d, rows.sum(axis=1)), court_top(cam) / cam.height
    low = jump_cuts(rows[:, int(np.ceil(top * 180)) :].sum(axis=1), blocks[:, int(np.ceil(top * 26)) :].max(axis=1), change["step"])
    cuts = sorted([*cuts, *(k for k in low if all(abs(k - c) > 5 for c in cuts))])
    return cuts, suspected_cuts(d, blocks.max(axis=1), cuts)


def read_sound(video: str, fps: float) -> Sound | None:
    """Knalle der Tonspur in der Zeit der Ballspur (Bildnummer durch Bildrate); None ohne Ton oder ohne ffmpeg."""
    if shutil.which("ffmpeg") is None or shutil.which("ffprobe") is None:
        return None
    rate = 16000

    def run(*a):
        return subprocess.run(a, capture_output=True).stdout

    raw = run("ffmpeg", "-v", "error", "-i", video, "-vn", "-ac", "1", "-af", "aresample=async=1:first_pts=0", "-ar", str(rate), "-f", "s16le", "-")
    pts = run("ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries", "packet=pts_time", "-of", "csv=p=0", video).decode().replace(",", " ").split()
    times = sorted(float(x) for x in pts if x != "N/A")
    if len(raw) < 2 or len(times) < 2:
        return None
    x = np.frombuffer(raw[: len(raw) // 2 * 2], np.int16)
    return Sound.listen(x.astype(np.float32) / 32768, rate).on_frames(times, fps)


def find_cuts(d: np.ndarray, strong: np.ndarray) -> list[int]:
    """Schnitt = einzelner Ausreißer gegenüber der Umgebung (auch bei gleicher Kameraposition), und zwar im Mittel
    UND im Anteil stark geänderter Pixel. Schlüsselbilder der Kompression ändern alles ein bisschen, aber nichts stark."""

    def around(x):
        return np.array([np.median(x[max(0, k - 15) : k + 16]) for k in range(len(x))])

    med, ms = around(d), around(strong)
    hit = (d > np.maximum(4 * med, med + 1.0)) & (strong > np.maximum(3 * ms, ms + 0.006))
    return [int(k) for k in np.nonzero(hit)[0] if d[k] == d[max(0, k - 3) : k + 4].max()]


def background(keep: list) -> np.ndarray:
    """Leerer Platz; gleicht aus, wenn das Handy zwischendurch verrutscht ist."""
    bg, shift = still_image(keep, [cv2.cvtColor(f, cv2.COLOR_BGR2GRAY) for f in keep])
    if np.isnan(shift).any():
        print(f"Standbild: {int(np.isnan(shift).sum())} von {len(keep)} Bildern passen nicht zu den übrigen (andere Kamerastellung?)")
    if np.nanmax(np.r_[0, shift]) >= 3:
        print(f"Standbild: Kamera hat sich um bis zu {np.nanmax(shift):.0f} px bewegt, ausgeglichen")
    return bg


def detect(video: str, bg, args, overlay, w: int, h: int, cam, lens: Lens, fps: float):
    net = WasbDetector(args.wasb, w, h, step=args.step, stride=args.stride, threads=args.threads)
    mot = MotionDetector(bg, overlay, fps=fps, camera=cam)
    still = cv2.cvtColor(bg, cv2.COLOR_BGR2GRAY)
    turn = MotionTracker(MotionReference(still, cam.focal_px, lens), fps, lines=lines_fit(cam, lens, line_coverage(still, cam, lens)))
    bg_w, lines = np.zeros(3), []
    cap = cv2.VideoCapture(video)
    keep: dict[int, np.ndarray] = {}
    out_net: dict[int, list] = {}
    i, t0, t_net = 0, time.time(), 0.0
    lag = 3 * args.stride + 2

    def finish(j):  # Bild j ist von allen Fenstern gesehen worden -> Lage verfeinern, Bild freigeben
        f = keep.pop(j, None)
        if f is not None:
            out_net[j] = [refine(f, u, v) if not args.no_refine else (u, v) for u, v, _ in net.candidates(j)]

    while True:
        ok, f = cap.read()
        if not ok:
            break
        if i >= args.start and (args.stop is None or i < args.stop):
            keep[i] = f
            t1 = time.time()
            net.feed(i, f)
            t_net += time.time() - t1
            if i % turn.every == 0:
                g = cv2.cvtColor(f, cv2.COLOR_BGR2GRAY)
                now = turn.feed(i, g)
                if shift_px(relative(bg_w, now), cam.focal_px, w, h) > 3:
                    bg_w = now
                    mot.turn(now, cam.focal_px)
                if i % (10 * turn.every) == 0:
                    lines.append((i, round(line_coverage(g, cam, lens, now), 3)))
            mot.feed(i, f)
            finish(i - lag)
        i += 1
    net.close()
    for j in sorted(keep):
        finish(j)
    total = time.time() - t0
    n = max(1, len(out_net))
    print(f"Erkennung: {total:.0f} s für {n} Bilder ({1000 * t_net / n:.0f} ms WASB + {1000 * (total - t_net) / n:.0f} ms Rest je Bild, {net.windows} Fenster)")
    return dict(net=[out_net.get(j, []) for j in range(i)], motion=[mot.hits.get(j, []) for j in range(i)],
                near=[mot.near.get(j, []) for j in range(i)], players=[mot.players.get(j, []) for j in range(i)],
                turn=None if (ws := turn.per_frame(i)) is None else np.round(ws, 6).tolist(), lines=lines)


BEHIND = 8.0  # m vom Netz; so weit hinten warten beide auf den Aufschlag
STANDS_SEEN = 0.15  # s; so lange muss der Spieler dafür zu sehen sein


def player_locator(players, cal: Calibration, lens: Lens, fps: float, window_s: float = 0.2, turn=None):
    """Längsposition des Spielers aus dem Fußpunkt seiner Box, Median über ein kurzes Zeitfenster."""

    def f(t: float, side: Side):
        ys = []
        for i in range(max(0, round((t - window_s) * fps)), min(len(players), round((t + window_s) * fps) + 1)):
            for x, y, bw, bh in players[i]:
                p = lens.undistort([[x + bw / 2, y + bh]])
                if turn is not None:
                    p = rotate_points(p, -turn[i], cal.camera.focal_px, *cal.image_size)
                px, py = cal.court.to_court(p)[0]
                if (py > 0) == (side is Side.FAR) and abs(px) < 9 and 3 < abs(py) < 19:
                    ys.append(float(py))
        return float(np.median(ys)) if ys else None

    return f


def player_stands(players, cal: Calibration, lens: Lens, fps: float, turn=None):
    """(von, bis, Seite) -> x der Füße [m], Median über alle Bilder dazwischen, in denen der Spieler ganz zu sehen ist (für `after_cuts`)."""
    cam, n = cal.camera, [len(f) for f in players]
    where = {side: np.full(len(players), np.nan) for side in Side}
    b = np.array([k for f in players for k in f], float).reshape(-1, 4)
    if len(b):
        frame = np.repeat(np.arange(len(players)), n)
        top, foot = lens.undistort(b[:, :2]), lens.undistort(b[:, :2] + b[:, 2:])
        if turn is not None:
            top, foot = (stabilize(q, np.asarray(turn)[frame], cam.focal_px, *cal.image_size) for q in (top, foot))
        p = cal.court.to_court(np.c_[(top[:, 0] + foot[:, 0]) / 2, foot[:, 1]])
        tall = foot[:, 1] - cam.project(np.c_[p, np.full(len(p), 1.8)])[:, 1]
        for i in np.argsort(b[:, 3], kind="stable"):  # der größte zuletzt, der zählt
            x, y = p[i]
            if abs(x) <= 9 and BEHIND < abs(y) < 19 and plausible_box(b[i, 2], b[i, 3], tall[i]):
                where[Side.FAR if y > 0 else Side.NEAR][frame[i]] = x

    def f(lo: float, hi: float, side: Side):
        x = where[side][max(0, round(lo * fps)) : round(hi * fps) + 1]
        x = x[~np.isnan(x)]
        return float(np.median(x)) if len(x) >= max(3, STANDS_SEEN * fps) else None

    return f


def straight_balls(net: list, lens: Lens, turn, cam, mismatch=()) -> list[np.ndarray]:
    """Alle Treffer des Netzes je Bild, wie die Ballspur ohne Verzeichnung und Kamerabewegung (für `find_winners`)."""
    n = [len(b) for b in net]
    p = np.array([q[:2] for b in net for q in b], float).reshape(-1, 2)
    if len(p):
        p = lens.undistort(p)
        if turn is not None:
            p = stabilize(p, np.repeat(np.asarray(turn), n, axis=0), cam.focal_px, cam.width, cam.height)
    out = np.split(p, np.cumsum(n)[:-1])
    for lo, hi in mismatch:
        out[lo : hi + 1] = [np.zeros((0, 2))] * len(out[lo : hi + 1])
    return out


def player_reach(players, cal: Calibration, lens: Lens, fps: float, uv: np.ndarray, turn=None):
    """(Zeit, Seite) -> kleinster Abstand Ball - Spieler in Körperhöhen und wie weit er vom Netz steht. uv: entzerrte Spur."""
    boxes = [[] for _ in players]
    b = np.array([k for f in players for k in f], float).reshape(-1, 4)
    if len(b):
        frame = np.repeat(np.arange(len(players)), [len(f) for f in players])
        q = lens.undistort(b[:, :2]), lens.undistort(b[:, :2] + b[:, 2:])
        if turn is not None:
            q = [stabilize(c, np.asarray(turn)[frame], cal.camera.focal_px, *cal.image_size) for c in q]
        for i, (x0, y0), (x1, y1), (px, py) in zip(frame, *q, cal.court.to_court(np.c_[(q[0][:, 0] + q[1][:, 0]) / 2, q[1][:, 1]])):
            if abs(px) < 9 and abs(py) < 19:
                boxes[i].append((x0, y0, x1, y1, py))

    def near(t, side, window):
        for i in range(max(0, int((t - window) * fps)), min(len(boxes), int((t + window) * fps) + 2)):
            for b in boxes[i]:
                if (b[4] > 0) == (side is Side.FAR):
                    yield i, b

    def f(t: float, side: Side):
        away = [np.hypot(max(x0 - uv[i, 0], 0, uv[i, 0] - x1), max(y0 - uv[i, 1], 0, uv[i, 1] - y1)) / (y1 - y0)
                for i, (x0, y0, x1, y1, _) in near(t, side, 0.13) if not np.isnan(uv[i, 0])]
        ys = [abs(b[4]) for _, b in near(t, side, 0.2) if abs(b[4]) > 3]
        return (float(min(away)) if away else None), (float(np.median(ys)) if ys else None)

    return f


def write_shots(path: str, res) -> None:
    def g(v, d):
        return "" if v is None else f"{v:.{d}f}".replace(".", ",")

    with open(path, "w", encoding="utf-8") as f:
        f.write("zeit_s;art;spieler;abflug_kmh;durchschnitt_kmh;aufsprung_kmh;treffpunkt_hoehe_m;treffpunkt_zur_grundlinie_m;"
                "netz_m;spin;flugzeit_s;aufsprung_x_m;aufsprung_y_m;ergebnis;abstand_linie_cm;unsicherheit_cm\n")
        for h, b in res.shots():
            m = h.metrics
            row = [g(h.t, 2), ("Aufschlag" if h.serve else "Schlag") + (" (geschätzt)" if h.estimated else ""),
                   "vorn" if h.side is Side.NEAR else "hinten"]
            row += ["" for _ in range(8)] if m is None else [
                g(m.launch_kmh, 0), g(m.mean_kmh, 0), g(m.landing_kmh, 0), g(m.hit_height_m, 2), g(m.behind_baseline_m, 2),
                g(m.net_clearance_m, 2), m.spin_label, g(m.flight_time_s, 2)]
            row += ["", "", "", "", ""] if b is None else [
                g(b.pos[0], 2), g(b.pos[1], 2), call_text(b.call), g(b.call.distance_m * 100, 0), g(b.call.uncertainty_m * 100, 0)]
            f.write(";".join(row) + "\n")


SIDE_TEXT, HALF_TEXT = {"near": "vorn", "far": "hinten"}, {"deuce": "Einstand", "ad": "Vorteil"}


def describe_points(points) -> list[str]:
    out = [f"{len(points)} Punktanfänge (weitere Aufschläge von derselben Seite gehören zum selben Punkt):"]
    for n, p in enumerate(points, 1):
        out.append(f"   Punkt {n:2d}: {p.t:6.2f}s  Aufschlag {SIDE_TEXT[p.side.value]}, Seite {HALF_TEXT[p.half.value]}"
                   + "".join(f", {k}. Aufschlag {s.t:.2f}s" for k, s in enumerate(p.serves[1:], 2)))
    return out


def write_points(path: str, points) -> None:
    with open(path, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.writer(f, delimiter=";")
        w.writerow(["punkt", "aufschlag", "zeit_s", "aufschlaeger", "feldhaelfte", "sicherheit_kosten"])
        for n, p in enumerate(points, 1):
            for k, s in enumerate(p.serves, 1):
                w.writerow([n, k, f"{s.t:.2f}".replace(".", ","), s.side.value, s.half.value, f"{s.cost:.1f}".replace(".", ",")])


def describe_winners(results) -> list[str]:
    out, game = ["Gewinner (Vorschlag; Aufschläger : Rückschläger; ? = unsicher):"], -1
    for n, r in enumerate(results, 1):
        if r.scored.game != game:
            game = r.scored.game
            out.append(f"   Spiel {game + 1}")
        a, b = r.scored.before
        out.append(f"   Punkt {n:2d}: {a}:{b}, Punkt für {SIDE_TEXT[r.winner.value]}{'' if r.sure else ' ?'}   "
                   f"({r.end.reason}, {r.end.t:.1f}s; Ball allein: {max(r.end.near, 1 - r.end.near):.0%} {SIDE_TEXT[r.end.winner.value]})")
    return out


def write_winners(path: str, results) -> None:
    with open(path, "w", newline="", encoding="utf-8-sig") as f:
        w = csv.writer(f, delimiter=";")
        w.writerow(["punkt", "zeit_s", "gewinner", "sicher", "nur_ball", "ball_vorn", "spiel", "aufschlaeger", "rueckschlaeger", "ende_s", "grund"])
        for n, r in enumerate(results, 1):
            w.writerow([n, f"{r.t:.2f}".replace(".", ","), r.winner.value, int(r.sure), r.end.winner.value, f"{r.end.near:.2f}".replace(".", ","),
                        r.scored.game + 1, *r.scored.before, f"{r.end.t:.2f}".replace(".", ","), r.end.reason])


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("video")
    ap.add_argument("--out", required=True)
    ap.add_argument("--wasb", help="wasb.onnx (nur für die Erkennung nötig)")
    ap.add_argument("--points", help="grobe Linienkreuzungen (JSON), nur für die Kalibrierung nötig")
    ap.add_argument("--start", type=int, default=0, help="erstes Bild (davor andere Kamera o. ä.)")
    ap.add_argument("--stop", type=int)
    ap.add_argument("--cuts", help="Schnitte vorgeben statt automatisch, z. B. 64,199")
    ap.add_argument("--step", type=int, default=3, choices=(1, 3))
    ap.add_argument("--stride", type=int, help="Bildabstand im WASB-Fenster (Standard: fps/30, wie im Trainingsmaterial)")
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--no-refine", action="store_true")
    ap.add_argument("--no-motion", action="store_true", help="nur WASB, ohne klassische Erkennung")
    ap.add_argument("--no-turn", action="store_true", help="Kamerabewegung nicht ausgleichen (zum Vergleich)")
    ap.add_argument("--no-sound", action="store_true", help="Trefferzeit der Aufschläge nur aus dem Bild (zum Vergleich)")
    ap.add_argument("--fresh", action="store_true", help="Zwischenergebnisse neu berechnen")
    ap.add_argument("--render", action="store_true", help="Kontrollvideo schreiben")
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)

    def path(n):
        return os.path.join(args.out, n)

    def cached(*names):
        return not args.fresh and all(os.path.exists(path(n)) for n in names)

    pts = json.load(open(args.points, encoding="utf-8")) if args.points else {}
    overlay = pts.pop("overlay", None)

    if not cached("scan.json", "bg.png", "aenderung.npz"):
        info, change, bg = scan(args.video, args.start)
        np.savez_compressed(path("aenderung.npz"), **change)
        cv2.imwrite(path("bg.png"), bg)
        json.dump(info, open(path("scan.json"), "w"))
    info, bg = json.load(open(path("scan.json"))), cv2.imread(path("bg.png"))
    fps, (h, w) = info["fps"], bg.shape[:2]
    if args.stride is None:
        args.stride = max(1, int(round(fps / 30)))
    print(f"{info['frames']} Bilder, {fps:.2f} fps")

    if not cached("calib.json", "lens.json"):
        if not pts:
            sys.exit("--points fehlt (grobe Linienkreuzungen für die Kalibrierung)")
        fit = calibrate_from_lines(cv2.cvtColor(bg, cv2.COLOR_BGR2GRAY), pts)
        if not fit.ok:
            sys.exit(f"Kalibrierung passt nicht: nur unter {fit.coverage:.0%} der berechneten Linien liegt eine echte. Punkte genauer setzen.")
        Calibration.from_points(fit.keypoints(), w, h).save(path("calib.json"))
        json.dump(dict(k1=fit.lens.k1, k2=fit.lens.k2, rms_px=fit.rms_px), open(path("lens.json"), "w"))
    cal, k = Calibration.load(path("calib.json")), json.load(open(path("lens.json")))
    lens, c = Lens(k["k1"], k["k2"], w, h), cal.camera.center
    print(f"Kamera {c[2]:.2f} m hoch, {-c[1] - 11.885:.1f} m hinter der Grundlinie, Bildwinkel {cal.camera.hfov_deg:.0f}°, Linienfehler {k['rms_px']:.1f} px")
    if args.cuts:
        cuts, suspected = [int(c) for c in args.cuts.split(",")], []
    else:
        cuts, suspected = all_cuts(np.load(path("aenderung.npz")), cal.camera)
        json.dump(dict(info, cuts=cuts, suspected=suspected), open(path("scan.json"), "w"))  # für eval_serves.py
    print(f"Schnitte: {cuts or 'keine'}")

    if not cached("cands.json"):
        if not args.wasb:
            sys.exit("--wasb fehlt (Modell wasb.onnx, siehe build_onnx_wasb.py)")
        json.dump(detect(args.video, bg, args, overlay, w, h, cal.camera, lens, fps), open(path("cands.json"), "w"))
    det = json.load(open(path("cands.json")))

    t0 = time.time()
    uv = link_track(fuse_candidates(det["net"], None if args.no_motion else det["motion"], players=det["players"]), fps, cuts,
                    min_gravity_px=gravity_px(cal.camera), near=None if args.no_motion else det.get("near"))
    if not args.no_motion:
        uv = fill_near_player(uv, det.get("near", []), fps, cuts)
    write_track_csv(path("spur.csv"), range(len(uv)), uv)
    flat, ok = uv.copy(), ~np.isnan(uv[:, 0])
    flat[ok] = lens.undistort(uv[ok])
    turn = None if args.no_turn or det.get("turn") is None else np.array(det["turn"])
    if turn is not None:
        flat = stabilize(flat, turn, cal.camera.focal_px, w, h)
        for i, px in jumps(turn, cal.camera.focal_px, w, h, fps):
            print(f"Kamera bewegt bei {i / fps:.1f} s um {px:.0f} px, ausgeglichen")
    for lo, hi in line_mismatch(det.get("lines", []), len(flat), fps):
        print(f"Von {lo / fps:.1f} bis {hi / fps:.1f} s passen die Linien nicht zum Platz (Kamera versetzt?): nicht ausgewertet")
        flat[lo : hi + 1] = np.nan
    t1 = time.time()
    res = analyze_segments(cal.camera, flat, fps, split_segments(flat, fps, cuts), player_locator(det["players"], cal, lens, fps, turn=turn), cuts=cuts,
                           suspected=suspected, sound=None if args.no_sound else read_sound(args.video, fps),
                           stands=player_stands(det["players"], cal, lens, fps, turn))
    print(f"Spur: {ok.sum()} Bilder mit Ball ({t1 - t0:.1f} s), 3D-Auswertung {time.time() - t1:.1f} s")
    winners = find_winners(cal.camera, np.arange(len(flat)) / fps, flat, res, player_reach(det["players"], cal, lens, fps, flat, turn),
                           balls=straight_balls(det["net"], lens, turn, cal.camera, line_mismatch(det.get("lines", []), len(flat), fps)))
    text = "\n".join(res.log + describe_points(res.points) + describe_winners(winners))
    print(text)
    open(path("bericht.txt"), "w", encoding="utf-8").write(text + "\n")
    write_shots(path("schlaege.csv"), res)
    write_points(path("punkte.csv"), res.points)
    write_winners(path("gewinner.csv"), winners)
    print(f"{len(res.hits)} Schläge, {len(res.bounces)} Aufsprünge -> {path('schlaege.csv')}; {len(res.points)} Punktanfänge -> {path('punkte.csv')}")

    if res.events:
        from render import court_map

        cv2.imwrite(path("karte.png"), court_map(res, float("inf"), scale=30.0))
    if args.render:
        from render import render

        render(args.video, path("kontrolle.mp4"), cal.camera, lens, uv, res, fps, args.start, args.stop, turn)
        print("Kontrollvideo", path("kontrolle.mp4"))


if __name__ == "__main__":
    main()
