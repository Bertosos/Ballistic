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


def wahrheit(pfad: str) -> dict:
    """Prüfdaten zu Punkten, einheitlich: je Punkt von/bis, aufschlag_seite, seite (Gewinner, None: unbekannt); aufschlaege: alle echten, wenn bekannt.

    Drei Formen gibt es: aus einer Punktetafel gelesen (von/bis), nach Angaben eines Spielers (t = 1. Aufschlag) und nur nummeriert; dort stehen
    die Zeiten in der Datei *_aufschlaege.json daneben."""
    w = lies(pfad)
    p = w["punkte"]
    if "von" in p[0]:
        return w
    if "t" in p[0]:
        p = [{**q, "aufschlag_seite": q["seite"] if q["aufschlag"] == q["gewinner"] else {"near": "far", "far": "near"}[q["seite"]]} for q in p]
        alle = None
    else:
        a = lies(pfad.replace("_punkte", "_aufschlaege"))
        nr = {q.get("nr", q["punkt"]): q for q in p}
        alle = [{"t": s["frame"] / a["fps"], "seite": SEITE[s["player"]]} for s in a["serves"]]
        erste = {}
        for s in a["serves"]:
            erste.setdefault(s["punkt"], s)
        p = [{**nr.get(n, {"seite": None}), "punkt": n, "t": s["frame"] / a["fps"], "aufschlag_seite": s["player"]} for n, s in erste.items()]
    enden = [q["t"] - SPIEL for q in p[1:]] + [float("inf")]
    p = [{**q, "von": q["t"] - SPIEL, "bis": bis} for q, bis in zip(p, enden)]
    return {**w, "punkte": p, **({"aufschlaege": {"gezeigt": len(alle), "echt": alle, "keiner": []}} if alle else {})}


SPIEL = 1.5  # s vor dem markierten 1. Aufschlag gehört schon zum Punkt


def vergleiche(kern: dict, truth: dict) -> dict:
    """Zählt gefundene Punkte, richtige Gewinner und Aufschläge. Ein Aufschlag ist sicher falsch, wenn dort im Bild keiner war oder gerade
    die andere Seite aufschlug; wo nicht jeder Aufschlag markiert ist, gibt es davon also mindestens so viele."""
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
    g = [(q, paar[q["punkt"]]) for q in w if q["punkt"] in paar and q["seite"]]
    klar = [(q, p) for q, p in g if max(p["vorn"], 1 - p["vorn"]) >= 0.8]
    sicher = [(q, p) for q, p in g if p["sicher"] and p["gewertet"]]
    ok = lambda l, k: (sum(p[k] == SEITE[q["seite"]] for q, p in l), len(l))  # noqa: E731
    mein = [(t, p["seite"]) for p in kern["punkte"] for t in p["aufschlaege"]]
    a = truth.get("aufschlaege")
    nah = lambda t, s, l: any(abs(t - x["t"]) < 0.6 and s == x["seite"] for x in l)  # noqa: E731
    spaet = []
    if a:  # gemeldet, aber mehr als 0,6 s neben dem echten Treffen desselben Punkts: kein Fehlalarm, nur die Zeit stimmt nicht
        spaet = [(t, s) for t, s in mein if not nah(t, s, a["echt"]) and not nah(t, s, a["keiner"]) and any(abs(t - x["t"]) < 1.6 and s == x["seite"] for x in a["echt"])]
        mein = [m for m in mein if m not in spaet]
        falsch = [(t, s) for t, s in mein if not nah(t, s, a["echt"])]
        echt = sum(nah(x["t"], x["seite"], [{"t": t, "seite": s} for t, s in mein]) for x in a["echt"])
    else:
        falsch = [(t, s) for t, s in mein if not any(drin(q, t) and SEITE[q["aufschlag_seite"]] == s for q in w)]
        echt = len(mein) - len(falsch)
    return {
        "gefunden": len(paar), "gibt": len(w), "zu_viel": len(extra), "zu_viel_wo": [(round(p["t"], 1), p["seite"]) for p in extra],
        "fehlen": [q["punkt"] for q in w if q["punkt"] not in paar], "ball": ok(g, "ball"), "deutlich": ok(klar, "ball"),
        "stand": ok(g, "gewertet"), "sicher": ok(sicher, "gewertet"), "falsch_ball": [q["punkt"] for q, p in g if p["ball"] != SEITE[q["seite"]]],
        "falsch_deutlich": [q["punkt"] for q, p in klar if p["ball"] != SEITE[q["seite"]]],
        "aufschlaege_ungenau": [(round(t, 1), s) for t, s in spaet], "aufschlaege_echt": echt, "aufschlaege_gibt": a["gezeigt"] if a else None, "aufschlaege_falsch": len(falsch),
        "falsch_wo": [(round(t, 1), s, "bekannt" if a and nah(t, s, a["keiner"]) else "neu") for t, s in falsch],
    }


def punkte(kern: dict, truth: dict, viel: bool) -> None:
    e = vergleiche(kern, truth)
    print(f"Punkte: {e['gefunden']} von {e['gibt']} gefunden, {e['zu_viel']} zu viel")
    print("Gewinner nur aus dem Ball: {} von {}, deutlich {} von {}".format(*e["ball"], *e["deutlich"]))
    print("Gewinner mit Spielstand: {} von {}, als sicher gemeldet {} von {}".format(*e["stand"], *e["sicher"]))
    if viel:
        print("  fehlen:", e["fehlen"])
        print("  zu viel:", e["zu_viel_wo"])
        print("  falscher Gewinner (nur Ball):", e["falsch_ball"])
    if "aufschlaege" not in truth:
        print(f"Aufschläge: {e['aufschlaege_echt'] + e['aufschlaege_falsch']} gemeldet, davon mindestens {e['aufschlaege_falsch']} falsch")
        return
    neu = [(t, s) for t, s, art in e["falsch_wo"] if art == "neu"]
    print(f"Aufschläge: {e['aufschlaege_echt']} der {len(truth['aufschlaege']['echt'])} im Bild bestätigten wieder gefunden (gezeigt werden {e['aufschlaege_gibt']}), "
          f"{len(e['falsch_wo']) - len(neu)} bekannte Fehlalarme, {len(neu)} neue Stellen" + (f", im Bild nachsehen: {neu}" if neu else ""))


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
        punkte(kern, wahrheit(args.punkte), args.v)
    if args.arten:
        arten(kern, lies(args.arten), args.v, args.ohne)


if __name__ == "__main__":
    main()
