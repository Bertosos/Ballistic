"""Fusion TrackNet + klassische Kandidaten → Ballspur → Analyse je Abschnitt → Kontrollvideo.
Aufruf: pipeline.py <ordner> <video> <fps> [--lens lens.json] [--cuts 64,199,...] [--start N]"""
import sys, json, argparse, subprocess, numpy as np, cv2
import os; _h = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.join(_h, '..', '..')); sys.path.insert(0, _h)
from lens import Lens
from ballistic.io import Calibration
from ballistic.trajectory import analyze_track, EventKind, shot_metrics
from ballistic.court import COURT_LINES, call_ball, half_court, service_box, Side, CourtHalf
ap = argparse.ArgumentParser(); ap.add_argument('dir'); ap.add_argument('video'); ap.add_argument('fps', type=float)
ap.add_argument('--lens'); ap.add_argument('--cuts', default=''); ap.add_argument('--start', type=int, default=0)
ap.add_argument('--render', action='store_true'); ap.add_argument('--maxgap', type=float, default=1.5)
a = ap.parse_args()
D = a.dir.rstrip('/') + '/'
cal = Calibration.load(D + 'calib.json'); cam = cal.camera
if os.path.exists(D + 'camera.json'):  # Kamera mit freiem Hauptpunkt (calib_from_lines.py --net), z. B. bei Videoausschnitten
    from ballistic.camera import Camera
    _c = json.load(open(D + 'camera.json'))
    cam = Camera(np.array(_c['K']), np.array(_c['R']), np.array(_c['t']), _c['width'], _c['height'])
    print(f"Kamera aus camera.json (Hauptpunkt {cam.K[0, 2]:.0f}, {cam.K[1, 2]:.0f})")
lens = None
if a.lens:
    k = json.load(open(a.lens)); lens = Lens(k['k1'], k['k2'], *cal.image_size)
tn = np.load(D + 'tn.npy'); N = len(tn)
try:
    _cj = json.load(open(D + 'cands2.json')); cl = _cj['cands']; boxes = _cj['players']
except FileNotFoundError:
    cl = [[] for _ in range(N)]; boxes = [[] for _ in range(N)]
def in_head(i, x, y):
    # Kopf-/Kappenbereich eines Spielers (oberes Viertel der Box) -> häufige Fehlerkennung
    for bx, by, bw, bh in (boxes[i] if i < len(boxes) else []):
        if bx - 4 <= x <= bx + bw + 4 and by - 8 <= y <= by + 0.22 * bh: return True
    return False
def player_y(i, far):
    # Fußpunkt der Spieler-Box -> Platz-y; far=True: Spieler jenseits des Netzes
    best = None
    for bx, by, bw, bh in (boxes[i] if 0 <= i < len(boxes) else []):
        foot = np.array([[bx + bw / 2, by + bh]], float)
        if lens is not None: foot = lens.undistort(foot)
        xy = cal.court.to_court(foot)[0]
        if (xy[1] > 0) == far and abs(xy[0]) < 9 and 8 < abs(xy[1]) < 20:
            best = xy if best is None or abs(xy[1]) > abs(best[1]) else best
    return best
cuts = sorted([int(c) for c in a.cuts.split(',') if c] + [a.start])
# --- Kandidaten zusammenführen (TrackNet zuerst) ---
P = []
for i in range(N):
    pts = []
    if not np.isnan(tn[i, 0]) and not in_head(i, tn[i, 0], tn[i, 1]): pts.append((tn[i, 0], tn[i, 1]))
    if i < len(cl):
        for c in cl[i]:
            if c[8]: continue
            if pts and np.hypot(c[0] - pts[0][0], c[1] - pts[0][1]) <= 9:
                pts[0] = (c[0], c[1])  # klassischer Schwerpunkt ist genauer als die TrackNet-Heatmap (640x360)
            elif all(np.hypot(c[0] - p[0], c[1] - p[1]) > 6 for p in pts): pts.append((c[0], c[1]))
    P.append(np.array(pts) if pts else np.zeros((0, 2)))
for c in cuts:  # über Schnitte hinweg nichts verknüpfen
    for j in (c - 1, c):
        if 0 <= j < N: pass
# Toleranzen für 50–60 fps; bei weniger fps fliegt der Ball pro Bild weiter (Schritt ~1/fps, Krümmung ~1/fps²)
_k = max(1.0, 50.0 / a.fps)
MAXV, TOL, MINV = 90.0 * _k, 4.5 * _k ** 2, 1.5
cutset = set(cuts)
def crosses(t0, t1):
    return any(t0 < c <= t1 for c in cutset)
seeds = []
for t in range(1, N - 1):
    if crosses(t - 1, t + 1) or not (len(P[t - 1]) and len(P[t]) and len(P[t + 1])): continue
    for j, b in enumerate(P[t]):
        da = np.linalg.norm(P[t - 1] - b, axis=1)
        for i in np.nonzero(da < MAXV)[0]:
            e = np.linalg.norm(P[t + 1] - (2 * b - P[t - 1][i]), axis=1); k = int(np.argmin(e))
            if e[k] < TOL and max(da[i], np.linalg.norm(P[t + 1][k] - b)) > MINV: seeds.append((t, i, j, k))
def extend(tr, d):
    while True:
        if d > 0: (t1, i1), (t2, i2) = tr[-2], tr[-1]
        else: (t2, i2), (t1, i1) = tr[0], tr[1]
        v = (P[t2][i2] - P[t1][i1]) / (t2 - t1); ok = False
        for s in range(1, 5):
            t = t2 + d * s
            if t < 0 or t >= N or crosses(min(t, t2), max(t, t2)) or not len(P[t]): continue
            e = np.linalg.norm(P[t] - (P[t2][i2] + v * s), axis=1); k = int(np.argmin(e))
            if e[k] < TOL + 2.0 * s + 0.08 * np.linalg.norm(v) * s:
                (tr.append if d > 0 else (lambda x: tr.insert(0, x)))((t, k)); ok = True; break
        if not ok: return tr
tracks = {}
for t, i, j, k in seeds:
    tr = extend(extend([(t - 1, i), (t, j), (t + 1, k)], 1), -1)
    tracks[(tr[0], tr[-1], len(tr))] = tr
def score(tr):
    pts = np.array([P[t][i] for t, i in tr]); disp = np.linalg.norm(np.diff(pts, axis=0), axis=1).mean()
    tnb = sum(1 for t, i in tr if i == 0 and not np.isnan(tn[t, 0]))  # TrackNet-Bonus
    if disp < 2.2: return 0.0
    return (len(tr) + 0.5 * tnb) * min(1.0, disp / 3.0)
used = np.zeros(N, bool); uv = np.full((N, 2), np.nan)
for tr in sorted(tracks.values(), key=score, reverse=True):
    if len(tr) < 5 or score(tr) < 4: continue
    tr = [(t, i) for t, i in tr if not used[t]]
    if len(tr) < 5: continue
    for t, i in tr: used[t] = True; uv[t] = P[t][i]
uv[:a.start] = np.nan
print('Frames mit Ball:', int((~np.isnan(uv[:, 0])).sum()), 'von', N - a.start, '| TrackNet allein:', int((~np.isnan(tn[a.start:, 0])).sum()))
np.save(D + 'uv_fused.npy', uv)
uvu = uv.copy()
if lens is not None:
    m = ~np.isnan(uv[:, 0]); uvu[m] = lens.undistort(uv[m])
# --- Abschnitte: Schnitte und lange Lücken ---
have = np.nonzero(~np.isnan(uvu[:, 0]))[0]
segs = []; s0 = have[0]; prev = have[0]
for f in have[1:]:
    if f - prev > a.maxgap * a.fps or crosses(prev, f): segs.append((s0, prev + 1)); s0 = f
    prev = f
segs.append((s0, prev + 1))
events = []
report = []
for s, e in segs:
    if e - s < 20: continue
    t = np.arange(s, e) / a.fps
    try: res = analyze_track(cam, t, uvu[s:e])
    except Exception as ex: report.append(f'Abschnitt {s/a.fps:.1f}-{e/a.fps:.1f}s: Fehler {ex}'); continue
    report.append(f'Abschnitt {s/a.fps:5.1f}-{e/a.fps:5.1f} s ({int((~np.isnan(uvu[s:e,0])).sum())} Ballbilder)')
    seg_bounces = {round(c.t, 4): c for c in res.bounce_candidates if c.ok}
    first_hit = None
    for ev in res.events:
        if ev.kind is EventKind.HIT:
            x, y, z = ev.pos
            if not (0.2 <= z <= 3.6) or ev.speed_kmh > 260:
                report.append(f'   {ev.t:6.2f}s  (Schlag verworfen: Höhe {z:.1f} m / {ev.speed_kmh:.0f} km/h unplausibel)'); continue
            serve = first_hit is None and abs(y) > 10.5 and z > 1.9
            if first_hit is None: first_hit = ev
            mt = ev.metrics
            if mt is not None and not (0.2 <= mt.hit_height_m <= 3.6):
                report.append(f'   {ev.t:6.2f}s  (Schlag verworfen: Treffpunkt {mt.hit_height_m:.1f} m unplausibel)'); continue
            if mt is not None and mt.net_clearance_m is None:
                report.append(f'   {ev.t:6.2f}s  (Schlag verworfen: Bahn überquert das Netz nicht – Spurbeginn mitten im Flug)'); continue
            md = None if mt is None else dict(launch=mt.launch_kmh, mean=mt.mean_kmh, landing=mt.landing_kmh, height=mt.hit_height_m,
                behind=mt.behind_baseline_m, net=mt.net_clearance_m, spin=mt.spin_label, flight=mt.flight_time_s, dist=mt.distance_m, apex=mt.apex_height_m)
            events.append(dict(kind='hit', frame=int(round(ev.t * a.fps)), t=ev.t, pos=ev.pos, kmh=ev.speed_kmh, serve=serve, spin=ev.spin_cl, side='vorn' if y < 0 else 'hinten', m=md))
            txt = f'   {ev.t:6.2f}s  {"AUFSCHLAG" if serve else "Schlag   "} {("vorn" if y < 0 else "hinten")}'
            if md:
                net = '' if md['net'] is None else f", Netz {md['net']:+.2f} m"
                txt += (f"  Abflug {md['launch']:3.0f} | Ø {md['mean']:3.0f} | Aufsprung {md['landing']:3.0f} km/h  "
                        f"Treffpunkt {md['height']:.1f} m hoch, {md['behind']:+.1f} m zur Grundlinie{net}, {md['spin']}")
            report.append(txt)
        else:
            x, y, z = ev.pos; side = Side.NEAR if y < 0 else Side.FAR
            if ev.speed_kmh < 35:
                report.append(f'   {ev.t:6.2f}s  (langsamer Aufsprung {ev.speed_kmh:.0f} km/h – Ball aufgetippt, kein Spielball)'); continue
            if ev.speed_kmh > 160:
                report.append(f'   {ev.t:6.2f}s  (Aufsprung verworfen: {ev.speed_kmh:.0f} km/h unplausibel, eher Schlag)'); continue
            prev_hits = [h for h in events if h['kind'] == 'hit' and h['t'] < ev.t and s / a.fps <= h['t']]
            area = half_court(side); label = 'Feld'
            if prev_hits and prev_hits[-1]['serve'] and not any(b['kind'] == 'bounce' and b['t'] > prev_hits[-1]['t'] for b in events):
                h = prev_hits[-1]; hx = h['pos'][0]; server_side = Side.NEAR if h['pos'][1] < 0 else Side.FAR
                half = CourtHalf.DEUCE if ((hx > 0) == (server_side is Side.NEAR)) else CourtHalf.AD
                area = service_box(side, half); label = f'Aufschlagfeld {half.value}'
            lc = call_ball(x, y, area)
            # Kein gültiger Schlag seit dem letzten Ereignis? -> Schlag aus der Anflugbahn zurückrechnen
            last_ev = [q for q in events if q['t'] < ev.t and q['t'] >= s / a.fps]
            if not last_ev or last_ev[-1]['kind'] != 'hit':
                c = seg_bounces.get(round(ev.t, 4))
                if c is not None and c.incoming is not None:
                    fl = c.incoming; far_hitter = y < 0  # Aufsprung vorn -> Schlag kam von hinten
                    ts = np.linspace(ev.t - 2.0, ev.t, 400); Pp, Vv = fl.state_at(ts)
                    pl = player_y(int(round(ev.t * a.fps)) - 30, far_hitter)
                    y_hit = pl[1] if pl is not None else (12.5 if far_hitter else -12.5)
                    k = np.nonzero((Pp[:, 1] >= y_hit) if far_hitter else (Pp[:, 1] <= y_hit))[0]
                    if len(k):
                        k = int(k[-1]); zh = float(Pp[k, 2]); th = float(ts[k])
                        if 0.2 <= zh <= 3.2:
                            mt = shot_metrics(fl, th, ev.t)
                            md = dict(launch=mt.launch_kmh, mean=mt.mean_kmh, landing=mt.landing_kmh, height=mt.hit_height_m, behind=mt.behind_baseline_m,
                                      net=mt.net_clearance_m, spin=mt.spin_label, flight=mt.flight_time_s, dist=mt.distance_m, apex=mt.apex_height_m)
                            hit = dict(kind='hit', frame=int(round(th * a.fps)), t=th, pos=Pp[k], kmh=mt.launch_kmh, serve=False, spin=fl.spin_cl,
                                       side='hinten' if far_hitter else 'vorn', m=md, estimated=True)
                            events.append(hit); events.sort(key=lambda q: q['t'])
                            net = '' if md['net'] is None else f", Netz {md['net']:+.2f} m"
                            report.append(f"   {th:6.2f}s  Schlag    {hit['side']} (zurückgerechnet)  Abflug {md['launch']:3.0f} | Ø {md['mean']:3.0f} | Aufsprung {md['landing']:3.0f} km/h  "
                                          f"Treffpunkt {zh:.1f} m hoch, {md['behind']:+.1f} m zur Grundlinie{net}, {md['spin']}")
                        else:
                            report.append(f'   (Rückrechnung verworfen: Treffpunkthöhe {zh:.1f} m)')
            events.append(dict(kind='bounce', frame=int(round(ev.t * a.fps)), t=ev.t, pos=ev.pos, kmh=ev.speed_kmh, is_in=bool(lc.is_in), dist=float(lc.distance_m), label=label))
            report.append(f'   {ev.t:6.2f}s  Aufsprung {("nah" if y < 0 else "fern")}  x={x:+.2f} y={y:+.2f}  {"IN" if lc.is_in else "OUT"} ({label}, {lc.distance_m*100:+.0f} cm)  ankommend {ev.speed_kmh:.0f} km/h')
print('\n'.join(report))
for e in events: pass

json.dump([{k: (v.tolist() if isinstance(v, np.ndarray) else v) for k, v in e.items()} for e in events], open(D + 'events.json', 'w'), default=float)
# Schlagliste: jeder Schlag mit dem folgenden Aufsprung
shots = []
for h in [e for e in events if e['kind'] == 'hit']:
    nb = next((b for b in events if b['kind'] == 'bounce' and b['t'] > h['t']), None)
    nh = next((x for x in events if x['kind'] == 'hit' and x['t'] > h['t']), None)
    if nb is not None and nh is not None and nh['t'] < nb['t']: nb = None
    shots.append(dict(h=h, b=nb))
with open(D + 'schlaege.csv', 'w', encoding='utf-8') as f:
    f.write('zeit_s;art;spieler;abflug_kmh;durchschnitt_kmh;aufsprung_kmh;treffpunkt_hoehe_m;treffpunkt_zur_grundlinie_m;netz_m;spin;flugzeit_s;aufsprung_x_m;aufsprung_y_m;ergebnis\n')
    for sh in shots:
        h, b, m = sh['h'], sh['b'], sh['h']['m'] or {}
        g = lambda k, fmt='{:.1f}': '' if m.get(k) is None else fmt.format(m[k])
        f.write(';'.join([f"{h['t']:.2f}", ('Aufschlag' if h['serve'] else 'Schlag') + (' (zurückgerechnet)' if h.get('estimated') else ''), h['side'], g('launch', '{:.0f}'), g('mean', '{:.0f}'), g('landing', '{:.0f}'),
                          g('height', '{:.2f}'), g('behind', '{:.2f}'), g('net', '{:.2f}'), m.get('spin', ''), g('flight', '{:.2f}'),
                          '' if b is None else f"{b['pos'][0]:.2f}", '' if b is None else f"{b['pos'][1]:.2f}",
                          '' if b is None else ('IN' if b['is_in'] else 'OUT')]).replace('.', ',') + '\n')
print('Schlagliste', D + 'schlaege.csv', len(shots), 'Schläge')
if not a.render: sys.exit()
# --- Kontrollvideo ---
W, H = 1280, 720; sc = W / cal.image_size[0]
def to_img(p3):
    q = cam.project(np.atleast_2d(p3))
    return lens.distort(q) if lens is not None else q
lines = []
for (x0, y0), (x1, y1) in COURT_LINES:
    s3 = np.c_[np.linspace(x0, x1, 40), np.linspace(y0, y1, 40), np.zeros(40)]
    lines.append((to_img(s3) * sc).astype(np.int32))
import shutil
ffmpeg = shutil.which('ffmpeg')
if ffmpeg is None:  # Windows ohne ffmpeg: mitgeliefertes Programm aus dem Paket imageio-ffmpeg
    try:
        import imageio_ffmpeg; ffmpeg = imageio_ffmpeg.get_ffmpeg_exe()
    except ImportError:
        sys.exit('ffmpeg fehlt: pip install imageio-ffmpeg')
p = subprocess.Popen([ffmpeg, '-v', 'error', '-y', '-f', 'rawvideo', '-pix_fmt', 'bgr24', '-s', f'{W}x{H}', '-r', str(a.fps), '-i', '-',
                      '-c:v', 'libx264', '-preset', 'veryfast', '-crf', '24', '-pix_fmt', 'yuv420p', D + 'kontrolle.mp4'], stdin=subprocess.PIPE)
cap = cv2.VideoCapture(a.video); i = 0
def put(img, txt, org, col, s=0.7):
    cv2.putText(img, txt, org, cv2.FONT_HERSHEY_SIMPLEX, s, (0, 0, 0), 4, cv2.LINE_AA); cv2.putText(img, txt, org, cv2.FONT_HERSHEY_SIMPLEX, s, col, 2, cv2.LINE_AA)
while True:
    ok, img = cap.read()
    if not ok: break
    if i < a.start: i += 1; continue
    img = cv2.resize(img, (W, H), interpolation=cv2.INTER_AREA)
    cv2.polylines(img, lines, False, (0, 200, 255), 1, cv2.LINE_AA)
    for j in range(max(0, i - 12), i + 1):
        if not np.isnan(uv[j, 0]):
            cv2.circle(img, (int(uv[j, 0] * sc), int(uv[j, 1] * sc)), 2 if j < i else 5, (0, 255, 255), -1 if j < i else 2, cv2.LINE_AA)
    act = [sh for sh in shots if sh['h']['t'] * a.fps <= i and i - sh['h']['t'] * a.fps < 150]
    if act:
        sh = act[-1]; h = sh['h']; m = h['m']
        lines_txt = [(f"{'Aufschlag' if h['serve'] else 'Schlag'} ({h['side']}{', geschaetzt' if h.get('estimated') else ''})" + (f" - {m['spin']}" if m else ''), 0.75, (255, 255, 255))]
        if m:
            lines_txt.append((f"Abflug {m['launch']:.0f} km/h", 1.0, (0, 255, 255)))
            lines_txt.append((f"O {m['mean']:.0f} km/h   Aufsprung {m['landing']:.0f} km/h", 0.65, (255, 255, 255)))
            beh = m['behind']
            lines_txt.append((f"Treffpunkt {m['height']:.1f} m hoch, " + (f"{beh:.1f} m hinter Grundlinie" if beh >= 0 else f"{-beh:.1f} m im Feld"), 0.6, (255, 255, 255)))
            if m['net'] is not None:
                lines_txt.append((f"Netz: {m['net']:.2f} m drueber" if m['net'] >= 0 else f"Netz: {-m['net']:.2f} m zu tief", 0.6, (255, 255, 255)))
        x0, y0 = W - 430, 60
        ov = img.copy(); cv2.rectangle(ov, (x0 - 12, y0 - 30), (W - 10, y0 + 32 * len(lines_txt) - 8), (0, 0, 0), -1)
        img = cv2.addWeighted(ov, 0.45, img, 0.55, 0)
        for k, (tx, sz, col) in enumerate(lines_txt):
            put(img, tx, (x0, y0 + 32 * k), col, sz)
    for b in events:
        if b['kind'] != 'bounce': continue
        age = i - b['t'] * a.fps
        if 0 <= age < 150:
            q = (to_img(b['pos'])[0] * sc).astype(int); col = (0, 220, 0) if b['is_in'] else (0, 0, 255)
            cv2.ellipse(img, tuple(q), (14, 5), 0, 0, 360, col, 2, cv2.LINE_AA)
            put(img, f"{'IN' if b['is_in'] else 'OUT'}", (q[0] + 16, q[1] + 5), col)
            if age < 100:
                put(img, f"Aufsprung {b['label']}: {'IN' if b['is_in'] else 'OUT'} ({b['dist']*100:+.0f} cm zur Linie)", (30, H - 25), col, 0.7)
    cv2.putText(img, f"Ballistic Test  {i / a.fps:5.1f}s", (W - 260, 30), cv2.FONT_HERSHEY_SIMPLEX, 0.6, (255, 255, 255), 1, cv2.LINE_AA)
    p.stdin.write(img.tobytes()); i += 1
summ = np.zeros((H, W, 3), np.uint8); summ[:] = (30, 30, 30)
put(summ, 'Schlagliste (Abflug = Tempo direkt nach dem Schlaeger, wie Radar/ATP)', (30, 45), (255, 255, 255), 0.7)
put(summ, 'Zeit   Schlag        Abflug   O    Aufspr.  Treffpunkt         Netz    Spin      Ergebnis', (30, 90), (0, 255, 255), 0.55)
for k, sh in enumerate(shots[:16]):
    h, b, m = sh['h'], sh['b'], sh['h']['m']
    res = '' if b is None else ('IN' if b['is_in'] else 'OUT')
    if m:
        net = '   -  ' if m['net'] is None else f"{m['net']:+.2f}"
        row = f"{h['t']:5.1f}s {('Aufschl.' if h['serve'] else 'Schlag'):8s} {h['side']:6s} {m['launch']:4.0f}  {m['mean']:4.0f}  {m['landing']:4.0f}   {m['height']:.1f} m / {m['behind']:+.1f} m   {net}  {m['spin']:8s}  {res}"
    else:
        row = f"{h['t']:5.1f}s {h['side']}  {h['kmh']:.0f} km/h  {res}"
    put(summ, row, (30, 130 + 32 * k), (255, 255, 255), 0.55)
for _ in range(int(5 * a.fps)): p.stdin.write(summ.tobytes())
p.stdin.close(); p.wait(); print('Kontrollvideo', D + 'kontrolle.mp4')
