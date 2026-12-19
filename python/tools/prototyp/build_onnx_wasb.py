"""WASB (HRNet, nttcom/WASB-SBDT, MIT) als ONNX-Graph aus numpy-Gewichten bauen – ohne torch.
Architektur wie src/models/hrnet.py mit configs/model/wasb.yaml:
3 Bilder rein (9 Kanäle, 512x288, ImageNet-normiert), 3 Heatmaps raus (Sigmoid, 512x288).
Aufruf: build_onnx_wasb.py wasb.npz wasb.onnx"""
import sys, numpy as np, onnx
from onnx import helper, TensorProto, numpy_helper

W = dict(np.load(sys.argv[1]))
used = set()
nodes, inits = [], []
_n = [0]


def name(p):
    _n[0] += 1
    return f"{p}_{_n[0]}"


def init(key):
    used.add(key)
    inits.append(numpy_helper.from_array(np.ascontiguousarray(W[key].astype(np.float32)), key))
    return key


def conv(x, p, stride=1, bias=False):
    w = W[p + ".weight"]
    k = w.shape[-1]
    ins = [x, init(p + ".weight")] + ([init(p + ".bias")] if bias else [])
    y = name("conv")
    nodes.append(helper.make_node("Conv", ins, [y], kernel_shape=[k, k], strides=[stride, stride],
                                  pads=[k // 2] * 4))
    return y


def bn(x, p):
    y = name("bn")
    nodes.append(helper.make_node("BatchNormalization",
                                  [x] + [init(f"{p}.{s}") for s in ("weight", "bias", "running_mean", "running_var")],
                                  [y], epsilon=1e-5))
    used.add(p + ".num_batches_tracked")
    return y


def relu(x):
    y = name("relu"); nodes.append(helper.make_node("Relu", [x], [y])); return y


def add(a, b):
    y = name("add"); nodes.append(helper.make_node("Add", [a, b], [y])); return y


def upsample(x, f):
    sc = name("scales")
    inits.append(numpy_helper.from_array(np.array([1, 1, f, f], np.float32), sc))
    y = name("up"); nodes.append(helper.make_node("Resize", [x, "", sc], [y], mode="nearest")); return y


def basic(x, p):
    o = relu(bn(conv(x, p + ".conv1"), p + ".bn1"))
    o = bn(conv(o, p + ".conv2"), p + ".bn2")
    r = bn(conv(x, p + ".downsample.0"), p + ".downsample.1") if p + ".downsample.0.weight" in W else x
    return relu(add(o, r))


def bottleneck(x, p):
    o = relu(bn(conv(x, p + ".conv1"), p + ".bn1"))
    o = relu(bn(conv(o, p + ".conv2"), p + ".bn2"))
    o = bn(conv(o, p + ".conv3"), p + ".bn3")
    r = bn(conv(x, p + ".downsample.0"), p + ".downsample.1") if p + ".downsample.0.weight" in W else x
    return relu(add(o, r))


def n_blocks(prefix):
    return len({k[len(prefix):].split(".")[0] for k in W if k.startswith(prefix)})


def hr_module(xs, p):
    nb = len(xs)
    xs = list(xs)
    for i in range(nb):
        for b in range(n_blocks(f"{p}.branches.{i}.")):
            xs[i] = basic(xs[i], f"{p}.branches.{i}.{b}")
    if nb == 1:
        return xs
    out = []
    for i in range(nb):
        y = None
        for j in range(nb):
            if j == i:
                t = xs[j]
            elif j > i:  # 1x1-Conv + BN + Hochskalieren
                q = f"{p}.fuse_layers.{i}.{j}"
                t = upsample(bn(conv(xs[j], q + ".0"), q + ".1"), 2 ** (j - i))
            else:  # (i-j) x stride-2-Conv
                t = xs[j]
                for k in range(i - j):
                    q = f"{p}.fuse_layers.{i}.{j}.{k}"
                    t = bn(conv(t, q + ".0", stride=2), q + ".1")
                    if k < i - j - 1:
                        t = relu(t)
            y = t if y is None else add(y, t)
        out.append(relu(y))
    return out


def transition(xs_prev, p, n_cur):
    out = []
    for i in range(n_cur):
        if i < len(xs_prev):
            out.append(relu(bn(conv(xs_prev[i], f"{p}.{i}.0"), f"{p}.{i}.1")) if f"{p}.{i}.0.weight" in W else xs_prev[i])
        else:
            t = xs_prev[-1]
            for j in range(i + 1 - len(xs_prev)):
                t = relu(bn(conv(t, f"{p}.{i}.{j}.0", stride=2), f"{p}.{i}.{j}.1"))
            out.append(t)
    return out


x = relu(bn(conv("input", "conv1"), "bn1"))
x = relu(bn(conv(x, "conv2"), "bn2"))
for b in range(n_blocks("layer1.")):
    x = bottleneck(x, f"layer1.{b}")
ys = [x]
for stage, trans in ((2, "transition1"), (3, "transition2"), (4, "transition3")):
    # wie im Original: neue Zweige entstehen aus dem letzten (gröbsten) Zweig
    xs = transition(ys, trans, stage)
    for m in range(n_blocks(f"stage{stage}.")):
        xs = hr_module(xs, f"stage{stage}.{m}")
    ys = xs
logits = conv(ys[0], "final_layers.0", bias=True)
nodes.append(helper.make_node("Sigmoid", [logits], ["heat"]))

missing = [k for k in W if k not in used]
assert not missing, f"nicht verwendete Gewichte: {missing[:10]}"
g = helper.make_graph(nodes, "wasb_hrnet",
                      [helper.make_tensor_value_info("input", TensorProto.FLOAT, ["N", 9, 288, 512])],
                      [helper.make_tensor_value_info("heat", TensorProto.FLOAT, ["N", 3, 288, 512])], inits)
m = helper.make_model(g, opset_imports=[helper.make_opsetid("", 17)], ir_version=8)
onnx.checker.check_model(m)
onnx.save(m, sys.argv[2])
print("gespeichert", sys.argv[2], f"({len(used)} Gewichte, {len(nodes)} Knoten)")
