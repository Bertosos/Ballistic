"""Ein Match auslassen: Zeitfenster, Schwelle und Volleyregel an den übrigen Videos wählen und am ausgelassenen messen. Halle 5 und 9 min
sind dasselbe Match. Eingang: dev/f_<Video>.json (fensterdaten.py) und dev/v_<Video>.json (Volleydaten.kt.txt).

Vor dem ersten Lauf festgelegt: Gewählt wird bei Vorhand/Rückhand das größte richtig - 3 * falsch, bei Volleys das kleinste übersehen + zu viel,
bei Gleichstand die Einstellung, deren Nachbarn im Raster besser abschneiden. --gewicht: statt 3. --ohne: Schläge mit diesen Kennzeichen
in den Prüfdaten weglassen, etwa nach_ausholen angeschnitten."""
import argparse, itertools, json, os, sys
sys.path[:0] = [os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..")]
from ballistic import strokes as st
S = os.environ["BALLISTIC_DATEN"] + "/dev/"; P = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "pruefdaten", "")
VIDEOS = {"sand17": "sand_17min", "halle5": "halle_5min", "halle9": "halle_9min", "ntrp": "halle_21min", "hart": "hartplatz_7min"}
MATCHES = [["sand17"], ["halle5", "halle9"], ["ntrp"], ["hart"]]
SCHWELLEN = (.05, .1, .15, .2, .25, .3)
FLUG, GEFALLEN, NETZ = (1.4, 1.5, 1.6, 1.7, 1.8, 1.9, 2.0, 2.2, 2.4), (None, .1, .2, .3, .4, .5), (8.0, 8.5, 9.0, 9.5, 10.0, 10.5)
HEUTE, HEUTE_V, VORHER_V = (3, 2), (4, 3, 3), (6, 0, 3)  # Fenster (12, 9, 6), Schwelle 0,15; Flug 1,8, gefallen 0,3, Netz 9,5; 0.31.1: Flug 2,0
ap = argparse.ArgumentParser(); ap.add_argument("--gewicht", type=float, default=3); ap.add_argument("--ohne", nargs="*", default=[]); args = ap.parse_args()
D = {}
nah = lambda l, t, s: min((e for e in l if e["seite"] == s and abs(e["t"] - t) < .35), key=lambda e: abs(e["t"] - t), default=None)
for v, w in VIDEOS.items():
    w = json.load(open(P + w + "_schlagart.json")); f = json.load(open(S + f"f_{v}.json")); k = json.load(open(S + f"v_{v}.json")); FENSTER = f["fenster"]
    arten = []
    for x in w["schlaege"]:
        if x["art"] not in ("vorhand", "rueckhand") or any(x.get(k) for k in args.ohne): continue
        e = nah(k, x["frame"] / w["fps"], x["seite"])
        q = e and next((q for q in f["schlaege"] if q["seite"] == e["seite"] and abs(q["t"] - e["t"]) < 1e-3), None)
        arten.append((x["art"], x.get("linkshaender", False), e and e["rechts"], q["drehung"] if q else [None] * len(FENSTER)))
    D[v] = arten, k, [(x["frame"] / w["fps"], x["seite"]) for x in w.get("volleys", [])]
def arten(v, p):
    st.MIN_TURN = SCHWELLEN[p[1]]; c = [0, 0, 0]
    for art, links, rechts, d in D[v][0]:
        a = st.stroke_by_body(d[p[0]], rechts, links); c[2 if a is None else int(a != art)] += 1
    return c
def volleys(v, p):
    flug, tief, netz = FLUG[p[0]], GEFALLEN[p[1]], NETZ[p[2]]; st.VOLLEY_FLIGHT, st.VOLLEY_DEPTH, st.MIN_FALL = flug, netz, tief or 0
    def ist(e):
        auf = e["auf"] or tief is not None and e["flug"] is not None and e["netz"] is not None and st.fell_below_feet(e["hoehen"], e["flug"], st.Side.FAR if e["seite"] == "hinten" else st.Side.NEAR)
        return st.is_volley(auf, e["flug"], e["netz"])
    luft = [e for e in D[v][1] if ist(e)]; echt = D[v][2]
    da = sum(nah(luft, t, s) is not None for t, s in echt)
    return [da, len(echt) - da, sum(not any(s == e["seite"] and abs(t - e["t"]) < .35 for t, s in echt) for e in luft)]
summe = lambda l: [sum(x) for x in zip(*l)]
def waehle(raster, tab, vids, guete):
    g = {p: guete(summe([tab[v][p] for v in vids])) for p in raster}
    def nachbarn(p): return [g[q] for q in raster if q != p and max(abs(a - b) for a, b in zip(p, q)) <= 1]
    return max(raster, key=lambda p: (g[p], sum(nachbarn(p)) / len(nachbarn(p)), [-abs(a) for a in p]))
RA, RV = list(itertools.product(range(len(FENSTER)), range(len(SCHWELLEN)))), list(itertools.product(range(len(FLUG)), range(len(GEFALLEN)), range(len(NETZ))))
A = {v: {p: arten(v, p) for p in RA} for v in D}; V = {v: {p: volleys(v, p) for p in RV} for v in D}
ga, gv = lambda c: c[0] - args.gewicht * c[1], lambda c: -c[1] - c[2]
z = lambda c: " / ".join(f"{x:3d}" for x in c)
na, nv = lambda p: f"Fenster {FENSTER[p[0]]} Schwelle {SCHWELLEN[p[1]]}", lambda p: f"Flug {FLUG[p[0]]} gefallen {GEFALLEN[p[1]]} Netz {NETZ[p[2]]}"
print(f"Vorhand/Rückhand richtig / falsch / offen; Gewicht {args.gewicht}" + (f", ohne {args.ohne}" if args.ohne else ""))
sa, sv, je = [], [], {}
for m in MATCHES:
    rest = [v for v in D if v not in m]; p, q = waehle(RA, A, rest, ga), waehle(RV, V, rest, gv)
    for v in m:
        print(f"  {v:7s} heute {z(A[v][HEUTE])} | ausgelassen {z(A[v][p])}  mit {na(p)}"); sa.append(A[v][p]); sv.append(V[v][q]); je[v] = q
print(f"  alle    heute {z(summe([A[v][HEUTE] for v in D]))} | ausgelassen {z(summe(sa))}; an allen gewählt: {na(p := waehle(RA, A, list(D), ga))} {z(summe([A[v][p] for v in D]))}")
print("Volley erkannt / übersehen / zu viel")
for v, c in zip([v for m in MATCHES for v in m], sv): print(f"  {v:7s} 0.31.1 {z(V[v][VORHER_V])} | heute {z(V[v][HEUTE_V])} | ausgelassen {z(c)}  mit {nv(je[v])}")
print(f"  alle    0.31.1 {z(summe([V[v][VORHER_V] for v in D]))} | heute {z(summe([V[v][HEUTE_V] for v in D]))} | ausgelassen {z(summe(sv))}; an allen gewählt: {nv(p := waehle(RV, V, list(D), gv))} {z(summe([V[v][p] for v in D]))}")
kern = sum(e["volley"] for v in D for e in D[v][1]); print("Gegenprobe: Volleys laut Kern", kern, "hier", sum(V[v][HEUTE_V][0] + V[v][HEUTE_V][2] for v in D))
print("Raster über alle, richtig / falsch / offen:"); print("  " + " " * 14 + "".join(f"{s:^17}" for s in SCHWELLEN))
for i, f in enumerate(FENSTER): print(f"  {str(f):14s}" + "".join(f"{z(summe([A[v][i, j] for v in D])):^17}" for j in range(len(SCHWELLEN))))
