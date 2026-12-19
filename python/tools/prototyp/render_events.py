"""Kontrollvideo zu rally_events.py: Ballspur, erkannte Schläge/Aufsprünge mit Fehlerband und Stufe,
auf Wunsch mit Vergleich gegen die Markierungen des Prüfdatensatzes.

Aufruf: render_events.py video fps out.mp4 --teil ordner[@lo-hi] [--teil ...] [--truth pruefdaten.json ...]
        [--width 1280] [--start N] [--end N]
--teil   Ordner mit camera.json/calib.json, events_neu.json und uv_clean.npy (Ausgaben von rally_events.py);
         @lo-hi = Bildbereich, für den dieser Ordner gilt (z. B. zwei Kamerastellungen in einem Video).
--truth  Markierungen (pruefdaten/*.json): erkannte Ereignisse werden als richtig / falsche Klasse / Fehlalarm
         gekennzeichnet, nicht erkannte als verpasst – mit derselben Zuordnung wie eval_events.py.
Am Ende: Tafel mit Trefferquoten je Prüfdatei und der Schlagliste."""
import argparse, json, os, shutil, subprocess, sys
import cv2
import numpy as np

_h = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(_h, '..', '..')); sys.path.insert(0, _h)
from ballistic.camera import Camera
from ballistic.io import Calibration
from ballistic.court import COURT_LINES, Side, call_ball, half_court
from eval_events import load_events, match, score

STUFE_FARBE = {'gemessen': (80, 220, 80), 'geschätzt': (0, 215, 255), 'unsicher': (0, 140, 255), 'unbekannt': (170, 170, 170)}
SEITE = {'near': 'vorn', 'far': 'hinten'}


def ascii_de(s):
    return (s.replace('ä', 'ae').replace('ö', 'oe').replace('ü', 'ue').replace('Ä', 'Ae').replace('Ö', 'Oe')
            .replace('Ü', 'Ue').replace('ß', 'ss').replace('Ø', 'O').replace('±', '+-'))


def put(img, txt, org, col=(255, 255, 255), s=0.6, th=2):
    txt = ascii_de(txt); x, y = org
    for dx, dy in ((-2, 0), (2, 0), (0, -2), (0, 2), (-1, -1), (1, 1), (-1, 1), (1, -1)):  # Rand mit gleicher Laufweite
        cv2.putText(img, txt, (x + dx, y + dy), cv2.FONT_HERSHEY_SIMPLEX, s, (0, 0, 0), th, cv2.LINE_AA)
    cv2.putText(img, txt, org, cv2.FONT_HERSHEY_SIMPLEX, s, col, th, cv2.LINE_AA)


def box(img, x0, y0, x1, y1, alpha=0.5):
    ov = img.copy(); cv2.rectangle(ov, (x0, y0), (x1, y1), (0, 0, 0), -1)
    return cv2.addWeighted(ov, alpha, img, 1 - alpha, 0)


def load_camera(D):
    cal = Calibration.load(os.path.join(D, 'calib.json')); cam = cal.camera
    if os.path.exists(os.path.join(D, 'camera.json')):
        c = json.load(open(os.path.join(D, 'camera.json')))
        cam = Camera(np.array(c['K']), np.array(c['R']), np.array(c['t']), c['width'], c['height'])
    return cam


def load_teil(spec, n_frames):
    D, rng = (spec.split('@') + [''])[:2]
    lo, hi = (int(v) for v in rng.split('-')) if rng else (0, n_frames)
    ev = json.load(open(os.path.join(D, 'events_neu.json'), encoding='utf-8'))
    ev = [e for e in ev if lo <= e['frame'] < hi]
    uv = np.load(os.path.join(D, 'uv_clean.npy'))[:, :2]
    return dict(dir=D, lo=lo, hi=hi, cam=load_camera(D), ev=ev, uv=uv, name=os.path.basename(os.path.normpath(D)))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('video'); ap.add_argument('fps', type=float); ap.add_argument('out')
    ap.add_argument('--teil', action='append', required=True); ap.add_argument('--truth', action='append', default=[])
    ap.add_argument('--width', type=int, default=1280); ap.add_argument('--start', type=int, default=0)
    ap.add_argument('--end', type=int, default=-1)
    a = ap.parse_args()
    cap = cv2.VideoCapture(a.video); N = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
    W0, H0 = int(cap.get(3)), int(cap.get(4)); W = a.width; H = int(round(H0 * W / W0 / 2)) * 2; sc = W / W0
    teile = [load_teil(s, N) for s in a.teil]
    end = N if a.end < 0 else min(a.end, N)

    # Linien je Teil vorberechnen
    for T in teile:
        T['lines'] = []
        for (x0, y0), (x1, y1) in COURT_LINES:
            s3 = np.c_[np.linspace(x0, x1, 40), np.linspace(y0, y1, 40), np.zeros(40)]
            T['lines'].append((T['cam'].project(s3) * sc).astype(np.int32))

    # Vergleich mit Markierungen
    status = {}       # (teil-index, frame, kind) -> 'richtig' | 'falsche Klasse' | 'Fehlalarm'
    verpasst = []     # (frame, kind, seite)
    bewertet = []     # (lo, hi, ignore)
    tafeln = []
    for tp in a.truth:
        Tj = json.load(open(tp, encoding='utf-8'))
        lo, hi = Tj['range']; ign = [tuple(r) for r in Tj.get('ignore', [])]
        bewertet.append((lo, hi, ign))
        ti = next((k for k, T in enumerate(teile) if T['lo'] <= lo and hi <= T['hi']), None)
        if ti is None:
            print('Warnung: kein --teil deckt', tp, 'ab'); continue
        truth = load_events(tp, lo, hi, ign)
        pred_all = [(int(round(e['frame'])), e['kind']) for e in teile[ti]['ev']]
        pred = [p for p in pred_all if lo <= p[0] < hi and not any(x <= p[0] < y for x, y in ign)]
        tol = round(0.15 * Tj['fps']); m = match(truth, pred, tol); mt = {i: j for i, j in m}; mp = {j: i for i, j in m}
        for j, p in enumerate(pred):
            st = 'Fehlalarm' if j not in mp else ('richtig' if truth[mp[j]][1] == p[1] else 'falsche Klasse')
            status[(ti, p[0], p[1])] = st
        sides = {e['frame']: e.get('side') or e.get('player') for e in Tj['events']}
        for i, t in enumerate(truth):
            if i not in mt: verpasst.append((t[0], t[1], sides.get(t[0])))
        s = score(truth, pred, tol)
        tafeln.append((Tj.get('video', os.path.basename(tp)), lo, hi, s))

    def im_bewertet(f):
        return any(lo <= f < hi and not any(x <= f < y for x, y in ign) for lo, hi, ign in bewertet)

    ffmpeg = shutil.which('ffmpeg')
    if ffmpeg is None:
        import imageio_ffmpeg; ffmpeg = imageio_ffmpeg.get_ffmpeg_exe()
    p = subprocess.Popen([ffmpeg, '-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'bgr24', '-s', f'{W}x{H}',
                          '-r', str(a.fps), '-i', '-', '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '25',
                          '-pix_fmt', 'yuv420p', '-movflags', '+faststart', a.out], stdin=subprocess.PIPE)
    i = 0
    while i < end:
        ok, img = cap.read()
        if not ok: break
        if i < a.start: i += 1; continue
        img = cv2.resize(img, (W, H), interpolation=cv2.INTER_AREA)
        ti = next((k for k, T in enumerate(teile) if T['lo'] <= i < T['hi']), None)
        if ti is not None:
            T = teile[ti]; uv = T['uv']; cam = T['cam']
            cv2.polylines(img, T['lines'], False, (0, 200, 255), 1, cv2.LINE_AA)
            for j in range(max(T['lo'], i - 15), i + 1):
                if j < len(uv) and not np.isnan(uv[j, 0]):
                    q = (int(uv[j, 0] * sc), int(uv[j, 1] * sc))
                    cv2.circle(img, q, 2 if j < i else 6, (0, 255, 255), -1 if j < i else 2, cv2.LINE_AA)
            ticker = []
            # Aufsprünge: Marke am Boden, 2 s sichtbar
            for e in T['ev']:
                age = i - e['frame']
                if e['kind'] != 'bounce' or not 0 <= age < 60: continue
                x, y = e['pos'][0], e['pos'][1]
                side = Side.NEAR if y < 0 else Side.FAR
                lc = call_ball(x, y, half_court(side))
                col = (0, 220, 0) if lc.is_in else (0, 0, 255)
                q = (cam.project(np.array([[x, y, 0.0]]))[0] * sc).astype(int)
                if abs(q[0]) < 4 * W and abs(q[1]) < 4 * H:
                    cv2.ellipse(img, (int(q[0]), int(q[1])), (16, 6), 0, 0, 360, col, 2, cv2.LINE_AA)
                    put(img, 'IN' if lc.is_in else 'OUT', (int(q[0]) + 18, int(q[1]) + 6), col, 0.6)
                if age < 45:
                    st = status.get((ti, e['frame'], 'bounce'))
                    lage = f"{abs(lc.distance_m):.2f} m im {'Feld' if lc.is_in else 'Aus'}"
                    ticker.append((f"Aufsprung {SEITE[side.value]}: {'IN' if lc.is_in else 'OUT'} ({lage})"
                                   + (' - geschaetzt' if e.get('estimated') else ''), col, st))
            # Schläge: Infotafel bis zum nächsten Schlag (max. 3 s)
            hits = [e for e in T['ev'] if e['kind'] == 'hit' and 0 <= i - e['frame'] < 90]
            if hits:
                e = hits[-1]; m = e.get('m'); stufe = e.get('stufe') or 'unbekannt'
                zeilen = [(f"Schlag {SEITE.get(e.get('side'), '?')}" + (' (zeitlich geschaetzt)' if e.get('estimated') else ''),
                           0.7, (255, 255, 255))]
                hell = stufe in ('gemessen', 'geschätzt')
                if m and np.isfinite(m.get('launch', np.nan)):
                    sl, sm = m.get('sigma_launch', np.nan), m.get('sigma_mean', np.nan)
                    zeilen.append((f"Abflug {m['launch']:.0f}" + (f" +-{sl:.0f}" if np.isfinite(sl) else '') + ' km/h', 0.9, (0, 255, 255) if hell else (150, 150, 150)))
                    zeilen.append((f"Durchschnitt {m['mean']:.0f}" + (f" +-{sm:.0f}" if np.isfinite(sm) else '') + ' km/h', 0.6,
                                   (255, 255, 255) if hell else (150, 150, 150)))
                    zeilen.append((f"Treffpunkt {m['height']:.1f} m hoch", 0.6, (255, 255, 255) if hell else (150, 150, 150)))
                else:
                    zeilen.append(('Tempo: kein Aufsprung danach erkannt', 0.6, (200, 200, 200)))
                zeilen.append((f"Stufe: {stufe}", 0.7, STUFE_FARBE.get(stufe, (255, 255, 255))))
                x0, y0 = W - 400, 58
                img = box(img, x0 - 12, y0 - 30, W - 10, y0 + 30 * len(zeilen) - 10, 0.5)
                for k, (tx, sz, col) in enumerate(zeilen):
                    put(img, tx, (x0, y0 + 30 * k), col, sz)
                if i - e['frame'] < 45:
                    ticker.append((f"Schlag {SEITE.get(e.get('side'), '?')}", (255, 255, 255), status.get((ti, e['frame'], 'hit'))))
            # verpasste markierte Ereignisse
            for f, k, sd in verpasst:
                if 0 <= i - f < 45:
                    ticker.append((f"{'Aufsprung' if k == 'bounce' else 'Schlag'} {SEITE.get(sd, '')} (markiert)", (200, 200, 200), 'verpasst'))
            yb = H - 20 - 30 * (len(ticker) - 1)
            for tx, col, st in ticker:
                if st is not None:
                    stc = {'richtig': (80, 220, 80), 'falsche Klasse': (0, 140, 255), 'Fehlalarm': (60, 60, 255),
                           'verpasst': (60, 60, 255)}[st]
                    put(img, {'richtig': 'RICHTIG', 'falsche Klasse': 'FALSCHE KLASSE', 'Fehlalarm': 'FEHLALARM',
                              'verpasst': 'VERPASST'}[st], (24, yb), stc, 0.6)
                    put(img, tx, (24 + 190, yb), col, 0.6)
                else:
                    put(img, tx, (24, yb), col, 0.6)
                yb += 30
        # Kopfzeile
        x0 = W // 2 - 230
        img = box(img, x0, 0, x0 + 460, 62 if bewertet else 38, 0.45)
        put(img, f"Ballistic Kontrolle  {i / a.fps:6.1f} s  Bild {i}", (x0 + 12, 26), (255, 255, 255), 0.6)
        if bewertet:
            put(img, 'Pruefbereich (markiert)' if im_bewertet(i) else 'nicht markiert / zwischen Punkten',
                (x0 + 12, 52), (80, 220, 80) if im_bewertet(i) else (170, 170, 170), 0.5, 1)
        p.stdin.write(img.tobytes()); i += 1

    # Schlusstafeln
    def tafel(zeilen, frames):
        s = np.zeros((H, W, 3), np.uint8); s[:] = (30, 30, 30)
        for k, (tx, col, sz) in enumerate(zeilen):
            put(s, tx, (30, 50 + 34 * k), col, sz, 1 if sz < 0.6 else 2)
        for _ in range(frames): p.stdin.write(s.tobytes())

    if tafeln:
        z = [('Vergleich mit den Markierungen (Toleranz +-0,15 s)', (255, 255, 255), 0.75), ('', (0, 0, 0), 0.5)]
        for name, lo, hi, s in tafeln:
            z.append((f"{name}  (Bild {lo}-{hi})", (0, 255, 255), 0.55))
            for k in ('bounce', 'hit'):
                r = s[k]
                z.append((f"   {'Aufspruenge' if k == 'bounce' else 'Schlaege   '}: markiert {r['truth']}, erkannt {r['pred']}, "
                          f"richtig {r['tp']}  ->  Trefferquote {r['R']:.2f}, Praezision {r['P']:.2f}, F1 {r['F1']:.2f}",
                          (255, 255, 255), 0.55))
            z.append(('', (0, 0, 0), 0.5))
        tafel(z, int(6 * a.fps))
    alle = [e for T in teile for e in T['ev'] if e['kind'] == 'hit']
    rows = [(T, e) for T in teile for e in T['ev'] if e['kind'] == 'hit' and e.get('stufe') in ('gemessen', 'geschätzt')]
    z = [('Schlagliste: Schlaege mit Stufe gemessen / geschaetzt (Abflug = Tempo direkt nach dem Schlaeger)', (255, 255, 255), 0.7),
         (f"{len(rows)} von {len(alle)} erkannten Schlaegen; die uebrigen sind unsicher oder ohne Tempo (unbekannt)", (170, 170, 170), 0.55),
         ('Zeit     Seite    Abflug km/h      Durchschnitt     Treffpunkt   Stufe', (0, 255, 255), 0.55)]
    for T, e in rows[:16]:
        m = e['m']; st = e.get('stufe') or 'unbekannt'
        z.append((f"{e['t']:6.1f}s  {SEITE.get(e.get('side'), '?'):7s} {m['launch']:5.0f} +-{m.get('sigma_launch', np.nan):3.0f}"
                  f"      {m['mean']:5.0f} +-{m.get('sigma_mean', np.nan):3.0f}      {m['height']:.1f} m      {st}",
                  STUFE_FARBE.get(st, (255, 255, 255)), 0.55))
    if len(rows) > 16: z.append((f"... und {len(rows) - 16} weitere", (170, 170, 170), 0.55))
    tafel(z, int(6 * a.fps))
    p.stdin.close(); p.wait(); print('Kontrollvideo', a.out)


if __name__ == '__main__':
    main()
