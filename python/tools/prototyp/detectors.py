"""Ballerkenner, die Bild für Bild gefüttert werden (ein Durchlauf durchs Video genügt).

WasbDetector   – neuronales Netz (WASB, 512x288), findet kleine und ferne Bälle.
MotionDetector – Bildmitte dreier Bilder + Ballfarbe in halber Auflösung: findet die großen, nahen Bälle,
                 die WASB verpasst (es wurde auf kleine TV-Bälle trainiert).
refine         – genaue Ballmitte in voller Auflösung, nur im kleinen Ausschnitt um einen Treffer.
"""
from __future__ import annotations

import cv2
import numpy as np

from ballistic.camera_motion import rotated

IW, IH = 512, 288
MEAN = np.array([0.485, 0.456, 0.406], np.float32)
STD = np.array([0.229, 0.224, 0.225], np.float32)


class WasbDetector:
    """step=3: jedes Bild einmal bewertet (Standard, 3x billiger), step=1: jedes Bild dreimal.
    stride: Abstand der drei Bilder eines Fensters (2 bei 60 fps, 4 bei 120 fps entspricht dem
    30-fps-Material, auf dem das Netz trainiert wurde). Rechenaufwand hängt nicht von stride ab."""

    def __init__(self, model: str, w: int, h: int, step: int = 3, stride: int = 1, threads: int = 4, thr: float = 0.5):
        import onnxruntime as ort

        so = ort.SessionOptions()
        so.intra_op_num_threads = threads
        self.sess = ort.InferenceSession(model, so, providers=["CPUExecutionProvider"])
        self.step, self.stride, self.thr = step, stride, thr
        self.sc = IW / max(w, h)
        self.M = np.float32([[self.sc, 0, IW / 2 - self.sc * w / 2], [0, self.sc, IH / 2 - self.sc * h / 2]])
        self.buf: dict[int, np.ndarray] = {}
        self.hits: dict[int, list] = {}
        self.windows = 0

    def _prep(self, bgr):
        img = cv2.warpAffine(bgr, self.M, (IW, IH), flags=cv2.INTER_LINEAR)[:, :, ::-1]
        return ((img.astype(np.float32) / 255.0 - MEAN) / STD).transpose(2, 0, 1)

    def _run(self, ids):
        x = np.concatenate([self.buf[i] for i in ids])[None]
        heat = self.sess.run(None, {"input": x})[0][0]
        self.windows += 1
        for i, hm in zip(ids, heat):
            if hm.max() <= self.thr:
                continue
            n, lab = cv2.connectedComponents((hm > self.thr).astype(np.uint8))
            for m in range(1, n):
                ys, xs = np.where(lab == m)
                ws = hm[ys, xs]
                u = ((xs * ws).sum() / ws.sum() - self.M[0, 2]) / self.sc
                v = ((ys * ws).sum() / ws.sum() - self.M[1, 2]) / self.sc
                self.hits.setdefault(i, []).append((float(u), float(v), float(ws.sum())))

    def feed(self, i: int, bgr) -> None:
        self.buf[i] = self._prep(bgr)
        if self.step == 1:
            if i - 2 * self.stride in self.buf:
                self._run([i - 2 * self.stride, i - self.stride, i])
            self.buf.pop(i - 2 * self.stride, None)
        elif len(self.buf) == 3 * self.stride:
            self._flush()

    def _flush(self):
        ids = sorted(self.buf)
        for o in range(self.stride):
            self._run([ids[o + k * self.stride] for k in range(3)])
        self.buf.clear()

    def close(self) -> None:
        if self.step != 1 and len(self.buf) >= 3:  # Rest am Videoende
            ids = sorted(self.buf)
            for k in range(0, len(ids) - 2, 3):
                self._run(ids[k : k + 3])
            if len(ids) % 3:
                self._run(ids[-3:])
        self.buf.clear()

    def candidates(self, i: int, merge_px: float = 6.0) -> list:
        """Treffer eines Bildes, Doppelte aus überlappenden Fenstern zusammengefasst (bester zuerst)."""
        out: list = []
        for u, v, s in sorted(self.hits.get(i, []), key=lambda q: -q[2]):
            for o in out:
                if np.hypot(u - o[0] / o[2], v - o[1] / o[2]) < merge_px:
                    o[0] += u * s
                    o[1] += v * s
                    o[2] += s
                    break
            else:
                out.append([u * s, v * s, s])
        return [(a / s, b / s, s) for a, b, s in out]


def _ball_colour(bgr):
    b, g, r = cv2.split(bgr)
    return cv2.bitwise_and(cv2.compare(g, 120, cv2.CMP_GT),
                           cv2.bitwise_and(cv2.compare(cv2.add(g, 25), b, cv2.CMP_GE), cv2.compare(cv2.add(g, 25), r, cv2.CMP_GE)))


NEAR_BOX = 200  # px; ab dieser Höhe ist es der Spieler vor der Kamera


def could_be_human(cam, box, tallest: float = 3.0) -> bool:
    """Kann der Kasten ein Mensch samt Schläger sein, der auf dem Boden steht? Seine Füße sagen, wie weit weg er ist und wie
    groß er dort höchstens wäre (tallest [m]: mit hochgestrecktem Schläger)."""
    x, y, w, h = box
    u, v = x + w / 2, y + h
    if v >= cam.height - 6:
        return w < 0.45 * cam.width  # Füße nicht im Bild
    ray = cam.R.T @ np.linalg.solve(cam.K, [u, v, 1.0])
    ray /= np.linalg.norm(ray)
    if ray[2] > -1e-3:
        return False  # Füße über dem Horizont
    foot = cam.center - ray * cam.center[2] / ray[2]
    most = v - cam.project([[foot[0], foot[1], tallest]])[0][1]
    return h <= most and w <= 0.9 * most


class MotionDetector:
    """Bewegte ballfarbene Flecken; Spieler (große Flecken gegen den Hintergrund) werden ausgespart.

    Was sich STILL_S lang nicht ändert, wird zum Hintergrund: Sackt das Handy nur 1-2 px nach, galten sonst alle harten
    Kanten (Fenster, Netz, Pfosten) dauerhaft als Spieler und verdeckten echte Bälle. Ausgenommen sind große Kästen, in
    denen sich noch etwas bewegt: Ein wartender Spieler hält Teile des Körpers still und zerfiele sonst in Stücke. Das gilt nur,
    wenn der Kasten ein Mensch sein kann (camera, siehe could_be_human). Ändert sich das Licht oder steht die Kamera anders, wird
    sonst eine riesige Fläche zum Kasten, der nie verschwindet, solange sich ein Spieler darin bewegt oder das Fenster flimmert.
    Auch ein falsch gelernter Hintergrund kann so groß sein wie ein Mensch, etwa wo eben noch jemand dicht vor der Kamera stand.
    Weicht eine Stelle WRONG_S lang ununterbrochen ab und ist gerade STILL_S still, gilt der Schutz deshalb nicht mehr.

    near: Flecken im Kasten eines nahen Spielers. Der Kasten reicht samt Schläger weit über ihn hinaus, der Ball fliegt
    oft mittendurch. Es sind viele falsche dabei, deshalb nur zum Verlängern einer Spur geeignet."""

    STILL_S, STILL_DIFF, ALIVE_PX, WRONG_S = 3.0, 12, 150, 10.0
    STEP_PX = 10  # so weit kommt ein Fuß des nahen Spielers je Bild; die Kästen sind bis zu 3 Bilder alt

    def __init__(self, background, overlay=None, player_every: int = 4, scale: float = 0.5, fps: float = 30.0, camera=None):
        self.camera = self.now = camera  # now: in ihrer gegenwärtigen Stellung
        self.sc, self.overlay, self.every = scale, overlay, player_every
        self.bg0 = self._small(background)
        self.bg = self.bg0.copy()
        self.still = np.zeros(self.bg.shape[:2], np.int32)  # so viele Prüfungen lang unverändert
        self.quiet = self.still.copy()  # dasselbe, aber ohne den Schutz großer Kästen
        self.wrong = self.still.copy()  # so viele Prüfungen lang ununterbrochen anders als der Hintergrund
        self.learn = max(2, round(self.STILL_S * fps / player_every))
        self.release = max(self.learn, round(self.WRONG_S * fps / player_every))
        self.last = None
        self.boxes_at = 0
        self.valid = None  # Bildteile, die das gedrehte Hintergrundbild abdeckt
        self.prev: list = []
        self.hits: dict[int, list] = {}
        self.near: dict[int, list] = {}
        self.players: dict[int, list] = {}
        self._boxes: list = []
        self.K = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (7, 7))

    def _small(self, f):
        s = cv2.resize(f, None, fx=self.sc, fy=self.sc, interpolation=cv2.INTER_AREA)
        if self.overlay:
            x0, y0, x1, y1 = (int(v * self.sc) for v in self.overlay)
            s[y0:y1, x0:x1] = 0
        return s

    def turn(self, w, focal: float) -> None:
        """Hintergrund an die gedrehte Kamera anpassen (w: Hintergrund -> jetziges Bild)."""
        if self.camera is not None:
            self.now = rotated(self.camera, w)
        R, _ = cv2.Rodrigues(np.asarray(w, float))
        h, b = self.bg0.shape[:2]
        K = np.array([[focal * self.sc, 0, b / 2], [0, focal * self.sc, h / 2], [0, 0, 1.0]])
        H = K @ R @ np.linalg.inv(K)
        self.bg = cv2.warpPerspective(self.bg0, H, (b, h), flags=cv2.INTER_LINEAR)
        self.valid = cv2.warpPerspective(np.full((h, b), 255, np.uint8), H, (b, h), flags=cv2.INTER_NEAREST)
        self.still[:] = self.quiet[:] = self.wrong[:] = 0

    def _learn(self, m, other) -> None:
        self.wrong = np.where(other > 0, self.wrong + 1, 0)
        if self.last is not None:
            moved = self._diff(m, self.last, self.STILL_DIFF) > 0
            self.still += 1
            self.still[moved] = 0
            self.quiet = np.where(moved, 0, self.quiet + 1)
            for x, y, w, h in self._boxes:
                if h >= NEAR_BOX and (self.now is None or could_be_human(self.now, (x, y, w, h))):
                    part = np.s_[int(y * self.sc) : int((y + h) * self.sc), int(x * self.sc) : int((x + w) * self.sc)]
                    if np.count_nonzero(moved[part]) > self.ALIVE_PX:
                        self.still[part] = 0
            old = (self.still >= self.learn) | (self.wrong >= self.release) & (self.quiet >= self.learn)
            self.bg[old] = m[old]
            if self.valid is not None:
                self.valid[old] = 255
        self.last = m

    @staticmethod
    def _diff(a, b, thr):
        d = cv2.absdiff(a, b)
        return cv2.compare(cv2.max(cv2.max(d[:, :, 0], d[:, :, 1]), d[:, :, 2]), thr, cv2.CMP_GT)

    def feed(self, i: int, bgr) -> None:
        cur = self._small(bgr)
        self.prev.append(cur)
        if len(self.prev) < 3:
            return
        a, m, c = self.prev
        self.prev.pop(0)
        t = i - 1
        if t % self.every == 0 or not self.players:
            other = self._diff(m, self.bg, 40)
            if self.valid is not None:
                other = cv2.bitwise_and(other, self.valid)
            fg = cv2.morphologyEx(other, cv2.MORPH_CLOSE, self.K)
            n, _, st, _ = cv2.connectedComponentsWithStats(fg)
            self._boxes = [[v / self.sc for v in st[k, :4]] for k in range(1, n) if st[k, 4] > 150 and st[k, 3] > 15]
            self._learn(m, other)
            self.boxes_at = t
        self.players[t] = self._boxes
        mask = cv2.bitwise_and(cv2.bitwise_and(self._diff(m, a, 22), self._diff(m, c, 22)), _ball_colour(m))
        n, _, st, cen = cv2.connectedComponentsWithStats(cv2.dilate(mask, np.ones((3, 3), np.uint8)))
        out, near = [], []
        pad = [6 + (self.STEP_PX * (t - self.boxes_at) if b[3] >= NEAR_BOX else 0) for b in self._boxes]
        for k in range(1, n):
            w, h, area = st[k, 2], st[k, 3], st[k, 4]
            if area < 12 or w > 22 or h > 22 or max(w, h) > 3 * min(w, h):
                continue
            u, v = (cen[k] + 0.5) / self.sc - 0.5
            inside = [bh for (x, y, bw, bh), p in zip(self._boxes, pad) if x - p <= u <= x + bw + p and y - p <= v <= y + bh + p]
            if not inside:
                out.append((float(u), float(v)))
            elif min(inside) >= NEAR_BOX:
                near.append((float(u), float(v)))
        self.hits[t] = out if len(out) <= 12 else []  # viele Flecken = Kamera wackelt oder Schnitt
        self.near[t] = near if len(out) <= 12 and len(near) <= 40 else []


def refine(bgr, u: float, v: float, r: int = 14):
    """Schwerpunkt des hellsten/gelbsten Flecks nahe (u, v) in voller Auflösung; unverändert, wenn unklar."""
    h, w = bgr.shape[:2]
    x0, y0 = int(round(u)) - r, int(round(v)) - r
    if x0 < 0 or y0 < 0 or x0 + 2 * r + 1 > w or y0 + 2 * r + 1 > h:
        return u, v
    p = bgr[y0 : y0 + 2 * r + 1, x0 : x0 + 2 * r + 1].astype(np.float32)
    s = p[:, :, 1] + 0.5 * p[:, :, 2] - 0.5 * p[:, :, 0]  # hell und gelbgrün
    ring = np.concatenate([s[0], s[-1], s[:, 0], s[:, -1]])
    yy, xx = np.mgrid[0 : 2 * r + 1, 0 : 2 * r + 1]
    near = (xx - (u - x0)) ** 2 + (yy - (v - y0)) ** 2 <= 49
    base, spread = float(np.median(ring)), float(ring.std())
    peak = float(s[near].max())
    if peak - base < max(25.0, 3 * spread):  # unruhiger Hintergrund (Linie, Netz, Bäume)
        return u, v
    m = (s > base + 0.5 * (peak - base)).astype(np.uint8)
    n, lab, st, _ = cv2.connectedComponentsWithStats(m)
    pk = np.argmax(np.where(near, s, -1e9))
    k = lab.ravel()[pk]
    if k == 0 or max(st[k, 2], st[k, 3]) > 1.6 * r:
        return u, v
    sel = lab == k
    ws = s[sel] - base
    return float(x0 + (xx[sel] * ws).sum() / ws.sum()), float(y0 + (yy[sel] * ws).sum() / ws.sum())
