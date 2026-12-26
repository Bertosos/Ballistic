#!/usr/bin/env python3
"""Punkte, Aufschläge und Gewinner an allen sieben Prüfvideos, eine Zeile je Video. Rechnet mit den Messdaten vom S23.

    python tools/prototyp/punkte_alle.py <datenordner> --python <zielordner>   # mit den Python-Modulen rechnen und vergleichen
    python tools/prototyp/punkte_alle.py <datenordner> --kern <zielordner>     # mit dem Rechenkern der App (vorher messlauf.sh --baue)
    python tools/prototyp/punkte_alle.py --nur <zielordner> [-v]               # nur vergleichen, was dort liegt
Mehrere Zielordner bei --nur: untereinander, etwa vorher und nachher.

Im Datenordner: paket/*.txt (Messdaten-Paket.zip) und sand24/{messdaten.txt,spieler.csv} (Messdaten des neuen Sandvideos), siehe docs/strang_4.md.
"""
from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
from concurrent.futures import ProcessPoolExecutor

_h = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, _h)

from eval_app import lies, vergleiche, wahrheit  # noqa: E402

PRUEF = os.path.join(_h, "pruefdaten")
VIDEOS = {  # Name: Messdaten, Wahrheit
    "sand24": ("sand24/messdaten.txt", "sand_24min"),
    "sand17": ("paket/sand_17min.txt", "sand_17min"),
    "halle21": ("paket/halle_21min_ntrp.txt", "halle_21min"),
    "hart7": ("paket/hartplatz.txt", "hartplatz_7min"),
    "halle74": ("paket/halle_74min.txt", "halle_74min"),
    "halle5": ("paket/halle_5min.txt", "halle_5min"),
    "halle9": ("paket/halle_9min.txt", "halle_9min"),
}


def _farben(ordner: str, name: str) -> str | None:
    p = os.path.join(ordner, os.path.dirname(VIDEOS[name][0]), "spieler.csv")
    return p if os.path.exists(p) else None


def rechne_python(ordner: str, name: str, ziel: str) -> None:
    import csv

    import messdaten as md
    from ballistic.court import CourtHalf, Side

    m = md.read(os.path.join(ordner, VIDEOS[name][0]))
    farben = _farben(ordner, name)
    if farben:
        with open(farben, encoding="utf-8") as fh:
            m.clothes = list(csv.DictReader(fh, delimiter=";"))
    _, flat, res = md.analyze(m, m.sound)
    seite = {Side.NEAR: "vorn", Side.FAR: "hinten"}
    out = [{"t": p.t, "aufschlaege": [s.t for s in p.serves], "seite": seite[p.side], "haelfte": "EINSTAND" if p.half is CourtHalf.DEUCE else "VORTEIL",
            "vorn": q.end.near, "ball": seite[q.end.winner], "grund": q.end.reason, "ende": q.end.t, "gewertet": seite[q.winner] if q.scored.counts else None, "sicher": q.sure}
           for p, q in zip(res.points, md.winners(m, flat, res))]
    with open(os.path.join(ziel, name + ".json"), "w", encoding="utf-8") as fh:
        json.dump({"punkte": out, "schnitte": list(res.cuts), "schlaege": [[h.t, seite[h.side], h.serve] for h in res.hits]}, fh)


def rechne_kern(ordner: str, name: str, ziel: str) -> None:
    farben = _farben(ordner, name)
    subprocess.run([os.path.join(_h, "messlauf.sh"), os.path.join(ziel, name + ".json"), os.path.join(ordner, VIDEOS[name][0]), *([farben] if farben else [])],
                   check=True, capture_output=True)


def zeige(ordner: str, viel: bool) -> None:
    print(f"\n{ordner}\n{'Video':8s} | {'Punkte':>12s} zu viel | Aufschläge, falsch | {'Ball':>10s} deutlich | {'Spielstand':>10s} sicher")
    for name, (_, w) in VIDEOS.items():
        pfad = os.path.join(ordner, name + ".json")
        if not os.path.exists(pfad):
            continue
        e = vergleiche(lies(pfad), wahrheit(os.path.join(PRUEF, w + "_punkte.json")))
        auf = f"{e['aufschlaege_echt']} von {e['aufschlaege_gibt']}, {e['aufschlaege_falsch']}{'+' + str(len(e['aufschlaege_ungenau'])) + 'u' if e['aufschlaege_ungenau'] else ''}" if e["aufschlaege_gibt"] else f"mind. {e['aufschlaege_falsch']} falsch"
        print(f"{name:8s} | {e['gefunden']:3d} von {e['gibt']:3d}   {e['zu_viel']:3d}   | {auf:>18s} | {e['ball'][0]:3d} von {e['ball'][1]:3d} {e['deutlich'][0]:3d}/{e['deutlich'][1]:<3d}"
              f"  | {e['stand'][0]:3d} von {e['stand'][1]:3d} {e['sicher'][0]:3d}/{e['sicher'][1]:<3d}")
        if viel:
            print("     fehlen", e["fehlen"], "\n     zu viel", e["zu_viel_wo"], "\n     falsch nur Ball", e["falsch_ball"], "\n     davon deutlich", e["falsch_deutlich"], "\n     falsche Aufschläge", e["falsch_wo"], "\n     Zeit ungenau (u)", e["aufschlaege_ungenau"])


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("daten", nargs="?")
    ap.add_argument("--python")
    ap.add_argument("--kern")
    ap.add_argument("--nur", nargs="*", default=[])
    ap.add_argument("--videos", nargs="*", default=list(VIDEOS))
    ap.add_argument("-v", action="store_true")
    a = ap.parse_args()
    for ziel, rechne, zugleich in ((a.python, rechne_python, 4), (a.kern, rechne_kern, 3)):
        if ziel:
            os.makedirs(ziel, exist_ok=True)
            reihe = sorted(a.videos, key=lambda n: -os.path.getsize(os.path.join(a.daten, VIDEOS[n][0])))  # das längste zuerst
            with ProcessPoolExecutor(zugleich) as pool:
                for f in [pool.submit(rechne, a.daten, n, ziel) for n in reihe]:
                    f.result()
            zeige(ziel, a.v)
    for ziel in a.nur:
        zeige(ziel, a.v)


if __name__ == "__main__":
    main()
