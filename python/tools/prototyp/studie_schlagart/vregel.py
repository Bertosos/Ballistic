import os
import sys; sys.path[:0]=[os.path.dirname(os.path.abspath(__file__)),os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")]
from volley import *
SAND={366.557:0,455.7939:None,470.8392:0,515.81:0,517.8556:0,583.6466:0,586.5254:1,858.0858:1,888.02:0,899.3423:None}
X=os.environ["BALLISTIC_DATEN"] + "/daten/paket/x/"
MF={"sand17":"sand_17min","halle5":"halle_5min","halle9":"halle_9min","ntrp":"halle_21min_ntrp","hart":"hartplatz"}
def kamera(v):
    """Kamerahoehe je Netzabstand: erwartete Koerperhoehe [px] in Tiefe y, aus dem Kopf der Messdaten."""
    L=[l for _,l in zip(range(4),open(X+MF[v]+".txt"))]; w,h=map(int,L[1].split()[2:4]); c=np.array(L[2].split()[1:],float)
    P=np.array([[c[0],0,w/2],[0,c[0],h/2],[0,0,1.]])@np.c_[c[1:10].reshape(3,3),c[10:13]]
    def g(y):
        a,b=P@[0,y,0,1],P@[0,y,1.8,1]; return a[1]/a[2],a[1]/a[2]-b[1]/b[2]
    return g
def merk(v,e,d,g):
    y=(1 if e["seite"]=="hinten" else -1)*(e["netz"] or 9); foot,h=g(y); t=e["t"]*d["fps"]
    return [((i-t)/d["fps"],(foot-q)/h) for i,_,q in e["ball"]]
def umkehr(p,fl,ende,tief,auf):
    """Fiel der Ball seit dem Schlag des Gegners im Bild um `tief` und stieg danach vor `ende` wieder um `auf` Koerperhoehen?"""
    top=lo=None
    for k,z in p:
        if k<-fl+.1 or k>ende: continue
        if top is None: top=lo=z; continue
        if z>lo+auf and top-lo>tief: return True
        if z<lo: lo=z
        elif z>top and top-lo<=tief: top=lo=z
    return False
def faellt(p,fl,tief,fuss):
    top=None
    for k,z in p:
        if k<-fl+.1 or k>-.1: continue
        top=z if top is None else max(top,z)
        if top-z>tief and z<fuss: return True
    return False
def neu(flug=1.8,ende=-.2,tief=.3,auf=.1,boden=.15,kopf=1.1,um=True,fuss=None):
    def f(v,e,fl,b,d,p):
        if b or e["netz"] is None or e["netz"]>9.5: return False
        nah=[z for k,z in p if -.1<=k<=.05]; hoch=bool(nah) and max(nah)>=kopf
        if fl>(2.0 if hoch else flug): return False
        if um and umkehr(p,fl,ende,tief,auf): return False
        if nah and min(nah)<boden: return False
        if fuss is not None and e['seite']=='hinten' and faellt(p,fl,tief,fuss): return False
        return True
    return f
if __name__=="__main__":
    G={v:kamera(v) for v in FILES}; K=[]
    for v in FILES:
        for (v,e,fl,b,air,a,d) in kandidaten(v):
            if v=="sand17": air=SAND.get(round(e["t"],4),0) if not b else 0
            K.append((v,e,fl,b,air,a,d,merk(v,e,d,G[v])))
    def pr(n,f,zeig=False):
        o={}
        for (v,e,fl,b,air,a,d,p) in K:
            if air is None: continue
            x=f(v,e,fl,b,d,p); c=o.setdefault(v,[0,0,0]); c[0]+=bool(air and x); c[1]+=bool(air); c[2]+=bool(x and not air)
            if zeig and bool(air)!=bool(x): print("     ",v,round(e["t"],1),e["seite"],"uebersehen" if air else "zu viel ("+a+")","flug",round(fl,2))
        t=np.sum(list(o.values()),0); print(f"{n:42s}"," ".join(f"{v} {c[0]}/{c[1]} +{c[2]}" for v,c in o.items())," alle %d/%d zu viel %d"%tuple(t))
    pr("heute",lambda v,e,fl,b,d,p:e["volley"])
    pr("Flug 1,8",neu(um=False,boden=-9))
    for fu in(0,-.1,-.2): pr(f"Flug + unter den Fuessen {fu}",neu(um=False,boden=-9,fuss=fu))
    pr("Flug + Umkehr + Fuesse 0",neu(boden=-9,fuss=0)); pr("alles, Boden .0",neu(boden=0,fuss=0),True)
