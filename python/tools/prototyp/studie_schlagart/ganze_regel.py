"""Ganze Regel: Drehung aus Kasten, sonst Drehung am Ball gesucht, sonst Ball."""
from merkmale import *
import pickle
R={v:load(v)[1] for v in FILES}; EZ={v:pickle.load(open(S+f"dev/e3_{v}.pkl","rb")) for v in FILES}
def drehung(r,fr=(-12,-9,-6),ersatz=True,need=2):
    e=r["e"]
    if e is None: return None
    for src in ("kasten","ersatz") if ersatz else ("kasten",):
        if src=="kasten": X=canon(r); use=fr
        else:
            o=EZ[r["video"]].get(e["nr"]); 
            if o is None: return None
            X=canon(dict(r,e=dict(e,lm=o[0],pe=o[1]))); use=(-12,-9,-6,-3)
        if X is None: continue
        z=np.array([X[k+14,12,2]-X[k+14,11,2] for k in use]); z=z[np.isfinite(z)]
        if len(z)>=need: return float(np.median(z))
    return None
def art(x,T): return None if x is None or abs(x)<T else "vorhand" if x>0 else "rueckhand"
def regel(T=.1,T0=None,ersatz=True,ball=True,schwach="ball"):
    def f(r):
        x=drehung(r,ersatz=ersatz); p=art(x,T)
        if p: return p
        if not ball: return None
        b=ball_art(r["e"],r["left"])
        if x is None: return b if schwach!="ohne ball ohne haltung" else None
        return b if b and art(x,.0)==b else None if schwach=="muss passen" else b
    return f
def keiner(f):
    k=[r for v in R for r in R[v] if r["art"] in("keiner","aufschlag","unklar")]; return sum(f(r) is not None for r in k),len(k)
if __name__=="__main__":
    fs={"heute":today,"Drehung+Ball ohne Ersatz":regel(ersatz=False)}
    for T in(.05,.1,.15,.2):
        fs[f"T{T} nur Drehung"]=regel(T,ball=False); fs[f"T{T} dann Ball"]=regel(T); fs[f"T{T} schwach: Ball muss passen"]=regel(T,schwach="muss passen"); fs[f"T{T} ohne Haltung offen"]=regel(T,schwach="ohne ball ohne haltung")
    table(R,fs)
    for n in("heute","T0.1 nur Drehung","T0.1 dann Ball","T0.15 schwach: Ball muss passen"): print(n,"benennt von keiner/aufschlag/unklar:",keiner(fs[n]))
    print("falsch bei T0.1 dann Ball:"); f=fs["T0.1 dann Ball"]
    for v in R:
        for r in R[v]:
            if r["art"] in("vorhand","rueckhand") and f(r) not in(None,r["art"]): x=drehung(r); print("  ",v,round(r["e"]["t"],2),r["seite"],"wahr",r["art"],"Drehung",None if x is None else round(x,2),"Ball",ball_art(r["e"],r["left"]),"versatz",r.get("versatz_s"))
