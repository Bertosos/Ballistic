"""Regeln für den kleinen Ausschnitt vergleichen, genähert mit vorab gerechneten Fenstern: varianten.py <name> ... -> var/<name>.r_<regel>.txt und je Zeile die
geschätzte Netzzeit am S23. Jede Regel sagt für ein Lückenfenster: Ausschnitt um diese Stelle oder (None) alles ansehen."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [_H]
from genaehert import *
MS={288:14.2,192:12.0}; KLEIN=3.0; LANGSAM=45.0 # px/s bei 1920 Spalten; langsamer fliegt kein Ball
def tempo(c,i):
    """Tempo des Balls über die Lücke bei Bild i, von davor nach danach; None: nicht auf beiden Seiten einer."""
    v,h=c._next(i,-1),c._next(i,1)
    return None if v is None or h is None else min(((p[0]-q[0])**2+(p[1]-q[1])**2)**.5 for p in c.hits[v] for q in c.hits[h])/(h-v)*c.gap/W.GAP_S/c.px
JETZT=lambda c,ids,wo:wo
def nochmal(c,ids,wo): return wo
def weiter(c,ids,wo):
    """auch die Bälle in 0,33 s ringsum müssen hineinpassen"""
    alt=c.around; c.around=c.gap
    try: return W.WindowChooser._where(c,ids)
    finally: c.around=alt
def beidseitig(c,ids,wo): return wo if all(i in c.hits or tempo(c,i) is not None for i in ids) else None
def kurz(c,ids,wo):
    """beidseitig, oder der nächste Ball ist höchstens 0,1 s entfernt: So kurz nach dem Ende einer Bahn ist er noch in der Nähe"""
    def nah(i): j=[x for x in (c._next(i,-1),c._next(i,1)) if x is not None]; return len(j)==2 or (j and abs(j[0]-i)<=c.around)
    return wo if all(i in c.hits or nah(i) for i in ids) else None
def fliegt(c,ids,wo): return wo if all(i in c.hits or (tempo(c,i) or 0)>=LANGSAM for i in ids) else None
def fliegt_weit(c,ids,wo): return weiter(c,ids,wo) if fliegt(c,ids,wo) is not None else None
def zweiter(c,ids,wo): return wo if ids[0]%(3*c.stride)>=2*c.stride else None
def mit_rand(rand,dann=JETZT):
    """Alle Bälle mindestens so viele Netzpunkte vom Rand des Ausschnitts: Näher daran fehlt dem Netz die Umgebung (rand.py: ab 48 Punkten 14309 von 14312
    Treffern wie im ganzen Bild, darunter 80 bis 98 %)."""
    def regel(c,ids,wo):
        alt=W.ROOM; W.ROOM=[(q-2*rand)*1920/512 for q in W.SMALL]
        try: wo=W.WindowChooser._where(c,ids)
        finally: W.ROOM=alt
        return None if wo is None else dann(c,ids,wo)
    return regel
REGELN={'rand48':mit_rand(48),'rand40':mit_rand(40),'rand32':mit_rand(32),'rand48beid':mit_rand(48,beidseitig),'rand48kurz':mit_rand(48,kurz),'jetzt':JETZT,'nochmal':nochmal,'streifen':lambda c,ids,wo:None,'weiter':weiter,'beidseitig':beidseitig,'fliegt':fliegt,'fliegtweit':fliegt_weit,'zweiter':zweiter}
def rechne(name,regeln):
    d=lade(name); n,ab,erg=d; top,H,w,h=streifen(name); s=512/w; oy=144-s*h/2-top; b,hh=W.SMALL; heute=luecken(d,FPS[name]); KB=heute.kandidaten(); alt=heute.zahl*MS[288]/1000
    print(f"{name}: heute {heute.zahl} Durchläufe, {alt:.0f} s",flush=True)
    for r in regeln:
        T={}; zahl=[0,0]
        class C(W.WindowChooser):
            def _where(c,ids):
                wo=W.WindowChooser._where(c,ids); return wo if wo is None else REGELN[r](c,ids,wo)
        def nimm(a,t3):
            for k,t in enumerate(t3): T.setdefault(a+k*ab,[]).extend(t); c.found(a+k*ab,[(p[0],p[1]) for p in t])
        def run(a,wo):
            voll=[[p for p in t if 0<=p[1]*s+oy<H] for m,t in erg.get(a,())]; ids=[a+k*ab for k in range(3)]
            if wo is None: zahl[0]+=1; nimm(a,voll); return
            x0=8*round(min(max(wo[0]*s-b/2,0),512-b)/8); y0=8*round(min(max(wo[1]*s+oy-hh/2,0),H-hh)/8); fehlt=[k for k,i in enumerate(ids) if i not in c.hits]; zahl[1]+=1
            kl=[[p for p in t if x0<=p[0]*s<x0+b and y0<=p[1]*s+oy<y0+hh] for t in voll]
            if r=='nochmal' and kl and any(not kl[k] for k in fehlt): zahl[0]+=1; kl=voll
            nimm(a,kl)
        c=C(FPS[name],w,run)
        for i in range(n): c.add(i)
        c.finish(); L=Lauf(d,FPS[name]); L.treffer=T; ablage_diff(name,'r_'+r,KB,L.kandidaten()); neu=(zahl[0]*MS[H]+zahl[1]*KLEIN)/1000
        print(f"  {r:11s} {zahl[0]} groß, {zahl[1]} klein: {neu:.0f} s = {neu/alt:.0%}",flush=True)
if __name__=='__main__':
    R=os.environ.get('REGELN'); R=R.split(',') if R else REGELN # nur diese
    for n in sys.argv[1:]: rechne(n,R)
