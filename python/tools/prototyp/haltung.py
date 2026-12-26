#!/usr/bin/env python3
"""Vorhand, Rückhand und Volley der ganzen Kette am PC: Rechenkern der App (kernlauf) und dasselbe Gelenknetz wie in der App.

    cd kernlauf && gradle installDist                       # einmal
    kernlauf/build/install/lauf/bin/lauf messdaten.txt schlaege.json
    python haltung.py schlaege.json video.mp4 gelenke.tflite --out haltung.txt [--teile 4]
    kernlauf/build/install/lauf/bin/lauf messdaten.txt schlaege.json haltung.txt
    python haltung.py schlaege.json --truth pruefdaten/halle_21min_schlagart.json

Der erste Lauf schreibt auf, welche Bilder sich das Gelenknetz ansehen soll, der zweite rechnet mit dem, was es gesehen hat. Braucht ffmpeg
und `pip install ai-edge-litert`; woher das Netz kommt, steht in android/app/build.gradle.kts. Angesehen wird hier nach den Regeln aus
`ballistic/strokes.py` (`Look`), entschieden in Kotlin.
"""
from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
from concurrent.futures import ProcessPoolExecutor

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
from ballistic.court import Side  # noqa: E402
from ballistic.strokes import Look  # noqa: E402

SAME = 0.35  # s
EDGE = 256  # Pixel, Eingabe des Netzes


class Net:
    def __init__(self, path: str):
        from ai_edge_litert.interpreter import Interpreter

        self.net = Interpreter(path, num_threads=1)
        self.net.allocate_tensors()
        self.input = self.net.get_input_details()[0]["index"]
        size = {tuple(o["shape"]): o["index"] for o in self.net.get_output_details()}
        self.points, self.person, self.runs = size[1, 195], size[1, 1], 0

    def __call__(self, img: np.ndarray, x: float, y: float, side: float):
        """Ausschnitt wie `Koerper.ausschnitt` in der App."""
        import cv2

        s = side / EDGE
        n = min(8, max(1, int(np.ceil(s))))
        g = (np.arange(EDGE * n) + 0.5) / n * s - 0.5 - side / 2
        u, v = np.meshgrid((x + g).astype(np.float32), (y + g).astype(np.float32))
        if n > 1:
            u, v = np.floor(u + 0.5), np.floor(v + 0.5)
        p = cv2.remap(img, u, v, cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT)
        if n > 1:
            p = p.reshape(EDGE, n, EDGE, n, 3).mean((1, 3))
        self.net.set_tensor(self.input, (p[None, :, :, ::-1] / 255.0).astype(np.float32))
        self.net.invoke()
        self.runs += 1
        if self.net.get_tensor(self.person).ravel()[0] < 0.5:
            return None
        return (self.net.get_tensor(self.points)[0].reshape(39, 5)[:33, :3] / EDGE).tolist()


def frames(video: str, wanted: list[int], fps: float, w: int, h: int) -> np.ndarray:
    pick = "+".join(f"eq(n\\,{i - wanted[0]})" for i in wanted)
    raw = subprocess.run(["ffmpeg", "-v", "error", "-threads", "1", "-ss", f"{max(0, (wanted[0] - 0.4) / fps):.4f}", "-i", video, "-frames:v", str(len(wanted)),
                          "-vf", f"select='{pick}'", "-fps_mode", "passthrough", "-f", "rawvideo", "-pix_fmt", "bgr24", "-"], capture_output=True, check=True).stdout
    return np.frombuffer(raw, np.uint8)[: len(raw) // (w * h * 3) * w * h * 3].reshape(-1, h, w, 3)


def look_at(job) -> tuple[list[str], int]:
    d, looks, video, model = job
    net, out = Net(model), []
    for b in looks:
        look = Look(Side.NEAR if b["seite"] == "vorn" else Side.FAR, [None if k is None else tuple(k) for k in b["kaesten"]], b["ball"] and tuple(b["ball"]))
        wanted = sorted(set(b["bilder"]))
        img = frames(video, wanted, d["fps"], d["w"], d["h"])
        for k, i in enumerate(b["bilder"]):
            if wanted.index(i) < len(img):
                look.see(k, lambda x, y, s, im=img[wanted.index(i)]: net(im, x, y, s))
        turn = look.turn()
        out.append(f"{b['t']} {b['seite']} {'-' if turn is None else round(turn, 6)}")
    return out, net.runs


def score(d: dict, truth: dict) -> list[str]:
    hits = [e for e in d["ereignisse"] if not e["aufsprung"] and not e["aufschlag"]]
    count, none, named = {"vorn": [0] * 4, "hinten": [0] * 4}, 0, 0
    find = lambda t, s, among: min((e for e in among if e["seite"] == s and abs(e["t"] - t) < SAME), key=lambda e: abs(e["t"] - t), default=None)  # noqa: E731
    for w in truth["schlaege"]:
        e = find(w["frame"] / truth["fps"], w["seite"], hits)
        said = None if e is None else e["art_links" if w.get("linkshaender") else "art"]
        if w["art"] == "keiner":
            none, named = none + 1, named + (said is not None)
        elif w["art"] in ("vorhand", "rueckhand"):
            count[w["seite"]][3 if e is None else 2 if said is None else 0 if said == w["art"] else 1] += 1
    out = [f"{s:6s}: {r} richtig, {f} falsch, {o} offen, {x} Schläge nicht gefunden" for s, (r, f, o, x) in count.items()]
    out.append(f"{none} vermeintliche Schläge, bei denen niemand schlägt: {named} davon trotzdem benannt")
    if "volleys" in truth:
        air = [e for e in hits if e["volley"]]
        found = sum(find(v["frame"] / truth["fps"], v["seite"], air) is not None for v in truth["volleys"])
        extra = [e for e in air if not any(v["seite"] == e["seite"] and abs(v["frame"] / truth["fps"] - e["t"]) < SAME for v in truth["volleys"])]
        out.append(f"Volleys: {found} von {len(truth['volleys'])} erkannt, {len(extra)} zu viel" + "".join(f" ({e['t']:.1f} s {e['seite']})" for e in extra))
    return out


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("events", help="Ausgabe von kernlauf")
    ap.add_argument("video", nargs="?")
    ap.add_argument("model", nargs="?")
    ap.add_argument("--out")
    ap.add_argument("--teile", type=int, default=4, help="so viele Prozesse")
    ap.add_argument("--truth", help="Von Hand markierte Schlagarten (JSON)")
    args = ap.parse_args()
    with open(args.events, encoding="utf-8") as fh:
        d = json.load(fh)
    if args.video:
        parts = [(d, d["blicke"][p :: args.teile], args.video, args.model) for p in range(args.teile)]
        with ProcessPoolExecutor(args.teile) as pool:
            done = list(pool.map(look_at, parts))
        with open(args.out, "w", encoding="utf-8") as fh:
            fh.write("\n".join(line for lines, _ in done for line in lines) + "\n")
        print(f"{len(d['blicke'])} Schläge angesehen, {sum(n for _, n in done)} Netzläufe")
    if args.truth:
        with open(args.truth, encoding="utf-8") as fh:
            print("\n".join(score(d, json.load(fh))))


if __name__ == "__main__":
    main()
