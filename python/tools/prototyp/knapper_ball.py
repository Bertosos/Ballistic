#!/usr/bin/env python3
"""Knapper Ball als kurze Animation (Machbarkeitsprobe): echtes Bild -> gleicher Blick auf einen gezeichneten Platz ->
Kamerafahrt zur Linie -> Aufsprung mit Abdruck und Urteil.

    python tools/prototyp/knapper_ball.py "Messdaten match.zip" match.mp4 --t 18.9 --out knapp.mp4

Gemessen sind Kamera, Ballbahn vor und nach dem Aufsprung, Ort und Unsicherheit. **Nicht gemessen** ist die Form des Abdrucks
(`mark_size`): Sie folgt nur einer Faustformel aus dem Tempo. Eine Physik-Engine braucht es nicht, die Bahn ist ja bekannt.
Gezeichnet wird je Bildpunkt (Sehstrahl trifft Platzebene), das passt so in einen OpenGL-Shader. Braucht OpenCV, Pillow und ffmpeg.
"""
from __future__ import annotations

import argparse
import math
import os
import subprocess
import sys
from dataclasses import replace
from multiprocessing import Pool

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont

_h = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [_h, os.path.join(_h, "..", "..")]

import messdaten  # noqa: E402
from ballistic.camera_motion import rotate_points  # noqa: E402
from ballistic.court import BALL_RADIUS, DOUBLES_HALF_WIDTH, HALF_LENGTH, SERVICE_LINE_Y, SINGLES_HALF_WIDTH  # noqa: E402
from ballistic.trajectory import fit_anchored  # noqa: E402

W, H, FPS = 1280, 720, 30
LEAD = 0.22  # s vor dem Aufsprung: Hier wechselt das echte Bild zum gezeichneten
REAL, FADE, RIDE, CLOSE, HOLD = 1.5, 0.55, 2.3, 1.1, 2.0  # s je Abschnitt
MARK_WIDTH = 0.045  # m, geschätzt
WHITE, SKY, YELLOW = np.array([238, 240, 242.0]), np.array([60, 74, 52.0]), np.array([60, 235, 205.0])  # BGR


def mark_size(speed_ms: float) -> tuple[float, float]:
    """Länge und Breite des Abdrucks in m. Faustformel, nicht gemessen: Der Ball rutscht rund 4 ms über den Boden."""
    return MARK_WIDTH + 0.6 * 0.004 * speed_ms, MARK_WIDTH


def gap(distance_m: float, x_line: bool, direction: float, size: tuple[float, float]) -> float:
    """Sichtbare Lücke zwischen Abdruckrand und Linie bei einem Ball im Aus (<= 0: berührt). x_line: Seitenlinie.
    Die App misst bis zur Ballmitte, zu sehen ist aber der Rand."""
    a, b = size[0] / 2, size[1] / 2
    along, across = (math.cos(direction), math.sin(direction)) if x_line else (math.sin(direction), math.cos(direction))
    return -distance_m - math.hypot(a * along, b * across)


def smooth(x: float) -> float:
    x = min(1.0, max(0.0, x))
    return x * x * x * (x * (6 * x - 15) + 10)


def noise(seed: int, n: int = 512) -> np.ndarray:
    """Kachelbares weiches Rauschen für die Bodentextur."""
    r = np.tile(np.random.default_rng(seed).normal(size=(n, n)).astype(np.float32), (3, 3))
    r = cv2.GaussianBlur(r, (0, 0), 1.6)[n : 2 * n, n : 2 * n]
    return np.pad(r / r.std(), ((0, 1), (0, 1)), "wrap")


def window(m, t: float, before: float = 8.0, after: float = 4.0):
    """Nur die Bilder rund um den Ball: rechnet Sekunden statt Minuten."""
    a, b = max(0, int((t - before) * m.fps)), min(len(m.net), int((t + after) * m.fps))
    inside = lambda c: [x - a for x in c if a < x < b]  # noqa: E731
    return a / m.fps, replace(m, net=m.net[a:b], motion=m.motion[a:b], near=m.near[a:b], players=m.players[a:b],
                              turn=None if m.turn is None else m.turn[a:b], cuts=inside(m.cuts), suspected=inside(m.suspected),
                              mismatch=[(max(0, p - a), q - a) for p, q in m.mismatch if q >= a and p < b], sound=None)


class Scene:
    def __init__(self, m, video: str, t: float):
        self.t0, w = window(m, t)
        _, uv, res = messdaten.analyze(w)
        bounces = [e for e in res.bounces if e.call is not None]
        if not bounces:
            raise SystemExit("kein Aufsprung in der Nähe")
        e = min(bounces, key=lambda e: abs(e.t + self.t0 - t))
        self.w, self.cam, self.tb, self.call, self.area = w, w.camera, e.t, e.call, e.area
        self.x, self.y = float(e.pos[0]), float(e.pos[1])
        times, seen = np.arange(len(uv)) / w.fps, ~np.isnan(uv[:, 0])
        edge = [0.0, len(uv) / w.fps] + [h.t for h in res.hits]
        lo, hi = max(s for s in edge if s < self.tb), min(s for s in edge if s > self.tb)

        def flight(a, b):
            k = seen & (times > a) & (times < b)
            return fit_anchored(self.cam, times[k], uv[k], self.tb, [self.x, self.y, BALL_RADIUS]) if k.sum() >= 5 else None

        self.before, self.after = flight(max(lo + 0.03, self.tb - 0.45), self.tb - 0.004), flight(self.tb + 0.004, min(hi - 0.03, self.tb + 0.35))
        if self.before is None:
            raise SystemExit("zu wenige Ballbilder vor dem Aufsprung")
        v = self.before.state_at(self.tb)[1][0]
        self.direction, self.mark = math.atan2(v[1], v[0]), mark_size(math.hypot(v[0], v[1]))
        # Blick der echten Kamera im Ausgabeformat
        self.scale = W / self.cam.width
        self.f = self.cam.focal_px * self.scale
        self.C0, self.R0, self.M = np.asarray(self.cam.center, float), np.asarray(self.cam.R, float), np.array([self.x, self.y, 0.0])
        off = np.linalg.norm(self.C0 - self.M)
        self.far, self.from_dir = off, (self.C0 - self.M) / off
        to = np.array([-0.10 * np.sign(self.x), -0.42, 0.90])
        self.to_dir = to / np.linalg.norm(to)
        self.frames = self._real_frames(video)
        self.last = max(self.frames)
        self.tex = [noise(k) for k in (1, 2, 3)]
        self._colours()

    # ------------------------------------------------------------ echtes Bild
    def _real_frames(self, video: str) -> dict[int, np.ndarray]:
        a, b = max(0, round((self.tb - 1.0) * self.w.fps)), round((self.tb - LEAD + 0.03) * self.w.fps)
        cap = cv2.VideoCapture(video)
        cap.set(cv2.CAP_PROP_POS_FRAMES, a + round(self.t0 * self.w.fps))
        out = {}
        for i in range(a, b + 1):
            ok, f = cap.read()
            if ok:
                out[i] = cv2.remap(f, *self._undistort_map(i), cv2.INTER_LINEAR).astype(np.float32)
        if not out:
            raise SystemExit("Video passt nicht zu den Messdaten")
        return out

    def _undistort_map(self, i: int):
        """Ausgabebild in der kalibrierten Stellung ohne Verzeichnung -> Pixel im Video (grobes Gitter, dazwischen linear)."""
        gx, gy = np.meshgrid(np.arange(0, W + 1, 16), np.arange(0, H + 1, 16))
        p = np.stack([gx, gy], -1).reshape(-1, 2) / self.scale
        if self.w.turn is not None:
            p = rotate_points(p, self.w.turn[i], self.cam.focal_px, self.cam.width, self.cam.height)
        g = self.w.lens.distort(p).reshape(*gx.shape, 2).astype(np.float32)
        a, b = np.meshgrid(np.arange(W, dtype=np.float32) / 16, np.arange(H, dtype=np.float32) / 16)
        return cv2.remap(g[..., 0], a, b, cv2.INTER_LINEAR), cv2.remap(g[..., 1], a, b, cv2.INTER_LINEAR)

    def _colours(self):
        rng, first = np.random.default_rng(1), self.frames[min(self.frames)]

        def median(x0, x1, y0, y1):
            q = self.project(np.c_[rng.uniform(x0, x1, 400), rng.uniform(y0, y1, 400), np.zeros(400)], self.R0, self.C0)
            v = [first[int(b), int(a)] for a, b, z in q if z > 0 and 0 <= a < W and 0 <= b < H]
            return np.median(np.array(v), 0) if v else None

        self.inside = median(-3.8, 3.8, -11, -1)
        out = median(5.7, 6.6, -9, -2)
        self.outside = self.inside * 0.93 if out is None else (self.inside + out) / 2 * 0.93

    # ------------------------------------------------------------ gezeichnete Szene
    def ball_at(self, t: float) -> np.ndarray:
        flight = self.before if t <= self.tb or self.after is None else self.after
        return flight.state_at(t)[0][0]

    def project(self, P, R, C) -> np.ndarray:
        q = (np.atleast_2d(P) - C) @ R.T
        return np.c_[q[:, :2] / q[:, 2:] * self.f + [W / 2, H / 2], q[:, 2]]

    def ground(self, R, C, mark: float, shadow, ring: float) -> np.ndarray:
        uu, vv = np.meshgrid(np.arange(W) + 0.5, np.arange(H) + 0.5)
        d = np.stack([(uu - W / 2) / self.f, (vv - H / 2) / self.f, np.ones_like(uu)], -1) @ R
        s = np.where(d[..., 2] < -1e-4, -C[2] / np.minimum(d[..., 2], -1e-4), 1e4)
        X, Y = C[0] + s * d[..., 0], C[1] + s * d[..., 1]
        fx, fy = (np.abs(np.gradient(Q, axis=0)) + np.abs(np.gradient(Q, axis=1)) for Q in (X, Y))  # Bodenmaß eines Bildpunkts
        px = np.sqrt(fx * fy)
        cover = lambda dist, foot: np.clip(0.5 - dist / np.maximum(foot, 1e-4), 0, 1)  # noqa: E731

        def texture(k, metres):
            n = 512
            u, v = ((Q / metres * n % n).astype(np.float32) for Q in (X, Y))
            return cv2.remap(self.tex[k], u, v, cv2.INTER_LINEAR) * np.clip(1.2 - px / (metres / n * 3), 0, 1)

        g = cover(np.maximum(np.abs(X) - DOUBLES_HALF_WIDTH, np.abs(Y) - HALF_LENGTH), np.maximum(fx, fy))[..., None]
        grain = (texture(0, 6.0) * 5 + texture(1, 0.9) * 6 + texture(2, 0.16) * 6)[..., None]
        B = self.inside * g + self.outside * (1 - g) + grain

        L = np.zeros((H, W))

        def line(x0, x1, y0, y1):
            np.maximum(L, cover(np.maximum(x0 - X, X - x1), fx) * cover(np.maximum(y0 - Y, Y - y1), fy), out=L)

        for k in (-1, 1):
            for x in (SINGLES_HALF_WIDTH, DOUBLES_HALF_WIDTH):
                line(*sorted((k * x, k * (x - 0.05))), -HALF_LENGTH, HALF_LENGTH)
            line(-DOUBLES_HALF_WIDTH, DOUBLES_HALF_WIDTH, *sorted((k * HALF_LENGTH, k * (HALF_LENGTH - 0.10))))
            line(-SINGLES_HALF_WIDTH, SINGLES_HALF_WIDTH, *sorted((k * SERVICE_LINE_Y, k * (SERVICE_LINE_Y - 0.05))))
        line(-0.025, 0.025, -SERVICE_LINE_Y, SERVICE_LINE_Y)
        line(-0.025, 0.025, -HALF_LENGTH, -HALF_LENGTH + 0.2)
        k = (L * 0.94)[..., None]
        B = B * (1 - k) + (WHITE + grain * 0.5) * k

        a, b = X - self.x, Y - self.y
        if shadow is not None:  # weich, senkrecht unter dem Ball
            r = BALL_RADIUS * (1 + shadow[2] * 1.5)
            B = B * (1 - 0.55 / (1 + shadow[2] * 1.2) * np.exp(-1.1 * ((X - shadow[0]) ** 2 + (Y - shadow[1]) ** 2) / r**2))[..., None]
        if mark > 0:
            along = a * math.cos(self.direction) + b * math.sin(self.direction)
            across = b * math.cos(self.direction) - a * math.sin(self.direction)
            e = (np.hypot(along / self.mark[0], across / self.mark[1]) * 2 - 1) * self.mark[1] / 2
            B = B * (1 - 0.72 * mark * np.clip(0.5 - e / np.maximum(px * 1.5, 0.0022), 0, 1))[..., None]
        if ring > 0:  # So weit kann der Abdruck danebenliegen
            e = np.abs(np.hypot(a, b) - self.call.uncertainty_m - self.mark[1] / 2) / np.maximum(px * 1.3, 0.0009)
            k = (np.clip(1.1 - e, 0, 1) * (np.sin(np.arctan2(b, a) * 18) > -0.2) * ring * 0.8)[..., None]
            B = B * (1 - k) + 255 * k
        k = np.clip((s - 55) / 60, 0, 1)[..., None]
        return B * (1 - k) + SKY * k

    def net(self, B, R, C) -> np.ndarray:
        xs = np.linspace(-6.4, 6.4, 25)
        top = self.project(np.c_[xs, 0 * xs, 0.914 + 0.156 * np.abs(xs) / 6.4], R, C)
        foot = self.project(np.c_[xs, 0 * xs, 0 * xs], R, C)
        if min(top[:, 2].min(), foot[:, 2].min()) < 0.3:
            return B
        for shape, level, strength in ((np.r_[top[:, :2], foot[::-1, :2]], 30, 0.38), (top[:, :2], 235, 1.0)):
            m = np.zeros((H, W), np.uint8)
            if strength < 1:
                cv2.fillPoly(m, [shape.round().astype(np.int32)], 255, cv2.LINE_AA)
            else:
                cv2.polylines(m, [shape.round().astype(np.int32)], False, 255, max(2, int(0.06 * self.f / top[12, 2])), cv2.LINE_AA)
            k = m[..., None] / 255 * strength
            B = B * (1 - k) + level * k
        return B

    def trail(self, B, R, C, a: float, b: float, strength: float) -> np.ndarray:
        if b - a < 0.01 or strength <= 0:
            return B
        n = 60
        q, layer = self.project([self.ball_at(t) for t in np.linspace(a, b, n)], R, C), np.zeros((H, W), np.float32)
        for k in range(n - 1):
            p = q[k : k + 2]
            if p[:, 2].min() < 0.15 or np.abs(p[:, :2]).max() > 8000:
                continue
            width = min(60, max(1, round(1.1 * BALL_RADIUS * self.f / p[:, 2].mean())))
            part = np.zeros((H, W), np.float32)
            cv2.line(part, *(tuple(int(v * 8) for v in r[:2]) for r in p), ((k + 1) / n) ** 1.3, width, cv2.LINE_AA, 3)
            np.maximum(layer, part, out=layer)
        k = (layer * strength)[..., None]
        return B * (1 - k) + YELLOW * k

    def ball(self, B, R, C, P) -> np.ndarray:
        u, v, z = self.project(P, R, C)[0]
        if z < 0.1:
            return B
        r = max(2.2, BALL_RADIUS * self.f / z)
        x0, x1, y0, y1 = max(0, int(u - r - 3)), min(W, int(u + r + 3)), max(0, int(v - r - 3)), min(H, int(v + r + 3))
        if x1 <= x0 or y1 <= y0:
            return B
        a, b = np.meshgrid((np.arange(x0, x1) + 0.5 - u) / r, (np.arange(y0, y1) + 0.5 - v) / r)
        q = np.hypot(a, b)
        n = np.stack([a, b, -np.sqrt(np.clip(1 - q * q, 0, 1))], -1) @ R
        colour = np.array([55, 225, 215.0]) * (np.clip(n @ [-0.35, -0.45, 0.82], 0, 1) * 0.75 + 0.35)[..., None]
        k = np.clip((1 - q) * r + 0.5, 0, 1)[..., None]
        B = B.copy()
        B[y0:y1, x0:x1] = B[y0:y1, x0:x1] * (1 - k) + colour * k
        return B

    def ride(self, x: float, y: float):
        """Kamera auf dem Weg vom echten Standort (x = 0) über den Abdruck (x = 1) und noch näher heran (y = 1)."""
        e, angle = smooth(x), math.acos(np.clip(self.from_dir @ self.to_dir, -1, 1))
        d = (math.sin((1 - e) * angle) * self.from_dir + math.sin(e * angle) * self.to_dir) / math.sin(angle)
        C = self.M + d * math.exp((1 - e) * math.log(self.far) + e * math.log(1.15)) * (0.62 / 1.15) ** smooth(y)
        ahead = self.M + [0, 0, 0.03 * (1 - y)] - C
        ahead /= np.linalg.norm(ahead)
        right = np.cross(ahead, [0, 0, 1.0])
        right /= np.linalg.norm(right)
        goal = np.stack([right, np.cross(ahead, right), ahead])
        turn = cv2.Rodrigues(goal @ self.R0.T)[0][:, 0]
        return cv2.Rodrigues(turn * smooth(1.35 * x))[0] @ self.R0, C

    # ------------------------------------------------------------ Ablauf
    def verdict(self) -> tuple[str, tuple, str]:
        d, u = self.call.distance_m, self.call.uncertainty_m
        cm = lambda v: str(max(1, round(100 * abs(v))))  # noqa: E731
        if abs(d) <= u:
            return "ZU KNAPP", (225, 160, 30), f"Messung auf ± {cm(u)} cm genau"
        if d > 0:
            return "IN", (40, 160, 80), f"{cm(d)} cm im Feld, ± {cm(u)} cm"
        sideline = abs(abs(self.x) + d - SINGLES_HALF_WIDTH) < 0.02 or abs(abs(self.x) + d - DOUBLES_HALF_WIDTH) < 0.02
        return "OUT", (225, 60, 50), f"{cm(gap(d, sideline, self.direction, self.mark))} cm Abstand, ± {cm(u)} cm"

    def sign(self, B, shown: float) -> np.ndarray:
        im = Image.fromarray(np.clip(B, 0, 255).astype(np.uint8)[..., ::-1]).convert("RGBA")
        layer = Image.new("RGBA", im.size, (0, 0, 0, 0))
        d, shown = ImageDraw.Draw(layer), min(1.0, max(0.0, shown))
        big, small = ImageFont.truetype("DejaVuSans-Bold.ttf", 40), ImageFont.truetype("DejaVuSans.ttf", 22)
        w = int(430 + 170 * smooth(shown))
        x, y = (W - w) // 2, H - 112
        d.rounded_rectangle((x, y, x + w, y + 80), 14, fill=(10, 22, 44, 235), outline=(120, 150, 200, 120), width=2)
        if shown <= 0:
            d.text((W // 2, y + 40), "KNAPPER BALL", font=big, anchor="mm", fill="white")
        else:
            word, colour, detail = self.verdict()
            a, b = int(255 * shown), int(d.textlength(word, font=big)) + 44
            d.rounded_rectangle((x, y, x + b, y + 80), 14, fill=(*colour, a))
            d.text((x + b // 2, y + 40), word, font=big, anchor="mm", fill=(255, 255, 255, a))
            d.text((x + b + 16, y + 40), detail, font=small, anchor="lm", fill=(225, 232, 245, a))
        return np.array(Image.alpha_composite(im, layer).convert("RGB"))[..., ::-1]

    def frame(self, n: int) -> np.ndarray:
        t, handover = n / FPS, self.tb - LEAD
        if t < REAL:
            i = min(self.last, max(min(self.frames), round((self.tb - 0.93 + (0.93 - LEAD) * t / REAL) * self.w.fps)))
            tv = i / self.w.fps
            return self.sign(self.trail(self.frames[i], self.R0, self.C0, max(self.tb - 0.40, tv - 0.35), tv, 0.75), 0)
        t -= REAL
        if t < FADE:
            e, tv = smooth(t / FADE), handover + 0.03 * t / FADE
            P = self.ball_at(tv)
            V = self.trail(self.net(self.ground(self.R0, self.C0, 0, P, 0), self.R0, self.C0), self.R0, self.C0, tv - 0.35, tv, 0.75)
            V = self.ball(V, self.R0, self.C0, P)
            return self.sign(self.trail(self.frames[self.last], self.R0, self.C0, tv - 0.35, tv, 0.75) * (1 - e) + V * e, 0)
        t, handover = t - FADE, handover + 0.03
        if t < RIDE:
            x, y = t / RIDE, 0.0
            tv = handover + (self.tb - handover) * (1 - (1 - x) ** 1.6)
        else:
            x, y = 1.0, min(1.0, (t - RIDE) / (CLOSE + 0.4))
            tv = self.tb + 0.16 * min(1.6, (t - RIDE) / CLOSE) ** 1.15
        R, C = self.ride(x, y)
        P = self.ball_at(min(tv, self.tb + 0.33))
        V = self.ground(R, C, min(1.0, max(0.0, (tv - self.tb) / 0.006)), P, smooth((t - RIDE - 1.0) / 0.5))
        V = self.net(V, R, C) if x < 0.8 else V
        end = min(tv, self.tb)
        V = self.trail(V, R, C, end - 0.3 * (1 - 0.55 * smooth(x)), end, 0.55 * max(0.0, 1 - max(0.0, tv - self.tb) / 0.05))
        return self.sign(self.ball(V, R, C, P) if self.after is not None or tv <= self.tb else V, (t - RIDE - 0.75) / 0.3)


_scene: Scene


def _frame(n: int) -> bytes:
    return _scene.frame(n).tobytes()


def main() -> None:
    global _scene
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("messdaten")
    ap.add_argument("video")
    ap.add_argument("--t", type=float, required=True, help="Zeit des Aufsprungs in s (der nächste wird genommen)")
    ap.add_argument("--out", default="knapper_ball.mp4")
    a = ap.parse_args()
    _scene = Scene(messdaten.read(a.messdaten), a.video, a.t)
    c = _scene.call
    print(f"{_scene.t0 + _scene.tb:.2f} s {_scene.area}: {100 * c.distance_m:+.1f} ± {100 * c.uncertainty_m:.1f} cm (Ballmitte) -> {_scene.verdict()}")
    out = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgr24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-", "-c:v", "libx264",
                            "-crf", "18", "-preset", "fast", "-pix_fmt", "yuv420p", "-movflags", "+faststart", a.out], stdin=subprocess.PIPE)
    with Pool() as pool:
        for b in pool.imap(_frame, range(int((REAL + FADE + RIDE + CLOSE + HOLD) * FPS)), 4):
            out.stdin.write(b)
    out.stdin.close()
    if out.wait():
        raise SystemExit("ffmpeg konnte das Video nicht schreiben")


if __name__ == "__main__":
    main()
