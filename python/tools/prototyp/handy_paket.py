#!/usr/bin/env python3
"""Baut die Datei für den KI-Geschwindigkeitstest in der Android-App.

    python handy_paket.py wasb.onnx wasb_int8.onnx video.mp4 ballistic-ki-test.zip

Inhalt: wasb_fp32.onnx (feste Größe, vereinfacht), wasb_int8.onnx und testbilder.bin mit 4 Fenstern zu je
3 Bildern (RGB, 512x288, je Farbwert 1 Byte), auf denen das Netz einen Ball findet.
Die Gewichte und Videobilder gehören nicht ins öffentliche Repo.
"""
from __future__ import annotations

import os
import sys
import tempfile
import zipfile

import numpy as np
import onnxruntime as ort
from detectors import MEAN, STD
from quantize_wasb import simplify, windows


def main() -> None:
    model, int8, video, out = sys.argv[1:5]
    with tempfile.TemporaryDirectory() as tmp:
        fp32 = os.path.join(tmp, "wasb_fp32.onnx")
        simplify(model, fp32)
        sess = ort.InferenceSession(fp32, providers=["CPUExecutionProvider"])
        found = [w for w in windows(video, 40, 1) if (sess.run(None, {"input": w})[0][0].max(axis=(1, 2)) > 0.5).all()][:4]
        if len(found) < 4:
            raise SystemExit("Zu wenige Bilder mit Ball im Video.")
        raw = b""
        for w in found:
            rgb = w[0].reshape(3, 3, *w.shape[2:]).transpose(0, 2, 3, 1) * STD + MEAN
            raw += np.clip(np.rint(rgb * 255), 0, 255).astype(np.uint8).tobytes()
        with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
            z.write(fp32, "wasb_fp32.onnx")
            z.write(int8, "wasb_int8.onnx")
            z.writestr("testbilder.bin", raw)
    print(f"{out}: {os.path.getsize(out) / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
