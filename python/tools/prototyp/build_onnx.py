"""TrackNet (yastrebksv BallTrackerNet) als ONNX-Graph aus numpy-Gewichten bauen."""
import numpy as np, onnx, sys
from onnx import helper, TensorProto, numpy_helper
W = dict(np.load(sys.argv[1]))
nodes, inits = [], []
def init(name, arr):
    inits.append(numpy_helper.from_array(np.ascontiguousarray(arr.astype(np.float32)), name)); return name
x = "input"
def block(i, x):
    p = f"conv{i}.block."
    w = init(p + "0.weight", W[p + "0.weight"]); b = init(p + "0.bias", W[p + "0.bias"])
    nodes.append(helper.make_node("Conv", [x, w, b], [f"c{i}"], pads=[1, 1, 1, 1], kernel_shape=[3, 3]))
    nodes.append(helper.make_node("Relu", [f"c{i}"], [f"r{i}"]))
    s = init(p + "2.weight", W[p + "2.weight"]); bb = init(p + "2.bias", W[p + "2.bias"])
    m = init(p + "2.running_mean", W[p + "2.running_mean"]); v = init(p + "2.running_var", W[p + "2.running_var"])
    nodes.append(helper.make_node("BatchNormalization", [f"r{i}", s, bb, m, v], [f"b{i}"], epsilon=1e-5))
    return f"b{i}"
def pool(k, x):
    nodes.append(helper.make_node("MaxPool", [x], [f"p{k}"], kernel_shape=[2, 2], strides=[2, 2])); return f"p{k}"
scales = init("up_scales", np.array([1, 1, 2, 2], np.float32))
def up(k, x):
    nodes.append(helper.make_node("Resize", [x, "", scales], [f"u{k}"], mode="nearest")); return f"u{k}"
x = block(1, x); x = block(2, x); x = pool(1, x)
x = block(3, x); x = block(4, x); x = pool(2, x)
x = block(5, x); x = block(6, x); x = block(7, x); x = pool(3, x)
x = block(8, x); x = block(9, x); x = block(10, x); x = up(1, x)
x = block(11, x); x = block(12, x); x = block(13, x); x = up(2, x)
x = block(14, x); x = block(15, x); x = up(3, x)
x = block(16, x); x = block(17, x); x = block(18, x)
nodes.append(helper.make_node("ArgMax", [x], ["heat"], axis=1, keepdims=0))
g = helper.make_graph(nodes, "tracknet",
    [helper.make_tensor_value_info("input", TensorProto.FLOAT, ["N", 9, 360, 640])],
    [helper.make_tensor_value_info("heat", TensorProto.INT64, ["N", 360, 640])], inits)
m = helper.make_model(g, opset_imports=[helper.make_opsetid("", 17)], ir_version=8)
onnx.checker.check_model(m)
onnx.save(m, sys.argv[2]); print("gespeichert", sys.argv[2])
