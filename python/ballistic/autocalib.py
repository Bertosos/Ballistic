"""Kalibrierung aus einem Standbild ohne Spieler: Kamera + Objektiv an die Platzlinien anpassen.

Eingabe sind mindestens 5 grob angetippte Linienkreuzungen (±10 px genügen). Danach:
1. Kamera (Brennweite, Lage, Position) an die groben Punkte anpassen.
2. Entlang jeder Platzlinie quer nach der hellen Linie suchen (Subpixel).
3. Kamera und Objektiv gemeinsam an alle gefundenen Linienpunkte anpassen; 2-3 wiederholen,
   mit immer engerem Suchband. Ausreißer (Netzpfosten, Schatten) werden abgewertet.

ITF-Maße gelten für die Außenkanten, gefunden wird aber die Linienmitte. Deshalb werden die
Linien hier um die halbe Linienbreite nach innen gelegt; sonst wäre jede In/Out-Entscheidung
um einige Zentimeter verschoben.
Nur numpy, damit es 1:1 nach Kotlin portiert werden kann.
"""
from __future__ import annotations

from dataclasses import dataclass

import numpy as np

from .camera import Camera
from .court import COURT_KEYPOINTS, DOUBLES_HALF_WIDTH, HALF_LENGTH, SERVICE_LINE_Y, SINGLES_HALF_WIDTH, find_homography
from .lens import Lens
from .physics import _levenberg_marquardt

LINE_WIDTH = 0.05
MIN_COVERAGE = 0.55  # an 9 Videos gemessen: richtige Kalibrierungen 0,61-0,94, falsche höchstens 0,44


def center_lines(line_width: float = LINE_WIDTH, baseline_width: float = LINE_WIDTH):
    """Linienmitten als Segmente (x0, y0, x1, y1) in Metern."""
    h, hb = line_width / 2, baseline_width / 2
    d, s, l, sv = DOUBLES_HALF_WIDTH - h, SINGLES_HALF_WIDTH - h, HALF_LENGTH - hb, SERVICE_LINE_Y - h
    out = {}
    for name, sg in (("near", -1), ("far", 1)):
        out[f"{name}_baseline"] = (-d, sg * l, d, sg * l)
        out[f"{name}_service"] = (-s, sg * sv, s, sg * sv)
        out[f"{name}_center"] = (0.0, 0.0, 0.0, sg * sv)
        for side, sx in (("left", -1), ("right", 1)):
            out[f"{name}_{side}_singles"] = (sx * s, 0.0, sx * s, sg * l)
            out[f"{name}_{side}_doubles"] = (sx * d, 0.0, sx * d, sg * l)
    return out


def _rot(w):
    th = float(np.linalg.norm(w))
    if th < 1e-12:
        return np.eye(3)
    k = np.asarray(w) / th
    K = np.array([[0, -k[2], k[1]], [k[2], 0, -k[0]], [-k[1], k[0], 0]])
    return np.eye(3) + np.sin(th) * K + (1 - np.cos(th)) * K @ K


@dataclass
class CalibrationFit:
    camera: Camera
    lens: Lens
    rms_px: float  # Abstand der verwendeten Linienpunkte zur angepassten Linie
    n_points: int
    per_line: dict[str, tuple[int, float]]  # Linie -> (Anzahl Punkte, mittlerer Fehler px)
    coverage: float  # Anteil der sichtbaren Linienstücke, unter denen auf 1,5 px genau eine helle Linie liegt

    @property
    def ok(self) -> bool:
        """False: Die Linien liegen vermutlich neben dem echten Platz. rms_px allein verrät das nicht,
        denn es zählt nur die Punkte, die zufällig nahe genug liegen."""
        return self.coverage >= MIN_COVERAGE

    def keypoints(self) -> dict[str, tuple[float, float]]:
        """Entzerrte Bildlage aller Linienkreuzungen (Außenkanten) für Calibration.from_points."""
        uv = self.camera.project(np.array(list(COURT_KEYPOINTS.values())))
        return {n: (float(u), float(v)) for n, (u, v) in zip(COURT_KEYPOINTS, uv)}


def _bilinear(img, uv):
    h, w = img.shape
    u, v = np.clip(uv[..., 0], 0, w - 1.001), np.clip(uv[..., 1], 0, h - 1.001)
    x, y = u.astype(int), v.astype(int)
    a, b = u - x, v - y
    return (img[y, x] * (1 - a) + img[y, x + 1] * a) * (1 - b) + (img[y + 1, x] * (1 - a) + img[y + 1, x + 1] * a) * b


def _find_line_points(gray, cam, lens, seg, band, step_px=12.0, min_contrast=10.0):
    """Punkte auf der hellen Linie nahe der vorhergesagten Lage (Originalpixel) und Anzahl der Suchstellen."""
    x0, y0, x1, y1 = seg
    s = np.linspace(0.02, 0.98, 400)
    X = np.c_[x0 + s * (x1 - x0), y0 + s * (y1 - y0)]
    ideal = cam.project(X[cam.depth(X) > 0.5])
    uv = lens.distort(ideal)
    # Weit außerhalb des Bilds ist das Objektivmodell nicht umkehrbar und liefert beliebige Punkte
    uv = uv[np.linalg.norm(lens.undistort(uv) - ideal, axis=1) < 1.0]
    if len(uv) < 5:
        return np.zeros((0, 2)), 0
    arc = np.r_[0, np.cumsum(np.linalg.norm(np.diff(uv, axis=0), axis=1))]
    q = np.arange(0, arc[-1], step_px)
    if len(q) < 3:
        return np.zeros((0, 2)), 0
    p = np.c_[np.interp(q, arc, uv[:, 0]), np.interp(q, arc, uv[:, 1])]
    d = np.gradient(p, axis=0)
    d /= np.linalg.norm(d, axis=1, keepdims=True)
    n = np.c_[-d[:, 1], d[:, 0]]
    h, w = gray.shape
    m = band + 6
    ok = (p[:, 0] > m) & (p[:, 0] < w - m) & (p[:, 1] > m) & (p[:, 1] < h - m)
    p, n = p[ok], n[ok]
    if not len(p):
        return np.zeros((0, 2)), 0
    off = np.arange(-band - 5, band + 5.01, 0.5)
    prof = _bilinear(gray, p[:, None, :] + off[None, :, None] * n[:, None, :])
    out = []
    k = 10  # 5 px: Linie muss heller sein als BEIDE Seiten (Kanten zählen nicht)
    for i in range(len(p)):
        pr = prof[i]
        ridge = pr[k:-k] - np.maximum(pr[: -2 * k], pr[2 * k :])
        j = int(np.argmax(ridge))
        if ridge[j] < min_contrast:
            continue
        c = j + k
        lo, hi = max(0, c - 6), min(len(pr), c + 7)
        base = max(pr[lo], pr[hi - 1])
        wgt = np.clip(pr[lo:hi] - base, 0, None)
        if wgt.sum() <= 0:
            continue
        out.append(p[i] + (wgt @ off[lo:hi] / wgt.sum()) * n[i])
    return np.array(out).reshape(-1, 2), len(p)


def calibrate_from_lines(
    gray: np.ndarray,
    rough: dict[str, tuple[float, float]],
    fit_lens: bool = True,
    line_width: float = LINE_WIDTH,
    baseline_width: float = LINE_WIDTH,
    bands=(10, 6, 4, 4, 4),
) -> CalibrationFit:
    gray = np.asarray(gray, float)
    h, w = gray.shape
    names = [n for n in rough if n in COURT_KEYPOINTS]
    if len(names) < 5:
        raise ValueError("mindestens 5 bekannte Linienkreuzungen antippen")
    XY = np.array([COURT_KEYPOINTS[n] for n in names])
    UV = np.array([rough[n] for n in names], float)
    try:
        cam0 = Camera.from_ground_homography(find_homography(XY, UV), w, h)
    except ValueError:
        cam0 = Camera.look_at((0, -HALF_LENGTH - 7, 3), (0, 0, 0), 75, w, h)
    R0, C0, f0 = cam0.R, cam0.center, cam0.focal_px

    def unpack(x):
        f = f0 * np.exp(x[0])
        K = np.array([[f, 0, w / 2], [0, f, h / 2], [0, 0, 1.0]])
        R = _rot(x[1:4]) @ R0
        return Camera(K, R, -R @ (C0 + x[4:7]), w, h), Lens(x[7], x[8], w, h)

    def full(x):
        return np.r_[x, np.zeros(9 - len(x))]

    def r_points(x):
        cam, _ = unpack(full(x))
        return np.r_[(cam.project(XY) - UV).ravel(), x[4:7] * 0.01]

    x = _levenberg_marquardt(r_points, np.zeros(7), iters=60)
    x = full(x)
    segs = center_lines(line_width, baseline_width)
    n_par = 9 if fit_lens else 7
    for it, band in enumerate(bands):
        cam, lens = unpack(x)
        found = {n: _find_line_points(gray, cam, lens, s, band) for n, s in segs.items()}
        obs = {n: p for n, (p, _) in found.items() if len(p) >= 4}
        if len(obs) < 5:
            raise ValueError("zu wenige Platzlinien im Bild gefunden - Eckpunkte prüfen")
        # jede Linie gleich gewichten, sonst dominieren die langen nahen Linien
        wl = {n: 1.0 / np.sqrt(len(p)) for n, p in obs.items()}
        scale = max(1.0, band / 4)

        def line_dist(xf):
            cam, lens = unpack(xf)
            ds = {}
            for n, p in obs.items():
                a, b = cam.project(np.array(segs[n]).reshape(2, 2))
                t = (b - a) / np.linalg.norm(b - a)
                e = lens.undistort(p) - a
                ds[n] = e[:, 0] * -t[1] + e[:, 1] * t[0]
            return ds

        def resid(xp):
            ds = line_dist(full(xp))
            # Cauchy-artig gedämpft: Ausreißer ziehen kaum
            r = [np.sign(d) * scale * np.sqrt(np.log1p((d / scale) ** 2)) * wl[n] for n, d in ds.items()]
            return np.r_[np.concatenate(r), xp[7:] * 0.05]

        x = full(_levenberg_marquardt(resid, x[:n_par], iters=60))
    ds = line_dist(x)
    alld = np.concatenate(list(ds.values()))
    use = np.abs(alld) < 3.0
    cam, lens = unpack(x)
    per = {n: (len(d), float(np.median(np.abs(d)))) for n, d in ds.items()}
    coverage = float((np.abs(alld) < 1.5).sum() / max(1, sum(k for _, k in found.values())))
    return CalibrationFit(cam, lens, float(np.sqrt(np.mean(alld[use] ** 2))), int(use.sum()), per, coverage)
