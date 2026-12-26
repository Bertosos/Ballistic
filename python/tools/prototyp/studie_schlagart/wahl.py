from ganze_regel import *
import ganze_regel as ganz2
def regel2(T=.15,offen=True):
    def f(r):
        x=drehung(r); p=art(x,T)
        if p: return p
        b=ball_art(r["e"],r["left"])
        if x is None: return None if offen else b
        return b if b and art(x,0.)==b else None
    return f
for n in("e3",):
    for v in FILES: ganz2.EZ[v]=pickle.load(open(S+f"dev/{n}_{v}.pkl","rb"))
    print(n); fs={f"T{T} niemand erkannt: {'offen' if o else 'Ball'}":regel2(T,o) for T in(.1,.15,.2) for o in(True,False)}
    table(R,fs)
    for k,f in fs.items():
        c={}
        for v in R:
            for r in R[v]:
                if r["art"] in("keiner","aufschlag","unklar"): a=c.setdefault(r["art"],[0,0]); a[0]+=f(r) is not None; a[1]+=1
        print("  ",k,"trotzdem benannt:",c)
c={}
for v in R:
    for r in R[v]:
        if r["art"] in("keiner","aufschlag","unklar"): a=c.setdefault(r["art"],[0,0]); a[0]+=today(r) is not None; a[1]+=1
print("heute benannt",c)
