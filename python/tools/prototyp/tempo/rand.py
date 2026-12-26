"""Verliert der kleine Ausschnitt Treffer am Rand? Treffer des ganzen Bildes, die im Ausschnitt liegen, nach Abstand zu dessen Rand: rand.py <name> <regel>"""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [_H]
from genaehert import *
name,regel=sys.argv[1:3]; n,ab,erg=lade(name); top,H,w,h=streifen(name); s=512/w; oy=144-s*h/2-top; auf=pickle.load(open(DATEN+f'/fenster/{name}.{regel}.auf.pkl','rb')); b,hh=W.SMALL
G=[0,4,8,12,16,24,32,48,200]; z=np.zeros((len(G),3),int); stark=np.zeros((4,2),int)
for a,(x0,y0,kl) in auf.items():
    for k,(m,t) in enumerate(erg.get(a,())):
        def abst(p):
            u,v=p[0]*s-x0,p[1]*s+oy-y0
            return min(u if x0>0 else 999,b-1-u if x0+b<512 else 999,v if y0+top>0 else 999,hh-1-v if y0+top+hh<288 else 999)
        drin=[p for p in t if x0<=p[0]*s<x0+b and y0<=p[1]*s+oy<y0+hh]
        for p in drin:
            j=np.searchsorted(G,abst(p),'right')-1; da=any(np.hypot(p[0]-q[0],p[1]-q[1])<6 for q in kl[k]); z[j,0]+=1; z[j,1]+=da
            if abst(p)>=16: q_=min(3,int(p[2]//10)); stark[q_,0]+=1; stark[q_,1]+=da
        for q in kl[k]:
            if not any(np.hypot(p[0]-q[0],p[1]-q[1])<6 for p in t): z[np.searchsorted(G,abst(q),'right')-1,2]+=1
print(name,regel,len(auf),'Ausschnitte'); print(' Abstand zum Rand [Netzpunkte] | im ganzen Bild | davon im Ausschnitt | nur im Ausschnitt')
for g,g2,(x,y,q) in zip(G,G[1:]+[999],z):
    if x or q: print(f'  {g:3d}-{g2:3d}  {x:6d} {y:6d} ({y/max(1,x):.1%}) {q:5d}')
print(' gesamt',z.sum(0)); print(' ab 16 vom Rand, nach Stärke des Flecks (Summe <10, <20, <30, mehr):',[f'{y}/{x}' for x,y in stark])
