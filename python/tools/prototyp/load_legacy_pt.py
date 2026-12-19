"""PyTorch-Checkpoint ohne torch lesen (Legacy-Format und neues ZIP-Format ab torch 1.6).
Eingeschränkter Unpickler: nur OrderedDict + Tensor-Rebuild erlaubt, kein beliebiger Code.
Liegt das state_dict in einem Dict (z. B. {'model_state_dict': ...}), wird es herausgezogen."""
import pickle, struct, collections, zipfile, numpy as np, sys

DT = {"FloatStorage": (np.float32, 4), "LongStorage": (np.int64, 8), "IntStorage": (np.int32, 4),
      "HalfStorage": (np.float16, 2), "DoubleStorage": (np.float64, 8), "ByteStorage": (np.uint8, 1)}

class StorageType:
    def __init__(self, name): self.name = name

class LazyTensor:
    def __init__(self, storage_key, offset, size, stride):
        self.key, self.offset, self.size, self.stride = storage_key, offset, tuple(size), tuple(stride)

def _rebuild_tensor_v2(storage, storage_offset, size, stride, requires_grad=False, hooks=None, *a):
    return LazyTensor(storage, storage_offset, size, stride)

class SafeUnpickler(pickle.Unpickler):
    def __init__(self, f):
        super().__init__(f); self.storages = {}
    def find_class(self, module, name):
        if module == "collections" and name == "OrderedDict": return collections.OrderedDict
        if module == "torch._utils" and name == "_rebuild_tensor_v2": return _rebuild_tensor_v2
        if module == "torch" and name in DT: return StorageType(name)
        raise pickle.UnpicklingError(f"nicht erlaubt: {module}.{name}")
    def persistent_load(self, pid):
        kind, stype, key, location, size = pid[:5]
        assert kind == "storage"
        self.storages[key] = (stype.name, size)
        return key

def _resolve(obj, data):
    def resolve(o):
        if isinstance(o, LazyTensor):
            arr = data[o.key]
            if not o.size: return arr[o.offset].copy()
            itemsize = arr.itemsize
            return np.lib.stride_tricks.as_strided(arr[o.offset:], o.size, [s * itemsize for s in o.stride]).copy()
        if isinstance(o, dict): return collections.OrderedDict((k, resolve(v)) for k, v in o.items())
        if isinstance(o, (list, tuple)): return type(o)(resolve(v) for v in o)
        return o
    return resolve(obj)

def _load_zip(path):
    z = zipfile.ZipFile(path)
    pkl = [n for n in z.namelist() if n.endswith("/data.pkl")][0]
    root = pkl[: -len("data.pkl")]
    up = SafeUnpickler(__import__("io").BytesIO(z.read(pkl))); obj = up.load()
    data = {k: np.frombuffer(z.read(f"{root}data/{k}"), dtype=DT[st][0]) for k, (st, _) in up.storages.items()}
    return _resolve(obj, data)

def state_dict(obj):
    """Gewichte aus einem Checkpoint-Dict holen (direkt oder unter model_state_dict/state_dict/model)."""
    for key in ("model_state_dict", "state_dict", "model"):
        if isinstance(obj, dict) and key in obj and isinstance(obj[key], dict): return obj[key]
    return obj

def load(path):
    if zipfile.is_zipfile(path): return _load_zip(path)
    with open(path, "rb") as f:
        magic = pickle.load(f); proto = pickle.load(f); sysinfo = pickle.load(f)
        assert proto == 1001, proto
        up = SafeUnpickler(f); obj = up.load()
        keys = pickle.load(f)
        data = {}
        for k in keys:
            n = struct.unpack("<q", f.read(8))[0]
            dt, sz = DT[up.storages[k][0]]
            data[k] = np.frombuffer(f.read(n * sz), dtype=dt)
    return _resolve(obj, data)

if __name__ == "__main__":
    sd = state_dict(load(sys.argv[1]))
    print(type(sd), len(sd))
    for k, v in list(sd.items())[:8]: print(k, getattr(v, "shape", v))
    print("...", list(sd.keys())[-3:])
    np.savez(sys.argv[2], **sd)
