"""Schulterdrehung je Schlag in acht Zeitfenstern, gesehen wie in der App (`Look`, je Fenster drei Bilder im Abstand von drei Dreißigstelsekunden).
fensterdaten.py <Ausgabe von Messlauf> <Ausgabe von Lauf_0311 mit allen Kästen> <Video> <Ziel.json>"""
import json, os, sys
os.environ["OMP_NUM_THREADS"] = "1"
sys.path[:0] = [os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")]
from concurrent.futures import ProcessPoolExecutor
from haltung import Net, frame_times, frames
from ballistic.court import Side
from ballistic.strokes import Look
FENSTER = [(m + 3, m, m - 3) for m in range(12, 4, -1)]  # (15, 12, 9) bis (8, 5, 2) Dreißigstelsekunden vor dem Treffer
NAH = 16 / 30
rund = lambda x: int((x + 0.5) // 1)
def teil(job):
    d, blicke, kaesten, video, zeiten = job
    fps, n, net, aus = d["fps"], d["n"], Net(os.environ["BALLISTIC_DATEN"] + "/modell/gelenke.tflite"), []
    for b in blicke:
        hit, B = rund(b["t"] * fps), kaesten[f"{b['t']:.4f} {b['seite']}"]
        def kasten(i):
            return next((B[j] for a in range(rund(NAH * fps) + 1) for j in (i - a, i + a) if j in B), None)
        nr = {k: hit - rund(k / 30 * fps) for w in FENSTER for k in w}
        fr = sorted({i for i in nr.values() if 0 <= i < len(zeiten)}); img = dict(zip(fr, frames(video, fr, zeiten, d["w"], d["h"]))) if fr else {}
        merk, werte = {}, []
        def sieh(i, x, y, s):
            k = (i, round(x, 3), round(y, 3), round(s, 3))
            if k not in merk: merk[k] = net(img[i], x, y, s)
            return merk[k]
        for w in FENSTER:
            l = [i for k in w if 0 <= (i := nr[k]) < n]; kk = [kasten(i) for i in l]
            if len(l) < 2 or b["ball"] is None and sum(k is not None for k in kk) < 2: werte.append(None); continue
            look = Look(Side.NEAR if b["seite"] == "vorn" else Side.FAR, kk, b["ball"] and tuple(b["ball"]))
            for q, i in enumerate(l):
                if i in img: look.see(q, lambda x, y, s, i=i: sieh(i, x, y, s))
            werte.append(look.turn())
        aus.append({"t": b["t"], "seite": b["seite"], "drehung": werte})
    return aus
if __name__ == "__main__":
    neu, alt, video, ziel = sys.argv[1:]
    d, a = json.load(open(neu)), json.load(open(alt))
    K = {f"{e['t']:.4f} {e['seite']}": {int(q[0]): tuple(q[1:]) for q in e["kaesten"]} for e in a["ereignisse"] if "kaesten" in e}
    # Alle Schläge im Ballwechsel, auch die, die in den Bildern der heutigen Regel nicht zu sehen sind
    kopf = {"fps": d["fps"], "w": d["w"], "h": d["h"], "n": a["bilder"]}
    with ProcessPoolExecutor(4) as pool:
        aus = [x for l in pool.map(teil, [(kopf, d["blicke"][p::4], K, video, frame_times(video)) for p in range(4)]) for x in l]
    json.dump({"fenster": FENSTER, "schlaege": sorted(aus, key=lambda x: (x["t"], x["seite"]))}, open(ziel, "w"))
    print(ziel, len(aus))
