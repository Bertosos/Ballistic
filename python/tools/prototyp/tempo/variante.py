import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import sys; pass
from nachspiel import *
FPS={'halle_5min':29.999667833436725,'halle_9min':29.998256320836965,'hartplatz':59.9409924308706,'sand_17min':50.0,'halle_21min':29.970029954599717,'sand_neu':50.0}
PAKET={'halle_21min':'halle_21min_ntrp'}
def paket(n): return DATEN+f'/paket/{PAKET.get(n,n)}.txt'
def ablage(name,var,L): schreibe(paket(name),L.kandidaten(),DATEN+f'/var/{name}.{var}.txt')
_vor={}
def vorlage(name):
    if name not in _vor: _vor[name]=(lies_netz(paket(name)),netz_alt(paket(name)))
    return _vor[name]
def differenz(name,KB,KV,px=6.0):
    """Netztreffer vom S23, geändert nur dort, wo sich die Variante am PC vom heutigen Verfahren am PC unterscheidet."""
    A=vorlage(name)[1]; out=[]
    nah=lambda p,l:any(np.hypot(p[0]-q[0],p[1]-q[1])<px for q in l)
    for a,b,v in zip(A,KB,KV):
        if b==v: out.append(a); continue
        weg=[p for p in b if not nah(p,v)]; neu=[p for p in v if not nah(p,b)]
        out.append([p for p in a if not nah(p,weg)]+[p for p in neu if not nah(p,a)])
    return out
def ablage_diff(name,var,KB,KV):
    schreibe(paket(name),differenz(name,KB,KV),DATEN+f'/var/{name}.{var}.txt',vorlage(name)[0])
