from ganze_regel import *
def hoehe(r,lo=-.15,hi=.05,q=max):
    """Ball ueber der Oberkante des Kastens beim Treffer, in Kastenhoehen."""
    e=r["e"]
    if e is None or not e["kaesten"]: return None
    t=e["t"]*r["fps"]; B={int(b[0]):b[1:] for b in e["kaesten"]}; med=np.median([b[3] for b in B.values()]); o=[]
    for i,u,v in e["ball"]:
        if lo<=(i-t)/r["fps"]<=hi:
            n=min(B,key=lambda j:abs(j-i))
            if abs(n-i)/r["fps"]<=.2: b=B[n]; o.append((b[1]-v)/b[3])
    return q(o) if o else None
def handhoch(r):
    """Hoechste Schlaghand ueber der Nase in Koerperhoehen, Bilder -9 bis +1."""
    X=canon(r)
    if X is None: return None
    m=(OFF>=-9)&(OFF<=1); z=X[m][:,0,1]-np.minimum(X[m][:,16,1],X[m][:,15,1]); z=z[np.isfinite(z)]; return float(max(z)) if len(z) else None
if __name__=="__main__":
    al=[r for v in R for r in R[v] if r["e"] is not None and r["art"] not in("keiner","unklar")]
    h=[(hoehe(r),handhoch(r),r) for r in al]
    print("Schmetterbaelle:"); 
    for a,b,r in h:
        if r["art"] in("schmetterball","ueber_kopf"): print("  ",r["video"],round(r["e"]["t"],1),r["seite"],"Ball ueber Kopf",a and round(a,2),"Hand",b and round(b,2),"netz",r["e"]["netz"],"volley",r["e"]["volley"],"Heute:",today(r))
    rest=sorted([(a,b,r) for a,b,r in h if a is not None and r["art"] not in("schmetterball","ueber_kopf")],key=lambda x:-x[0])
    print("hoechste andere:"); 
    for a,b,r in rest[:14]: print("  ",r["video"],round(r["e"]["t"],1),r["seite"],r["art"],round(a,2),b and round(b,2),"netz",r["e"]["netz"])
    hb=sorted([b for a,b,r in h if b is not None and r["art"] in("vorhand","rueckhand")])[::-1]; print("Hand hoch, andere:",np.round(hb[:15],2))
    hin=[r for v in R for r in R[v]]; f=regel(.15,schwach="muss passen")
    def nurhinten(r):
        if r["seite"]=="hinten": return f(r)
        x=drehung(r,ersatz=False); p=art(x,.15); b=ball_art(r["e"],r["left"]); return p or (b if x is None else b if b and art(x,0.)==b else None)
    table(R,{"Ersatz beide":f,"Ersatz nur hinten":nurhinten}); print(keiner(nurhinten)); print("Suche hinten bei",{v:sum(1 for e in hits(load(v)[0]) if e["punkt"] and e["seite"]=="hinten" and (np.isfinite(e["t"])) ) for v in ()})
