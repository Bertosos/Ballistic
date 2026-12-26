"""Fertige Auswertungen (.erg) gegen die Wahrheit und gegeneinander messen."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import json, sys, os
D=os.path.join(_H,'..','pruefdaten','')
S={'VORN':'near','HINTEN':'far'}
def lies(f):
    r={'aufschlag':[],'punkt':[],'ereignis':[]}
    for z in open(f):
        t=z.rstrip('\n').split(';')
        if t[0]=='info': r['info']=t[1:]; r['fps']=float(t[1])
        else: r[t[0]].append(t[1:])
    return r
def J(n): return json.load(open(D+n+'.json'))
def aufschlaege(r,name):
    tr=[(s['frame']/r['fps'],s['player']) for s in J(name+'_aufschlaege')['serves']]
    got=[(float(a[0]),S[a[1]]) for a in r['aufschlag']]
    fehlt=[round(t,1) for t,p in tr if not any(abs(t-g)<=.35 and p==q for g,q in got)]
    falsch=[round(g,1) for g,q in got if not any(abs(t-g)<=.35 and p==q for t,p in tr)]
    return f"Aufschläge {len(tr)-len(fehlt)}/{len(tr)} fehlt {fehlt} falsch {falsch}", len(tr)-len(fehlt), len(falsch)
def punkte(r,name):
    P=J(name+'_punkte')['punkte']; pk=[(float(p[0]),S[p[1]],float(p[4]),p) for p in r['punkt']]
    benutzt=set(); da=gew=deut=deutr=0; fehlt=[]
    for n,w in enumerate(P):
        if 'von' in w:
            c=[k for k,p in enumerate(pk) if k not in benutzt and w['von']-1<=p[0]<w['bis']+.5 and p[1]==w['aufschlag_seite']]
        elif 't' in w: c=[k for k,p in enumerate(pk) if k not in benutzt and abs(p[0]-w['t'])<1.5]
        else:
            A=J(name+'_aufschlaege'); nr=w.get('nr',w['punkt']); tt=[s['frame']/A['fps'] for s in A['serves'] if s['punkt']==nr]
            c=[k for k,p in enumerate(pk) if k not in benutzt and tt and abs(p[0]-min(tt))<.5]
        if not c: fehlt.append(w['punkt']); continue
        k=c[0]; benutzt.add(k); da+=1; v=pk[k][2]; ok=('near' if v>.5 else 'far')==w['seite']; gew+=ok
        if max(v,1-v)>=.8: deut+=1; deutr+=ok
    return f"Punkte {da}/{len(P)} zu viel {len(pk)-da} fehlt {fehlt} | Gewinner {gew}/{da}, deutlich {deutr}/{deut}", da, len(pk)-da, gew
def schlagart(r,name):
    T=J(name+'_schlagart'); c=[0,0,0,0]
    ev=[e for e in r['ereignis'] if e[1]=='schlag']
    for w in T['schlaege']:
        if w['art'] not in('vorhand','rueckhand'): continue
        t=w['frame']/T['fps']; s='VORN' if w['seite']=='vorn' else 'HINTEN'
        q=min((e for e in ev if e[2]==s and abs(float(e[0])-t)<.35),key=lambda e:abs(float(e[0])-t),default=None)
        if q is None: c[3]+=1; continue
        a=q[5] if w.get('linkshaender') else q[4]
        c[2 if a=='null' else 0 if a.lower()==w['art'] else 1]+=1
    return "Schlagart %d richtig / %d falsch / %d offen / %d kein Schlag"%tuple(c), c
def vergleich(a,b):
    """b gegen a: gemeinsame, verlorene, neue Aufschläge, Punkte, Schläge, Aufsprünge."""
    out=[]
    def paare(x,y,tol):
        x=list(x); y=list(y); n=0; ver=[]
        used=set()
        for t,s in x:
            k=min((k for k in range(len(y)) if k not in used and y[k][1]==s and abs(y[k][0]-t)<=tol),key=lambda k:abs(y[k][0]-t),default=None)
            if k is None: ver.append(round(t,1))
            else: used.add(k); n+=1
        return n,ver,[round(y[k][0],1) for k in range(len(y)) if k not in used]
    for name,f,tol in (('Aufschläge',lambda r:[(float(e[0]),e[1]) for e in r['aufschlag']],.2),('Punkte',lambda r:[(float(e[0]),e[1]) for e in r['punkt']],.5),
        ('Schläge',lambda r:[(float(e[0]),e[2]) for e in r['ereignis'] if e[1]=='schlag'],.12),('Aufsprünge',lambda r:[(float(e[0]),e[2]) for e in r['ereignis'] if e[1]=='aufsprung'],.08)):
        n,v,neu=paare(f(a),f(b),tol); out.append((name,n,v,neu))
    # Gewinner gleich?
    g=0;m=0
    for p in a['punkt']:
        q=min(b['punkt'],key=lambda q:abs(float(q[0])-float(p[0])),default=None)
        if q and abs(float(q[0])-float(p[0]))<.5: m+=1; g+=(float(p[4])>.5)==(float(q[4])>.5)
    return out,(g,m)
def bericht(f,name,basis=None,kurz=False):
    r=lies(f); z=[]
    if name in('halle_5min','halle_9min'): z.append(aufschlaege(r,name)[0])
    if name in('halle_5min','halle_9min','halle_74min'): z.append(punkte(r,name)[0])
    if name=='sand_17min': z.append(punkte(r,name)[0])
    if name=='halle_21min_ntrp' or name=='halle_21min': z.append(punkte(r,'halle_21min')[0])
    if name in('halle_5min','halle_9min','sand_17min'): z.append(schlagart(r,name)[0])
    z.append('Spur %s Bilder, %d Aufschläge, %d Punkte, %d Schläge, %d Aufsprünge'%(r['info'][2],len(r['aufschlag']),len(r['punkt']),sum(e[1]=='schlag' for e in r['ereignis']),sum(e[1]=='aufsprung' for e in r['ereignis'])))
    if basis:
        o,(g,m)=vergleich(lies(basis),r)
        z.append('gegen Basis: '+'; '.join(f"{n} {k} gleich, {len(v)} weg{(' '+str(v)) if len(v)<8 and v else ''}, {len(u)} neu{(' '+str(u)) if len(u)<8 and u else ''}" for n,k,v,u in o)+f'; Gewinner gleich {g}/{m}')
    return z
if __name__=='__main__':
    for a in sys.argv[1:]:
        n=os.path.basename(a).split('.')[0]; print('==',a)
        for z in bericht(a,n): print('  ',z)
