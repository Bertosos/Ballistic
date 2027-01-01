#!/usr/bin/env python3
"""Studie vom 01.01.2027: Findet ein kleiner Personenfinder (YOLOX-nano, Apache-2.0) den Spieler dort, wo heute niemand erkannt wird?

    python breite_suche.py <Name> <Wahrheit> <Video> [vorn|hinten]      # etwa: s24 sand_24min daten/s24/v.mp4 hinten

Erwartet im Datenordner (BALLISTIC_DATEN) `neu/<Name>.json` und `neu/<Name>.haltung` aus messlauf.sh und haltung.py (ohne --finder), dazu `modell/gelenke.tflite` und
`modell/yolox_nano.onnx` (github.com/Megvii-BaseDetection/YOLOX, Release 0.1.1rc0). Liest je markiertem Schlag dieselben drei Bilder wie die App,
sucht darin auf ganzer Platzbreite nach Menschen, folgt ihnen über die drei Bilder und misst die Schulterdrehung wie `strokes.Look`. Ergebnis:
docs/strang_2.md, „Breite Suche“; was davon in der App ist, steht in `strokes.py` (`Strip`, `follow`)."""
from __future__ import annotations

import json
import os
import subprocess
import sys
from concurrent.futures import ProcessPoolExecutor

import cv2
import numpy as np

HIER = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HIER, ".."))
from haltung import Net, before, frame_times  # noqa: E402

D = os.environ.get("BALLISTIC_DATEN", ".")
VOR, CROP, MIN_TURN, NAH = (12, 9, 6), 1.5, 0.15, 0.35
AB = 0.15  # so sicher muss sich der Personenfinder sein


class Yolox:
    def __init__(self, pfad: str):
        import onnxruntime as ort

        o = ort.SessionOptions()
        o.intra_op_num_threads = 1
        self.s = ort.InferenceSession(pfad, o, providers=["CPUExecutionProvider"])
        self.name, self.k = self.s.get_inputs()[0].name, self.s.get_inputs()[0].shape[2]
        gitter, schritt = [], []
        for q in (8, 16, 32):
            n = self.k // q
            yy, xx = np.mgrid[:n, :n]
            gitter.append(np.stack([xx, yy], -1).reshape(-1, 2))
            schritt.append(np.full((n * n, 1), q))
        self.gitter, self.schritt = np.concatenate(gitter), np.concatenate(schritt)

    def __call__(self, im, x0, y0, kante):
        """Menschen im Quadrat ab (x0, y0): (Sicherheit, Mitte x, Mitte y, Breite, Höhe) in Pixeln des Bilds."""
        f = self.k / kante
        q = cv2.warpAffine(im, np.float32([[f, 0, -x0 * f], [0, f, -y0 * f]]), (self.k, self.k), borderValue=(114,) * 3)
        p = self.s.run(None, {self.name: q.transpose(2, 0, 1)[None].astype(np.float32)})[0][0]
        c = p[:, 4] * p[:, 5]
        i = np.where(c > AB)[0]
        xy, bh = (p[i, :2] + self.gitter[i]) * self.schritt[i] / f, np.exp(p[i, 2:4]) * self.schritt[i] / f
        return [(float(c[a]), float(x0 + x), float(y0 + y), float(b), float(h)) for a, (x, y), (b, h) in zip(i, xy, bh)]


def leute(finder, im, o: dict) -> list:
    """Alle Menschen in der richtigen Größe auf ganzer Breite, in überlappenden Kacheln."""
    k, x1, x2, h = o["kachel"] * o["h"], o["x1"], o["x2"], o["h"]
    n, l, aus = max(1, int(np.ceil((x2 - x1 - k) / (0.75 * k))) + 1), [], []
    for a in np.linspace(x1, x2 - k, n) if n > 1 else [(x1 + x2 - k) / 2]:
        l += finder(im, a, o["my"] - o["y0"] - k / 2, k)
    for q in sorted(l, reverse=True):
        if all(max(abs(q[1] - p[1]) / max(q[3], p[3]), abs(q[2] - p[2]) / max(q[4], p[4])) > 0.5 for p in aus):
            aus.append(q)
    return [q for q in aus if 0.55 * h < q[4] < 1.5 * h and x1 - 0.2 * h <= q[1] <= x2 + 0.2 * h]


def kette(r: list, ball, h: float):
    """Dieselbe Person über die drei Bilder. Gibt es mehrere, zählt, wer sicher erkannt ist, sich bewegt und nah am Ball steht."""
    best = None
    for s in range(3):
        for q in r[s]:
            z = [None] * 3
            z[s] = q
            for a in (*range(s + 1, 3), *range(s - 1, -1, -1)):
                v = (z[a - 1] if a > s else z[a + 1]) or q
                n = min(r[a], key=lambda p: abs(p[1] - v[1]) + abs(p[2] - v[2]), default=None)
                if n and abs(n[1] - v[1]) < h and abs(n[2] - v[2]) < 0.6 * h:
                    z[a] = n
            da = [p for p in z if p]
            if len(da) < 2:
                continue
            weg = (max(p[1] for p in da) - min(p[1] for p in da)) / h
            wert = sum(p[0] for p in da) / 3 + min(weg, 0.6)
            if ball is not None:
                wert -= 0.25 * min(4, abs(np.mean([p[1] for p in da]) - ball) / h)
            if best is None or wert > best[0]:
                best = (wert, z)
    return best and best[1]


def eins(a):
    video, zeiten, bilder, ball, o = a
    i = sorted(bilder)
    wahl = "+".join(f"eq(n\\,{b - i[0]})" for b in i)
    raw = subprocess.run(["ffmpeg", "-v", "error", "-threads", "1", "-ss", f"{before(zeiten, i[0]):.6f}", "-i", video, "-frames:v", str(len(i)), "-vf",
                          f"select='{wahl}',crop={o['w']}:{o['hoch']}:0:{o['y0']}:exact=1", "-fps_mode", "passthrough", "-f", "rawvideo", "-pix_fmt", "bgr24", "-"], capture_output=True, check=True).stdout
    ims = np.frombuffer(raw, np.uint8).reshape(-1, o["hoch"], o["w"], 3)
    if len(ims) < 3:
        return None
    finder, netz, t = Yolox(f"{D}/modell/yolox_nano.onnx"), Net(f"{D}/modell/gelenke.tflite"), []
    z = kette([leute(finder, im, o) for im in ims], ball, o["h"])
    for im, q in zip(ims, z or []):
        if q is not None and (p := netz(im, q[1], q[2], CROP * q[4])) is not None:
            t.append(CROP * (p[12][2] - p[11][2]))
    return float(np.median(t)) * (1 if o["hinten"] else -1) if len(t) >= 2 else None


def main() -> None:
    name, wahr, video = sys.argv[1:4]
    seite = sys.argv[4] if len(sys.argv) > 4 else "hinten"
    with open(f"{D}/neu/{name}.json", encoding="utf-8") as fh:
        d = json.load(fh)
    with open(f"{HIER}/../pruefdaten/{wahr}_schlagart.json", encoding="utf-8") as fh:
        w = json.load(fh)
    gesehen = {}  # was die App heute misst
    with open(f"{D}/neu/{name}.haltung", encoding="utf-8") as fh:
        for t, s, x in map(str.split, fh):
            if s == seite:
                gesehen[round(float(t), 3)] = None if x == "-" else float(x)
    blicke = [b for b in d["blicke"] if b["seite"] == seite]
    k = [q for b in blicke for q in b["kaesten"] if q]
    hinten = seite == "hinten"
    h = float(np.median([b["ball"][2] for b in blicke if b["ball"]] if hinten else [q[3] for q in k]))
    my = float(np.median([q[1] + q[3] / 2 for q in k]))
    y0 = int(max(0, my - 2.2 * h))
    x1, x2 = np.percentile([q[0] + q[2] / 2 for q in k], [2, 98])
    rand = (2.5 if hinten else 0.8) * h
    o = {"h": h, "my": my, "y0": y0, "hoch": int(min(d["h"] - y0, 4.6 * h)) // 2 * 2, "w": d["w"], "x1": x1 - rand, "x2": x2 + rand, "kachel": 8 if hinten else 4, "hinten": hinten}
    zeiten, jobs, faelle = frame_times(video), [], []
    hits = [e for e in d["ereignisse"] if not e["aufsprung"] and e["seite"] == seite]
    nah = lambda l, t: min((e for e in l if abs(e["t"] - t) < NAH), key=lambda e: abs(e["t"] - t), default=None)  # noqa: E731
    for x in w["schlaege"]:
        t = x["frame"] / w["fps"]
        e = nah(hits, t)
        if x["seite"] != seite or x["art"] not in ("vorhand", "rueckhand", "keiner") or e is None:
            continue
        b = nah(blicke, t)
        bilder = [round(e["t"] * d["fps"]) - round(v / 30 * d["fps"]) for v in VOR]
        if bilder[0] < 0:
            continue
        ball = b["ball"][0] if b and b["ball"] and abs(b["ball"][0] - d["w"] / 2) < 0.25 * d["w"] else None
        faelle.append((x, t, e, b is not None and gesehen.get(round(b["t"], 3)) is not None))
        jobs.append((video, zeiten, bilder, ball, o))
    with ProcessPoolExecutor() as pool:
        neu = list(pool.map(eins, jobs))
    heute, allein, beide, niemand = [0] * 3, [0] * 3, [0] * 3, [0] * 3
    for (x, t, e, sah), n in zip(faelle, neu):
        links = bool(x.get("linkshaender"))
        alt = (e["artLinks" if links else "artRechts"] or "").lower() or None
        art = None if n is None or abs(n) < MIN_TURN else "vorhand" if (n > 0) != links else "rueckhand"
        zusammen = alt if sah else art or alt  # gefragt wird nur, wo die App heute niemanden erkennt
        if x["art"] == "keiner":
            niemand = [niemand[0] + 1, niemand[1] + (alt is not None), niemand[2] + (zusammen is not None)]
            continue
        for z, a in ((heute, alt), (allein, art), (beide, zusammen)):
            z[2 if a is None else 0 if a == x["art"] else 1] += 1
    zeige = lambda z: " / ".join(map(str, z))  # noqa: E731
    print(f"{name} {seite}, richtig / falsch / offen: heute {zeige(heute)}, mit breiter Suche {zeige(beide)} (sie allein {zeige(allein)})")
    print(f"  niemand schlägt: {niemand[0]}, davon heute benannt {niemand[1]}, mit breiter Suche {niemand[2]}")


if __name__ == "__main__":
    main()
