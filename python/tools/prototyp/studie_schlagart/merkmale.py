import os
import sys; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from daten import *
import warnings; warnings.filterwarnings("ignore")
def canon(r):
    """Gelenke je Bild in Koerperhoehen, Schlaghand immer 'rechts', positiv = Vorhandseite. Form (21, Punkte, 3)."""
    e=r["e"]
    if e is None or e["lm"] is None: return None
    ok=e["pe"]>=.5; L=e["lm"][:,:33,:3].astype(float)*1.5/256; L[~ok]=np.nan
    mid=np.nanmean(L[:,[11,12,23,24]],1,keepdims=True); X=L-mid
    s=1 if e["seite"]=="vorn" else -1; X[:,:,0]*=s; X[:,:,2]*=-s  # z: positiv = nach hinten, vom Netz weg
    if r["left"]:
        X[:,:,0]*=-1; idx=np.arange(33); 
        for a in range(11,33,2): idx[a],idx[a+1]=a+1,a
        X=X[:,idx]
    return X
def torso_u(e):
    """Koerpermitte im Bild [px] je Haltungsbild und Hoehe des Kastens."""
    ok=(e["pe"]>=.5); bx=e["bx"]; x=e["lm"][:,:,0]; mid=(x[:,11]+x[:,12]+x[:,23]+x[:,24])/4
    s=1.5*bx[:,3]/256; u=bx[:,0]+bx[:,2]/2+(mid-128)*s; u[~ok]=np.nan; return u,bx[:,3]
W=[(-14,-10),(-9,-7),(-6,-4),(-3,-1),(0,2),(3,6)]
def pose_feats(r):
    X=canon(r); 
    if X is None: return None
    f=[]
    for a,b in W:
        m=(OFF>=a)&(OFF<=b); q=np.nanmedian(X[m],0) if np.isfinite(X[m][:,11,0]).any() else np.full((33,3),np.nan)
        f+=[q[16,0],q[15,0],q[14,0],q[13,0],q[12,0]-q[11,0],q[12,2]-q[11,2],q[16,1]]
    return np.array(f)
NAMES=[f"{n}@{a}" for a,_ in W for n in("Hand","andereHand","Ellb","andererEllb","Schulterbreite","Schulterdreh","Handhoehe")]
