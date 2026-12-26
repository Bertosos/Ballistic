"""Prüft Netzdatei.kt mit echten Modelldateien: umgeschriebene Fassung in ONNX Runtime laden und mit dem Ausschnitt des ganzen Bildes vergleichen.
Vorher: java -cp "$(cat kernlauf/cp.txt)" Umschreiben <modell>.onnx <modell> 512x192 512x224 192x144 512x288, dann netzdatei_pruefen.py <ordner> <modell> ..."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
import numpy as np, onnx, onnxruntime as ort
so = ort.SessionOptions(); so.intra_op_num_threads = 4; so.log_severity_level = 3
lade = lambda f: ort.InferenceSession(f, so, providers=["CPUExecutionProvider"])
NAMEN = "halle_5min", "hartplatz", "sand_17min", "halle_21min"
def punkte(h, x0=0, y0=0):
    """hellster Punkt je Bild, wenn er über 50 % liegt"""
    return [None if (z := h[k]).max() < 128 else (int(z.argmax()) % z.shape[1] + x0, int(z.argmax()) // z.shape[1] + y0) for k in range(3)]
for f in sys.argv[2:]:
    p = os.path.join(sys.argv[1], f); ganz = lade(p + ".onnx"); g0 = onnx.load(p + ".onnx")
    x = np.concatenate([np.load(DATEN + f"/modelle/proben_{n}.npz")["x"][1::4][:7] for n in NAMEN]); ref = [ganz.run(None, {"input": w[None]})[0][0] for w in x]
    for g in ("512x288", "512x224", "512x192", "192x144"):
        b, h = map(int, g.split("x")); q = f"{p}_{g}.onnx"; m = onnx.load(q); onnx.checker.check_model(m); s = lade(q)
        gleich_gewichte = len(m.graph.node) == len(g0.graph.node) and all(a.SerializeToString() == c.SerializeToString() for a, c in zip(m.graph.initializer, g0.graph.initializer))
        da = im = 0; weit = []; zuviel = 0
        for w, r in zip(x, ref):
            alle = punkte(r); mitte = [t for t in alle if t]
            if not mitte: continue
            u, v = np.mean(mitte, axis=0); ab = lambda c, l, voll: 8 * round(min(max(c - l / 2, 0), voll - l) / 8)
            x0, y0 = ab(u, b, 512), ab(v, h, 288); y = s.run(None, {"input": w[None][:, :, y0:y0 + h, x0:x0 + b]})[0][0]
            for c, d in zip(alle, punkte(y, x0, y0)):
                if c and x0 + 8 <= c[0] < x0 + b - 8 and y0 + 8 <= c[1] < y0 + h - 8:
                    da += 1; im += d is not None and np.hypot(d[0] - c[0], d[1] - c[1]) < 2
                elif d: zuviel += 1
            weit.append(int(np.abs(y.astype(int) - r[:, y0:y0 + h, x0:x0 + b]).max()))
        print(f"{f} {g}: Ein {[d.dim_value for d in m.graph.input[0].type.tensor_type.shape.dim]} Aus {[d.dim_value for d in m.graph.output[0].type.tensor_type.shape.dim]}, Gewichte gleich: {gleich_gewichte}, gleicher Ball {im} von {da}, zusätzlich {zuviel}, größter Unterschied {max(weit)}/255 (Median {int(np.median(weit))})", flush=True)
