from merkmale import *
R={v:load(v)[1] for v in FILES}
def turn(r,lo,hi,need=2):
    X=canon(r)
    if X is None: return None
    m=(OFF>=lo)&(OFF<=hi); d=(X[m][:,12,2]-X[m][:,11,2]); d=d[np.isfinite(d)]
    return None if len(d)<need else float(np.median(d))
if __name__=="__main__":
    from sklearn.metrics import roc_auc_score
    rows=[r for v in R for r in R[v] if r["art"] in("vorhand","rueckhand")]
    for lo,hi in((-14,-10),(-12,-8),(-10,-6),(-8,-4),(-6,-2),(-12,-4),(-14,-4),(-10,-2)):
        t=[turn(r,lo,hi) for r in rows]; o=[]
        for v in R:
            q=[(a,r["art"]=="vorhand") for a,r in zip(t,rows) if a is not None and r["video"]==v]; a=np.array([x[0] for x in q]); y=np.array([x[1] for x in q])
            best=min(((a>c)!=y).sum() for c in np.linspace(-.15,.15,61)); o.append(f"{v} {roc_auc_score(y,a):.3f} n={len(y)} 0:{((a>0)!=y).sum()} best:{best}")
        print(lo,hi," | ".join(o))
    a=np.array([x for x,r in zip([turn(r,-12,-4) for r in rows],rows) if x is not None]); y=np.array([r["art"]=="vorhand" for r in rows if turn(r,-12,-4) is not None])
    print("Vorhand  Perzentile 2/10/50/90:",np.percentile(a[y],[2,10,50,90]).round(3)); print("Rueckhand Perzentile 10/50/90/98:",np.percentile(a[~y],[10,50,90,98]).round(3))
    print("falsch bei Grenze 0:"); 
    for r in rows:
        x=turn(r,-12,-4)
        if x is not None and (x>0)!=(r["art"]=="vorhand"): print("  ",r["video"],round(r["e"]["t"],2),r["seite"],r["art"],round(x,3),"Ball",ball_art(r["e"],r["left"]),"versatz",r.get("versatz_s"))
    k=[turn(r,-12,-4) for v in R for r in R[v] if r["art"]=="keiner"]; print("keiner:",len(k),"mit Drehung",sum(x is not None for x in k),"|Drehung| Median",np.median([abs(x) for x in k if x is not None]).round(3))
