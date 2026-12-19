"""Bildreihen zum Markieren von Schlägen/Aufsprüngen (Prüfdatensatz).

Aufruf: label_sheet.py video.mp4 spur.npy out.png F1 F2 ... [--span 4] [--crop 140] [--zoom 1.5]
Je Kandidat F eine Zeile mit den Bildern F-span … F+span, jeweils ein Ausschnitt um die Ballposition aus
spur.npy (N x ≥2, NaN = kein Ball; Lücken werden mit der nächsten bekannten Position gefüllt).
Gelber Kreis = erkannte Ballposition im jeweiligen Bild."""
import argparse
import cv2, numpy as np


def center_at(track, f, fallback):
    for d in range(0, 12):
        for g in (f - d, f + d):
            if 0 <= g < len(track) and not np.isnan(track[g, 0]):
                return track[g, :2]
    return fallback


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('video'); ap.add_argument('track'); ap.add_argument('out'); ap.add_argument('frames', nargs='+', type=int)
    ap.add_argument('--span', type=int, default=4); ap.add_argument('--crop', type=int, default=140)
    ap.add_argument('--zoom', type=float, default=1.5)
    ap.add_argument('--at', help='x,y: Ausschnitt fest an dieser Bildstelle statt an der Ballposition')
    a = ap.parse_args()
    tr = np.load(a.track); cap = cv2.VideoCapture(a.video); W, H = int(cap.get(3)), int(cap.get(4))
    # Fortlaufend lesen: Springen per CAP_PROP_POS_FRAMES landet bei H.264 teils ein Bild daneben
    need = {f for F in a.frames for f in range(F - a.span, F + a.span + 1)}
    frames, i = {}, 0
    while i <= max(need):
        ok, img = cap.read()
        if not ok: break
        if i in need: frames[i] = img
        i += 1
    s = int(a.crop * a.zoom); rows = []
    for F in a.frames:
        c = np.array([float(v) for v in a.at.split(',')]) if a.at else center_at(tr, F, np.array([W / 2, H / 2]))
        x0 = int(np.clip(c[0] - a.crop / 2, 0, W - a.crop)); y0 = int(np.clip(c[1] - a.crop / 2, 0, H - a.crop))
        tiles = []
        for f in range(F - a.span, F + a.span + 1):
            img = frames.get(f)
            tile = np.zeros((a.crop, a.crop, 3), np.uint8) if img is None else img[y0:y0 + a.crop, x0:x0 + a.crop].copy()
            if 0 <= f < len(tr) and not np.isnan(tr[f, 0]):
                cv2.circle(tile, (int(tr[f, 0]) - x0, int(tr[f, 1]) - y0), 9, (0, 255, 255), 1, cv2.LINE_AA)
            tile = cv2.resize(tile, (s, s), interpolation=cv2.INTER_CUBIC)
            cv2.putText(tile, str(f), (4, 16), 0, 0.5, (0, 0, 0), 3); cv2.putText(tile, str(f), (4, 16), 0, 0.5, (255, 255, 255), 1)
            if f == F: cv2.rectangle(tile, (0, 0), (s - 1, s - 1), (0, 0, 255), 2)
            tiles.append(tile)
        rows.append(np.hstack(tiles))
    cv2.imwrite(a.out, np.vstack(rows)); print('Bildreihen:', a.out, len(rows), 'Zeilen')


if __name__ == '__main__':
    main()
