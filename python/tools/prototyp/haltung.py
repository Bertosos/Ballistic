#!/usr/bin/env python3
"""Vorhand, Rückhand und Volley der ganzen Kette am PC: Rechenkern der App (Messlauf.kt) und dasselbe Gelenknetz wie in der App.

    ./messlauf.sh aus.json messdaten.txt
    python haltung.py aus.json video.mp4 gelenke.tflite --out haltung.txt [--teile 4]
    ./messlauf.sh aus.json messdaten.txt --gesehen=haltung.txt
    python eval_app.py aus.json --arten pruefdaten/halle_21min_schlagart.json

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


def frame_times(video: str) -> np.ndarray:
    """Zeit je Bild [s] ab dem Anfang der Datei. Aus Bildnummer und Bildrate gerechnet läge der Sprung oft ein Bild daneben."""
    probe = lambda *what: subprocess.run(["ffprobe", "-v", "error", *what, "-of", "csv=p=0", video], capture_output=True, check=True, text=True).stdout.split()  # noqa: E731
    pts = sorted(float(x.strip(",")) for x in probe("-select_streams", "v:0", "-show_entries", "packet=pts_time") if x.strip(",") != "N/A")
    return np.array(pts) - float(probe("-show_entries", "format=start_time")[0])


def before(times: np.ndarray, i: int) -> float:
    """Sprungstelle für ffmpeg, damit Bild i das erste ist: genau zwischen ihm und dem Bild davor."""
    return float(times[i - 1] + times[i]) / 2 if i else 0.0


def frames(video: str, wanted: list[int], times: np.ndarray, w: int, h: int) -> np.ndarray:
    pick = "+".join(f"eq(n\\,{i - wanted[0]})" for i in wanted)
    raw = subprocess.run(["ffmpeg", "-v", "error", "-threads", "1", "-ss", f"{before(times, wanted[0]):.6f}", "-i", video, "-frames:v", str(len(wanted)),
                          "-vf", f"select='{pick}'", "-fps_mode", "passthrough", "-f", "rawvideo", "-pix_fmt", "bgr24", "-"], capture_output=True, check=True).stdout
    return np.frombuffer(raw, np.uint8)[: len(raw) // (w * h * 3) * w * h * 3].reshape(-1, h, w, 3)


def look_at(job) -> tuple[list[str], int]:
    d, looks, video, model, times = job
    net, out = Net(model), []
    for b in looks:
        look = Look(Side.NEAR if b["seite"] == "vorn" else Side.FAR, [None if k is None else tuple(k) for k in b["kaesten"]], b["ball"] and tuple(b["ball"]))
        wanted = sorted(i for i in set(b["bilder"]) if i < len(times))
        img = frames(video, wanted, times, d["w"], d["h"]) if wanted else []
        for k, i in enumerate(b["bilder"]):
            if i in wanted and wanted.index(i) < len(img):
                look.see(k, lambda x, y, s, im=img[wanted.index(i)]: net(im, x, y, s))
        turn = look.turn()
        out.append(f"{b['t']} {b['seite']} {'-' if turn is None else round(turn, 6)}")
    return out, net.runs


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("events", help="Ausgabe von Messlauf")
    ap.add_argument("video")
    ap.add_argument("model")
    ap.add_argument("--out", required=True)
    ap.add_argument("--teile", type=int, default=4, help="so viele Prozesse")
    args = ap.parse_args()
    with open(args.events, encoding="utf-8") as fh:
        d = json.load(fh)
    times = frame_times(args.video)
    parts = [(d, d["blicke"][p :: args.teile], args.video, args.model, times) for p in range(args.teile)]
    with ProcessPoolExecutor(args.teile) as pool:
        done = list(pool.map(look_at, parts))
    with open(args.out, "w", encoding="utf-8") as fh:
        fh.write("\n".join(line for lines, _ in done for line in lines) + "\n")
    print(f"{len(d['blicke'])} Schläge angesehen, {sum(n for _, n in done)} Netzläufe")


if __name__ == "__main__":
    main()
