"""Auswertungen (JSON aus Messlauf.kt) je Regel gegen heute: wechsel.py <ordner mit <video>.<regel>.json> <ordner mit den Wahrheiten> <regel> ...
Gewinner: r>f heißt von richtig zu falsch, f>r umgekehrt; nur Punkte, die beide finden und deren Gewinner bekannt ist."""
import json, os, sys
_H = os.path.dirname(os.path.abspath(__file__)); O,W=sys.argv[1:3]; S={'near':'vorn','far':'hinten'}
WAHR={'sand_neu':'sand_24min','sand_17min':'sand_17min','halle_21min':'halle_21min','halle_9min':'halle_9min','halle_5min':'halle_5min','hartplatz':'hartplatz_7min'}
def lies(n):
    f=next((f for f in (os.path.join(W,n+'.json'),os.path.join(_H,'..','pruefdaten',n+'.json')) if os.path.exists(f)),None); return json.load(open(f)) if f else None
def echt(v,p):
    """wer den Punkt p in Wahrheit gewann"""
    T=lies(WAHR[v]+'_punkte')
    if not T: return None
    A=lies(WAHR[v]+'_aufschlaege'); t=p['aufschlaege'][-1]
    for w in T['punkte']:
        if not w.get('gezeigt',True): continue
        if 'von' in w: ok=S[w['aufschlag_seite']]==p['seite'] and any(w['von']<=x<w['bis'] for x in p['aufschlaege'])
        else: z=[s['frame']/A['fps'] for s in A['serves'] if s['punkt']==w.get('nr',w['punkt'])] if A else []; ok=any(abs(x-y)<.5 for x in p['aufschlaege'] for y in z)
        if ok: return S[w['seite']]
def paare(x,y,tol,s=lambda e:e['seite'],t=lambda e:e['t']):
    y=list(y); aus=[]
    for a in x:
        k=min((b for b in y if s(a)==s(b) and abs(t(a)-t(b))<=tol),key=lambda b:abs(t(a)-t(b)),default=None)
        if k is not None: y.remove(k); aus.append((a,k))
    return aus,len(x)-len(aus),len(y)
def arten(v,d):
    T=lies(WAHR[v]+'_schlagart'); c=[0]*4
    if not T: return '-'
    H=[e for e in d['ereignisse'] if not e['aufsprung'] and not e['aufschlag']]
    for x in T['schlaege']:
        if x['art'] not in ('vorhand','rueckhand'): continue
        t=x['frame']/T['fps']; q=min((e for e in H if e['seite']==x['seite'] and abs(e['t']-t)<.35),key=lambda e:abs(e['t']-t),default=None); a=q and q['artLinks' if x.get('linkshaender') else 'artRechts']
        c[3 if q is None else 2 if a is None else int(a.lower()!=x['art'])]+=1
    return '/'.join(map(str,c))
summe={}
for v in WAHR:
    if not os.path.exists(f'{O}/{v}.heute.json'): continue
    H=json.load(open(f'{O}/{v}.heute.json')); L=[p for p in H['punkte']]; E={id(p):echt(v,p) for p in L}; serve=lambda d:[dict(t=t,seite=p['seite']) for p in d['punkte'] for t in p['aufschlaege']]; ball=lambda d,a:[e for e in d['ereignisse'] if e['aufsprung']==a and not e['aufschlag']]
    print(f"## {v}: {len(L)} Punkte, {len(serve(H))} Aufschläge, Gewinner bekannt {sum(e is not None for e in E.values())}, Schlagart {arten(v,H)}")
    for r in sys.argv[3:]:
        if not os.path.exists(f'{O}/{v}.{r}.json'): continue
        N=json.load(open(f'{O}/{v}.{r}.json')); P,pw,pn=paare(L,N['punkte'],.5); _,aw,an=paare(serve(H),serve(N),.2); _,sw,sn=paare(ball(H,False),ball(N,False),.12)
        def dreh(k,nur=lambda p,q:True):
            z=[0,0,0]
            for p,q in P:
                if p[k]==q[k] or not nur(p,q): continue
                e=E[id(p)]; z[2 if e is None else 0 if p[k]==e else 1 if q[k]==e else 2]+=1
            return z
        b,g=dreh('ball'),dreh('gewertet'); si=lambda d,Q:[(q['gewertet']==E[id(p)]) for p,q in Q if q['sicher'] and E[id(p)]]; h=si(H,[(p,p) for p in L]); n=si(N,P); a=summe.setdefault(r,[0]*10)
        for i,x in enumerate((aw,an,pw,pn,b[0],b[1],g[0],g[1],sum(n)-sum(h),len(n)-len(h))): a[i]+=x
        print(f"  {r:11s} Aufschläge -{aw} +{an} | Punkte -{pw} +{pn} | Ball r>f {b[0]} f>r {b[1]} | Spielstand r>f {g[0]} f>r {g[1]} | sicher {sum(h)}/{len(h)} -> {sum(n)}/{len(n)} | Schläge -{sw} +{sn} | Schlagart {arten(v,N)}")
print('## alle'); 
for r,a in summe.items(): print(f"  {r:11s} Aufschläge -{a[0]} +{a[1]} | Punkte -{a[2]} +{a[3]} | Ball r>f {a[4]} f>r {a[5]} | Spielstand r>f {a[6]} f>r {a[7]} | sicher richtig {a[8]:+d}, gemeldet {a[9]:+d}")
