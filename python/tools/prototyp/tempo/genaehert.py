"""Die Fensterwahl mit den vorab gerechneten Fenstern nachspielen, Streifen und Ausschnitt genähert: Treffer außerhalb fallen weg. genaehert.py <name> ...
Dauert Sekunden statt Stunden. Schreibt var/<name>.neu_genaehert.txt; danach kernlauf.sh und zeige.py. Echt gerechnet: streifenlauf.py."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
from strategie import *
import ballistic.windows as W
from ballistic.camera import Camera
def streifen(name):
    z=open(paket(name)).read(4000).split('\n'); c=np.array(z[2].split()[1:],float); w,h=(int(x) for x in z[1].split()[2:4])
    return *W.strip(Camera(np.array([[c[0],0,w/2],[0,c[0],h/2],[0,0,1.]]),c[1:10].reshape(3,3),c[10:13],w,h)),w,h
def genaehert(name):
    d=lade(name); n,ab,erg=d; top,H,w,h=streifen(name); s=512/w; oy=144-s*h/2-top; b,hh=W.SMALL; T={}; zahl=[0,0]
    def run(a,wo):
        x0,y0,x1,y1=0,0,512,H
        if wo is not None: x0=8*round(min(max(wo[0]*s-b/2,0),512-b)/8); y0=8*round(min(max(wo[1]*s+oy-hh/2,0),H-hh)/8); x1,y1=x0+b,y0+hh
        zahl[wo is not None]+=1
        for k,(m,t) in enumerate(erg.get(a,())):
            t=[p for p in t if x0<=p[0]*s<x1 and y0<=p[1]*s+oy<y1]; T.setdefault(a+k*ab,[]).extend(t); c.found(a+k*ab,[(p[0],p[1]) for p in t])
    c=W.WindowChooser(FPS[name],w,run)
    for i in range(n): c.add(i)
    c.finish(); L=Lauf(d,FPS[name]); L.treffer=T; heute=luecken(d,FPS[name]); ablage_diff(name,'neu_genaehert',heute.kandidaten(),L.kandidaten())
    print(f"{name}: Streifen ab {top}, {H} Zeilen; Fenster heute {heute.zahl}, neu {sum(zahl)}, davon klein {zahl[1]}; Netzfläche {(zahl[0]*H/288+zahl[1]*b*hh/147456)/heute.zahl:.0%}",flush=True)
if __name__=='__main__':
    for n in sys.argv[1:]: genaehert(n)
