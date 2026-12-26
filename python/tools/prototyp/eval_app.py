#!/usr/bin/env python3
"""Ergebnis des App-Rechenkerns gegen die Wahrheit messen: Punkte, Gewinner, Aufschläge, Schlagarten.

    # 1. Messdaten mit dem Kotlin-Kern nachrechnen, ohne Angaben des Nutzers
    tools/prototyp/messlauf.sh aus.json messdaten.txt [spieler.csv]
    # 2. vergleichen
    python tools/prototyp/eval_app.py aus.json [--punkte pruefdaten/sand_24min_punkte.json] [--arten pruefdaten/sand_17min_schlagart.json] [-v]

Ein Punkt gilt als gefunden, wenn ein Aufschlag der richtigen Seite in seinem Zeitfenster liegt. Jeder gemeldete Punkt zählt nur einmal:
Zieht die App zwei Punkte zusammen, fehlt einer.
"""
from __future__ import annotations

import argparse
import json

SEITE = {"near": "vorn", "far": "hinten"}
SAME = 0.35  # s, wie in schlagart.py


def lies(pfad):
    with open(pfad, encoding="utf-8") as fh:
        return json.load(fh)


def punkte(kern: dict, truth: dict, viel: bool) -> None:
    w = [p for p in truth["punkte"] if p.get("gezeigt", True)]
    drin = lambda p, t: p["von"] <= t < p["bis"]  # noqa: E731
    paar, extra = {}, []
    for p in kern["punkte"]:
        ts = p["aufschlaege"]
        kann = [q for q in w if q["punkt"] not in paar and SEITE[q["aufschlag_seite"]] == p["seite"] and any(drin(q, t) for t in ts)]
        if kann:
            paar[next((q for q in kann if drin(q, ts[-1])), kann[0])["punkt"]] = p
        else:
            extra.append(p)
    g = [(q, paar[q["punkt"]]) for q in w if q["punkt"] in paar]
    ok = lambda l, k: sum(p[k] == SEITE[q["seite"]] for q, p in l)  # noqa: E731
    klar = [(q, p) for q, p in g if max(p["vorn"], 1 - p["vorn"]) >= 0.8]
    sicher = [(q, p) for q, p in g if p["sicher"] and p["gewertet"]]
    print(f"Punkte: {len(g)} von {len(w)} gefunden, {len(extra)} zu viel")
    print(f"Gewinner nur aus dem Ball: {ok(g, 'ball')} von {len(g)}, deutlich {ok(klar, 'ball')} von {len(klar)}")
    print(f"Gewinner mit Spielstand: {ok(g, 'gewertet')} von {len(g)}, als sicher gemeldet {ok(sicher, 'gewertet')} von {len(sicher)}")
    if viel:
        print("  fehlen:", [q["punkt"] for q in w if q["punkt"] not in paar])
        print("  zu viel:", [(round(p["t"], 1), p["seite"]) for p in extra])
        print("  falscher Gewinner (nur Ball):", [q["punkt"] for q, p in g if p["ball"] != SEITE[q["seite"]]])
    if "aufschlaege" not in truth:
        return
    a = truth["aufschlaege"]
    mein = [(t, p["seite"]) for p in kern["punkte"] for t in p["aufschlaege"]]
    nah = lambda t, s, l: any(abs(t - x["t"]) < 0.6 and s == x["seite"] for x in l)  # noqa: E731
    echt = [x for x in a["echt"] if any(abs(t - x["t"]) < 0.6 and s == x["seite"] for t, s in mein)]
    falsch = [m for m in mein if nah(*m, a["keiner"])]
    neu = [m for m in mein if not nah(*m, a["echt"]) and not nah(*m, a["keiner"])]
    print(f"Aufschläge: {len(echt)} der {len(a['echt'])} im Bild bestätigten wieder gefunden (gezeigt werden {a['gezeigt']}), "
          f"{len(falsch)} bekannte Fehlalarme, {len(neu)} neue Stellen" + (f", im Bild nachsehen: {[(round(t, 1), s) for t, s in neu]}" if neu else ""))


def arten(kern: dict, truth: dict, viel: bool, ohne: list[str]) -> None:
    hits = [e for e in kern["ereignisse"] if not e["aufsprung"] and not e["aufschlag"]]
    count = {"vorn": [0, 0, 0, 0], "hinten": [0, 0, 0, 0]}  # richtig, falsch, offen, Schlag nicht gefunden
    niemand = benannt = 0
    for x in truth["schlaege"]:
        if any(x.get(k) for k in ohne):
            continue
        t = x["frame"] / truth["fps"]
        q = min((e for e in hits if e["seite"] == x["seite"] and abs(e["t"] - t) < SAME), key=lambda e: abs(e["t"] - t), default=None)
        art = q and q["artLinks" if x.get("linkshaender") else "artRechts"]
        if x["art"] == "keiner":
            niemand, benannt = niemand + 1, benannt + bool(art)
        elif x["art"] in ("vorhand", "rueckhand"):
            k = 3 if q is None else 2 if art is None else int(art.lower() != x["art"])
            count[x["seite"]][k] += 1
            if viel and k == 1:
                print(f"  falsch: {t:7.2f} s {x['seite']} {art.lower()} statt {x['art']}")
    for s, (r, f, o, n) in [*count.items(), ("gesamt", [sum(c) for c in zip(*count.values())])]:
        print(f"Schlagart {s:6s}: {r} richtig, {f} falsch, {o} offen, {n} Schläge nicht gefunden")
    print(f"{niemand} vermeintliche Schläge, bei denen niemand schlägt: {benannt} davon trotzdem benannt")
    if "volleys" in truth:
        w = [(v["frame"] / truth["fps"], v["seite"]) for v in truth["volleys"]]
        mein = [(e["t"], e["seite"]) for e in hits if e["volley"]]
        gleich = lambda p, q: p[1] == q[1] and abs(p[0] - q[0]) < SAME  # noqa: E731
        print(f"Volleys: {sum(any(gleich(x, m) for m in mein) for x in w)} von {len(w)} erkannt, zu viel: {[(round(t, 1), s) for t, s in mein if not any(gleich((t, s), x) for x in w)]}")


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("kern")
    ap.add_argument("--punkte")
    ap.add_argument("--arten")
    ap.add_argument("--ohne", nargs="*", default=[], help="Schläge mit diesen Kennzeichen weglassen, etwa nach_ausholen angeschnitten")
    ap.add_argument("-v", action="store_true", help="einzelne Fehler zeigen")
    args = ap.parse_args()
    kern = lies(args.kern)
    if args.punkte:
        punkte(kern, lies(args.punkte), args.v)
    if args.arten:
        arten(kern, lies(args.arten), args.v, args.ohne)


if __name__ == "__main__":
    main()
