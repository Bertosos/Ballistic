import os
import sys; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from daten import *
d,rows=load(sys.argv[1])
for r in rows:
    if r["art"] in("vorhand","rueckhand") and r["e"]:
        e=r["e"]; b=ball_art(e,r["left"]); h=hands(e); p=pose_art(h,r["left"])
        if b!=r["art"] and b is not None:
            t=e["t"]*r["fps"]; B={int(x[0]):x[1:] for x in e["kaesten"]}; s=1 if e["seite"]=="vorn" else -1
            pts=[]
            for i,u,v in e["ball"]:
                k=(i-t)/r["fps"]
                if -0.45<k<0.25:
                    n=min(B,key=lambda j:abs(j-i),default=None)
                    if n is not None: bx=B[n]; pts.append(f"{k:+.2f}:{s*(u-bx[0]-bx[2]/2)/bx[3]:+.2f}{'' if abs(n-i)<=2 else '*'}")
            print(f"{e['t']:8.2f} {e['seite']:6s} wahr {r['art']:9s} Ball {b:9s} Hand {'-' if h is None else '%+.2f'%h[0]} {p or '-'} versatz {r.get('versatz_s','')} | {' '.join(pts[::max(1,len(pts)//10)])}")
