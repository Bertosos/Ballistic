"""Bewegte Kamera ausgleichen: Drehung des Handys zwischen zwei Bildern aus dem Bildinhalt schätzen.

Rutscht oder kippt das Handy in der Halterung, dreht es sich fast nur; seine Lage ändert sich um Millimeter. Eine reine
Drehung verschiebt jeden Bildpunkt unabhängig von seiner Entfernung. Deshalb lässt sich die Ballspur exakt in die Ansicht
der kalibrierten Stellung zurückrechnen, und eine einzige Kalibrierung genügt für das ganze Video.
Wird das Handy versetzt (andere Position), stimmt das nicht; das zeigt `line_coverage` an den Platzlinien.

Drehung w: Drehvektor (rad), Blickrichtung im Bezugsbild -> Blickrichtung im anderen Bild.
Nur numpy, damit es 1:1 nach Kotlin portiert werden kann.
"""
from __future__ import annotations

from typing import Optional

import numpy as np

from .autocalib import _find_line_points, _rot, center_lines
from .camera import Camera
from .lens import Lens

LEVELS = (16, 8, 4)  # Verkleinerungen, grob nach fein
CELLS = (24, 14)  # Raster, damit die Vergleichspunkte über das ganze Bild verteilt sind
PER_CELL = 6
MATCH = 0.45  # Ähnlichkeit der Vergleichspunkte: richtig ausgerichtet 0,55-0,95, falsch höchstens 0,36
DOUBT = 0.25  # darunter ist es ein anderer Platz (höchstens 0,16); in anderem Licht hat derselbe Platz 0,39 bis 0,50
TYPICAL_HFOV = 74.0  # Grad; Hauptkamera des S23 im Video, solange noch nicht kalibriert ist


def _box_mean(a: np.ndarray, r: int) -> np.ndarray:
    p = np.pad(a, r + 1, mode="edge").cumsum(0).cumsum(1)
    n = 2 * r + 1
    return (p[n:, n:] - p[:-n, n:] - p[n:, :-n] + p[:-n, :-n])[: a.shape[0], : a.shape[1]] / n**2


def _level(gray: np.ndarray, q: int) -> np.ndarray:
    """Um q verkleinert, ohne großflächige Helligkeit (Belichtungsautomatik, Wolken)."""
    h, w = gray.shape
    a = gray[: h // q * q, : w // q * q].reshape(h // q, q, w // q, q).mean((1, 3))
    return a - _box_mean(a, 6)


def _sample(a, u, v):
    h, w = a.shape
    ok = (u >= 0) & (v >= 0) & (u < w - 1) & (v < h - 1)
    u, v = np.clip(u, 0, w - 1.001), np.clip(v, 0, h - 1.001)
    x, y = u.astype(int), v.astype(int)
    p, q = u - x, v - y
    return (a[y, x] * (1 - p) + a[y, x + 1] * p) * (1 - q) + (a[y + 1, x] * (1 - p) + a[y + 1, x + 1] * p) * q, ok


def rotation_vector(R: np.ndarray) -> np.ndarray:
    a = np.array([R[2, 1] - R[1, 2], R[0, 2] - R[2, 0], R[1, 0] - R[0, 1]]) / 2
    s = np.linalg.norm(a)
    return a if s < 1e-9 else a * (np.arctan2(s, (np.trace(R) - 1) / 2) / s)


def relative(w_a: np.ndarray, w_b: np.ndarray) -> np.ndarray:
    """Drehung von Bild a nach Bild b, wenn beide zum selben Bezugsbild bekannt sind."""
    return rotation_vector(_rot(w_b) @ _rot(w_a).T)


def rotated(cam: Camera, w) -> Camera:
    """Dieselbe Kamera am selben Ort, um w gedreht."""
    R = _rot(np.asarray(w, float))
    return Camera(cam.K, R @ cam.R, R @ cam.t, cam.width, cam.height)


def rotate_points(uv, w, focal: float, width: int, height: int) -> np.ndarray:
    """Entzerrte Bildpunkte des Bezugsbilds -> andere Stellung; rückwärts mit -w. w: ein Vektor oder einer je Punkt."""
    uv = np.atleast_2d(np.asarray(uv, float))
    c = np.array([width / 2, height / 2])
    X = np.c_[(uv - c) / focal, np.ones(len(uv))]
    w = np.asarray(w, float)
    Y = X @ _rot(w).T if w.ndim == 1 else np.array([_rot(q) @ x for q, x in zip(w, X)])
    return c + focal * Y[:, :2] / Y[:, 2:]


def shift_px(w, focal: float, width: int, height: int) -> float:
    """Größte Verschiebung eines Bildpunkts (an den Ecken und in der Mitte)."""
    p = np.array([[0, 0], [width, 0], [0, height], [width, height], [width / 2, height / 2]], float)
    return float(np.linalg.norm(rotate_points(p, w, focal, width, height) - p, axis=1).max())


class MotionReference:
    """Bezugsbild; `locate` sagt, wie weit ein anderes Bild dagegen gedreht ist."""

    def __init__(self, gray: np.ndarray, focal: float, lens: Optional[Lens] = None):
        self.h, self.w = gray.shape
        self.f, self.lens = focal, lens
        self.levels = []
        for q in LEVELS:
            a = _level(np.asarray(gray, float), q)
            gy, gx = np.gradient(a)
            m = np.hypot(gx, gy)
            m[:2] = m[-2:] = 0
            m[:, :2] = m[:, -2:] = 0
            h, w = a.shape
            pts = []
            for r in range(CELLS[1]):
                for c in range(CELLS[0]):
                    y0, y1 = r * h // CELLS[1], (r + 1) * h // CELLS[1]
                    x0, x1 = c * w // CELLS[0], (c + 1) * w // CELLS[0]
                    t = m[y0:y1, x0:x1].ravel()
                    k = np.argsort(-t, kind="stable")[:PER_CELL]
                    pts += [(x0 + int(i) % (x1 - x0), y0 + int(i) // (x1 - x0)) for i in k if t[i] > 0.7]
            p = np.array(pts, int).reshape(-1, 2)
            uv = (p + 0.5) * q
            if lens is not None:
                uv = lens.undistort(uv)
            X = np.c_[(uv - [self.w / 2, self.h / 2]) / focal, np.ones(len(p))]
            self.levels.append((q, a[p[:, 1], p[:, 0]], X))

    def _pixels(self, P, q):
        uv = self.f * P[:, :2] / P[:, 2:] + [self.w / 2, self.h / 2]
        if self.lens is not None:
            uv = self.lens.distort(uv)
        return uv[:, 0] / q - 0.5, uv[:, 1] / q - 0.5

    def coarse(self, gray, reach_px: float = 160.0, step_px: float = 16.0, reach_roll: float = 0.1, step_roll: float = 0.0125) -> np.ndarray:
        """Beste Drehung auf einem groben Raster, für Rucke, denen `refine` nicht folgen kann."""
        q, v0, X = self.levels[0]
        a = _level(gray, q)
        h, w = a.shape
        v = v0 - v0.mean()
        best, out = -2.0, np.zeros(3)
        n, m = round(reach_px / step_px), round(reach_roll / step_roll)
        x, y = X[:, 0] * self.f, X[:, 1] * self.f
        for k in range(-m, m + 1):
            c, s = np.cos(k * step_roll), np.sin(k * step_roll)
            xr, yr = c * x - s * y + self.w / 2, s * x + c * y + self.h / 2
            for i in range(-n, n + 1):
                px = np.floor((xr + i * step_px) / q).astype(int)
                okx = (px >= 0) & (px < w)
                for j in range(-n, n + 1):
                    py = np.floor((yr + j * step_px) / q).astype(int)
                    ok = okx & (py >= 0) & (py < h)
                    I = a[np.clip(py, 0, h - 1), np.clip(px, 0, w - 1)] * ok
                    score = float((I * v).sum() / np.sqrt((I**2).sum() * (v**2).sum() + 1e-9))
                    if score > best:
                        best, out = score, np.array([-j * step_px / self.f, i * step_px / self.f, k * step_roll])
        return out

    def refine(self, gray, w0=(0.0, 0.0, 0.0), levels=LEVELS, iters: int = 12) -> tuple[np.ndarray, float]:
        """Drehung und Ähnlichkeit (Korrelation) ab dem Startwert w0; Spieler und Einblendungen werden abgewertet."""
        R, score = _rot(np.asarray(w0, float)), 0.0
        for q, v0, X in self.levels:
            if q not in levels:
                continue
            if len(X) < 30:
                return rotation_vector(R), 0.0
            a = _level(gray, q)
            gy, gx = np.gradient(a)
            fq = self.f / q
            for _ in range(iters):
                P = X @ R.T
                u, v = self._pixels(P, q)
                I, ok = _sample(a, u, v)
                if ok.sum() < 30:
                    return rotation_vector(R), 0.0
                ix, iy = _sample(gx, u, v)[0], _sample(gy, u, v)[0]
                x, y = P[:, 0] / P[:, 2], P[:, 1] / P[:, 2]
                J = np.c_[-ix * fq * x * y - iy * fq * (1 + y * y), ix * fq * (1 + x * x) + iy * fq * x * y, -ix * fq * y + iy * fq * x]
                e = np.where(ok, I - v0, 0.0)
                s = 1.5 * (1.4826 * np.median(np.abs(e[ok])) + 1.0)
                g = np.where(ok, 1 / (1 + (e / s) ** 2) ** 2, 0.0)[:, None]
                d = np.linalg.solve((J * g).T @ J + 1e-3 * np.eye(3), -(J * g).T @ e)
                R = _rot(d) @ R
                if np.linalg.norm(d) * self.f < 0.02:
                    break
            u, v = self._pixels(X @ R.T, q)
            I, ok = _sample(a, u, v)
            A, B = v0[ok] - v0[ok].mean(), I[ok] - I[ok].mean()
            score = float((A * B).sum() / np.sqrt((A**2).sum() * (B**2).sum() + 1e-9))
        return rotation_vector(R), score

    def locate(self, gray, w0=(0.0, 0.0, 0.0)) -> tuple[np.ndarray, float]:
        """Erst nahe w0 suchen, sonst überall. Ähnlichkeit unter MATCH heißt: nicht gefunden."""
        gray = np.asarray(gray, float)
        w, s = self.refine(gray, w0)
        if s >= MATCH:
            return w, s
        w2, s2 = self.refine(gray, self.coarse(gray))
        return (w2, s2) if s2 > s else (w, s)


def _warp(img: np.ndarray, w: np.ndarray, focal: float) -> np.ndarray:
    """Bild in die Bezugsstellung drehen (w: Bezug -> dieses Bild), bilinear, Rand wiederholt."""
    h, b = img.shape[:2]
    R = _rot(w)
    yy, xx = np.mgrid[0:h, 0:b].astype(np.float32)
    x, y = (xx - b / 2) / focal, (yy - h / 2) / focal
    z = R[2, 0] * x + R[2, 1] * y + R[2, 2]
    u = np.clip(focal * (R[0, 0] * x + R[0, 1] * y + R[0, 2]) / z + b / 2, 0, b - 1.001)
    v = np.clip(focal * (R[1, 0] * x + R[1, 1] * y + R[1, 2]) / z + h / 2, 0, h - 1.001)
    i, j = u.astype(int), v.astype(int)
    p, q = (u - i)[..., None], (v - j)[..., None]
    a = img.reshape(h, b, -1).astype(np.float32)
    out = (a[j, i] * (1 - p) + a[j, i + 1] * p) * (1 - q) + (a[j + 1, i] * (1 - p) + a[j + 1, i + 1] * p) * q
    return np.round(out).astype(img.dtype).reshape(img.shape)


def _median(frames: list[np.ndarray]) -> np.ndarray:
    out = np.empty_like(frames[0])
    for y in range(0, len(out), 60):  # streifenweise, sonst reicht der Speicher bei vielen Bildern nicht
        out[y : y + 60] = np.median(np.stack([f[y : y + 60] for f in frames]), axis=0)
    return out


def still_image(frames: list[np.ndarray], grays: list[np.ndarray], focal: Optional[float] = None, near_px: float = 12.0, at_least: int = 11):
    """Leerer Platz (Median) aus verteilten Bildern, auch wenn sich die Kamera zwischendurch bewegt hat.

    Ohne Ausgleich verschmieren schon wenige Pixel Bewegung die dünnen Linien, und die Kalibrierung findet sie nicht mehr.
    Rückgabe: Bild und Verschiebung je Eingabebild in Pixeln (NaN: passt nicht dazu)."""
    h, w = grays[0].shape
    f = focal or w / 2 / np.tan(np.radians(TYPICAL_HFOV / 2))
    best = None
    for k in (len(frames) // 2, len(frames) // 4, 3 * len(frames) // 4):
        ref = MotionReference(grays[k], f)
        got = [ref.locate(g) for g in grays]
        ok = np.array([s >= MATCH for _, s in got])
        if best is None or ok.sum() > best[1].sum():
            best = (np.array([q for q, _ in got]), ok)
        if ok.sum() >= 0.6 * len(frames):
            break
    ws, ok = best
    if ok.sum() < min(at_least, len(frames)):  # kein gemeinsamer Bildinhalt gefunden: wie früher
        return _median(frames), np.full(len(frames), np.nan)
    mid = np.median(ws[ok], 0)
    j = int(np.argmin(np.where(ok, np.linalg.norm(ws - mid, axis=1), np.inf)))
    rel = [relative(ws[j], q) for q in ws]  # Stellung j -> Bild i
    d = np.array([shift_px(q, f, w, h) if o else np.nan for q, o in zip(rel, ok)])
    order = [int(i) for i in np.argsort(np.where(ok, d, np.inf), kind="stable") if ok[i]]
    use = [i for n, i in enumerate(order) if d[i] <= near_px or n < at_least]
    still = max(d[i] for i in use) < 1.0
    return _median([frames[i] if still else _warp(frames[i], rel[i], f) for i in use]), d


def line_coverage(gray, cam: Camera, lens: Lens, w=None, band: int = 4) -> float:
    """Anteil der sichtbaren Platzlinien, unter denen im Bild eine helle Linie liegt (Kamera um w gedreht)."""
    c = cam if w is None else rotated(cam, w)
    good = total = 0
    for sg in center_lines().values():
        p, n = _find_line_points(np.asarray(gray, float), c, lens, sg, band)
        total += n
        if len(p):
            a, b = c.project(np.array(sg).reshape(2, 2))
            t = (b - a) / np.linalg.norm(b - a)
            e = lens.undistort(p) - a
            good += int((np.abs(e[:, 0] * -t[1] + e[:, 1] * t[0]) < 1.5).sum())
    return good / max(1, total)


def lines_fit(cam: Camera, lens: Lens, coverage: float):
    """Für `MotionTracker`: Liegen die Platzlinien auch in diesem Bild richtig? coverage: Anteil bei der Kalibrierung.
    15 Pixel daneben sind es höchstens 0,35, an einem fremden Platz 0,16."""
    return lambda gray, w: line_coverage(gray, cam, lens, w) >= max(0.4, 0.6 * coverage)


class StillCheck:
    """Steht die Kamera noch wie bei der letzten Messung? Dafür genügen die Vergleichspunkte der feinsten Stufe, je 4 x 4 Pixel.

    Bewegt sie sich ein wenig, ändert sich jeder Punkt nach seiner Steigung; daraus folgt die Drehung in einem Schritt. Bei großen
    Rucken stimmt der Schritt nicht, dafür ändern sich fast alle Punkte."""

    FINE_PX, COARSE_PX = 0.15, 1.0  # echte Bilder ohne Bewegung: höchstens 0,11 und 0,86; um 0,3 bis 60 Pixel verschobene fallen alle auf

    def __init__(self, reference: MotionReference):
        self.ref = reference
        self.n = 0

    def _patch(self, gray, u, v):
        q = LEVELS[-1]
        return sum(np.asarray(gray[v + j, u + i], float) for j in range(q) for i in range(q)) / q**2

    def remember(self, gray, w) -> None:
        q, _, X = self.ref.levels[-1]
        P = X @ _rot(np.asarray(w, float)).T
        u, v = (np.floor(a + 0.5).astype(int) for a in self.ref._pixels(P, q))
        ok = (u >= 1) & (v >= 1) & (u < self.ref.w // q - 1) & (v < self.ref.h // q - 1)
        u, v, x, y = u[ok] * q, v[ok] * q, (P[:, 0] / P[:, 2])[ok], (P[:, 1] / P[:, 2])[ok]
        f = self.ref.f
        ix = (self._patch(gray, u + q, v) - self._patch(gray, u - q, v)) / (2 * q)
        iy = (self._patch(gray, u, v + q) - self._patch(gray, u, v - q)) / (2 * q)
        self.at, self.value, self.n = (u, v), self._patch(gray, u, v), len(u)
        self.J = f * np.c_[-ix * x * y - iy * (1 + y * y), ix * (1 + x * x) + iy * x * y, -ix * y + iy * x]
        self.slope = float(np.median(np.hypot(ix, iy))) if self.n else 0.0

    def moved_px(self, gray) -> tuple[float, float]:
        """Verschiebung seit `remember`: genau für kleine Bewegungen, und grob aus der Änderung aller Punkte."""
        if self.n < 100:
            return np.inf, np.inf
        e = self._patch(gray, *self.at) - self.value
        e = e - np.median(e)  # Belichtungsautomatik
        mid = float(np.median(np.abs(e)))
        g = (1 / (1 + (e / (1.5 * (1.4826 * mid + 1.0))) ** 2) ** 2)[:, None]
        d = np.linalg.solve((self.J * g).T @ self.J + 1e-3 * np.eye(3), -(self.J * g).T @ e)
        return float(np.linalg.norm(d) * self.ref.f), mid / max(self.slope, 1e-9)

    def still(self, gray) -> bool:
        fine, coarse = self.moved_px(gray)
        return fine <= self.FINE_PX and coarse <= self.COARSE_PX


class MotionTracker:
    """Kameradrehung über ein ganzes Video, etwa zehnmal je Sekunde.

    Voll gemessen wird nur, wenn sich etwas bewegt hat, und sonst einmal je Sekunde; dazwischen genügt `StillCheck`. Solange die
    Kamera steht, zählen alle Messungen dieser Zeit gemeinsam: Läuft jemand dicht vor der Kamera vorbei, liegt eine einzelne bis zu
    10 Pixel daneben und passt dann auch schlechter zum Bezugsbild."""

    STILL_PX = 1.0  # so wenig gilt als unbewegt; dann bleibt die Auswertung unverändert
    SETTLED = 5  # so viele volle Messungen braucht es nach einer Bewegung, erst dann genügt die Probe
    TOGETHER_S = 10  # so lange zählt eine Messung mit, falls sich das Handy unmerklich langsam neigt
    WORSE = 0.05  # Ähnlichkeit; wer mehr unter der besten liegt, hatte etwas vor der Kamera
    AGREE_PX = 0.5

    def __init__(self, reference: MotionReference, fps: float, always_full: bool = False, lines=None):
        """lines(gray, w) -> bool: Liegen bei dieser Drehung die Platzlinien richtig? Damit findet er den Platz auch wieder, wenn sich
        das Licht stark geändert hat; siehe `lines_fit`."""
        self.ref, self.fps, self.always_full, self.lines = reference, fps, always_full, lines
        self.every = max(1, round(fps / 10))
        self.w = np.zeros(3)
        self.measured: list[tuple[int, np.ndarray]] = []
        self.full = 0  # so oft wurde voll gemessen
        self._lost = 0
        self._check = StillCheck(reference)
        self._calm: list[tuple[int, np.ndarray, float]] = []  # volle Messungen seit der letzten Bewegung
        self._agrees = False  # passte die letzte zu den anderen?

    def feed(self, i: int, gray) -> np.ndarray:
        """Bild i ansehen; gibt die aktuelle Drehung zurück. Unklare Bilder ändern nichts."""
        if i % self.every:
            return self.w
        still = not self.always_full and not self._lost and bool(self._calm) and self._check.still(gray)
        if still and self._agrees and len(self._calm) >= self.SETTLED and i - self._calm[-1][0] < self.fps:
            self.measured.append((i, self.w))
            return self.w
        self.full += 1
        gray = np.asarray(gray, float)
        w, s = self.ref.refine(gray, self.w, LEVELS[1:] if not self._lost else LEVELS)
        found = self._found(gray, w, s)
        if not found and self._lost % 5 == 0:  # Ruck: überall suchen, aber höchstens zweimal je Sekunde
            w, s = self.ref.locate(gray, self.w)
            found = self._found(gray, w, s)
        if not found:
            self._lost += 1
            return self.w
        self._lost = 0
        self._calm = [m for m in self._calm if i - m[0] <= self.TOGETHER_S * self.fps] if still else []
        self._calm.append((i, w, s))
        best = max(m[2] for m in self._calm)
        self.w = np.median([m[1] for m in self._calm if m[2] >= best - self.WORSE], 0)
        self._agrees = shift_px(relative(self.w, w), self.ref.f, self.ref.w, self.ref.h) <= self.AGREE_PX
        self.measured.append((i, self.w))
        if not self.always_full:
            self._check.remember(gray, self.w)
        return self.w

    def _found(self, gray, w, s) -> bool:
        return s >= MATCH or (s >= DOUBT and self.lines is not None and bool(self.lines(gray, w)))

    def per_frame(self, n: int) -> Optional[np.ndarray]:
        """Geglättete Drehung je Bild (n x 3); None, wenn die Kamera stillstand. Der Median erhält Rucke als Stufe."""
        if not self.measured:
            return None
        t = np.array([i for i, _ in self.measured])
        W = np.array([w for _, w in self.measured])
        S = np.array([np.median(W[np.abs(t - a) <= 0.25 * self.fps], 0) for a in t])
        if max(shift_px(q, self.ref.f, self.ref.w, self.ref.h) for q in S) < self.STILL_PX:
            return None
        b = np.clip(np.searchsorted(t, np.arange(n)), 1, len(t) - 1) if len(t) > 1 else np.zeros(n, int)
        near = b - (np.arange(n) - t[b - 1] <= t[b] - np.arange(n)) if len(t) > 1 else b  # nächstgelegene Messung
        return S[near]


def stabilize(uv: np.ndarray, ws: np.ndarray, focal: float, width: int, height: int) -> np.ndarray:
    """Entzerrte Ballspur (ein Punkt je Bild) in die kalibrierte Stellung zurückrechnen."""
    out, ok = np.array(uv, float), ~np.isnan(uv[:, 0])
    if ok.any():
        out[ok] = rotate_points(out[ok], -np.asarray(ws)[ok], focal, width, height)
    return out


def jumps(ws: np.ndarray, focal: float, width: int, height: int, fps: float, min_px: float = 5.0) -> list[tuple[int, float]]:
    """Stellen, an denen sich die Kamera binnen 1 s um mindestens min_px bewegt hat: (Bild, Pixel)."""
    d = max(1, round(fps / 2))
    s = np.array([shift_px(relative(ws[max(0, i - d)], ws[min(len(ws) - 1, i + d)]), focal, width, height) for i in range(0, len(ws), max(1, d // 4))])
    out, i, step = [], 0, max(1, d // 4)
    while i < len(s):
        if s[i] < min_px:
            i += 1
            continue
        k = i
        while k + 1 < len(s) and s[k + 1] >= min_px:
            k += 1
        m = i + int(np.argmax(s[i : k + 1]))
        out.append((m * step, float(s[m])))
        i = k + 1
    return out


def line_mismatch(lines: list[tuple[int, float]], n: int, fps: float) -> list[tuple[int, int]]:
    """Abschnitte (erstes, letztes Bild) von mindestens 5 s, in denen die Linien nicht mehr zum Platz passen: Die Kamera
    wurde dort versetzt, nicht nur gedreht. Verglichen wird mit dem übrigen Video, denn blasse Linien drücken alle Werte."""
    if len(lines) < 5:
        return []
    t, c = [int(i) for i, _ in lines], np.array([v for _, v in lines])
    good = np.sort(c)[3 * (len(c) - 1) // 4]
    if good < 0.35:  # Linien im einzelnen Bild kaum zu sehen: keine Aussage
        return []
    p = np.pad(c, 1, mode="edge")
    bad = np.median(np.stack([p[:-2], p[1:-1], p[2:]]), 0) < 0.5 * good  # ein Spieler auf der Linie stört nicht
    out, i = [], 0
    while i < len(bad):
        if not bad[i]:
            i += 1
            continue
        k = i
        while k + 1 < len(bad) and bad[k + 1]:
            k += 1
        a = 0 if i == 0 else (t[i - 1] + t[i]) // 2
        b = n - 1 if k == len(bad) - 1 else (t[k] + t[k + 1]) // 2
        if b - a >= 5 * fps:
            out.append((a, b))
        i = k + 1
    return out
