"""Den echt gerechneten Ablauf (streifenlauf.py) in Messdaten schreiben und die Netzzeit am S23 schätzen: echt.py <name> ...; danach kernlauf.sh und zeige.py.
REGEL=<Name>: Lauf mit dieser Regel aus varianten.py; schreibt dazu var/<name>.pc_<regel>.txt, das nur aus PC-Treffern besteht.
Zeiten je Durchlauf aus dem Messlauf am S23 (26.12.2026, 16 Bit, kühl); „heute“ ist das Mittel der ersten und letzten Messung."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
from strategie import *
REGEL = os.environ.get('REGEL', 'neu')
MS = {288: 14.2, 192: 12.0, 'klein': 3.0}
for name in sys.argv[1:]:
    d=lade(name); B=luecken(d,FPS[name]); KB=B.kandidaten(); K,(gross,klein),(top,H)=pickle.load(open(DATEN+f'/fenster/{name}.{REGEL}.pkl','rb')); K+=[[]]*(len(KB)-len(K))
    ablage_diff(name,REGEL+'_echt',KB,K); V=vorlage(name)[0]; schreibe(paket(name),K,DATEN+f'/var/{name}.pc_{REGEL}.txt',V); schreibe(paket(name),KB,DATEN+f'/var/{name}.pc_heute.txt',V); sp=nutzbar(name); nah=lambda p,l:any(np.hypot(p[0]-q[0],p[1]-q[1])<6 for q in l); im=lambda i,p: sp[i] is not None and nah(p,[sp[i]])
    a,b=sum(any(im(i,p) for p in l) for i,l in enumerate(KB)),sum(any(im(i,p) for p in l) for i,l in enumerate(K)); alt,neu=B.zahl*MS[288]/1000,(gross*MS[H]+klein*MS['klein'])/1000
    print(f"{name}: Fenster {B.zahl} -> {gross+klein} ({gross} mit {H} Zeilen, {klein} klein), Spurbilder {a} -> {b}; Netzzeit am S23 geschätzt {alt:.0f} -> {neu:.0f} s ({neu/alt:.0%})",flush=True)
