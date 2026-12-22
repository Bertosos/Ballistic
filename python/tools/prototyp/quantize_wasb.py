#!/usr/bin/env python3
"""WASB auf INT8 verkleinern (6 -> 1,7 MB, für die Handy-NPU) und gegen das Original prüfen.

    python quantize_wasb.py wasb.onnx wasb_int8.onnx --calib a.mp4 b.mp4 --test c.mp4

Kalibriert wird mit wenigen Fenstern (braucht viel RAM: alle Zwischenergebnisse in 512x288).
Auf dem PC-Prozessor ist INT8 nicht schneller; der Gewinn entsteht auf der NPU.
"""
from __future__ import annotations

import argparse
import os
import tempfile

import cv2
import numpy as np
import onnxruntime as ort
from detectors import IH, IW, MEAN, STD
from onnxruntime.quantization import CalibrationDataReader, QuantFormat, QuantType, quantize_static
from onnxruntime.quantization.shape_inference import quant_pre_process


def windows(video: str, n: int, stride: int = 2) -> list[np.ndarray]:
    cap = cv2.VideoCapture(video)
    total, out = int(cap.get(cv2.CAP_PROP_FRAME_COUNT)), []
    for start in np.linspace(0.05 * total, 0.95 * total - 2 * stride, n).astype(int):
        cap.set(cv2.CAP_PROP_POS_FRAMES, int(start))
        f = [cap.read()[1] for _ in range(2 * stride + 1)][::stride]
        if any(x is None for x in f):
            continue
        out.append(np.concatenate([((cv2.resize(x, (IW, IH))[:, :, ::-1].astype(np.float32) / 255 - MEAN) / STD).transpose(2, 0, 1) for x in f])[None])
    return out


def simplify(model: str, out: str) -> None:
    """Feste Eingabegröße 1x9x288x512 (Pflicht für die NPU) und Normalisierung in die Faltungen einrechnen."""
    so = ort.SessionOptions()
    so.add_free_dimension_override_by_name("N", 1)
    so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    so.optimized_model_filepath = out
    ort.InferenceSession(model, so, providers=["CPUExecutionProvider"])


class Reader(CalibrationDataReader):
    def __init__(self, data):
        self.it = iter(data)

    def get_next(self):
        x = next(self.it, None)
        return None if x is None else {"input": x}


def peaks(heat):
    return [cv2.connectedComponentsWithStats((h > 0.5).astype(np.uint8))[3][1:] for h in heat]


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("model")
    ap.add_argument("out")
    ap.add_argument("--calib", nargs="+", required=True)
    ap.add_argument("--test", nargs="+", required=True)
    a = ap.parse_args()
    with tempfile.TemporaryDirectory() as tmp:
        pre = os.path.join(tmp, "pre.onnx")
        simplify(a.model, pre)
        quant_pre_process(pre, pre, skip_symbolic_shape=True)
        data = [w for v in a.calib for w in windows(v, 7)]
        quantize_static(pre, a.out, Reader(data), quant_format=QuantFormat.QDQ, per_channel=True,
                        activation_type=QuantType.QUInt8, weight_type=QuantType.QInt8)
    f, q = (ort.InferenceSession(m, providers=["CPUExecutionProvider"]) for m in (a.model, a.out))
    n_f = n_q = 0
    dist: list[float] = []
    for w in (w for v in a.test for w in windows(v, 40)):
        for p, r in zip(peaks(f.run(None, {"input": w})[0][0]), peaks(q.run(None, {"input": w})[0][0])):
            n_f, n_q = n_f + len(p), n_q + len(r)
            dist += [float(np.linalg.norm(r - u, axis=1).min()) for u in p if len(r)]
    same = [d for d in dist if d < 2]
    print(f"{os.path.getsize(a.out) / 1e6:.1f} MB | Treffer: Original {n_f}, INT8 {n_q}, gemeinsam {len(same)} | "
          f"Abweichung median {np.median(same) if same else float('nan'):.2f} px (im {IW}er Bild)")


if __name__ == "__main__":
    main()
