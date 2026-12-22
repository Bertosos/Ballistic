#!/usr/bin/env python3
"""Baut die Modelldatei für die Android-App.

    python handy_paket.py wasb.onnx wasb_u16.onnx wasb_u8.onnx video.mp4 ballistic-modell-2.zip

Inhalt: die beiden Fassungen aus quantize_wasb.py (--bits 16 und 8), dazu für den Geschwindigkeitstest
testbilder.bin (4 Fenster zu je 3 Bildern, RGB-Bytes 9x288x512, wie das Netz sie erwartet) und testbaelle.csv
(Fenster;Bild;x;y: wo das Originalnetz den Ball sieht).
Die Gewichte und Videobilder gehören nicht ins öffentliche Repo.
"""
from __future__ import annotations

import os
import sys
import zipfile

import numpy as np
import onnxruntime as ort
from detectors import IW
from quantize_wasb import normalize, windows


def peak(h: np.ndarray) -> tuple[int, int]:
    return int(h.argmax()) % IW, int(h.argmax()) // IW


def main() -> None:
    model, u16, u8, video, out = sys.argv[1:6]
    run = lambda m, x: ort.InferenceSession(m, providers=["CPUExecutionProvider"]).run(None, {"input": x})[0][0]
    found, heats = [], []
    for w in windows(video, 40, 1):
        h = run(model, normalize(w))
        if (h.max(axis=(1, 2)) > 0.5).all():
            found.append(w)
            heats.append(h)
        if len(found) == 4:
            break
    else:
        raise SystemExit("Zu wenige Bilder mit Ball im Video.")
    balls = [(f, k, *peak(h[k])) for f, h in enumerate(heats) for k in range(3)]
    for m in (u16, u8):
        q = [run(m, w) for w in found]
        same = sum(np.hypot(*np.subtract(peak(q[f][k]), (x, y))) < 2 and q[f][k].max() > 127 for f, k, x, y in balls)
        print(f"{os.path.basename(m)}: gleicher Ball {same} von {len(balls)}")
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        z.write(u16, "wasb_u16.onnx")
        z.write(u8, "wasb_u8.onnx")
        z.writestr("testbilder.bin", b"".join(w.tobytes() for w in found))
        z.writestr("testbaelle.csv", "".join("%d;%d;%d;%d\n" % b for b in balls))
    print(f"{out}: {os.path.getsize(out) / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
