import os
from ganze_regel import *
P2=os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "pruefdaten", "")
def kandidaten(v):
    d,rows=load(v); w=json.load(open(P2+FILES[v]+"_schlagart.json")); A=[(x["frame"]/w["fps"],x["seite"]) for x in w.get("volleys",[])]
    ev=d["ereignisse"]; out=[]
    lab={(r["e"]["t"],r["e"]["seite"]):r for r in rows if r["e"]}
    for k,e in enumerate(ev):
        if e["aufsprung"] or e["aufschlag"] or not e["punkt"]: continue
        j=next((j for j in range(k-1,-1,-1) if not ev[j]["aufsprung"]),None)
        if j is None or ev[j]["aufschlag"] or ev[j]["seite"]==e["seite"]: continue
        fl=e["t"]-ev[j]["t"]; b=any(x["seite"]==e["seite"] for x in ev[j+1:k]); r=lab.get((e["t"],e["seite"]))
        air=any(s==e["seite"] and abs(t-e["t"])<.35 for t,s in A)
        if air or (e["netz"] is not None and e["netz"]<=9.5): out.append((v,e,fl,b,air,r["art"] if r else "?",d))
    return out
if __name__=="__main__":
    for v in FILES:
        for (v,e,fl,b,air,a,d) in kandidaten(v):
            if b and not air: continue
            t=e["t"]*d["fps"]; B={int(q[0]):q[1:] for q in e["kaesten"]}; near=[q for i,q in B.items() if abs(i-t)<.3*d["fps"]]
            h=np.median([q[3] for q in near]) if near else None; foot=np.median([q[1]+q[3] for q in near]) if near else None
            pts=[(i-t)/d["fps"] for i,_,_ in e["ball"] if (i-t)/d["fps"]<=.15]
            s=" ".join(f"{(i-t)/d['fps']:+.2f}:{(foot-y)/h if h else y:.2f}" for i,u,y in e["ball"] if -.9<(i-t)/d["fps"]<=.2)
            q=s.split(); print(f"{v} {e['t']:.1f} {e['seite'][0]} {'LUFT' if air else '-':4s} {a[:6]:6s} App {'V' if e['volley'] else '-'} netz {e['netz'] and round(e['netz'],1)} flug {fl:.2f} aufspr {b} n{len(near)} | {' '.join(q[::max(1,len(q)//14)])}")
