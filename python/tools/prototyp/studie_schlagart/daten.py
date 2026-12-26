"""Gemeinsame Daten zum Entwickeln: je markiertem Schlag Ball, Kaesten, Gelenke, Wahrheit."""
import os
import glob, json, numpy as np
S = os.environ["BALLISTIC_DATEN"] + "/"; P = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "pruefdaten", "")
FILES = {"sand17": "sand_17min", "halle5": "halle_5min", "halle9": "halle_9min", "ntrp": "halle_21min", "hart": "hartplatz_7min"}
OFF = np.arange(-14, 7)
def hits(d): return [e for e in d["ereignisse"] if not e["aufsprung"] and not e["aufschlag"]]
def load(v):
    d = json.load(open(S + f"dev/{v}.json")); w = json.load(open(P + FILES[v] + "_schlagart.json")); H = [e for e in hits(d) if e["punkt"]]
    z = {}
    for f in glob.glob(S + f"dev/p_{v}.*.npz"):
        q = np.load(f); z.update({k: q[k] for k in q.files})
    for j, e in enumerate(H): e["nr"] = j; e["lm"], e["pe"], e["bx"] = (z.get(f"{k}{j}") for k in ("lm", "pe", "bx"))
    rows = []
    for t in w["schlaege"]:
        x = t["frame"] / w["fps"]
        e = min((e for e in H if e["seite"] == t["seite"] and abs(e["t"] - x) < .35), key=lambda e: abs(e["t"] - x), default=None)
        rows.append(dict(t, video=v, e=e, left=t.get("linkshaender", False), fps=d["fps"], h=d["h"], w=d["w"]))
    return d, rows
def hands(e, lo=-6, hi=-2):
    """Median rechte und linke Hand wie Blick.haltung, vom Spieler aus positiv = rechts; None, wenn nicht genug erkannt."""
    if e is None or e["lm"] is None: return None
    m = (OFF >= lo) & (OFF <= hi) & (e["pe"] >= .5); 
    if m.sum() < 2: return None
    x = e["lm"][m][:, :, 0]; mid = (x[:, 11] + x[:, 12] + x[:, 23] + x[:, 24]) / 4; s = 1 if e["seite"] == "vorn" else -1
    return s * np.median((x[:, 16] - mid) * 1.5 / 256), s * np.median((x[:, 15] - mid) * 1.5 / 256)
def pose_art(h, left):
    if h is None: return None
    x = -h[1] if left else h[0]
    return None if abs(x - .03) < .05 else "vorhand" if x > .03 else "rueckhand"
def ball_art(e, left): return None if e is None or e["rechts"] is None else "vorhand" if e["rechts"] != left else "rueckhand"
def today(r): return ball_art(r["e"], r["left"]) or pose_art(hands(r["e"]), r["left"])
def score(rows, f):
    c = [0, 0, 0]
    for r in rows:
        if r["art"] in ("vorhand", "rueckhand"):
            a = f(r); c[2 if a is None else 0 if a == r["art"] else 1] += 1
    return c
def table(R, fs):
    for name, f in fs.items():
        tot = [0, 0, 0]; out = []
        for v, rows in R.items():
            c = score(rows, f); tot = [a + b for a, b in zip(tot, c)]; out.append(f"{v} " + "/".join(map(str, c)))
        print(f"{name:34s}", "  ".join(f"{o:18s}" for o in out), " alle", "/".join(map(str, tot)))
