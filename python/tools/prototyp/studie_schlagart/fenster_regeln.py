from merkmale import *
R={v:load(v)[1] for v in FILES}
C={id(r):canon(r) for v in R for r in R[v]}
def turnset(r,fr,need=2):
    X=C[id(r)]
    if X is None: return None
    d=np.array([X[k+14,12,2]-X[k+14,11,2] for k in fr]); d=d[np.isfinite(d)]
    return None if len(d)<need else float(np.median(d))
def rule(fr,T,mode):
    def f(r):
        t=turnset(r,fr); p=None if t is None or abs(t)<T else "vorhand" if t>0 else "rueckhand"; b=ball_art(r["e"],r["left"])
        if mode=="turn": return p
        if mode=="turn>ball": return p or b
        if mode=="widerspruch offen": return p if b is None else b if p is None else p if p==b else None
        if mode=="stark": # klare Drehung gewinnt, bei schwacher muss der Ball mitstimmen
            q=None if t is None else "vorhand" if t>0 else "rueckhand"
            if p: return p
            return b if b and (q is None or q==b) else None
    return f
fs={"heute":today}
for n,fr in {"5 Bilder -12..-4":(-12,-10,-8,-6,-4),"4 Bilder":(-12,-9,-6,-4),"3 Bilder -11,-8,-5":(-11,-8,-5),"3 Bilder -12,-9,-6":(-12,-9,-6),"9 Bilder":range(-12,-3)}.items():
    for T in(.1,.2): 
        for m in("turn","turn>ball","stark"): fs[f"{n} T{T} {m}"]=rule(fr,T,m)
fs["9 Bilder T.2 widerspruch offen"]=rule(range(-12,-3),.2,"widerspruch offen")
table(R,fs)
