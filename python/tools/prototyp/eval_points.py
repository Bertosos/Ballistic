"""Gewinner messen: gewinner.csv von pipeline.py gegen die von Hand notierten Punkte.

Aufruf: eval_points.py pruefdaten/halle_5min_punkte.json <gewinner.csv>"""
import csv, json, sys


def main():
    truth = {p['punkt']: p for p in json.load(open(sys.argv[1], encoding='utf-8'))['punkte']}
    rows = [r for r in csv.DictReader(open(sys.argv[2], encoding='utf-8-sig'), delimiter=';') if int(r['punkt']) in truth]
    for r in rows:
        w = truth[int(r['punkt'])]
        print(f"Punkt {r['punkt']:>2}: {r['gewinner']:4} {'ok    ' if r['gewinner'] == w['seite'] else 'FALSCH'} | nur Ball {r['nur_ball']:4} "
              f"{'ok    ' if r['nur_ball'] == w['seite'] else 'FALSCH'} (vorn {r['ball_vorn']}) | {'sicher  ' if r['sicher'] == '1' else 'unsicher'} | "
              f"{r['aufschlaeger']}:{r['rueckschlaeger']} | {r['grund']} | notiert: {w['ende']} {w['wie']}")
    right = lambda key, rs: sum(r[key] == truth[int(r['punkt'])]['seite'] for r in rs)
    sure = [r for r in rows if r['sicher'] == '1']
    print(f"Gewinner {right('gewinner', rows)} von {len(truth)}, nur Ball {right('nur_ball', rows)} von {len(truth)}, "
          f"davon als sicher gemeldet {right('gewinner', sure)} von {len(sure)}")


if __name__ == '__main__':
    main()
