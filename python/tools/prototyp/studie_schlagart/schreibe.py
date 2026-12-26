"""Urteile + Probe -> Pruefdatei: schreibe.py <Ereignisse.json> <Probe.json> <Urteile.txt> <Ziel.json> <Videobeschreibung> <Hinweis> <je Schlag Linkshaender? leer/JSON>"""
import collections, json, re, sys
ev, pr, urt, ziel, video, hinweis = sys.argv[1:7]
P = json.load(open(pr)); fps = P["fps"]; P = P["probe"]
E = {(e["t"], e["seite"]): e for e in json.load(open(ev))["ereignisse"] if not e["aufsprung"]}
left = json.loads(sys.argv[7]) if len(sys.argv) > 7 else None  # [[ab Sekunde, Seite des Linkshaenders oder ""], ...]
U = {}
for l in open(urt):
    a = l.split(None, 2)
    if a and a[0].isdigit(): U[int(a[0])] = (a[1], a[2].strip() if len(a) > 2 else "")
assert sorted(U) == list(range(len(P))), [k for k in range(len(P)) if k not in U]
ART = {"v": "vorhand", "r": "rueckhand", "k": "keiner", "u": "unklar", "a": "aufschlag"}
rows, vol = [], []
for k, p in enumerate(P):
    a, note = U[k]; w = {"frame": round(p["t"] * fps), "seite": p["seite"], "art": "schmetterball" if "S" in a else ART[a[0]]}
    if "V" in a: w["volley"] = True
    if "S" in a: w["aus_der_luft"] = "aus der Luft" in note
    if left is not None: w["linkshaender"] = p["seite"] == [s for t, s in left if p["t"] >= t][-1]
    n = E[(p["t"], p["seite"])]["netz"]
    if n is not None and n <= 10.4: w["nah_am_netz"] = True
    m = re.search(r"(\d+[.,]\d+) s (spaeter|frueher|davor)", note)
    if m and a[0] in "vr": w["versatz_s"] = float(m[1].replace(",", ".")) * (1 if m[2] == "spaeter" else -1)
    if p.get("gruppe") == "netz": w["gruppe"] = "netz"
    rows.append(w)
    if "V" in a or w.get("aus_der_luft"): vol.append({"frame": w["frame"], "seite": w["seite"]})
c = collections.Counter(w["art"] for w in rows)
with open(ziel, "w", encoding="utf-8") as f:
    f.write("{\n" + f' "video": {json.dumps(video, ensure_ascii=False)},\n "fps": {fps},\n "hinweis": {json.dumps(hinweis, ensure_ascii=False)},\n "anzahl": {json.dumps(dict(c), ensure_ascii=False)},\n')
    f.write(' "schlaege": [\n' + ",\n".join("  " + json.dumps(w, ensure_ascii=False) for w in rows) + "\n ],\n")
    f.write(' "volleys": [\n' + ",\n".join("  " + json.dumps(w) for w in vol) + "\n ]\n}\n")
print(dict(c), "aus der Luft:", len(vol), "; nah am Netz:", sum("nah_am_netz" in w for w in rows)); json.load(open(ziel))
