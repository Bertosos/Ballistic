from merkmale import *
from collections import Counter
R={v:load(v)[1] for v in FILES}; FR=[-12,-9,-6]
for v in R:
    c=Counter()
    for r in R[v]:
        if r["art"] not in("vorhand","rueckhand"): continue
        e=r["e"]
        if e is None: c[r["seite"],"kein Schlag"]+=1; continue
        k=[q+14 for q in FR]; box=np.isfinite(e["bx"][k,0]).sum(); pe=(e["pe"][k]>=.5).sum()
        why="kein Kasten" if box<2 else "Netz sieht keinen Menschen" if pe<2 else "ok"
        far=np.nanmax(e["bx"][k,4]) if box else np.nan
        if why=="ok":
            X=canon(r); d=np.nanmedian([X[q,12,2]-X[q,11,2] for q in k if np.isfinite(X[q,11,2])]); why="ok" if abs(d)>.1 else "Drehung klein"
        c[r["seite"],why]+=1
    print(v,dict(c))
d,_=load("hart"); print("Kaesten je hinterem Schlag (hart):",[len(e["kaesten"]) for e in hits(d) if e["punkt"] and e["seite"]=="hinten"])
b=[e["kaesten"][len(e["kaesten"])//2] for e in hits(d) if e["punkt"] and e["seite"]=="hinten" and e["kaesten"]]; print([(round(x[3]),round(x[4])) for x in b])
