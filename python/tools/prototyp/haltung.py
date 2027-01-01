#!/usr/bin/env python3
"""Vorhand, Rückhand und Volley der ganzen Kette am PC: Rechenkern der App (Messlauf.kt) und dasselbe Gelenknetz wie in der App.

    ./messlauf.sh aus.json messdaten.txt
    python haltung.py aus.json video.mp4 gelenke.tflite --finder yolox_nano.onnx --out haltung.txt [--teile 4]
    ./messlauf.sh aus.json messdaten.txt --gesehen=haltung.txt
    python eval_app.py aus.json --arten pruefdaten/halle_21min_schlagart.json

Der erste Lauf schreibt auf, welche Bilder sich das Gelenknetz ansehen soll, der zweite rechnet mit dem, was es gesehen hat. Braucht ffmpeg
und `pip install ai-edge-litert onnxruntime`; woher die Netze kommen, steht in android/app/build.gradle.kts. Angesehen wird hier nach den
Regeln aus `ballistic/strokes.py` (`Look`), entschieden in Kotlin. Ohne --finder sucht niemand auf der ganzen Platzbreite, wie bis App 0.44.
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
from ballistic.strokes import Look, Person, Strip  # noqa: E402

EDGE = 256  # Pixel, Eingabe des Netzes
SURE = 0.15  # so sicher muss sich der Personenfinder sein


def square(img: np.ndarray, x: float, y: float, side: float, edge: int, outside: int = 0) -> np.ndarray:
    """Quadratischer Ausschnitt um (x, y) mit edge Pixeln Kante, wie `Koerper.quadrat` in der App."""
    import cv2

    s = side / edge
    n = min(8, max(1, int(np.ceil(s))))
    g = (np.arange(edge * n) + 0.5) / n * s - 0.5 - side / 2
    u, v = np.meshgrid((x + g).astype(np.float32), (y + g).astype(np.float32))
    if n > 1:
        u, v = np.floor(u + 0.5), np.floor(v + 0.5)
    p = cv2.remap(img, u, v, cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT, borderValue=(outside,) * 3)
    return p.reshape(edge, n, edge, n, 3).mean((1, 3)) if n > 1 else p


class Net:
    def __init__(self, path: str):
        from ai_edge_litert.interpreter import Interpreter

        self.net = Interpreter(path, num_threads=1)
        self.net.allocate_tensors()
        self.input = self.net.get_input_details()[0]["index"]
        size = {tuple(o["shape"]): o["index"] for o in self.net.get_output_details()}
        self.points, self.person, self.runs = size[1, 195], size[1, 1], 0

    def __call__(self, img: np.ndarray, x: float, y: float, side: float):
        self.net.set_tensor(self.input, (square(img, x, y, side, EDGE)[None, :, :, ::-1] / 255.0).astype(np.float32))
        self.net.invoke()
        self.runs += 1
        if self.net.get_tensor(self.person).ravel()[0] < 0.5:
            return None
        return (self.net.get_tensor(self.points)[0].reshape(39, 5)[:33, :3] / EDGE).tolist()


class Finder:
    """Personenfinder YOLOX-nano wie `Personen` in der App."""

    def __init__(self, path: str):
        import onnxruntime as ort

        o = ort.SessionOptions()
        o.intra_op_num_threads = 1
        self.net, self.runs, grid = ort.InferenceSession(path, o, providers=["CPUExecutionProvider"]), 0, []
        self.edge = self.net.get_inputs()[0].shape[2]
        for step in (8, 16, 32):
            y, x = np.mgrid[: self.edge // step, : self.edge // step]
            grid.append(np.stack([x, y, np.full_like(x, step)], -1).reshape(-1, 3))
        self.grid = np.concatenate(grid)

    def __call__(self, img: np.ndarray, strip: Strip) -> list[Person]:
        found = []
        for x, y, side in strip.tiles():
            p = self.net.run(None, {self.net.get_inputs()[0].name: square(img, x, y, side, self.edge, 114).transpose(2, 0, 1)[None].astype(np.float32)})[0][0]
            self.runs += 1
            sure, f = p[:, 4] * p[:, 5], side / self.edge
            for i in np.where(sure > SURE)[0]:
                gx, gy, step = self.grid[i]
                found.append(Person(float(sure[i]), float(x - side / 2 + (p[i, 0] + gx) * step * f), float(y - side / 2 + (p[i, 1] + gy) * step * f),
                                    float(np.exp(p[i, 2]) * step * f), float(np.exp(p[i, 3]) * step * f)))
        return strip.people(found)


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


def look_at(job) -> tuple[list[str], int, int]:
    d, looks, video, model, path, times = job
    net, finder, out = Net(model), Finder(path) if path else None, []
    for b in looks:
        look = Look(Side.NEAR if b["seite"] == "vorn" else Side.FAR, [None if k is None else tuple(k) for k in b["kaesten"]], b["ball"] and tuple(b["ball"]),
                    Strip(*b["streifen"]) if b.get("streifen") else None)
        wanted = sorted(i for i in set(b["bilder"]) if i < len(times))
        img = frames(video, wanted, times, d["w"], d["h"]) if wanted else []
        for k, i in enumerate(b["bilder"]):
            if i in wanted and wanted.index(i) < len(img):
                im = img[wanted.index(i)]
                look.see(k, lambda x, y, s, im=im: net(im, x, y, s), finder and (lambda strip, im=im: finder(im, strip)))
        turn = look.turn()
        out.append(f"{b['t']} {b['seite']} {'-' if turn is None else round(turn, 6)}")
    return out, net.runs, finder.runs if finder else 0


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("events", help="Ausgabe von Messlauf")
    ap.add_argument("video")
    ap.add_argument("model")
    ap.add_argument("--finder", help="Personenfinder für die ganze Platzbreite")
    ap.add_argument("--out", required=True)
    ap.add_argument("--teile", type=int, default=4, help="so viele Prozesse")
    args = ap.parse_args()
    with open(args.events, encoding="utf-8") as fh:
        d = json.load(fh)
    times = frame_times(args.video)
    parts = [(d, d["blicke"][p :: args.teile], args.video, args.model, args.finder, times) for p in range(args.teile)]
    with ProcessPoolExecutor(args.teile) as pool:
        done = list(pool.map(look_at, parts))
    with open(args.out, "w", encoding="utf-8") as fh:
        fh.write("\n".join(line for lines, _, _ in done for line in lines) + "\n")
    print(f"{len(d['blicke'])} Schläge angesehen, {sum(n for _, n, _ in done)} Netzläufe, Personenfinder {sum(n for _, _, n in done)}")


if __name__ == "__main__":
    main()
