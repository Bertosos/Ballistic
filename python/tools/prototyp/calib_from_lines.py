"""Kalibrierung aus gefitteten Platzlinien: Schnittpunkte → Platzpunkte → calib.json.

Aufruf: calib_from_lines.py lines.json W H calib.json [--lens lens.json] [--net net.json]
Nimmt alle Schnittpunkte, deren beide Linien in lines.json stehen (mind. 4), und meldet
Reprojektionsfehler und geschätzte Kamera-Position. Mit --lens werden die Punkte vorher entzerrt.

--net net.json: Bildpunkte am Netz (post_left_top/bottom, post_right_top/bottom, net_center_top).
Damit wird die Kamera zusätzlich mit **freiem Hauptpunkt** an Boden- und Netzpunkte gefittet und als
camera.json neben calib.json gespeichert (pipeline.py nimmt sie dann statt der Kamera aus der Homographie).
Nötig bei Videoausschnitten (Zoom/Crop), deren Bildmitte nicht die optische Achse ist – erkennbar daran,
dass Linien aus calib.json im Kontrollbild verdreht neben den echten liegen."""
import argparse, json, os, sys
import numpy as np

_h = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(_h, '..', '..')); sys.path.insert(0, _h)
from ballistic.io import Calibration
from ballistic.camera import Camera
from ballistic.court import COURT_KEYPOINTS, DOUBLES_HALF_WIDTH

PAIRS = {  # Platzpunkt: (Querlinie, Längslinie)
    'near_left_doubles': ('near_baseline', 'left_doubles'), 'near_left_singles': ('near_baseline', 'left_singles'),
    'near_right_singles': ('near_baseline', 'right_singles'), 'near_right_doubles': ('near_baseline', 'right_doubles'),
    'near_service_left': ('near_service', 'left_singles'), 'near_service_T': ('near_service', 'center_near'),
    'near_service_right': ('near_service', 'right_singles'),
    'far_service_left': ('far_service', 'left_singles'), 'far_service_right': ('far_service', 'right_singles'),
    'far_left_doubles': ('far_baseline', 'left_doubles'), 'far_left_singles': ('far_baseline', 'left_singles'),
    'far_right_singles': ('far_baseline', 'right_singles'), 'far_right_doubles': ('far_baseline', 'right_doubles'),
}
POST_X = DOUBLES_HALF_WIDTH + 0.914  # Netzpfosten 0,914 m außerhalb der Doppel-Seitenlinie
NET_3D = {'post_left_top': (-POST_X, 0, 1.07), 'post_left_bottom': (-POST_X, 0, 0),
          'post_right_top': (POST_X, 0, 1.07), 'post_right_bottom': (POST_X, 0, 0), 'net_center_top': (0, 0, 0.914)}


def intersect(l1, l2):
    """Schnittpunkt zweier Geraden (je p1, p2) in homogenen Koordinaten."""
    h = lambda p: np.array([p[0], p[1], 1.0])
    g1 = np.cross(h(l1['p1']), h(l1['p2'])); g2 = np.cross(h(l2['p1']), h(l2['p2']))
    x = np.cross(g1, g2)
    return x[:2] / x[2]


def fit_camera_free_pp(cam0, X, U):
    """Lochkamera (quadratische Pixel, keine Schräge) mit freiem Hauptpunkt an 3D-/Bildpunkte fitten."""
    from scipy.optimize import least_squares
    from scipy.spatial.transform import Rotation as Rot
    W, H = cam0.width, cam0.height

    def make(p):
        R = Rot.from_rotvec(p[3:6]).as_matrix()
        return Camera(np.array([[p[0], 0, p[1]], [0, p[0], p[2]], [0, 0, 1.0]]), R, -R @ p[6:9], W, H)

    p0 = np.r_[cam0.K[0, 0], W / 2, H / 2, Rot.from_matrix(cam0.R).as_rotvec(), cam0.center]
    r = least_squares(lambda p: (make(p).project(X) - U).ravel(), p0,
                      x_scale=np.r_[100, 50, 50, .1, .1, .1, 1, 1, 1])
    return make(r.x)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('lines'); ap.add_argument('W', type=int); ap.add_argument('H', type=int); ap.add_argument('out')
    ap.add_argument('--lens'); ap.add_argument('--net')
    a = ap.parse_args()
    L = json.load(open(a.lines, encoding='utf-8'))
    pts = {k: intersect(L[q], L[l]) for k, (q, l) in PAIRS.items() if q in L and l in L}
    lens = None
    if a.lens:
        from lens import Lens
        k = json.load(open(a.lens)); lens = Lens(k['k1'], k['k2'], a.W, a.H)
        pts = {n: lens.undistort(np.array([p]))[0] for n, p in pts.items()}
    cal = Calibration.from_points({k: tuple(map(float, v)) for k, v in pts.items()}, a.W, a.H)
    cal.save(a.out)
    reproj = cal.court.to_image(np.array([COURT_KEYPOINTS[n] for n in pts]))
    for (n, p), q in zip(pts.items(), reproj):
        print(f"{n:20s} Bild ({p[0]:7.1f}, {p[1]:6.1f})  Abweichung {np.hypot(*(q - p)):.1f} px")
    c = cal.camera.center
    print(f"{len(pts)} Punkte, Reprojektionsfehler (Homographie) max {cal.reprojection_error_px:.2f} px")
    print(f"Kamera aus Homographie (Hauptpunkt = Bildmitte): {abs(c[1]) - 11.885:.1f} m hinter der Grundlinie, "
          f"{c[2]:.2f} m hoch, seitlich {c[0]:+.1f} m, Bildwinkel {cal.camera.hfov_deg:.0f}°")
    X = np.array([list(COURT_KEYPOINTS[n]) + [0.0] for n in pts]); U = np.array(list(pts.values()))
    e0 = np.hypot(*(cal.camera.project(X) - U).T)
    print(f"  -> 3D-Kamera trifft die Platzpunkte mit max {e0.max():.1f} px (mittel {e0.mean():.1f} px)")
    print('gespeichert:', a.out)
    if not a.net:
        if e0.max() > 6:
            print("Achtung: 3D-Kamera passt schlecht – Videoausschnitt? Netzpunkte mit --net angeben.")
        return
    net = json.load(open(a.net, encoding='utf-8'))
    nn = [n for n in net if n in NET_3D]
    Un = np.array([net[n] for n in nn], float)
    if lens is not None: Un = lens.undistort(Un)
    X = np.r_[X, np.array([NET_3D[n] for n in nn], float)]; U = np.r_[U, Un]
    cam = fit_camera_free_pp(cal.camera, X, U)
    e = np.hypot(*(cam.project(X) - U).T)
    for n, ee in zip(list(pts) + nn, e):
        if ee > 2.5: print(f"   {n:22s} {ee:.1f} px")
    c = cam.center
    print(f"Kamera mit freiem Hauptpunkt ({cam.K[0, 2]:.0f}, {cam.K[1, 2]:.0f}): Fehler max {e.max():.1f} px, "
          f"mittel {e.mean():.1f} px über {len(U)} Punkte")
    print(f"  {abs(c[1]) - 11.885:.2f} m hinter der Grundlinie, {c[2]:.2f} m hoch, seitlich {c[0]:+.2f} m, "
          f"Bildwinkel {cam.hfov_deg:.0f}°")
    path = os.path.join(os.path.dirname(os.path.abspath(a.out)), 'camera.json')
    json.dump({'K': cam.K.tolist(), 'R': cam.R.tolist(), 't': cam.t.tolist(), 'width': a.W, 'height': a.H,
               'position_m': c.tolist(), 'reprojection_max_px': float(e.max()), 'reprojection_mean_px': float(e.mean())},
              open(path, 'w'), indent=1)
    print('gespeichert:', path)


if __name__ == '__main__':
    main()
