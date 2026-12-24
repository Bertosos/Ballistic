"""Studie: Was brächte eine Körperhaltung (Pose) je Schlag? Ergebnis: docs/RECHERCHE_OPEN_SOURCE.md, Nachtrag.

Prüfdaten: github.com/David-dsv/tennis-bounce-hit-benchmark (CC BY 4.0) mit Ballspur, Spielerkästen, 17 Körperpunkten (YOLOv8-pose) und von
Hand markierten Schlägen aus 8 Videos, die mit Ballistic nichts zu tun haben. Die Trefferzeit kommt in 1 und 3 aus der Markierung.

1. Vorhand/Rückhand: unsere Regel (ballistic/strokes.py) und die Lage beider Hände zum Rumpf.
2. Aufschlag: Handgelenk hoch über der Schulter, ohne Kenntnis der Trefferzeit gesucht.
3. Scheinschläge: Handgelenk-Tempo beim Schlag und zu Zeiten ohne Schlag.

Aufruf: studie_pose.py <Ordner des Benchmarks>"""
import json, sys, warnings
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from ballistic.court import Side  # noqa: E402
from ballistic.strokes import ball_on_right, body_offset, stroke  # noqa: E402

warnings.filterwarnings("ignore", category=RuntimeWarning)  # Bilder ohne Körperpunkte
DEV = {"tennis_demo3", "felix", "clay_am_40s", "hard_pro_40s"}  # Aufteilung des Benchmarks
SHOULDERS, WRISTS, HIPS = [5, 6], [9, 10], [11, 12]
NAMES = {"FH": "vorhand", "BH": "rueckhand"}


def load(root: Path):
    for f in sorted((root / "data/gt").glob("*.events_gt.json")):
        name = f.name.split(".")[0]
        d = json.loads((root / f"data/fixtures/{name}_event.json").read_text())
        n = len(d["players_per_frame"])
        uv = np.array([c if c and real else (np.nan, np.nan) for c, real in zip(d["kalman_centers"], d["kalman_is_real"])], float)
        players = {}
        for k, side in enumerate(("near", "far")):
            box, kp = [None] * n, np.full((n, 17, 2), np.nan)
            for i, pl in enumerate(d["players_per_frame"]):
                if len(pl) > k and pl[k] and pl[k].get("box"):
                    x1, y1, x2, y2 = pl[k]["box"]
                    box[i] = (x1, y1, x2 - x1, y2 - y1)
                    p = np.array(pl[k]["kps_xy"], float)
                    p[(np.array(pl[k]["kps_conf"], float) < 0.3) | (p.sum(1) == 0)] = np.nan
                    kp[i] = p
            players[side] = box, kp
        yield name, d["fps"], uv, players, json.loads(f.read_text())["events"]


def raised(kp):
    """Höheres Handgelenk über der Schulter, in Rumpflängen."""
    s = np.nanmean(kp[:, SHOULDERS, 1], 1)
    return (s - np.nanmin(kp[:, WRISTS, 1], 1)) / np.nanmedian(np.nanmean(kp[:, HIPS, 1], 1) - s)


def serve_times(up, fps, high):
    """Treffpunkt = höchster Punkt in den letzten 0,15 s mit gehobenem Arm. Früher ist es der Wurfarm."""
    runs = []
    for i in np.flatnonzero(up >= high):
        if runs and i - runs[-1][-1] <= 0.4 * fps:
            runs[-1].append(i)
        else:
            runs.append([i])
    late = [[i for i in r if r[-1] - i <= 0.15 * fps] for r in runs if len(r) >= max(2, 0.05 * fps)]
    return [r[int(np.argmax(up[r]))] for r in late]


def wrist_speed(box, kp, i, fps):
    """Handgelenk-Tempo zum Rumpf in +-0,15 s, Körperhöhen je Sekunde."""
    q, st = max(1, round(0.15 * fps)), max(1, round(0.05 * fps))
    a, b = max(0, i - q), min(len(box), i + q + 1)
    h = [x[3] for x in box[a:b] if x]
    if not h:
        return np.nan
    s = (kp[a:b] - np.nanmean(kp[a:b][:, SHOULDERS + HIPS], 1, keepdims=True))[:, WRISTS]
    v = np.linalg.norm(s[st:] - s[:-st], axis=2) / (st / fps) / np.median(h)
    return np.nanpercentile(v, 90) if np.isfinite(v).any() else np.nan


def main():
    clips, rows, rng = list(load(Path(sys.argv[1]))), [], np.random.default_rng(1)
    for name, fps, uv, players, events in clips:
        for e in events:
            if e["label"] != "H" or e.get("stroke") not in NAMES or e.get("tag") in ("toss", "replay", "offscreen"):
                continue
            i, near, (box, kp) = e["frame"], e["player"] == "near", players[e["player"]]
            off = body_offset(uv, lambda j: box[j] if 0 <= j < len(box) else None, i / fps, fps)
            w = max(1, round(0.03 * fps))
            k = np.nanmedian(kp[max(0, i - w) : i + w + 1], axis=0)
            h = box[i][3] if box[i] else np.nan
            hands = (1 if near else -1) * (np.nanmean(k[WRISTS, 0]) - np.nanmean(k[SHOULDERS + HIPS, 0])) / h
            rows.append(dict(clip=name, dev=name in DEV, h=h, hands=hands, truth=NAMES[e["stroke"]],
                             rule=stroke(ball_on_right(off, Side.NEAR if near else Side.FAR))))
    dev = [r for r in rows if r["dev"] and np.isfinite(r["hands"])]
    cut = max(np.arange(-0.15, 0.16, 0.01), key=lambda t: sum((r["hands"] > t) == (r["truth"] == "vorhand") for r in dev))
    for r in rows:
        d = r["hands"] - cut
        r["pose"] = None if not abs(d) >= 0.03 else "vorhand" if d > 0 else "rueckhand"
        r["both"] = r["rule"] or r["pose"]

    def tally(rs, key):
        ok, none = sum(r[key] == r["truth"] for r in rs), sum(r[key] is None for r in rs)
        return f"{ok:3d} / {len(rs) - ok - none:2d} / {none:2d}"

    print(f"1. Vorhand/Rückhand (richtig / falsch / offen); Grenze der Hände an dev gewählt: {cut:+.2f} Körperhöhen")
    for label, rs in (("alle", rows), ("dev", [r for r in rows if r["dev"]]), ("test", [r for r in rows if not r["dev"]]),
                      ("Spieler unter 80 px", [r for r in rows if r["h"] < 80]), ("Spieler ab 80 px", [r for r in rows if r["h"] >= 80])):
        print(f"   {label:20s} unsere Regel {tally(rs, 'rule')}   nur Pose {tally(rs, 'pose')}   Regel, sonst Pose {tally(rs, 'both')}")
    print("2. Aufschläge aus dem gehobenen Arm")
    for high in (0.6, 0.8, 1.0):
        for side in ("near", "far"):
            found, total, extra, err = 0, 0, 0, []
            for name, fps, uv, players, events in clips:
                t = serve_times(raised(players[side][1]), fps, high)
                hit = [e["frame"] for e in events if e["label"] == "H" and e.get("player") == side and e.get("stroke") == "serve"]
                smash = [e["frame"] for e in events if e["label"] == "H" and e.get("player") == side and e.get("stroke") == "smash"]
                near = [min((abs(c - s), c - s) for c in t) if t else (1e9, 0) for s in hit]
                err += [d / fps for a, d in near if a <= 0.5 * fps]
                total += len(hit)
                extra += sum(all(abs(c - s) > 0.5 * fps for s in hit + smash) for c in t)
            e = np.abs(err)
            print(f"   Arm >= {high} {side:4s}: {len(err):2d} von {total}, {extra:2d} andere; Zeitfehler Median {1000 * np.median(e):3.0f} ms, <= 50 ms: {(e <= 0.05).sum()}")
    print("3. Handgelenk-Tempo")
    for side in ("near", "far"):
        real, none = [], []
        for name, fps, uv, players, events in clips:
            hit = [e["frame"] for e in events if e["label"] == "H" and e.get("player") == side]
            q, n = round(0.45 * fps), len(uv)
            real += [wrist_speed(*players[side], i, fps) for i in hit]
            free = [i for i in range(q, n - q) if all(abs(i - h) > q for h in hit)]
            none += [wrist_speed(*players[side], int(i), fps) for i in rng.choice(free, 40)]
        real, none = (np.array(z)[np.isfinite(z)] for z in (real, none))
        auc = np.mean([(none < q).mean() + 0.5 * (none == q).mean() for q in real])
        print(f"   {side:4s}: Schlag {np.median(real):.1f}, ohne Schlag {np.median(none):.1f}, AUC {auc:.2f}; "
              f"wer 90 % der Schläge behält, verwirft {100 * (none < np.percentile(real, 10)).mean():.0f} % der übrigen Zeitpunkte")


if __name__ == "__main__":
    main()
