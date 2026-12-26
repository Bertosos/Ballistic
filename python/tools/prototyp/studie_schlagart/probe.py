"""Stichprobe aus der blinden Ereignisliste: probe.py <Ereignisse.json> <je Seite> <Ausgabe.json>.
Je Seite jeder n-te Schlag im Ballwechsel (ohne Aufschlaege), Beginn bei n//2; dazu als eigene Gruppe alle uebrigen mit Netzabstand <= 10,4 m."""
import json, sys
d = json.load(open(sys.argv[1])); per = int(sys.argv[2])
S = [e for e in d["ereignisse"] if not e["aufsprung"] and not e["aufschlag"]]
assert "rechts" not in S[0], "nicht blind"
out = []
for side in ("vorn", "hinten"):
    own = [e for e in S if e["seite"] == side and e["punkt"]]
    n = max(1, round(len(own) / per))
    a = 0
    for k, e in enumerate(own):
        g = "stichprobe" if k % n == n // 2 else "netz" if e["netz"] is not None and e["netz"] <= 10.4 else None
        a += g == "stichprobe"
        if g: out.append(dict(t=e["t"], seite=side, gruppe=g, kaesten=e["kaesten"]))
    print(side, len(own), "Schlaege im Ballwechsel; jeder", n, ". ->", a, "; in Netznaehe insgesamt", sum(e["netz"] is not None and e["netz"] <= 10.4 for e in own), "; ohne Netzabstand", sum(e["netz"] is None for e in own))
out.sort(key=lambda r: r["t"])
json.dump(dict(fps=d["fps"], w=d["w"], h=d["h"], probe=out), open(sys.argv[3], "w"))
print({g: sum(r["gruppe"] == g for r in out) for g in ("stichprobe", "netz")})
