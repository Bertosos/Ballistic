#!/usr/bin/env python3
"""Vergleichswerte für den Kotlin-Rechenkern (android/kern) aus den Python-Modulen erzeugen.

    python tools/kern_referenz.py            -> android/kern/src/test/resources/referenz.txt

Nach Änderungen an linking.py, trajectory.py, serves.py, shots.py, points.py, players.py, strokes.py, sound.py, closeup.py oder contact.py neu erzeugen; der Kotlin-Test zeigt dann,
was im Port nachgezogen werden muss.
"""
from __future__ import annotations

import os
import sys
from concurrent.futures import ProcessPoolExecutor
from dataclasses import replace

import numpy as np

_h = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(_h, ".."))

from ballistic.camera import Camera  # noqa: E402
from ballistic.closeup import DURATION, CloseUp  # noqa: E402
from ballistic.contact import serve_height  # noqa: E402
from ballistic.court import HALF_LENGTH, CourtHalf, Side  # noqa: E402
from ballistic.linking import fuse_candidates, gravity_px, link_track, split_segments  # noqa: E402
from ballistic.players import clothing, sides  # noqa: E402
from ballistic.points import ShotEvidence, find_winners, fit_score, judge_all, judge_rally, until_pause  # noqa: E402
from ballistic.serves import Serve, after_cuts, court_top, find_serves, jump_cuts, stance_halves  # noqa: E402
from ballistic.shots import analyze_segments  # noqa: E402
from ballistic.sound import SPEED, Sound, audible, contact, find_offset  # noqa: E402
from ballistic.strokes import Person, Strip, ball_on_right, body_offset, feet_depth, fell_below_feet, follow, is_unsure, is_volley, shoulder_turn, stroke_by_body  # noqa: E402
from ballistic.synthetic import make_rally, observe, slice_serve, tossed_serve  # noqa: E402
from ballistic.trajectory import Flight  # noqa: E402

SHOTS = [((1.5, 5.0), 140, 0.15), ((-2.0, -10.0), 100, 0.2), ((3.0, 9.5), 115, -0.1), ((-1.0, -8.0), 85, 0.1), ((0.5, 9.0), 100, 0.2)]
CAMS = {"hoch": Camera.look_at([0, -HALF_LENGTH - 7.0, 3.5], [0, 2.0, 0], hfov_deg=70),
        "tief": Camera.look_at([0.3, -HALF_LENGTH - 6.3, 1.6], [0, 1.0, 0], hfov_deg=74),
        "halle": Camera.look_at([0.1, -HALF_LENGTH - 6.3, 1.3], [0, 1.0, 0], hfov_deg=73)}


def f(x) -> str:
    return "-" if np.isnan(x) else f"{x:.4f}"


def rally_only(name: str, fps: float, seed: int, hide: float = 0.0) -> list[str]:
    """hide: so lange [s] vor und nach jedem Aufsprung hinten ist der Ball verdeckt."""
    cam = CAMS[name]
    rally = make_rally([0.5, -11.9, 2.7], SHOTS, fps=fps)
    uv = observe(cam, rally, noise_px=0.6, seed=seed)
    for s in rally.shots:
        if s.bounce_pos[1] > 0:
            uv[np.abs(rally.t - s.bounce_time) < hide] = np.nan
    return scene(name, fps, seed, uv)


def sliced(name: str, fps: float, seed: int, speed: float, target: tuple, drift: float, toss: float) -> list[str]:
    """Aufschlag mit Drall zur Seite: Die Bahn passt erst ab einem späteren Bild gut."""
    return scene(name, fps, seed, slice_serve(CAMS[name], speed, target, drift, toss, seed, fps)[1])


def tossed(name: str, fps: float, seed: int, start: list, target: tuple, speed: float) -> list[str]:
    """Aufschlag mit hohem Ballwurf: Der Knick an dessen Ende sagt, wann getroffen wurde."""
    return scene(name, fps, seed, tossed_serve(CAMS[name], fps, start, target, speed, seed)[1])


def match(name: str, fps: float, seed: int, lift: float = 0.0) -> list[str]:
    """Aufschlag hinten ins Netz, 2. Aufschlag mit Ballwurf und Ballwechsel, nach einem versteckten Schnitt Aufschlag von der
    anderen Hälfte, nach einem sicheren Schnitt Aufschlag vorn, der hinter der Aufschlaglinie landet. lift: so viel höher getroffen, mit langen Pausen. Dann passen
    die Aufschläge nur mäßig, und Scheinschläge davor geben den Ausschlag."""
    cam = CAMS[name]
    parts, cuts, suspected = [], [], []

    def add(start, shots, pause, toss=0.0, until=np.inf):
        start, pause = [*start[:2], start[2] + lift], max(pause, 3.6 if lift else 0.0)
        r = make_rally(start, shots, fps=fps)
        uv = observe(cam, r, noise_px=0.6, seed=seed + len(parts), outliers=0)
        uv[r.t > until] = np.nan
        wait = np.full((int(pause * fps), 2), np.nan)
        n = int(toss * fps)
        if n:  # Ballwurf: steigt aus der Hand und fällt bis zum Treffpunkt
            back = np.arange(n, 0, -1) / fps
            z = start[2] + 4.0 * back - 4.905 * back**2
            wait[-n:] = cam.project(np.c_[np.full(n, start[0]), np.full(n, start[1]), z]) + np.random.default_rng(seed).normal(0, 0.6, (n, 2))
        parts.append(np.vstack([wait, uv]))

    rest = [((-1.5, 8.0), 95, 0.15), ((1.5, -8.5), 90, 0.15), ((-1.0, 9.0), 90, 0.15)]
    add([-0.8, 11.6, 2.75], [((2.0, -5.0), 130, 0.0)], 1.5, until=0.42)
    add([-0.9, 11.6, 2.7], [((1.5, -5.5), 105, 0.1), *rest], 4.0, toss=0.6)
    suspected.append(sum(map(len, parts)) + int(0.3 * fps))
    add([0.9, 11.6, 2.8], [((-2.0, -4.8), 120, 0.05), *rest[:2]], 1.0)
    cuts.append(sum(map(len, parts)) + int(0.4 * fps))
    add([1.0, -11.6, 2.75], [((-2.2, 7.6), 125, 0.0), ((-1.0, -8.0), 90, 0.15)], 1.2)
    return scene(name, fps, seed, np.vstack(parts), cuts, suspected)


def scene(name: str, fps: float, seed: int, uv: np.ndarray, cuts=(), suspected=()) -> list[str]:
    cam = CAMS[name]
    rng = np.random.default_rng(seed)
    net, classic = [], []
    for p in np.round(uv, 4):
        c = [(900.0, 300.0)] + [tuple(np.round(q, 1)) for q in rng.uniform([0, 0], [1920, 1080], (rng.poisson(0.7), 2))]
        seen = not np.isnan(p[0])
        net.append(c + ([tuple(p)] if seen and rng.random() > 0.15 else []))
        classic.append([tuple(np.round(p + 0.3, 4))] if seen and rng.random() > 0.6 else [])
    track = link_track(fuse_candidates(net, classic), fps, cuts=list(cuts), min_gravity_px=gravity_px(cam))
    res = analyze_segments(cam, track, fps, split_segments(track, fps, cuts=list(cuts)), cuts=cuts, suspected=suspected)
    out = [f"szene {name} {fps:.0f}", "kamera " + " ".join(repr(float(x)) for x in [cam.focal_px, *cam.R.ravel(), *cam.t])]
    out.append("schnitte " + ",".join(map(str, cuts)) + "|" + ",".join(map(str, suspected)))
    for a, b, t in zip(net, classic, track):
        out.append("bild " + ";".join(f"{u:.4f},{v:.4f}" for u, v in a) + "|" + ";".join(f"{u:.4f},{v:.4f}" for u, v in b) + f"|{f(t[0])},{f(t[1])}")
    for e in res.events:
        call = "-" if e.call is None else f"{e.call.distance_m:.4f}"
        mean = "-" if e.metrics is None else f"{e.metrics.mean_kmh:.3f}"
        what = e.area.split()[-1] if e.call is not None else "serve" if e.serve else "shot"  # Feld | deuce | ad
        out.append(f"ereignis {e.kind.value} {e.t:.4f} " + " ".join(f"{x:.4f}" for x in e.pos) + f" {e.speed_kmh:.3f} {mean} {call} {what}")
    for a in res.serves:
        out.append(f"aufschlag {a.t:.4f} {a.side.value} {a.half.value} " + " ".join(f"{x:.4f}" for x in [*a.pos, *a.landing, a.t_landing])
                   + f" {a.speed_kmh:.3f} {a.cost:.4f} {a.toss} {a.incoming} {int(a.smooth)}")
    out += winners(cam, track, fps, res, seed)
    if len(res.serves) >= 4:
        for times in (1, 3) if fps < 50 else (1,):
            out += heard(cam, track, fps, res.serves, cuts, suspected, seed, times)
    # Welche Aufschläge bleiben, wenn davor irgendwo Scheinschläge gemeldet sind und mal ein Ball zu sehen ist, mal nicht?
    t, marks = np.arange(len(track)) / fps, [c / fps for c in [*cuts, *suspected]]
    for _ in range(25 if marks else 0):
        near = [a.t - rng.uniform(0.3, 3.3) for a in res.serves] + [c + rng.uniform(0.0, 0.3) for c in marks]
        fake = [(round(h, 4), Side.FAR if rng.random() < 0.4 else Side.NEAR) for h in near if rng.random() < 0.6]
        extra = {}
        for a in res.serves:
            if rng.random() < 0.6:  # eine Zehntelsekunde Ball, irgendwo davor
                k, u, v = int((a.t - rng.uniform(1.2, 3.5)) * fps), rng.uniform(600, 1300), rng.uniform(400, 600)
                extra |= {k + j: (round(u + 4 * j, 1), round(v + 3 * j, 1)) for j in range(3) if k + j >= 0 and np.isnan(track[k + j, 0])}
        seen = track.copy()
        for k, p in extra.items():
            seen[k] = p
        kept = find_serves(cam, t, seen, fake, [c / fps for c in cuts], [c / fps for c in suspected])
        out.append("schein " + ";".join(f"{h:.4f},{s.value}" for h, s in fake) + "|" + ";".join(f"{k},{u},{v}" for k, (u, v) in extra.items())
                   + "|" + " ".join(f"{a.t:.4f}" for a in kept))
    return out


def heard(cam: Camera, track: np.ndarray, fps: float, serves, cuts, suspected, seed: int, times: int) -> list[str]:
    """Dieselbe Szene mit Ton: Jeder Aufschlag knallt, dazwischen anderes. `knalle`, dann je Aufschlag `gehoert`.
    times: so oft hintereinander. Mehrmals sind genug Aufschläge da, dass zwei auffallen: Bei einem knallt es gar nicht, bei einem viel zu früh."""
    rng, n = np.random.default_rng(200 + seed + times), len(track)
    many = lambda marks: [m + k * n for k in range(times) for m in marks]  # noqa: E731
    cuts, suspected = sorted([*many(cuts), *(k * n for k in range(1, times))]), many(suspected)
    hits = [a.t + k * n / fps for k in range(times) for a in serves]
    t = [h + 0.12 + float(np.linalg.norm(a.pos - cam.center)) / SPEED + rng.uniform(-0.01, 0.01) for h, a in zip(hits, serves * times)]
    rise = list(rng.uniform(16, 22, len(t)) if times > 1 else rng.uniform(12, 40, len(t)))
    if times > 1:
        t[-2] -= 0.18
        del t[1], rise[1]
    noise = [q for q in rng.uniform(0, times * n / fps, 8 * times) if times == 1 or all(abs(q - h) > 0.6 for h in hits)]
    t, rise = np.round([*t, *noise], 4), np.round([*rise, *rng.uniform(9, 40, len(noise))], 1)
    sound = Sound(np.sort(t), rise[np.argsort(t)])
    track = np.vstack([track] * times)
    r = analyze_segments(cam, track, fps, split_segments(track, fps, cuts=cuts), cuts=cuts, suspected=suspected, sound=sound)
    print(times, [x for x in r.log if x.startswith("Ton")], len(hits), len(r.serves))
    out = [f"knalle {';'.join(f'{a},{b}' for a, b in zip(sound.t, sound.rise))} {'-' if r.sound is None else f'{r.sound.seconds:.4f},{r.sound.witnesses},{r.sound.of}'} {times}"]
    return out + [f"gehoert {e.t:.4f} {e.speed_kmh:.3f}" for e in r.hits if e.serve]


def sounds(seed: int) -> list[str]:
    """`versatz`: ausgewürfelte Treffer und Knalle, mal zusammengehörig, mal nicht | Versatz | genaue Zeiten und Lautstärken, wobei nur bei
    jedem zweiten Treffer die Bahn auch früher beginnen könnte; `hoerbar`: Lautstärken einer Seite; `bilder`: Zeit der Ballspur;
    `ton`: Knalle in einem Rauschen, das der Kotlin-Test selbst nachbaut."""
    rng, out = np.random.default_rng(seed), []
    for _ in range(200):
        n, shift = int(rng.integers(2, 30)), rng.uniform(-0.12, 0.42)
        hits = [(round(float(t), 3), round(float(d), 1)) for t, d in zip(np.sort(rng.uniform(1, 20 * n, n)), rng.choice([7.0, 30.0], n))]
        fits, late = rng.choice([0.0, 0.6, 0.95]), rng.choice([0.0, 0.5])
        t = [h + d / SPEED + shift + rng.normal(0, 0.008) - (rng.uniform(0, 0.15) if rng.random() < late else 0) for h, d in hits if rng.random() < fits]
        t = np.round(np.sort([*t, *rng.uniform(0, 20 * n + 1, int(rng.integers(0, 8 * n)))]), 4)
        sound = Sound(t, np.round(rng.uniform(6, 40, len(t)), 2))
        o = find_offset(sound, hits)
        exact = [] if o is None else [contact(sound, o, *h, lambda _: i % 2 == 0) for i, h in enumerate(hits)]
        out.append(f"versatz {';'.join(f'{a},{b}' for a, b in hits)}|{';'.join(f'{a},{b}' for a, b in zip(sound.t, sound.rise))}|"
                   f"{'-' if o is None else f'{o.seconds:.4f},{o.spread:.6f},{o.witnesses},{o.of}'}|{';'.join('-' if x is None else f'{x[0]:.6f},{x[1]}' for x in exact)}")
    for _ in range(200):
        mean, spread, n = rng.uniform(10, 25), rng.uniform(0.5, 5), int(rng.integers(0, 12))
        rises = [round(max(9.0, float(x)), 1) if rng.random() < 0.85 else None for x in rng.normal(mean, spread, n)]
        out.append(f"hoerbar {';'.join('-' if x is None else str(x) for x in rises)}|{int(audible(rises))}")
    times = np.round(np.cumsum(rng.choice([1, 1, 1, 1, 2], 60)) / 30 + 0.4, 4)
    t = np.round(np.sort(np.r_[rng.uniform(0, 4, 40), times[7]]), 4)
    got = Sound(t, np.zeros(len(t))).on_frames(times, 29.97).t
    out.append(f"bilder 29.97|{';'.join(map(str, times))}|{';'.join(map(str, t))}|{';'.join(f'{x:.6f}' for x in got)}")
    for rate in (16000, 44100, 48000):
        x, claps, r = np.zeros(3 * rate, np.float32), [(0.7, 0.3), (0.72, 0.6), (1.5, 0.05), (2.2, 0.4)], 1
        for i in range(len(x)):
            r = r * 1103515245 + 12345 & 0x7FFFFFFF
            x[i] = (r / 0x7FFFFFFF - 0.5) * (0.002 + sum(a * np.exp((c - i / rate) / 0.015) for c, a in claps if i / rate >= c))
        got = Sound.listen(x, rate, 0.25)
        out.append(f"ton {rate} {';'.join(f'{a:.5f},{b:.3f}' for a, b in zip(got.t, got.rise))}")
    return out


def winners(cam: Camera, track: np.ndarray, fps: float, res, seed: int) -> list[str]:
    """Wer gewinnt die Punkte? Wie nah der Spieler am Ball war und wo er stand, ist je Schlag ausgewürfelt."""
    rng, near = np.random.default_rng(100 + seed), []
    for e in res.hits:
        seen = rng.random() > 0.3
        near.append((e.t, e.side, round(float(rng.choice([0.2, 1.0, 2.0])), 1) if seen else None, round(float(rng.uniform(5, 14)), 2) if seen else None))

    def at(t, side):
        return next(((d, y) for h, s, d, y in near if abs(h - t) < 0.02 and s is side), (None, None))

    out = [f"nah {t:.4f} {s.value} {f(np.nan if d is None else d)} {f(np.nan if y is None else y)}" for t, s, d, y in near]
    for p in find_winners(cam, np.arange(len(track)) / fps, track, res, at):
        a, b = p.scored.before
        out.append(f"gewinner {p.t:.4f} {p.end.near:.5f} {p.end.t:.4f} {p.winner.value} {p.scored.game} {a} {b} {p.end.reason.replace(' ', '_')}")
    # Dasselbe ohne erkannte Aufsprünge und mit einer Spur, die 0,35 s nach jedem Schlag abbricht: Den Rest verraten nur die Treffer im Bild
    t, short = np.arange(len(track)) / fps, track.copy()
    for a, b in zip(res.hits, [e.t for e in res.hits[1:]] + [np.inf]):
        short[(t > a.t + 0.35) & (t < b)] = np.nan
    balls = [np.zeros((0, 2)) if np.isnan(p[0]) else p[None] for p in track]
    for p in find_winners(cam, t, short, replace(res, events=res.hits), at, balls=balls):
        s = p.shots[-1]
        line = "-" if s.line is None else f"{s.line[0]:.4f},{s.line[1]:.4f}"
        out.append(f"verlaengert {p.t:.4f} {p.end.near:.5f} {p.end.t:.4f} {int(s.net)} {line}")
    return out


def openings(seed: int) -> list[str]:
    """`schnittregel`: ausgewürfelte geschnittene Videos. Kamera|Schnitte|Stellen|davon gewählt|erlaubt|Schläge|Bälle|was nach after_cuts bleibt."""
    rng, cam, out = np.random.default_rng(seed), CAMS["hoch"], []
    head = " ".join(repr(float(x)) for x in [cam.focal_px, *cam.R.ravel(), *cam.t])
    for _ in range(300):
        n, lead, cuts = int(rng.integers(4, 12)), rng.uniform(0.8, 2.5), [0.5]
        for _ in range(n):
            cuts.append(round(cuts[-1] + float(rng.choice([rng.uniform(1.0, 3.0), rng.uniform(5, 14), rng.uniform(40, 60)], p=[0.1, 0.8, 0.1])), 2))
        t = np.round(np.arange(0, cuts[-1], 1 / 30), 4)
        uv, spots, chosen, hits = np.full((len(t), 2), np.nan), [], [], []

        def ball(at, side):  # so sieht man ihn beim Schlag über der Grundlinie
            k = np.nonzero((t > at - 0.3) & (t < at + 0.05))[0]
            uv[k] = np.round(cam.project([[rng.uniform(-3, 3), 11.6 if side is Side.FAR else -11.6, 2.5]])[0] + rng.normal(0, 1, (len(k), 2)), 2)

        side = Side.FAR if rng.random() < 0.5 else Side.NEAR
        for a, b in zip(cuts, cuts[1:]):
            side = side.other if rng.random() < 0.1 else side
            serve = a + lead + rng.normal(0, 0.25)
            for at, who, kind in ((serve, side, 0), (serve + rng.uniform(1.5, 6), side.other, 1), (serve + rng.uniform(2, 8), side, 2)):
                if at < b and rng.random() < (0.9, 0.3, 0.3)[kind]:
                    half = CourtHalf.DEUCE if rng.random() < 0.5 else CourtHalf.AD
                    cost = rng.uniform(0, 9) if rng.random() < 0.7 else rng.uniform(9, 14)
                    spots.append(Serve(round(float(at), 3), who, half, np.zeros(3), np.zeros(2), 0.0, 0.0, round(float(cost), 3), int(rng.integers(0, 14)), int(rng.integers(0, 12)), bool(rng.random() < 0.3)))
                    chosen.append(cost < 9 and rng.random() < 0.85)
            at, who = serve, side
            while at < b and rng.random() < 0.9:
                hits.append((round(float(at), 3), who))
                if rng.random() < 0.6:
                    ball(at, who)
                at, who = at + rng.uniform(0.5, 2.0), who.other if rng.random() < 0.9 else who
        allowed = [bool(rng.random() < 0.9) for _ in spots]
        accept = lambda s: next((q for c, q in zip(spots, allowed) if c is s), True)  # noqa: B023, E731
        order = np.argsort([s.t for s in spots])
        got = after_cuts(cam, t, uv, [spots[i] for i in order if chosen[i]], spots, hits, cuts, accept)
        seen = np.nonzero(~np.isnan(uv[:, 0]))[0]
        out.append(f"schnittregel {head}|{','.join(map(str, cuts))}|"
                   + ";".join(f"{s.t},{s.side.value},{s.half.value},{s.cost},{s.toss},{s.incoming},{int(s.smooth)},{int(c)},{int(q)}" for s, c, q in zip(spots, chosen, allowed))
                   + "|" + ";".join(f"{h},{s.value}" for h, s in hits) + f"|{len(t)}|" + ";".join(f"{k},{uv[k, 0]},{uv[k, 1]}" for k in seen)
                   + "|" + ";".join(f"{s.t},{s.side.value},{s.half.value}" for s in got))
    return out


def positions(seed: int) -> list[str]:
    """`standregel`: ausgewürfelte geschnittene Videos, in denen auch zu sehen ist, wo die Spieler stehen. Kamera|Schnitte|Stellen|davon gewählt|
    Schläge|Standorte (von, bis, Seite, x)|Länge|Bälle|Aufschläge danach mit Hälfte und ob nur erschlossen."""
    rng, cam, out = np.random.default_rng(seed), CAMS["hoch"], []
    head = " ".join(repr(float(x)) for x in [cam.focal_px, *cam.R.ravel(), *cam.t])
    other = {CourtHalf.DEUCE: CourtHalf.AD, CourtHalf.AD: CourtHalf.DEUCE}
    for _ in range(300):
        n, lead, cuts, seen = int(rng.integers(5, 14)), rng.uniform(1.2, 2.5), [0.5], rng.choice([0.3, 0.8, 0.95])
        for _ in range(n):
            cuts.append(round(cuts[-1] + float(rng.choice([rng.uniform(1.0, 3.0), rng.uniform(6, 16), rng.uniform(36, 60)], p=[0.05, 0.85, 0.1])), 2))
        t = np.round(np.arange(0, cuts[-1], 1 / 30), 4)
        uv, spots, chosen, hits, places = np.full((len(t), 2), np.nan), [], [], [], []

        def stand(lo, hi, side, half, waiting=True):
            for at in Side:
                if rng.random() < seen:
                    x = rng.normal(*(1.3, 0.5) if at is side else (3.4, 0.4)) if waiting else rng.normal(0, 2.5)
                    x = -x if waiting and (at is Side.NEAR) != (half is CourtHalf.DEUCE) else x
                    places.append((round(float(lo), 3), round(float(hi), 3), at, round(float(rng.uniform(-9, 9) if rng.random() < 0.05 else x), 3)))

        side, half = Side.FAR if rng.random() < 0.5 else Side.NEAR, CourtHalf.DEUCE
        for a, b in zip(cuts, cuts[1:]):
            serve = a + lead + rng.normal(0, 0.2)
            stand(a, serve, side, half)
            later = serve + rng.uniform(4, 9)  # ein 2. Aufschlag oder ein Schlag im Ballwechsel
            again = rng.random() < 0.5
            stand(serve + 0.5, later, side, half, again)
            for at, who, h, kind in ((serve, side, half, 0), (serve + rng.uniform(-0.6, 1.5), side.other, half, 1), (later, side, half, 2)):
                if at < b and rng.random() < (0.78, 0.2, 0.5)[kind]:
                    cost, x = rng.uniform(0, 9) if rng.random() < 0.7 else rng.uniform(9, 14), rng.uniform(-3, 3)
                    spots.append(Serve(round(float(at), 3), who, other[h] if rng.random() < 0.15 else h, np.array([round(float(x), 2), 0.0, 2.7]), np.zeros(2), 0.0, 100.0,
                                       round(float(cost), 3), int(rng.integers(0, 14)), int(rng.integers(0, 12)), bool(rng.random() < 0.3)))
                    chosen.append(cost < 9 and rng.random() < 0.85)
            at, who, clean = serve, side, any(s.t == round(float(serve), 3) for s in spots) or rng.random() < 0.3  # sonst fehlt gerade der Aufschlag ganz
            while at < b and rng.random() < 0.85:
                if rng.random() < (0.9 if clean or at > serve else 0.0):
                    hits.append((round(float(at), 3), who))
                    if rng.random() < 0.15:
                        k = np.nonzero((t > at - 0.3) & (t < at + 0.05))[0]
                        uv[k] = np.round(cam.project([[rng.uniform(-3, 3), 11.6 if who is Side.FAR else -11.6, 2.5]])[0] + rng.normal(0, 1, (len(k), 2)), 2)
                at, who = at + rng.uniform(0.7, 2.0), who.other
            if rng.random() < 0.12:
                side, half = side.other, CourtHalf.DEUCE
            elif rng.random() < 0.93:
                half = other[half]
        look = lambda lo, hi, at: next((x for a, b, s, x in places if s is at and a <= (lo + hi) / 2 < b), None)  # noqa: B023, E731
        order = np.argsort([s.t for s in spots])
        got = stance_halves(after_cuts(cam, t, uv, [spots[i] for i in order if chosen[i]], spots, hits, cuts, stands=look), look, cuts)
        rows = np.nonzero(~np.isnan(uv[:, 0]))[0]
        out.append(f"standregel {head}|{','.join(map(str, cuts))}|"
                   + ";".join(f"{s.t},{s.side.value},{s.half.value},{s.cost},{s.toss},{s.incoming},{int(s.smooth)},{int(c)},{s.pos[0]}" for s, c in zip(spots, chosen))
                   + "|" + ";".join(f"{h},{s.value}" for h, s in hits) + "|" + ";".join(f"{a},{b},{s.value},{x}" for a, b, s, x in places)
                   + f"|{len(t)}|" + ";".join(f"{k},{uv[k, 0]},{uv[k, 1]}" for k in rows)
                   + "|" + ";".join(f"{s.t:.6f},{s.side.value},{s.half.value},{int(s.inferred)}" for s in got))
    return out


def tails(seed: int) -> list[str]:
    """`nachlauf`: ausgewürfelte Videos, die nach (fast) jedem Punkt geschnitten sind. Je Punkt Schläge/Aufschläge/Schnitt | je Punkt judge_all."""
    rng, out = np.random.default_rng(seed), []
    g = lambda v: "-" if v is None else ",".join(str(q) for q in v) if isinstance(v, tuple) else str(v)  # noqa: E731
    for _ in range(80):
        share, usual, points = rng.choice([0.6, 0.9, 1.0]), rng.uniform(1.5, 4), []
        for _ in range(int(rng.integers(3, 16))):
            side, shots, t = Side.FAR if rng.random() < 0.5 else Side.NEAR, [], 0.0
            for _ in range(int(rng.integers(1, 7))):
                line = (round(float(rng.uniform(-1.5, 3)), 2), round(float(rng.uniform(0.03, 0.4)), 2)) if rng.random() < 0.5 else None
                shots.append(ShotEvidence(round(t, 2), side, bool(rng.random() < 0.8), line, bool(rng.random() < 0.12)))
                t, side = t + float(rng.uniform(0.8, 1.7)), side.other if rng.random() < 0.9 else side
            cut = round(shots[-1].t + float(usual * np.exp(rng.normal(0, 0.5))), 2)
            points.append((shots, int(rng.integers(1, 3)), cut if rng.random() < share else None))
        out.append("nachlauf " + "#".join(";".join(f"{s.t}:{s.side.value}:{int(s.real)}:{g(s.line)}:{int(s.net)}" for s in shots) + f"/{n}/{g(cut)}" for shots, n, cut in points)
                   + "|" + ";".join(f"{e.near:.6f}/{e.t:.3f}/{e.reason.replace(' ', '_')}/{e.strokes}" for e in judge_all(points)))
    return out


def jumps(seed: int) -> list[str]:
    """`spruenge`: ausgewürfelte Bildänderungen. Anteil stark geänderter Pixel|stärkster Block|Zeit seit dem Bild davor oder -|jump_cuts.
    Dazu `oben`: court_top je Kamera."""
    rng, out = np.random.default_rng(seed), ["szene spielstand 1"]
    row = lambda x: ",".join(f"{v:g}" for v in x)  # noqa: E731
    for i in range(60):
        n = int(rng.integers(0, 60)) if i else 0
        level = rng.uniform(0, 0.02)
        strong, local = np.round(level * rng.uniform(0.6, 1.2, n), 5), np.round(rng.uniform(5, 120) * rng.uniform(0.6, 1.2, n), 2)
        step = np.where(rng.random(n) < 0.9, 33333, rng.choice([66666, 100000, 900000], n)).astype(float)
        for k in rng.choice(n, min(n, 6), replace=False) if n else []:
            strong[k], local[k] = round(float(strong[k] * rng.uniform(1, 4) + 0.003), 5), round(float(local[k] * rng.uniform(0.8, 3)), 2)
        timed = i % 2 == 0
        out.append(f"spruenge {row(strong)}|{row(local)}|{row(step) if timed else '-'}|{row(jump_cuts(strong, local, step if timed else None))}")
    for name, cam in CAMS.items():
        out.append(f"oben {name} {court_top(cam):.4f}")
    return out


def scores(seed: int) -> list[str]:
    """Ausgewürfelte Ballwechsel und Spielstände, auch unmögliche: `kette` prüft judge_rally, `stand` fit_score."""
    rng, out = np.random.default_rng(seed), ["szene spielstand 1"]
    maybe = lambda x: x if rng.random() < 0.6 else None  # noqa: E731
    pick = lambda kind: list(kind)[rng.integers(2)]  # noqa: E731
    for _ in range(300):
        side, shots, t = pick(Side), [], 0.0
        for _ in range(rng.integers(1, 8)):
            t += round(float(rng.uniform(0.8, 1.6)), 2)
            x = [round(float(v), 2) for v in rng.uniform([-1.5, 0.03, 0.0, 0.0, -1.0, 4.0], [2.5, 1.0, 6.0, 15.0, 2.5, 14.0])]
            s = ShotEvidence(t, side, bool(rng.random() < 0.85), maybe((x[0], x[1])), bool(rng.random() < 0.1), maybe((x[2], x[3])), maybe(x[4]), maybe(x[5]))
            if s.landing and len(out) % 7 == 0:
                s.landing = (x[2], round(3 * x[3], 2))  # so weit fliegt manchmal eine falsch berechnete Bahn
            shots.append(s)
            side = side.other if rng.random() < 0.85 else side
        serves = 1 + len(out) % 2
        e = judge_rally(shots, serves)
        g = lambda v: "-" if v is None else ",".join(str(q) for q in v) if isinstance(v, tuple) else str(v)  # noqa: E731
        out.append(f"kette {serves} " + ";".join(f"{s.t:.2f}|{s.side.value}|{int(s.real)}|{g(s.line)}|{int(s.net)}|{g(s.landing)}|{g(s.clearance)}|{g(s.limit)}" for s in shots)
                   + f" {e.near:.6f} {e.t:.3f} {e.reason.replace(' ', '_')} {e.strokes}"
                   + "".join(f" {q.t:.3f};{q.reason.replace(' ', '_')};{q.strokes};{q.winner:.6f}" for q in (e.if_near, e.if_far)))
    for _ in range(50):
        t = np.round(np.cumsum(rng.uniform(0.5, 3.5, rng.integers(0, 9)) * rng.choice([1, 1, 1, 2], 1)), 2)
        out.append(f"pause {';'.join(map(str, t.tolist()))} {until_pause(t.tolist())}")
    for _ in range(400):
        side, a, b, games, serving, near = pick(Side), 0, 0, int(rng.integers(0, 2)), [], []
        front, fronts, doubt = 0, [], []
        strong = rng.uniform(0.3, 0.7)
        for _ in range(rng.integers(1, 30)):
            won, half = rng.random() < strong, CourtHalf.DEUCE if (a + b) % 2 == 0 else CourtHalf.AD
            if rng.random() > 0.04:  # sonst übersehen
                serving.append((side, half))
                fronts.append(front)
                doubt.append([0.01, 0.01, 0.3, 0.0][int(rng.integers(4))])
                p = 0.5 + (0.5 if (side is Side.NEAR) == won else -0.5) * rng.uniform(-0.3, 1)
                near.append(float(won == (side is Side.NEAR)) if rng.random() < 0.2 else round(float(p), 3))
            if rng.random() < 0.05:  # Fehlalarm
                serving.append((pick(Side), pick(CourtHalf)))
                fronts.append(front)
                doubt.append([0.01, 0.3, 0.3, 0.0][int(rng.integers(4))])
                near.append(0.5)
            a, b = (a + 1, b) if won else (a, b + 1)
            if max(a, b) >= 4 and abs(a - b) >= 2:
                a, b, games = 0, 0, games + 1
                side = side if games % 2 else side.other
                front ^= games % 2
        start = [(0, 0), None, (2, 3), (4, 3), (2, 2)][int(rng.choice(5, p=[0.6, 0.2, 0.07, 0.06, 0.07]))]
        changed = None
        if rng.random() < 0.6:  # an der Kleidung erkannt, manchmal unklar oder falsch
            changed = [None if q < 0.2 else (a != b) ^ (q > 0.98) for a, b, q in zip(fronts, fronts[1:], rng.random(len(fronts)))]
        doubt = None if rng.random() < 0.2 else doubt
        told = None if changed is None or rng.random() < 0.7 else [c is not None and bool(rng.random() < 0.3) for c in changed]  # vom Nutzer
        got = fit_score(serving, near, start, changed, doubt, told)
        out.append("stand " + ";".join(f"{s.value},{h.value},{p!r},{f}" for (s, h), p, f in zip(serving, near, doubt or [0.0] * len(near))) + f"|{'-' if start is None else '%d,%d' % start}|{'-' if changed is None else marks(changed)}{'' if told is None else '/' + marks(told)}|"
                   + ";".join(f"{q.winner.value},{q.game},{q.before[0]},{q.before[1]},{int(q.known)},{int(q.counts)},{q.missed}" for q in got)
                   + "|" + ";".join(f"{q.fitted if q.server else 1 - q.fitted:.6f},{q.phantom:.6f}" for q in got))
    return out


def head_starts(seed: int) -> list[str]:
    """`vorsprung`: Spiele, die nicht bei 0:0 beginnen (fit_score mit lead), und Bilder, auf denen zu sehen ist, wer vorn steht (front).
    Vorsprung, Angabe des Nutzers | Punkte mit dem Spieler vorn | Anfang | Ergebnis | Wahrscheinlichkeiten"""
    rng, out = np.random.default_rng(seed), []
    for _ in range(150):
        lead = [(2, 0), (0, 2), (1, 0), (0, 3), (2, 1), None][int(rng.integers(6))]
        side, games, serving, near, fronts, shown = list(Side)[rng.integers(2)], 0, [], [], [], lead is None or rng.random() < 0.6
        serves = int(rng.integers(2)) if shown else 0
        first = lead or [(0, 0), (1, 2)][int(rng.integers(2))]
        a, b = first if serves == 0 else first[::-1]
        for _ in range(rng.integers(1, 30)):
            won = rng.random() < 0.55
            if rng.random() > 0.05:
                serving.append((side, CourtHalf.DEUCE if (a + b) % 2 == 0 else CourtHalf.AD))
                p = 0.5 + (0.5 if (side is Side.NEAR) == won else -0.5) * rng.uniform(-0.2, 1)
                near.append(float(won == (side is Side.NEAR)) if rng.random() < 0.2 else round(float(p), 3))
                front = serves if side is Side.NEAR else 1 - serves
                fronts.append(None if rng.random() < 0.8 else front if rng.random() < 0.95 else 1 - front)
            a, b = (a + 1, b) if won else (a, b + 1)
            if max(a, b) >= 4 and abs(a - b) >= 2:
                serves, games = 1 - serves, games + 1
                a, b = (lead or (0, 0)) if serves == 0 else (lead or (0, 0))[::-1]
                side = side if games % 2 else side.other
        start, sure = (first, bool(rng.random() < 0.7)) if rng.random() < 0.8 else (None, False)
        got = fit_score(serving, near, start, None, None, None, lead, sure, fronts if shown else None)
        out.append(f"vorsprung {'-' if lead is None else '%d,%d' % lead}/{int(sure)}|" + ";".join(f"{s.value},{h.value},{p!r},{'' if not shown else '?' if v is None else v}" for (s, h), p, v in zip(serving, near, fronts))
                   + f"|{'-' if start is None else '%d,%d' % start}|" + ";".join(f"{q.winner.value},{q.game},{q.before[0]},{q.before[1]},{int(q.known)},{int(q.counts)},{q.missed},{q.front}" for q in got)
                   + "|" + ";".join(f"{q.fitted if q.server else 1 - q.fitted:.6f},{q.phantom:.6f}" for q in got))
    return out


def marks(values) -> str:
    return "".join("?" if v is None else str(int(v)) for v in values)


def clothes(seed: int) -> list[str]:
    """`kleid`: ausgewürfelte Farben mit Seitenwechseln, Lücken, Lichtwechsel und neuen Hemden; `farbe`: Messung in einem Muster,
    das der Kotlin-Test selbst nachbaut."""
    rng, out = np.random.default_rng(seed), []
    for _ in range(150):
        n, shirts = int(rng.integers(0, 40)), rng.uniform([20, 100, 100], [200, 156, 156], (2, 3))
        if rng.random() < 0.2:
            shirts[1] = shirts[0] + rng.normal(0, 5, 3)
        front, since, light, lose = 0, 0, 1.0, rng.choice([0.05, 0.3, 0.9])
        far, near, start, fronts = [], [], [], []
        for k in range(n):
            if since >= 4 and rng.random() < 0.12:
                front, since = 1 - front, 0
            if rng.random() < 0.02:
                shirts[rng.integers(2)] = rng.uniform([20, 100, 100], [200, 156, 156])
            if rng.random() < 0.03:
                light = rng.uniform(0.6, 1.4)
            for l, who, p in ((far, 1 - front, 0.05), (near, front, lose)):
                c = np.round(shirts[who] * [light, 1, 1] + rng.normal(0, [8, 2, 2]), 1)
                l.append(None if rng.random() < p else c.tolist())
            start.append(bool(since % 2 == 0))
            fronts.append(front)
            since += 1
        shown = None
        if rng.random() < 0.6:  # vom Nutzer gezeigt, selten falsch
            shown = [None if rng.random() > 0.15 else (f == 0) ^ (rng.random() < 0.05) for f in fronts]
        s = sides(far, near, start, shown)
        g = lambda l: ";".join("-" if c is None else ",".join(map(str, c)) for c in l)  # noqa: E731
        out.append(f"kleid {g(far)}|{g(near)}|{marks(start)}|{'-' if shown is None else marks(shown)}|{marks(s.front)}|{marks(s.changed)}")
    r, c = np.mgrid[0:120, 0:200]
    big = np.repeat(np.repeat(np.stack([r, c]), 2, axis=1), 2, axis=2)
    empty = [((a // 10 * 37 + b // 14 * 53) % 160 + 40).astype(np.uint8) for a, b in (big, (r + 3, c), (r, c + 5))]
    for _ in range(40):
        x, y, w, h = int(rng.integers(-20, 380)), int(rng.integers(-20, 200)), int(rng.integers(8, 90)), int(rng.integers(30, 200))
        turn, focal = np.round(rng.normal(0, 0.02, 3), 4), 420.0
        x0, y0, x1, y1 = max(0, x + w // 4) // 2, max(0, y) // 2, max(0, x + 3 * w // 4) // 2, max(0, y + h) // 2
        frame = [p.copy() for p in empty]
        for p, v, d in zip(frame, (30, 140, 118), (2, 1, 1)):
            p[y0 * d : y1 * d, x0 * d : x1 * d] = v
        got = clothing(frame, empty, (x, y, w, h), turn, focal)
        out.append(f"farbe {x},{y},{w},{h} {','.join(map(str, turn.tolist()))} {x0},{y0},{x1},{y1} {'-' if got is None else ','.join(map(str, got.tolist()))}")
    return out


def strokes(seed: int) -> list[str]:
    """`schlag`: ausgewürfelte Ballorte und Spielerkästen mit Lücken; Bildrate, Trefferzeit und Seite | Ball | Kästen | Abstand | rechts."""
    rng, out = np.random.default_rng(seed), []
    for _ in range(200):
        fps, n, side = float(rng.choice([30.0, 59.94, 120.0])), int(rng.integers(20, 90)), Side.NEAR if rng.random() < 0.5 else Side.FAR
        t = round(float(rng.uniform(0, n / fps)), 3)
        u = np.round(rng.normal(500, 45, n), 2)
        u[rng.random(n) < rng.choice([0.2, 0.8, 0.95])] = np.nan
        lose = rng.choice([0.1, 0.9, 0.97])
        boxes = [None if rng.random() < lose else tuple(int(x) for x in rng.integers([440, 300, 30, 100], [500, 400, 90, 260])) for _ in range(n)]
        o = body_offset(np.c_[u, u], lambda i: boxes[i], t, fps)
        right = ball_on_right(o, side)
        out.append(f"schlag {fps},{t},{side.value}|{';'.join('-' if np.isnan(x) else repr(float(x)) for x in u)}|"
                   f"{';'.join('-' if b is None else ','.join(map(str, b)) for b in boxes)}|{'-' if o is None else repr(o)}|{'-' if right is None else int(right)}")
    return out


def volleys(seed: int) -> list[str]:
    """`volley`: Bildrate, Trefferzeit, Aufsprung auf der eigenen Seite, Zeit seit dem Schlag des Gegners | Abstand der Füße je Bild | Median | Volley."""
    rng, out = np.random.default_rng(seed), []
    for _ in range(200):
        fps, n = float(rng.choice([30.0, 59.94, 120.0])), int(rng.integers(20, 160))
        t, bounced = round(float(rng.uniform(0, n / fps)), 3), bool(rng.random() < 0.3)
        flight = None if rng.random() < 0.2 else round(float(rng.uniform(0.3, 2.6)), 3)
        lose, base = rng.choice([0.1, 0.9, 0.99]), rng.uniform(4, 13)
        feet = [None if rng.random() < lose else round(float(base + rng.normal(0, 0.8)), 2) for _ in range(n)]
        d = feet_depth(lambda i: feet[i], n, t, fps)
        out.append(f"volley {fps},{t},{int(bounced)},{'-' if flight is None else flight}|{';'.join('-' if x is None else str(x) for x in feet)}|"
                   f"{'-' if d is None else repr(d)}|{int(is_volley(bounced, flight, d))}")
    return out


def turns(seed: int) -> list[str]:
    """`drehung`: Seite | Schultertiefe je Bild | Ball rechts | Drehung | Hände rechts, links | je einmal ohne und mit Händen: Schlagart als
    Rechts- und als Linkshänder | unsicher, wenn nach den Schultern gesehen wurde und wenn nicht.
    `fuesse`: Seite | Zeit seit dem Schlag des Gegners | Zeit, Höhe des Balls über den Füßen je Bild | aufgesprungen."""
    rng, out, txt = np.random.default_rng(seed), [], lambda x: "-" if x is None else str(x)
    for _ in range(200):
        side = Side.NEAR if rng.random() < 0.5 else Side.FAR
        base = rng.normal(0, 0.3)
        seen = [None if rng.random() < 0.3 else round(float(base + rng.normal(0, 0.1)), 4) for _ in range(3)]
        right = [None, True, False][int(rng.integers(3))]
        t = shoulder_turn(seen, side)
        hands = tuple(None if rng.random() < 0.1 else round(float(rng.normal(0.03, 0.12)), 3) for _ in range(2))
        arts = ",".join(stroke_by_body(t, right, x, q) or "-" for q in ((None, None), hands) for x in (False, True))
        out.append(f"drehung {side.value}|{';'.join(map(txt, seen))}|{'-' if right is None else int(right)}|{txt(t)}|{','.join(map(txt, hands))}|{arts}|"
                   + ",".join(str(int(is_unsure(t, looked, right))) for looked in (True, False)))
    for _ in range(200):
        side, flight = Side.NEAR if rng.random() < 0.2 else Side.FAR, round(float(rng.uniform(0.4, 1.8)), 3)
        t = np.round(np.arange(-flight, 0.01, 0.04), 3)
        low = rng.uniform(0.2, 1.0) * -flight
        z = np.round(rng.normal(-0.1, 0.25) + rng.uniform(0.5, 4) * np.abs(t - low) + rng.normal(0, 0.03, len(t)), 3)
        heights = [(float(a), float(b)) for a, b in zip(t, z) if rng.random() < 0.8] or [(0.0, 1.0)]
        out.append(f"fuesse {side.value}|{flight}|{';'.join(f'{a},{b}' for a, b in heights)}|{int(fell_below_feet(heights, flight, side))}")
    return out


def searches(seed: int) -> list[str]:
    """`streifen`: x1, x2, y, h | Kacheln x, y, Kante | gefundene Menschen: sicher, x, y, Breite, Höhe | davon bleiben.
    `verfolgt`: Streifen | x des Balls | Menschen je Bild | derselbe Mensch in jedem Bild."""
    rng, out = np.random.default_rng(seed), []
    show = lambda l: ";".join(",".join(repr(float(v)) for v in q) for q in l)  # noqa: E731
    for _ in range(100):
        h, x1 = float(np.round(rng.uniform(30, 120), 1)), float(np.round(rng.uniform(0, 400), 1))
        s = Strip(x1, float(np.round(x1 + h * rng.uniform(3, 30), 1)), float(np.round(rng.uniform(100, 600), 1)), h)
        found = []
        for _ in range(int(rng.integers(0, 6))):  # jeden sieht der Finder mehrmals, ein wenig versetzt
            x, y, tall = rng.uniform(s.x1 - h, s.x2 + h), s.y + rng.normal(0, 1.2) * h, h * rng.uniform(0.4, 1.7)
            for _ in range(int(rng.integers(1, 4))):
                found.append(Person(*(float(np.round(v, 3)) for v in (rng.uniform(0.15, 0.95), x + rng.normal(0, 0.1) * h, y + rng.normal(0, 0.1) * h, tall * 0.5, tall * rng.uniform(0.9, 1.1)))))
        out.append(f"streifen {show([s])}|{show(s.tiles())}|{show(found)}|{show(s.people(found))}")
    for _ in range(200):
        h = float(np.round(rng.uniform(30, 120), 1))
        s = Strip(300.0, float(np.round(300 + 12 * h, 1)), 400.0, h)
        frames, walkers = [[], [], []], [(rng.uniform(s.x1, s.x2), rng.normal(0, 0.5), rng.uniform(0.2, 0.9)) for _ in range(int(rng.integers(0, 4)))]
        for k, l in enumerate(frames):
            l += [Person(*(float(np.round(v, 3)) for v in (sure, x + k * way * h, 400 + rng.normal(0, 0.15) * h, 0.5 * h, h))) for x, way, sure in walkers if rng.random() < 0.75]
        ball = None if rng.random() < 0.3 else float(np.round(rng.uniform(s.x1 - 2 * h, s.x2 + 2 * h), 1))
        way = follow(frames, s, ball)
        out.append(f"verfolgt {show([s])}|{'-' if ball is None else ball}|{'/'.join(map(show, frames))}|{'-' if way is None else ','.join('-' if j is None else str(j) for j in way)}")
    return out


def net_serve(name: str, fps: float, seed: int, kmh: float) -> list[str]:
    """Aufschlag hinten ins Netz, danach ist der gebremste Ball noch 4 Bilder zu sehen: Nur das kürzere Stück passt."""
    cam = CAMS[name]
    r = make_rally([-0.8, 11.6, 2.75], [((2.0, -3.6), kmh, 0.0)], fps=fps)
    k = int(np.argmax(r.t >= 0.36))
    dt = np.arange(1, 5)[:, None] / fps
    pos = np.vstack([r.pos[: k + 1], r.pos[k] + 0.5 * (r.pos[k] - r.pos[k - 1]) * fps * dt - [0, 0, 4.905] * dt**2])
    uv = cam.project(pos) + np.random.default_rng(seed).normal(0, 0.6, (len(pos), 2))
    return scene(name, fps, seed, np.vstack([np.full((int(1.5 * fps), 2), np.nan), uv, np.full((int(fps), 2), np.nan)]))


def smash(name: str, fps: float, seed: int, flight: float) -> list[str]:
    """Aufschlag vorn, Rückschlag, Lob von vorn (flight Sekunden in der Luft), Schmetterball hinten: Der startet so hoch wie ein
    Aufschlag, und der Lob davor sieht fast wie ein Ballwurf aus."""
    cam = CAMS[name]
    r = make_rally([-1.0, -11.6, 2.75], [((2.2, 5.2), 120, 0.05), ((1.5, -8.0), 90, 0.15)], fps=fps)
    top, start = np.array([-0.8, 11.6, 2.75]), r.pos[-1]
    x = np.arange(1, int(flight * fps))[:, None] / fps
    lob = start + (top - start) * x / flight + [0, 0, 4.905] * x * (flight - x)
    end = make_rally(top, [((2.0, -5.0), 125, 0.0)], fps=fps)
    uv = cam.project(np.vstack([r.pos, lob, end.pos])) + np.random.default_rng(seed).normal(0, 0.6, (len(r.pos) + len(lob) + len(end.pos), 2))
    uv[(uv[:, 1] < 0) | (uv[:, 1] > cam.height)] = np.nan
    return scene(name, fps, seed, np.vstack([np.full((int(1.5 * fps), 2), np.nan), uv, np.full((int(fps), 2), np.nan)]))


def high_toss(name: str, fps: float, seed: int, flight: float) -> list[str]:
    """Drei Aufschläge vorn, die ersten beiden mit hohem Ballwurf (flight Sekunden bis zum Treffen, teils über dem Bild), der dritte
    mit einem, der viel zu tief ankäme. Nur die ersten beiden dürfen Schläge kurz davor überstehen.
    Sie werden hoch getroffen und passen dadurch nur mäßig, sonst gäben die Schläge davor nicht den Ausschlag."""
    cam, parts = CAMS[name], []
    for start, target, end in (([1.0, -11.6, 3.2], (-2.2, 5.6), 0.0), ([-1.0, -11.6, 3.2], (2.2, 5.2), 0.2), ([1.0, -11.6, 3.2], (-2.0, 5.4), 1.8)):
        r = make_rally(start, [(target, 118, 0.05), ((1.0, -8.0), 90, 0.15)], fps=fps)
        x = np.arange(0, int(flight * fps))[:, None] / fps
        up = (start[2] - end - 1.6) / flight + 4.905 * flight
        ball = np.hstack([start[0] - 0.3 + 0.3 * x / flight, np.full_like(x, start[1]), 1.6 + up * x - 4.905 * x**2])
        uv = cam.project(np.vstack([ball, r.pos])) + np.random.default_rng(seed + len(parts)).normal(0, 0.6, (len(ball) + len(r.pos), 2))
        uv[(uv[:, 1] < 0) | (uv[:, 1] > cam.height)] = np.nan
        parts += [np.full((int(3.0 * fps), 2), np.nan), uv]
    return scene(name, fps, seed, np.vstack(parts), suspected=[int(0.3 * fps)])


def edited(name: str, fps: float, seed: int) -> list[str]:
    """Geschnittenes Video: Jeder Punkt beginnt 1,4 s vor dem Aufschlag. Die Hand hebt den Ball und wirft ihn schnell hoch (flight),
    das sieht aus wie ein Ball, der von unten angeflogen kommt. Der letzte Schnitt ist nur vermutet."""
    cam, parts, cuts = CAMS[name], [], []
    for start, target, flight in (([-0.8, 11.6, 2.75], (3.6, -5.8), 0.55), ([0.8, 11.6, 2.75], (-3.4, -5.6), 0.35), ([-0.8, 11.6, 2.75], (3.4, -5.6), 0.35),
                                  ([0.8, 11.6, 2.75], (-3.6, -5.8), 0.55)):
        r = make_rally(start, [(target, 165, 0.0)], fps=fps)
        x = np.arange(0, int(flight * fps))[:, None] / fps
        up = (start[2] - 1.6) / flight + 4.905 * flight
        toss = np.hstack([np.full_like(x, start[0] - 0.2), np.full_like(x, start[1]), 1.6 + up * x - 4.905 * x**2])
        n = int(0.25 * fps)
        hand = np.column_stack([np.full(n, start[0] - 0.2), np.full(n, start[1]), np.linspace(0.9, 1.6, n)])
        ball = np.vstack([hand, toss, r.pos])
        uv = cam.project(ball) + np.random.default_rng(seed + len(parts)).normal(0, 0.6, (len(ball), 2))
        uv[~cam.is_visible(ball)] = np.nan
        parts.append(np.vstack([np.full((int(1.4 * fps) - n - len(x), 2), np.nan), uv]))
        cuts.append(sum(map(len, parts)))
    return scene(name, fps, seed, np.vstack(parts), cuts[:2], cuts[2:3])


def closeups() -> list[str]:
    """Knappe Bälle: Urteil, und was in der Animation wann zu sehen ist."""
    out = []
    for name, x, y, v, spin, distance, uncertainty, call, serve in (
        ("tief", 4.21, -9.32, (2.5, -19.5, -5.5), 0.1, -0.095, 0.041, "OUT", False), ("hoch", -4.148, -10.48, (-1.5, -16.0, -6.0), 0.2, -0.033, 0.039, "ZU KNAPP", False),
        ("halle", -1.15, -11.8, (0.5, -30.0, -7.0), 0.0, 0.085, 0.061, "IN", False), ("tief", 0.6, -11.935, (0.4, -28.0, -6.0), 0.1, -0.05, 0.045, "OUT", False),
        ("hoch", 2.0, -5.1, (3.0, -25.0, -7.0), -0.1, 1.3, 0.05, "IN", True),
        ("tief", -0.12, 5.9, (-3.5, 33.0, -8.0), 0.1, 0.12, 0.077, "IN", True), ("halle", 3.1, -6.47, (3.5, -36.0, -8.5), 0.1, -0.07, 0.145, "ZU KNAPP", True),  # Aufschläge
    ):
        p = np.array([x, y, 0.0334])
        c = CloseUp(Flight(10.0, p, np.array(v), spin, 9.7, 10.0), CAMS[name], distance, uncertainty, call, serve)
        cam = CAMS[name]
        head = [cam.focal_px, *cam.R.ravel(), *cam.t, x, y, *v, spin, distance, uncertainty, float(serve), c.direction, *c.mark, c.gap]
        out.append(f"nahaufnahme {' '.join(f'{q:.7g}' for q in head)}|{call}|{c.title}|{c.call}|{c.detail}")
        for s in np.linspace(0, DURATION - 0.01, 40):
            q = c.at(s)
            none = [float("nan")]
            row = [s, *(none if q.video_t is None else [q.video_t]), q.drawn, *q.R.ravel(), *q.C, q.lens, *(none * 3 if q.ball is None else q.ball), q.solid, *q.trail, q.mark, q.ring, q.sign]
            out.append("einstellung " + " ".join("-" if np.isnan(z) else f"{z:.6f}" for z in row))
    return out


def contacts() -> list[str]:
    """Abschlaghöhe von vorn und hinten, mit Lücken am Treffen, zu kurzer Spur und Bildern, die nicht dazugehören."""
    out = []
    for i in range(36):
        rng = np.random.default_rng(i)
        name, fps, far = list(CAMS)[i % 3], (30.0, 60.0, 120.0)[i // 3 % 3], 1 if i % 2 else -1
        start = [float(rng.uniform(-2, 2)), far * float(rng.uniform(11.4, 12.1)), float(rng.uniform(2.3, 3.1))]
        _, uv, t = tossed_serve(CAMS[name], fps, start, (float(rng.uniform(-3.5, 3.5)), -far * float(rng.uniform(4.5, 6.2))), float(rng.uniform(120, 200)), seed=i)
        first = int((t - 0.3) * fps)
        uv, hit = np.round(uv[first : int((t + 0.3) * fps)], 3), t - first / fps + float(rng.normal(0, 0.004))
        x = np.arange(len(uv)) / fps - hit
        gap = i // 9
        if gap == 1:
            uv[np.abs(x) < rng.choice([0.03, 0.05, 0.08])] = np.nan
        elif gap == 2:
            uv[(x < 0) if i % 4 < 2 else (x > rng.choice([0.05, 0.1]))] = np.nan
        elif gap == 3:
            uv[rng.integers(0, len(uv), 3)] += rng.normal(0, 25, (3, 2))
        cam = CAMS[name]
        z = serve_height(uv, fps, cam, hit, Side.FAR if far > 0 else Side.NEAR)
        out.append("abschlag " + " ".join(repr(float(q)) for q in [cam.focal_px, *cam.R.ravel(), *cam.t, fps, hit, far]) + "|" + ";".join(f"{f(a)},{f(b)}" for a, b in uv) + f"|{f(np.nan if z is None else z)}")
    return out


def main() -> None:
    path = os.path.join(_h, "..", "..", "android", "kern", "src", "test", "resources", "referenz.txt")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    jobs = [(rally_only, "hoch", 60.0, 1), (rally_only, "hoch", 120.0, 2), (rally_only, "tief", 30.0, 3), (rally_only, "tief", 30.0, 4, 0.12),
            (match, "tief", 30.0, 5), (match, "hoch", 60.0, 6), (match, "tief", 30.0, 7, 0.5), *((net_serve, "tief", 30.0, s, v) for s, v in ((6, 105), (11, 105), (6, 110))),
            *((smash, "tief", 30.0, s, v) for s, v in ((1, 1.6), (2, 2.0), (3, 2.4))),
            (high_toss, "tief", 30.0, 1, 1.4), (edited, "tief", 30.0, 1), (edited, "tief", 60.0, 2),
            (sliced, "halle", 30.0, 1, 105, (1.2, -5.6), -4, 0.15), (sliced, "halle", 30.0, 1, 105, (2.2, -5.6), 6, 0.3), (tossed, "tief", 30.0, 1, [-1.4, 11.6, 2.9], (3.3, -5.4), 120), (tossed, "hoch", 60.0, 2, [1.7, 11.6, 2.9], (-3.0, -5.4), 170), (scores, 1), (clothes, 2), (strokes, 3), (volleys, 4), (sounds, 5), (head_starts, 6), (openings, 7), (jumps, 8), (closeups,), (turns, 9), (positions, 10), (tails, 11), (contacts,), (searches, 12)]
    with ProcessPoolExecutor() as pool:
        lines = [x for r in [pool.submit(*j) for j in jobs] for x in r.result()]
    with open(path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + "\n")
    print(len(lines), "Zeilen,", sum(x.startswith("ereignis") for x in lines), "Ereignisse")


if __name__ == "__main__":
    main()
