#!/usr/bin/env python3
"""Kamera-Aufstellung prüfen: Sieht die Kamera alle Linien? Wie genau sind
In/Out-Entscheidungen an welcher Stelle? Wie weit fliegt der Ball pro Frame?

Beispiele:
    python tools/setup_check.py                       # Standard: 3 m hoch, 6 m hinter der Grundlinie
    python tools/setup_check.py --height 4 --behind 4 --hfov 105   # Ultraweitwinkel (0.6x)
    python tools/setup_check.py --compare             # Tabelle typischer Aufstellungen
    python tools/setup_check.py --png map.png         # Genauigkeitskarte als Bild (braucht opencv)
"""
from __future__ import annotations

import argparse
import os
import sys

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from ballistic.camera import Camera, ground_error_jacobian  # noqa: E402
from ballistic.court import BALL_RADIUS, COURT_KEYPOINTS, HALF_LENGTH, SERVICE_LINE_Y, SINGLES_HALF_WIDTH  # noqa: E402

# Galaxy S23 Hauptkamera: 23-24 mm KB-äquivalent -> ~74° horizontal (4:3).
# Im 16:9-Video mit Bildstabilisierung eher ~68-70°. Ultraweitwinkel 13 mm -> ~105°.
LENSES = {"main": 70.0, "ultrawide": 105.0}

PROBE_POINTS = {
    "nahe Grundlinie Mitte": (0.0, -HALF_LENGTH),
    "nahe Aufschlaglinie": (0.0, -SERVICE_LINE_Y),
    "nahe Seitenlinie (Mitte Feld)": (SINGLES_HALF_WIDTH, -SERVICE_LINE_Y / 2 - 3),
    "ferne Aufschlaglinie": (0.0, SERVICE_LINE_Y),
    "ferne Seitenlinie (Mitte Feld)": (SINGLES_HALF_WIDTH, SERVICE_LINE_Y / 2 + 3),
    "ferne Grundlinie Mitte": (0.0, HALF_LENGTH),
    "ferne Grundlinie Ecke": (SINGLES_HALF_WIDTH, HALF_LENGTH),
}


def make_camera(height: float, behind: float, offset: float, hfov: float, width: int, height_px: int) -> Camera:
    pos = [offset, -HALF_LENGTH - behind, height]
    # Blick so, dass nahe und ferne Grundlinie gleichmäßig im Bild liegen
    target = [0.0, 2.0, 0.0]
    return Camera.look_at(pos, target, hfov, width, height_px)


def check(cam: Camera, fps: float, shutter: float, detect_px: float = 1.0) -> dict:
    kp = np.array(list(COURT_KEYPOINTS.values()))
    vis = cam.is_visible(kp, margin_px=10)
    missing = [n for n, v in zip(COURT_KEYPOINTS, vis) if not v]
    rows = []
    for name, xy in PROBE_POINTS.items():
        J = ground_error_jacobian(cam, xy)
        # Fehler längs (y) bzw. quer (x) zum Platz bei detect_px Pixel Messfehler
        err_y = detect_px * np.hypot(J[1, 0], J[1, 1])
        err_x = detect_px * np.hypot(J[0, 0], J[0, 1])
        uv = cam.project([[xy[0], xy[1], BALL_RADIUS]])
        bias = np.linalg.norm(cam.backproject_to_height(uv, 0.0)[0] - np.array(xy))
        d = float(cam.depth([[xy[0], xy[1], 0.0]])[0])
        ball_px = 2 * BALL_RADIUS * cam.focal_px / d
        rows.append((name, err_x, err_y, bias, ball_px, d))
    v = 180 / 3.6
    return {
        "missing": missing,
        "rows": rows,
        "per_frame_m": v / fps,
        "blur_m": v * shutter,
    }


def print_report(cam: Camera, fps: float, shutter: float, detect_px: float) -> None:
    r = check(cam, fps, shutter, detect_px)
    c = cam.center
    print(f"Kamera: x={c[0]:.1f} m, {abs(c[1]) - HALF_LENGTH:.1f} m hinter der Grundlinie, {c[2]:.1f} m hoch, "
          f"HFOV {cam.hfov_deg:.0f}°, {cam.width}x{cam.height}")
    if r["missing"]:
        print("  ⚠ Nicht im Bild:", ", ".join(r["missing"]))
    else:
        print("  ✓ Alle Linienkreuzungen im Bild")
    print(f"  Fehler pro {detect_px:g} px Balldetektion (quer / längs), Ballgröße, Entfernung:")
    for name, ex, ey, bias, bpx, d in r["rows"]:
        print(f"    {name:32s} quer {ex * 100:5.1f} cm  längs {ey * 100:6.1f} cm   "
              f"Ball {bpx:4.1f} px  {d:5.1f} m   (ohne Höhenkorrektur +{bias * 100:4.0f} cm)")
    print(f"  180-km/h-Ball: {r['per_frame_m'] * 100:.0f} cm pro Frame bei {fps:g} fps, "
          f"Bewegungsunschärfe {r['blur_m'] * 100:.1f} cm bei 1/{1 / shutter:.0f} s")


def compare(fps: float, shutter: float, detect_px: float) -> None:
    setups = [
        ("Stativ 1,5 m, 6 m hinter GL, Hauptkamera", 1.5, 6, "main", 1920),
        ("Zaun 3 m, 6 m hinter GL, Hauptkamera", 3.0, 6, "main", 1920),
        ("Zaun 3 m, 6 m hinter GL, Ultraweit", 3.0, 6, "ultrawide", 1920),
        ("Zaun 3 m, 8 m hinter GL, Hauptkamera", 3.0, 8, "main", 1920),
        ("Zaun 4,5 m (Stange), 6 m, Hauptkamera", 4.5, 6, "main", 1920),
        ("Zaun 3 m, 6 m hinter GL, Hauptkamera 4K", 3.0, 6, "main", 3840),
    ]
    print("| Aufstellung | alle Linien sichtbar | ferne GL längs | ferne GL quer | nahe GL längs | Ball an ferner GL |")
    print("|---|---|---|---|---|---|")
    for name, h, b, lens, w in setups:
        cam = make_camera(h, b, 0.0, LENSES[lens], w, w * 9 // 16)
        r = check(cam, fps, shutter, detect_px)
        rows = {n: (ex, ey, bpx) for n, ex, ey, _, bpx, _ in r["rows"]}
        far = rows["ferne Grundlinie Mitte"]
        near = rows["nahe Grundlinie Mitte"]
        ok = "ja" if not r["missing"] else f"nein ({len(r['missing'])} fehlen)"
        print(f"| {name} | {ok} | {far[1] * 100:.0f} cm | {far[0] * 100:.1f} cm | {near[1] * 100:.1f} cm | {far[2]:.1f} px |")


def write_png(cam: Camera, path: str, detect_px: float) -> None:
    import cv2

    scale = 30  # px pro Meter
    W, H = int(13 * scale), int(27 * scale)
    img = np.zeros((H, W, 3), np.uint8)
    xs = np.linspace(-6.5, 6.5, W // 3)
    ys = np.linspace(-13.5, 13.5, H // 3)
    for y in ys:
        for x in xs:
            J = ground_error_jacobian(cam, (x, y))
            e = detect_px * np.hypot(J[1, 0], J[1, 1]) * 100  # cm längs
            v = int(np.clip(e / 40 * 255, 0, 255))
            color = cv2.applyColorMap(np.array([[v]], np.uint8), cv2.COLORMAP_TURBO)[0, 0].tolist()
            px, py = int((x + 6.5) * scale), int((13.5 - y) * scale)
            cv2.rectangle(img, (px - 2, py - 2), (px + 2, py + 2), color, -1)
    from ballistic.court import COURT_LINES

    for (x0, y0), (x1, y1) in COURT_LINES:
        p0 = (int((x0 + 6.5) * scale), int((13.5 - y0) * scale))
        p1 = (int((x1 + 6.5) * scale), int((13.5 - y1) * scale))
        cv2.line(img, p0, p1, (255, 255, 255), 1)
    cv2.putText(img, "Laengsfehler/px: blau 0 .. rot 40 cm", (5, 15), cv2.FONT_HERSHEY_SIMPLEX, 0.4, (255, 255, 255), 1)
    cv2.putText(img, "Kamera", (W // 2 - 25, H - 5), cv2.FONT_HERSHEY_SIMPLEX, 0.4, (255, 255, 255), 1)
    cv2.imwrite(path, img)
    print("Karte gespeichert:", path)


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--height", type=float, default=3.0, help="Kamerahöhe [m]")
    ap.add_argument("--behind", type=float, default=6.0, help="Abstand hinter der Grundlinie [m]")
    ap.add_argument("--offset", type=float, default=0.0, help="seitlicher Versatz von der Mittellinie [m]")
    ap.add_argument("--hfov", type=float, default=LENSES["main"], help="horizontaler Bildwinkel [°]")
    ap.add_argument("--width", type=int, default=1920)
    ap.add_argument("--fps", type=float, default=60)
    ap.add_argument("--shutter", type=float, default=1 / 1000)
    ap.add_argument("--detect-px", type=float, default=1.0, help="angenommener Detektionsfehler [px]")
    ap.add_argument("--compare", action="store_true")
    ap.add_argument("--png")
    a = ap.parse_args()
    if a.compare:
        compare(a.fps, a.shutter, a.detect_px)
        return
    cam = make_camera(a.height, a.behind, a.offset, a.hfov, a.width, a.width * 9 // 16)
    print_report(cam, a.fps, a.shutter, a.detect_px)
    if a.png:
        write_png(cam, a.png, a.detect_px)


if __name__ == "__main__":
    main()
