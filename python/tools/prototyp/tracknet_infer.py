"""TrackNet per onnxruntime über ein Video laufen lassen → ball_tn.npy (N x 4: x, y, fläche, max).

Aufruf: tracknet_infer.py model.onnx video.mp4 out.npy [start] [stop] [--cpu]
Nimmt automatisch die schnellste verfügbare Ausführung: CUDA > DirectML (Windows, jede DX12-GPU) > CPU.
--cpu erzwingt die CPU."""
import os, sys, time, queue, threading, numpy as np, cv2, onnxruntime as ort


def make_session(model, force_cpu=False):
    """InferenceSession mit GPU, falls vorhanden. Gibt (session, provider) zurück."""
    avail = ort.get_available_providers()
    so = ort.SessionOptions()
    if not force_cpu and "CUDAExecutionProvider" in avail:
        prov = "CUDAExecutionProvider"
    elif not force_cpu and "DmlExecutionProvider" in avail:
        prov = "DmlExecutionProvider"
        so.enable_mem_pattern = False          # von DirectML verlangt
        so.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
    else:
        prov = "CPUExecutionProvider"           # Threads: onnxruntime nimmt die physischen Kerne
    sess = ort.InferenceSession(model, so, providers=list(dict.fromkeys([prov, "CPUExecutionProvider"])))
    return sess, sess.get_providers()[0]


def main(argv):
    flags = {a for a in argv if a.startswith("--")}
    args = [a for a in argv if not a.startswith("--")]
    model, video, out = args[:3]
    start = int(args[3]) if len(args) > 3 else 0
    stop = int(args[4]) if len(args) > 4 else 10**9
    sess, prov = make_session(model, "--cpu" in flags)
    print("Ausführung:", prov, flush=True)
    cap = cv2.VideoCapture(video)
    W, H = int(cap.get(3)), int(cap.get(4)); n = int(cap.get(7))
    cap.set(cv2.CAP_PROP_POS_FRAMES, max(0, start - 2))
    res = np.full((n, 4), np.nan)
    if start > 0 and os.path.exists(out): res = np.load(out)
    t0 = time.time(); B = 4; batch = []; idxs = []
    q = queue.Queue(maxsize=32)
    last = [max(0, start - 2)]

    def reader():  # Dekodieren parallel zur GPU (sess.run gibt das GIL frei)
        buf = []; i = last[0]
        try:
            while i < min(n, stop):
                ok, f = cap.read()
                if not ok: break
                buf.append(cv2.resize(f, (640, 360)).astype(np.float32) / 255.0)
                if len(buf) > 3: buf.pop(0)
                if len(buf) == 3:
                    q.put((i, np.concatenate([buf[2], buf[1], buf[0]], axis=2).transpose(2, 0, 1)))
                i += 1
        finally:
            last[0] = i; q.put(None)

    def flush():
        if not batch: return
        heat = sess.run(None, {"input": np.stack(batch)})[0]
        for k, hm in zip(idxs, heat):
            m = (hm > 127).astype(np.uint8)
            nl, lab, st, cen = cv2.connectedComponentsWithStats(m)
            if nl > 1:
                j = 1 + int(np.argmax(st[1:, 4]))
                res[k] = (cen[j][0] * W / 640, cen[j][1] * H / 360, st[j, 4], hm[lab == j].max())
        batch.clear(); idxs.clear()

    th = threading.Thread(target=reader, daemon=True); th.start()
    while (item := q.get()) is not None:
        i, x = item
        batch.append(x); idxs.append(i)
        if len(batch) == B: flush()
        if (i + 1) % 200 == 0:
            print(i + 1, f"{time.time() - t0:.0f}s", flush=True); np.save(out, res)
    th.join(); flush()
    np.save(out, res)
    print("fertig", last[0], f"{time.time() - t0:.0f}s", int((~np.isnan(res[:, 0])).sum()), "Frames mit Ball")


if __name__ == "__main__":
    main(sys.argv[1:])
