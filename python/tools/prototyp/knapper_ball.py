#!/usr/bin/env python3
"""Knapper Ball als kurze Animation, so wie in der App: echtes Bild -> gleicher Blick auf einen gezeichneten Platz -> Kamerafahrt zur
Linie -> Aufsprung mit Abdruck und Urteil.

    python tools/prototyp/knapper_ball.py "Messdaten match.zip" match.mp4 --t 18.9 --out knapp.mp4

Ablauf, Kamerafahrt und Urteil stehen in ballistic/closeup.py. Hier wird nur gezeichnet: `Scene.ground` rechnet je Bildpunkt, wo sein
Sehstrahl den Boden trifft, genau wie der Shader der App (Platzzeichner.kt). Die Farben kommen aus dem Video, innen und außen getrennt.
Braucht OpenCV, Pillow und ffmpeg.
"""
from __future__ import annotations

import argparse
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
from ballistic.camera_motion import rotated  # noqa: E402
from ballistic.closeup import DURATION, LEAD, START, CloseUp, Shot, centimetres  # noqa: E402
from ballistic.court import BALL_RADIUS, DOUBLES_HALF_WIDTH, HALF_LENGTH, SERVICE_LINE_Y, SINGLES_HALF_WIDTH  # noqa: E402
from ballistic.lens import Lens  # noqa: E402
from ballistic.trajectory import fit_anchored  # noqa: E402

W, H, FPS = 1280, 720, 30
WHITE, SKY, YELLOW = np.array([242, 240, 238.0]), np.array([34, 42, 54.0]), np.array([205, 235, 60.0])  # RGB
NET_HALF, POST, MESH, THREAD = 6.4, 0.044, 0.045, 0.0032  # m: halbe Breite, Radius der Pfosten, Maschen, Fäden
NET_WHITE = np.array([238, 238, 234.0])
COLOURS = {"IN": (40, 160, 80), "OUT": (225, 60, 50), "ZU KNAPP": (225, 160, 30)}


def noise(seed: int, n: int = 512) -> np.ndarray:
    """Kachelbares weiches Rauschen für die Bodentextur."""
    r = np.tile(np.random.default_rng(seed).normal(size=(n, n)).astype(np.float32), (3, 3))
    r = cv2.GaussianBlur(r, (0, 0), 1.6)[n : 2 * n, n : 2 * n]
    return np.pad(r / r.std(), ((0, 1), (0, 1)), "wrap")


def is_clay(rgb) -> bool:
    """Ziegelrot bis Ocker. Ein roter Hartplatz sieht genauso aus und bekommt dann auch die Körnung von Sand."""
    r, g, b = rgb
    return r > 1.2 * g and g > b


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
        self.w, self.cam, self.area = w, w.camera, e.area
        times, seen = np.arange(len(uv)) / w.fps, ~np.isnan(uv[:, 0])
        edge = [0.0] + [h.t for h in res.hits]
        lo = max(s for s in edge if s < e.t)
        k = seen & (times > max(lo + 0.03, e.t - 0.45)) & (times < e.t - 0.004)
        before = fit_anchored(self.cam, times[k], uv[k], e.t, [e.pos[0], e.pos[1], BALL_RADIUS]) if k.sum() >= 5 else None
        if before is None:
            raise SystemExit("zu wenige Ballbilder vor dem Aufsprung")
        word = "ZU KNAPP" if e.call.is_close else "IN" if e.call.is_in else "OUT"
        self.last = round((e.t - LEAD) * w.fps)
        self.film = CloseUp(before, self.camera_at(self.last), e.call.distance_m, e.call.uncertainty_m, word, "Aufschlag" in e.area)
        self.scale, self.f = self.cam.width / W, self.cam.focal_px
        self.frames = self._real_frames(video, round((e.t - START) * w.fps))
        self.tex = [noise(k) for k in (1, 2, 3)]
        self._colours()

    def camera_at(self, i: int):
        return self.cam if self.w.turn is None else rotated(self.cam, self.w.turn[i])

    def _real_frames(self, video: str, first: int) -> dict[int, np.ndarray]:
        cap = cv2.VideoCapture(video)
        first = max(0, first)
        cap.set(cv2.CAP_PROP_POS_FRAMES, first + round(self.t0 * self.w.fps))
        out = {}
        for i in range(first, self.last + 1):
            ok, f = cap.read()
            if ok:
                out[i] = cv2.resize(f, (W, H), interpolation=cv2.INTER_AREA)[..., ::-1].astype(np.float32)
        if not out:
            raise SystemExit("Video passt nicht zu den Messdaten")
        return out

    def _colours(self):
        """Median vieler Stellen, damit Spieler, Linien und Abdrücke nichts ausmachen."""
        i = min(self.frames)
        cam, rng = self.camera_at(i), np.random.default_rng(1)

        def median(*areas):
            v = []
            for x0, x1, y0, y1 in areas:
                q = self.project(np.c_[rng.uniform(x0, x1, 400), rng.uniform(y0, y1, 400), np.zeros(400)], cam.R, cam.center, 1.0)
                v += [self.frames[i][int(b), int(a)] for a, b, z in q if z > 0 and 0 <= a < W and 0 <= b < H]
            return np.median(np.array(v), 0) if len(v) >= 40 else None

        self.inside = median((-3.8, 3.8, -11, -1))
        out = median((5.8, 7.0, -11, -2), (-7.0, -5.8, -11, -2), (-4, 4, -13.3, -12.3))
        self.outside = self.inside if out is None else out
        self.clay = is_clay(self.inside)
        self.grain = (5, 6, 6) if self.clay else (1.5, 2, 4.5)

    # ------------------------------------------------------------ gezeichnete Szene
    def lens(self, share: float) -> Lens:
        return Lens(self.w.lens.k1 * share, self.w.lens.k2 * share, self.cam.width, self.cam.height)

    def project(self, P, R, C, share: float) -> np.ndarray:
        q = (np.atleast_2d(P) - C) @ R.T
        uv = q[:, :2] / q[:, 2:] * self.f + [self.cam.width / 2, self.cam.height / 2]
        near = (q[:, 2] > 0) & (np.abs(uv) < 2 * self.cam.width).all(1)
        uv[near] = self.lens(share).distort(uv[near])
        return np.c_[uv / self.scale, q[:, 2]]

    def ground(self, s: Shot) -> np.ndarray:
        film, C = self.film, s.C
        uu, vv = np.meshgrid(np.arange(W) + 0.5, np.arange(H) + 0.5)
        uv = self.lens(s.lens).undistort(np.stack([uu, vv], -1) * self.scale) - [self.cam.width / 2, self.cam.height / 2]
        d = np.concatenate([uv / self.f, np.ones((H, W, 1))], -1) @ s.R
        far = np.where(d[..., 2] < -1e-4, -C[2] / np.minimum(d[..., 2], -1e-4), 1e4)
        X, Y = C[0] + far * d[..., 0], C[1] + far * d[..., 1]
        fx, fy = (np.abs(np.gradient(Q, axis=0)) + np.abs(np.gradient(Q, axis=1)) for Q in (X, Y))  # Bodenmaß eines Bildpunkts
        px = np.sqrt(fx * fy)
        cover = lambda dist, foot: np.clip(0.5 - dist / np.maximum(foot, 1e-4), 0, 1)  # noqa: E731

        def texture(k, metres):
            n = 512
            u, v = ((Q / metres * n % n).astype(np.float32) for Q in (X, Y))
            return cv2.remap(self.tex[k], u, v, cv2.INTER_LINEAR) * np.clip(1.2 - px / (metres / n * 3), 0, 1)

        g = cover(np.maximum(np.abs(X) - DOUBLES_HALF_WIDTH, np.abs(Y) - HALF_LENGTH), np.maximum(fx, fy))[..., None]
        grain = (texture(0, 6.0) * self.grain[0] + texture(1, 0.9) * self.grain[1] + texture(2, 0.16) * self.grain[2])[..., None]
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

        a, b = X - film.x, Y - film.y
        if s.ball is not None:  # Schatten: weich, senkrecht unter dem Ball
            r = BALL_RADIUS * (1 + s.ball[2] * 1.5)
            B = B * (1 - 0.55 * s.solid / (1 + s.ball[2] * 1.2) * np.exp(-1.1 * ((X - s.ball[0]) ** 2 + (Y - s.ball[1]) ** 2) / r**2))[..., None]
        co, si = np.cos(film.direction), np.sin(film.direction)
        e = (np.hypot((a * co + b * si) / film.mark[0], (b * co - a * si) / film.mark[1]) * 2 - 1) * film.mark[1] / 2
        B = B * (1 - 0.72 * s.mark * np.clip(0.5 - e / np.maximum(px * 1.5, 0.0022), 0, 1))[..., None]
        # So weit kann der Abdruck danebenliegen
        e = np.abs(np.hypot(a, b) - film.uncertainty_m - film.mark[1] / 2) / np.maximum(px * 1.3, 0.0009)
        k = (np.clip(1.1 - e, 0, 1) * (np.sin(np.arctan2(b, a) * 18) > -0.2) * s.ring * 0.8)[..., None]
        B = B * (1 - k) + 255 * k
        # Unter dem Netz und um die Pfosten ist es dunkler
        under = (0.3 * np.exp(-((Y / 0.16) ** 2)) + 0.13 * np.exp(-((Y / 0.55) ** 2))) * np.clip((NET_HALF + 0.1 - np.abs(X)) / 0.2, 0, 1)
        B = B * (1 - np.maximum(under, 0.5 * np.exp(-((np.abs(X) - NET_HALF) ** 2 + Y**2) / 0.11**2)))[..., None]
        k = np.clip((far - 55) / 60, 0, 1)[..., None]
        return self.net(B * (1 - k) + SKY * k, d, np.asarray(C, float), far)

    def net(self, B, d, C, far) -> np.ndarray:
        """Netz bei y = 0 und beide Pfosten, je Bildpunkt aus dessen Sehstrahl d. far: so weit weg ist dort der Boden."""
        foot = np.linalg.norm(d, axis=-1) * self.scale / self.f  # Meter je Bildpunkt in 1 m Tiefe
        cover = lambda dist, size: np.clip(0.5 - dist / np.maximum(size, 1e-4), 0, 1)  # noqa: E731

        def mix(B, colour, k):
            return B * (1 - k[..., None]) + colour * k[..., None]

        def threads(q, size):
            """Fäden von 3,2 mm alle 4,5 cm. Sind sie feiner als ein Bildpunkt, bleibt ein gleichmäßiger Schleier."""
            a = MESH / 2 - np.abs(q / MESH % 1 - 0.5) * MESH
            size = np.maximum(size, 1e-5)
            sharp = np.clip((THREAD / 2 - a) / size + 0.5, 0, 1) * np.minimum(1, THREAD / size + 0.25 * (size < THREAD))
            k = np.clip(size / MESH * 2.2 - 0.4, 0, 1)
            return sharp * (1 - k) + THREAD / MESH * k

        t = np.where(np.abs(d[..., 1]) > 1e-6, -C[1] / np.where(np.abs(d[..., 1]) > 1e-6, d[..., 1], 1), -1)
        there = (t > 0.05) & (t < far)
        t = np.where(there, t, 1)
        x, z = C[0] + t * d[..., 0], C[2] + t * d[..., 2]
        fz, fx = t * foot, t * foot / np.maximum(np.abs(d[..., 1]) / np.linalg.norm(d, axis=-1), 0.05)
        top = 0.914 + 0.156 * np.minimum(np.abs(x) / NET_HALF, 1)
        inside = cover(np.abs(x) - NET_HALF, fx) * cover(z - top, fz) * cover(-z, fz) * there
        B = mix(B, np.array([20, 24, 26]), np.minimum(1.9 * (1 - (1 - threads(x, fx)) * (1 - threads(z, fz))), 0.9) * inside)
        band = (0.86 + 0.14 * np.clip((z - top + 0.058) / 0.058, 0, 1))[..., None]
        B = mix(B, NET_WHITE * band, cover(top - 0.058 - z, fz) * inside)
        B = mix(B, NET_WHITE * 0.93, cover(np.abs(x) - 0.025, fx) * inside)  # Mittelgurt
        B = mix(B, NET_WHITE * 0.4, 0.55 * cover(z - 0.02, fz) * inside)
        for side in (-1, 1):  # Pfosten: rundes Rohr mit dunkler Kappe
            to = np.array([side * (NET_HALF + 0.04), 0.0]) - C[:2]
            v = to / np.hypot(*to)
            n = d[..., 0] * v[0] + d[..., 1] * v[1]
            t = np.where(n > 1e-4, np.hypot(*to) / np.maximum(n, 1e-4), 1e9)
            there = t < far + 0.2
            t = np.where(there, t, 1)
            q, z = ((t * d[..., 1] - to[1]) * v[0] - (t * d[..., 0] - to[0]) * v[1]) / POST, C[2] + t * d[..., 2]
            m = cover((np.abs(q) - 1) * POST, t * foot) * cover(z - 1.1, t * foot) * cover(-z, t * foot) * there
            light = (0.35 + 0.65 * np.clip(0.8 * np.sqrt(np.clip(1 - q**2, 0, 1)) - 0.35 * q, 0, 1))[..., None]
            B = mix(B, mix(np.array([193, 202, 207]) * light, np.array([48, 54, 58]) * light, cover(1.065 - z, t * foot)), m)
        return B

    def trail(self, B, s: Shot) -> np.ndarray:
        a, b, strength = s.trail
        if b - a < 0.01 or strength <= 0:
            return B
        n = 60
        q, layer = self.project([self.film.ball_at(t) for t in np.linspace(a, b, n)], s.R, s.C, s.lens), np.zeros((H, W), np.float32)
        for k in range(n - 1):
            p = q[k : k + 2]
            if p[:, 2].min() < 0.15 or np.abs(p[:, :2]).max() > 4000:
                continue
            width = min(60, max(1, round(1.1 * BALL_RADIUS * self.f / self.scale / p[:, 2].mean())))
            part = np.zeros((H, W), np.float32)
            cv2.line(part, *(tuple(int(v * 8) for v in r[:2]) for r in p), ((k + 1) / n) ** 1.3, width, cv2.LINE_AA, 3)
            np.maximum(layer, part, out=layer)
        k = (layer * strength)[..., None]
        return B * (1 - k) + YELLOW * k

    def ball(self, B, s: Shot) -> np.ndarray:
        if s.ball is None:
            return B
        u, v, z = self.project(s.ball, s.R, s.C, s.lens)[0]
        if z < 0.1:
            return B
        r = max(2.2, BALL_RADIUS * self.f / self.scale / z)
        x0, x1, y0, y1 = max(0, int(u - r - 3)), min(W, int(u + r + 3)), max(0, int(v - r - 3)), min(H, int(v + r + 3))
        if x1 <= x0 or y1 <= y0:
            return B
        a, b = np.meshgrid((np.arange(x0, x1) + 0.5 - u) / r, (np.arange(y0, y1) + 0.5 - v) / r)
        q = np.hypot(a, b)
        n = np.stack([a, b, -np.sqrt(np.clip(1 - q * q, 0, 1))], -1) @ s.R
        colour = np.array([215, 225, 55.0]) * (np.clip(n @ [-0.35, -0.45, 0.82], 0, 1) * 0.75 + 0.35)[..., None]
        k = np.clip((1 - q) * r + 0.5, 0, 1)[..., None] * s.solid
        B = B.copy()
        B[y0:y1, x0:x1] = B[y0:y1, x0:x1] * (1 - k) + colour * k
        return B

    def sign(self, B, shown: float) -> np.ndarray:
        im = Image.fromarray(np.clip(B, 0, 255).astype(np.uint8)).convert("RGBA")
        layer = Image.new("RGBA", im.size, (0, 0, 0, 0))
        d = ImageDraw.Draw(layer)
        big, small = ImageFont.truetype("DejaVuSans-Bold.ttf", 40), ImageFont.truetype("DejaVuSans.ttf", 22)
        film = self.film
        first = max(430, int(d.textlength(film.title, font=big)) + 50)
        w = int(first + (max(600, first) - first) * shown)
        x, y = (W - w) // 2, H - 112
        d.rounded_rectangle((x, y, x + w, y + 80), 14, fill=(10, 22, 44, 235), outline=(120, 150, 200, 120), width=2)
        if shown <= 0:
            d.text((W // 2, y + 40), film.title, font=big, anchor="mm", fill="white")
        else:
            a, b = int(255 * shown), int(d.textlength(film.call, font=big)) + 44
            d.rounded_rectangle((x, y, x + b, y + 80), 14, fill=(*COLOURS[film.call], a))
            d.text((x + b // 2, y + 40), film.call, font=big, anchor="mm", fill=(255, 255, 255, a))
            d.text((x + b + 16, y + 40), film.detail, font=small, anchor="lm", fill=(225, 232, 245, a))
        return np.array(Image.alpha_composite(im, layer).convert("RGB"))

    def frame(self, n: int) -> np.ndarray:
        s, B = self.film.at(n / FPS), None
        if s.video_t is not None:
            i = min(self.last, max(min(self.frames), round(s.video_t * self.w.fps)))
            B = self.frames[i]
        if s.drawn > 0:
            V = self.ground(s)
            B = V if B is None else B * (1 - s.drawn) + V * s.drawn
        return self.sign(self.ball(self.trail(B, s), s), s.sign)[..., ::-1]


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
    f = _scene.film
    print(f"{_scene.t0 + f.t:.2f} s {_scene.area}: {centimetres(f.distance_m)} ± {centimetres(f.uncertainty_m)} (Ballmitte) -> {f.call}, {f.detail}; Farbe innen {_scene.inside.round()}, außen {_scene.outside.round()}")
    out = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "bgr24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-", "-c:v", "libx264",
                            "-crf", "18", "-preset", "fast", "-pix_fmt", "yuv420p", "-movflags", "+faststart", a.out], stdin=subprocess.PIPE)
    with Pool() as pool:
        for b in pool.imap(_frame, range(int(DURATION * FPS)), 4):
            out.stdin.write(b)
    out.stdin.close()
    if out.wait():
        raise SystemExit("ffmpeg konnte das Video nicht schreiben")


if __name__ == "__main__":
    main()
