import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import sys,glob; pass
from werte import *; from variante import PAKET
for n in sys.argv[2:]:
    b=DATEN+f'/basis/{PAKET.get(n,n)}.txt.erg'
    print('##',n); print('  S23   ',' | '.join(bericht(b,n)))
    for f in sorted(glob.glob(DATEN+f'/var/{n}.{sys.argv[1]}.txt.erg')):
        print('  '+os.path.basename(f).split('.',1)[1][:-8]); [print('      ',z) for z in bericht(f,n,b)]
