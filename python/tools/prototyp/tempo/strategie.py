"""Lückenfenster gezielter wählen. Alle Regeln kennen nur, was der Auswerter zu diesem Zeitpunkt auch weiß."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import sys; pass
from variante import *
_bew={}
def bewegt(name):
    if name not in _bew:
        z,k,n=vorlage(name)[0]; P=lambda s,f:[tuple(int(x)/f for x in p.split(',')) for p in s.split()]
        _bew[name]=[(P(t[1],1000),P(t[2],1000)) for t in (z[k+1+i].split(';') for i in range(n))]
    return _bew[name]
class Sicht:
    """Was ist rund um Bild i bekannt? Treffer des ersten Durchgangs und bewegte Flecken."""
    def __init__(s,name,L):
        s.L=L; s.fps=L.fps; s.w=1920 if name!='halle_21min' else 1280; s.px=s.w/1920; s.b=bewegt(name); s.weit=rund(.33*s.fps)
    def treffer(s,i): return s.L.treffer.get(i,[])
    def nachbar(s,i,d,grenze):
        j=i+d
        for k in range(s.weit):
            if 0<=j<grenze and s.treffer(j): return j
            j+=d
        return None
def regel(name,beid=True,vmin=1.0,flecken=True,einseitig=None,versuche=2):
    """darf-Funktion. vmin: px je Bild bei 30/s und 1920 Spalten; einseitig: so viele s hinter/vor der Spur; versuche: Fenster je Bild."""
    st={}
    def darf(L,a,ids):
        S=st.get('S') or st.setdefault('S',Sicht(name,L)); vers=st.setdefault('v',{}); r=30/L.fps
        def lohnt(i):
            if S.treffer(i) or vers.get(i,0)>=versuche: return False
            v=S.nachbar(i,-1,L.n); h=S.nachbar(i,1,L.n)
            if v is not None and h is not None and beid:
                d=min((np.hypot(p[0]-q[0],p[1]-q[1]),p,q) for p in S.treffer(v) for q in S.treffer(h))
                if d[0]/(h-v)<vmin*S.px*r: return False
                if flecken:
                    p,q=d[1],d[2]; t=(i-v)/(h-v); u=(p[0]+t*(q[0]-p[0]),p[1]+t*(q[1]-p[1])); tol=(12+.15*d[0])*S.px
                    if any(np.hypot(b[0]-u[0],b[1]-u[1])<tol for l in S.b[i] for b in l): return False
                return True
            if einseitig is None: return False
            j=v if v is not None else h
            if j is None or abs(i-j)>max(1,rund(einseitig*L.fps)): return False
            s=-1 if v is not None else 1 # davon weg: gehört der Treffer zu etwas, das sich bewegt?
            for k in range(1,rund(.12*L.fps)+2):
                if S.treffer(j+s*k):
                    d=min(np.hypot(p[0]-q[0],p[1]-q[1]) for p in S.treffer(j) for q in S.treffer(j+s*k))/k
                    return vmin*S.px*r<=d<=180*S.px*r
            return False
        ok=any(lohnt(i) for i in ids)
        if ok:
            for i in ids: vers[i]=vers.get(i,0)+1
        return ok
    return darf
def nutzbar(name):
    return [None if z.strip()=='-' else tuple(map(float,z.split())) for z in open(DATEN+f'/basis/{PAKET.get(name,name)}.txt.spur')]
def pruefe(name,varianten):
    d=lade(name); fps=FPS[name]; sp=nutzbar(name); im=lambda i,p: sp[i] is not None and np.hypot(p[0]-sp[i][0],p[1]-sp[i][1])<6
    zahl=lambda K:sum(any(im(i,p) for p in l) for i,l in enumerate(K))
    B=luecken(d,fps); KB=B.kandidaten(); E=einmal(d,fps); z0,zE=zahl(KB),zahl(E.kandidaten())
    print(f'{name}: heute {B.zahl} Fenster ({B.zahl/d[0]:.3f} je Bild), Basis {E.zahl}; Spurbilder heute {z0}, einmal {zE}')
    for v,kw in varianten.items():
        L=luecken(d,fps,darf=regel(name,**kw)); K=L.kandidaten(); ablage_diff(name,v,KB,K)
        print(f'  {v:14s} {L.zahl:6d} Fenster ({L.zahl/B.zahl:.0%} von heute, Lücken {(L.zahl-E.zahl)/(B.zahl-E.zahl):.0%}); Spurbilder {zahl(K)}, {(zahl(K)-zE)/max(1,z0-zE):.0%} des Lückengewinns',flush=True)
    ablage_diff(name,'v0_einmal',KB,E.kandidaten())
V={'v1_beid':dict(vmin=0,flecken=False),'v2_bewegt':dict(vmin=1.5,flecken=False),'v3_flecken':dict(vmin=1.5),
   'v4_ein.07':dict(vmin=1.5,einseitig=.07),'v5_ein.13':dict(vmin=1.5,einseitig=.134),'v6_ein.13_1x':dict(vmin=1.5,einseitig=.134,versuche=1),'v7_beid_1x':dict(vmin=1.5,versuche=1)}
if __name__=='__main__':
    for n in sys.argv[1:]: pruefe(n,V)
