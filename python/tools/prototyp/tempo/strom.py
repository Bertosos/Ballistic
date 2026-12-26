"""Die streamfähige Fensterwahl mit den vorab gerechneten Fenstern."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import sys; pass
from strategie import *
import ballistic.windows as W, time, importlib
def strom(d,name,**kw):
    L=Lauf(d,FPS[name]); w=1280 if name=='halle_21min' else 1920; alt={k:getattr(W,k) for k in kw if k.isupper()}
    for k,v in kw.items():
        if k.isupper(): setattr(W,k,v)
    L.wo={}
    def run(a,wo):
        L.wo[a]=wo; L.rechne(a)
        for k,(m,t) in enumerate(L.erg.get(a,())): c.found(a+k*L.ab,[(p[0],p[1]) for p in t])
    c=W.WindowChooser(FPS[name],w,run,**{k:v for k,v in kw.items() if not k.isupper()})
    for i in range(L.n): c.add(i)
    c.finish()
    for k,v in alt.items(): setattr(W,k,v)
    assert c.done==L.n; return L
def lohn(name,varianten):
    d=lade(name); fps=FPS[name]; sp=nutzbar(name); im=lambda i,p: sp[i] is not None and np.hypot(p[0]-sp[i][0],p[1]-sp[i][1])<6
    zahl=lambda K:sum(any(im(i,p) for p in l) for i,l in enumerate(K))
    B=luecken(d,fps); KB=B.kandidaten(); E=einmal(d,fps); print(f'{name}: heute {B.zahl} ({B.zahl/d[0]:.3f} je Bild), Basis {E.zahl}, Spurbilder heute {zahl(KB)}, einmal {zahl(E.kandidaten())}',flush=True)
    if not os.path.exists(DATEN+f'/var/{name}.v0_dreimal.txt'): ablage_diff(name,'v0_einmal',KB,E.kandidaten()); ablage_diff(name,'v0_dreimal',KB,dreimal(d,fps).kandidaten())
    for v,kw in varianten.items():
        L=strom(d,name,**kw); K=L.kandidaten(); ablage_diff(name,v,KB,K); erst=sum(a%(3*L.ab)<L.ab for a in L.gelaufen)
        print(f'  {v:9s} {L.zahl:6d} = {L.zahl/B.zahl:.0%} von heute (erster Durchgang {erst/E.zahl:.0%} der Basis, Lücken {L.zahl-erst}); Spurbilder {zahl(K)}',flush=True)
VAR={'s1':dict(every=1),'s3':dict(every=3)}
def zusatz(name):
    """Streifen und kleiner Ausschnitt: Treffer außerhalb weglassen (genähert), wo gerechnet die echten Treffer des Ausschnitts nehmen."""
    from ballistic.camera import Camera
    z=open(paket(name)).read(4000).split('\n'); c=np.array(z[2].split()[1:],float); w,h=(int(x) for x in z[1].split()[2:4])
    top,H=W.strip(Camera(np.array([[c[0],0,w/2],[0,c[0],h/2],[0,0,1.]]),c[1:10].reshape(3,3),c[10:13],w,h)); s=512/w; oy=144-s*h/2
    n,ab,erg=lade(name); fps=FPS[name]; KB=luecken((n,ab,erg),fps).kandidaten(); f=DATEN+f'/fenster/{name}.klein192x144.pkl'; kl=pickle.load(open(f,'rb')) if os.path.exists(f) else None
    drin=lambda t:[p for p in t if top<=p[1]*s+oy<top+H]
    if kl: # nur der kleine Ausschnitt, echt gerechnet
        e2={a:(kl[a] if a in kl else v) for a,v in erg.items()}; L=strom((n,ab,e2),name,every=3); ablage_diff(name,'k3',KB,L.kandidaten())
    e3={a:[(m,drin(t)) for m,t in ((kl[a] if kl and a in kl else v))] for a,v in erg.items()}; L=strom((n,ab,e3),name,every=3); ablage_diff(name,'n3',KB,L.kandidaten())
    klein=sum(v is not None for v in L.wo.values()); print(f'  {name}: Streifen ab {top}, {H} Zeilen; {L.zahl-klein} Fenster im Streifen, {klein} klein; Netzfläche {((L.zahl-klein)*H/288+klein*192*144/147456)/luecken((n,ab,erg),fps).zahl:.0%} von heute',flush=True)
if __name__=='__main__':
    for n in sys.argv[1:]: lohn(n,VAR); zusatz(n)
