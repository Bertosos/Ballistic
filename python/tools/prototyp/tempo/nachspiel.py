"""Durchläufe des Auswerters nachspielen, mit den vorab gerechneten Fenstern."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import pickle, numpy as np, os, sys
def lade(name): return pickle.load(open(DATEN+f'/fenster/{name}.pkl','rb'))
def rund(x): return int(np.floor(x+.5))
def basisfenster(n,ab):
    """Fenster des ersten Durchgangs, in der Reihenfolge des Auswerters."""
    out=[]; e=0
    while e+3*ab<=n:
        out+= [e+o for o in range(ab)]; e+=3*ab
    return out,e
class Lauf:
    def __init__(s,daten,fps):
        s.n,s.ab,s.erg=daten; s.fps=fps; s.treffer={}; s.zahl=0; s.gelaufen=set()
    def rechne(s,a):
        if a in s.gelaufen or a not in s.erg: return
        s.gelaufen.add(a); s.zahl+=1
        for k,(m,t) in enumerate(s.erg[a]):
            if t: s.treffer.setdefault(a+k*s.ab,[]).extend(t)
    def kandidaten(s):
        out=[]
        for i in range(s.n):
            su=[]
            for u,v,g,fu,fv in sorted(s.treffer.get(i,[]),key=lambda q:-q[2]):
                for o in su:
                    if np.hypot(u-o[0]/o[2],v-o[1]/o[2])<6: o[0]+=u*g;o[1]+=v*g;o[2]+=g;break
                else: su.append([u*g,v*g,g,fu,fv])
            out.append([(o[3],o[4]) for o in su])
        return out
def luecken(daten,fps,weit_s=.33,darf=None):
    """Heutiges Verfahren; darf(lauf, a, ids) kann einzelne Lückenfenster ablehnen."""
    L=Lauf(daten,fps); n,ab=L.n,L.ab; weit=rund(weit_s*fps); g=0
    ball=lambda i:i in L.treffer
    def fuelle(a,einmal):
        if a%(3*ab)<ab: return
        ids=[a,a+ab,a+2*ab]
        if any(not ball(i) and any(ball(j) for j in range(max(0,i-weit),min(einmal-1,i+weit)+1)) for i in ids):
            if darf is None or darf(L,a,ids): L.rechne(a)
    e=0
    while e+3*ab<=n:
        for o in range(ab): L.rechne(e+o)
        e+=3*ab
        while g+2*ab+weit<e: fuelle(g,e); g+=1
    L.basis=len(basisfenster(n,ab)[0])
    while g+2*ab<n: fuelle(g,n); g+=1
    return L
def einmal(daten,fps):
    L=Lauf(daten,fps)
    for a in basisfenster(L.n,L.ab)[0]: L.rechne(a)
    return L
def dreimal(daten,fps):
    L=Lauf(daten,fps)
    for a in range(L.n-2*L.ab): L.rechne(a)
    return L
def lies_netz(pfad):
    z=open(pfad).read().split('\n'); k=next(i for i,l in enumerate(z) if l.startswith('bilder ')); n=int(z[k].split()[1])
    return z,k,n
def schreibe(pfad_alt,kand,pfad_neu,vorlage=None):
    """Messdaten mit neuen Netztreffern; alles andere bleibt wie am S23 gemessen."""
    z,k,n=vorlage or lies_netz(pfad_alt); z=list(z)
    for i in range(n):
        rest=z[k+1+i].split(';',1)[1]
        z[k+1+i]=' '.join('%d,%d'%(round(u*1000),round(v*1000)) for u,v in (kand[i] if i<len(kand) else []))+';'+rest
    open(pfad_neu,'w').write('\n'.join(z))
def netz_alt(pfad):
    z,k,n=lies_netz(pfad)
    return [[tuple(int(x)/1000 for x in p.split(',')) for p in z[k+1+i].split(';',1)[0].split()] for i in range(n)]
