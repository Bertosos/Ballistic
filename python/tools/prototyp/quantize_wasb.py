#!/usr/bin/env python3
"""WASB für den KI-Chip des Handys umbauen und gegen das Original prüfen.

    python quantize_wasb.py wasb.onnx wasb_npu.onnx --calib a.mp4 b.mp4 --test c.mp4 [--bits 16]

Unterschiede zum Original (gleiches Ergebnis bis auf die Rundung):
- Hochskalieren als "asymmetric/floor": nur so nimmt es Qualcomms Chip an, sonst springt jeder dieser
  Schritte auf den Prozessor zurück. Bei ganzzahligen Faktoren kommt exakt dasselbe heraus.
- Eingabe sind die Farbbytes der Bilder (0..255), Ausgabe Wahrscheinlichkeiten 0..255. Die Normierung
  steckt in der ersten Faltung.
- Gewichte 8 Bit, Zwischenergebnisse 8 oder 16 Bit.
"""
from __future__ import annotations

import argparse
import os
import tempfile

import cv2
import numpy as np
import onnx
import onnxruntime as ort
from detectors import IH, IW, MEAN, STD
from onnx import TensorProto, helper, numpy_helper
from onnxruntime.quantization import CalibrationDataReader, QuantType, quantize
from onnxruntime.quantization.execution_providers.qnn import get_qnn_qdq_config, qnn_preprocess_model


def windows(video: str, n: int, stride: int = 2) -> list[np.ndarray]:
    """n Fenster aus je 3 Bildern, RGB-Bytes (1, 9, 288, 512)."""
    cap = cv2.VideoCapture(video)
    total, out = int(cap.get(cv2.CAP_PROP_FRAME_COUNT)), []
    for start in np.linspace(0.05 * total, 0.95 * total - 2 * stride, n).astype(int):
        cap.set(cv2.CAP_PROP_POS_FRAMES, int(start))
        f = [cap.read()[1] for _ in range(2 * stride + 1)][::stride]
        if any(x is None for x in f):
            continue
        out.append(np.concatenate([cv2.resize(x, (IW, IH))[:, :, ::-1].transpose(2, 0, 1) for x in f])[None])
    return out


def normalize(w: np.ndarray) -> np.ndarray:
    """Eingabe des Originals aus Farbbytes."""
    m, s = (np.tile(a, 3).reshape(1, 9, 1, 1).astype(np.float32) for a in (MEAN, STD))
    return (w.astype(np.float32) / 255 - m) / s


def simplify(model: str, out: str) -> None:
    """Feste Eingabegröße 1x9x288x512 (Pflicht für den Chip) und Normalisierung in die Faltungen einrechnen."""
    so = ort.SessionOptions()
    so.add_free_dimension_override_by_name("N", 1)
    so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    so.optimized_model_filepath = out
    ort.InferenceSession(model, so, providers=["CPUExecutionProvider"])


def rebuild(src: str, dst: str) -> None:
    """Hochskalieren in der Form, die der Chip kann; Eingabe 0..1 statt normiert."""
    m = onnx.load(src)
    g = m.graph
    for n in g.node:
        if n.op_type == "Resize":
            keep = [a for a in n.attribute if a.name == "mode"]
            del n.attribute[:]
            n.attribute.extend(keep + [helper.make_attribute("nearest_mode", "floor"),
                                       helper.make_attribute("coordinate_transformation_mode", "asymmetric")])
    first = next(n for n in g.node if n.input and n.input[0] == "input")
    ini = {i.name: i for i in g.initializer}
    w, b = (numpy_helper.to_array(ini[x]).astype(np.float64) for x in first.input[1:3])
    s, mean = np.tile(STD, 3).reshape(1, 9, 1, 1), np.tile(MEAN, 3).reshape(1, 9, 1, 1)
    ini[first.input[2]].CopyFrom(numpy_helper.from_array((b - (w * mean / s).sum(axis=(1, 2, 3))).astype(np.float32), first.input[2]))
    ini[first.input[1]].CopyFrom(numpy_helper.from_array((w / s).astype(np.float32), first.input[1]))
    keep = [o for o in m.opset_import if o.domain == ""]
    del m.opset_import[:]
    m.opset_import.extend(keep)
    onnx.checker.check_model(m)
    onnx.save(m, dst)


class Reader(CalibrationDataReader):
    def __init__(self, data):
        self.data = data
        self.rewind()

    def rewind(self):
        self.it = iter(self.data)

    def get_next(self):
        x = next(self.it, None)
        return None if x is None else {"input": x.astype(np.float32) / 255}


def byte_io(src: str, dst: str) -> None:
    """Ein- und Ausgabe als Bytes: die äußersten Umrechnungen weglassen."""
    m = onnx.load(src)
    g = m.graph
    q = next(n for n in g.node if n.op_type == "QuantizeLinear" and n.input[0] == "input")
    dq = next(n for n in g.node if n.op_type == "DequantizeLinear" and n.output[0] == "heat")
    ini = {i.name: numpy_helper.to_array(i) for i in g.initializer}
    for n, name in ((q, "Eingabe"), (dq, "Ausgabe")):
        scale, zero = float(ini[n.input[1]]), ini[n.input[2]]
        assert zero.dtype == np.uint8 and zero == 0 and abs(scale * 255 - 1) < 0.005, f"{name}: {scale} {zero} {zero.dtype}"
    for n in g.node:
        for k, x in enumerate(n.input):
            if x == q.output[0]:
                n.input[k] = "input"
        for k, x in enumerate(n.output):
            if x == dq.input[0]:
                n.output[k] = "heat"
        for k, x in enumerate(n.input):
            if x == dq.input[0] and n is not dq:
                n.input[k] = "heat"
    g.node.remove(q)
    g.node.remove(dq)
    g.input[0].CopyFrom(helper.make_tensor_value_info("input", TensorProto.UINT8, [1, 9, IH, IW]))
    g.output[0].CopyFrom(helper.make_tensor_value_info("heat", TensorProto.UINT8, [1, 3, IH, IW]))
    onnx.checker.check_model(m)
    onnx.save(m, dst)


def build(model: str, out: str, data: list[np.ndarray], bits: int) -> None:
    with tempfile.TemporaryDirectory() as tmp:
        a, b, c, d = (os.path.join(tmp, f"{x}.onnx") for x in "abcd")
        simplify(model, a)
        rebuild(a, b)
        if qnn_preprocess_model(b, c):
            b = c
        u8 = dict(rmin=np.array(0.0, np.float32), rmax=np.array(1.0, np.float32))
        over = {"input": [dict(quant_type=QuantType.QUInt8, **u8)], "heat": [dict(quant_type=QuantType.QUInt8, **u8)]}
        if bits == 16:
            over["input"][0]["convert"] = dict(quant_type=QuantType.QUInt16, **u8)
            last = next(n.input[0] for n in onnx.load(b).graph.node if n.op_type == "Sigmoid")
            over[last] = [dict(quant_type=QuantType.QUInt16, convert=dict(quant_type=QuantType.QUInt8))]
        cfg = get_qnn_qdq_config(b, Reader(data), activation_type=QuantType.QUInt16 if bits == 16 else QuantType.QUInt8,
                                 weight_type=QuantType.QInt8, per_channel=True, init_overrides=over)
        quantize(b, d, cfg)
        byte_io(d, out)


def peaks(heat):
    return [cv2.connectedComponentsWithStats((h > 0.5).astype(np.uint8))[3][1:] for h in heat]


def compare(model: str, small: str, test: list[np.ndarray], threads: int = 4) -> str:
    so = ort.SessionOptions()
    so.intra_op_num_threads = threads
    f, q = (ort.InferenceSession(m, so, providers=["CPUExecutionProvider"]) for m in (model, small))
    n_f = n_q = same = 0
    dist: list[float] = []
    for w in test:
        for p, r in zip(peaks(f.run(None, {"input": normalize(w)})[0][0]), peaks(q.run(None, {"input": w})[0][0] / 255.0)):
            n_f, n_q = n_f + len(p), n_q + len(r)
            d = [float(np.linalg.norm(r - u, axis=1).min()) for u in p if len(r)]
            same += sum(x < 2 for x in d)
            dist += [x for x in d if x < 2]
    return (f"{os.path.getsize(small) / 1e6:.1f} MB | Treffer: Original {n_f}, verkleinert {n_q}, gemeinsam {same} "
            f"({same / max(1, n_f):.0%}) | Abweichung median {np.median(dist) if dist else float('nan'):.2f} px (im {IW}er Bild)")


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("model")
    ap.add_argument("out")
    ap.add_argument("--calib", nargs="+", required=True)
    ap.add_argument("--test", nargs="+", required=True)
    ap.add_argument("--bits", type=int, choices=(8, 16), default=16)
    ap.add_argument("--n", type=int, default=7, help="Fenster je Kalibriervideo")
    a = ap.parse_args()
    build(a.model, a.out, [w for v in a.calib for w in windows(v, a.n)], a.bits)
    for v in a.test:
        print(os.path.basename(v), compare(a.model, a.out, windows(v, 40, 1)))


if __name__ == "__main__":
    main()
