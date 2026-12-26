"""Lückenfenster im kleinen Ausschnitt echt rechnen: klein.py <name> <breite> <hoehe>. Ergebnis ../fenster/<name>.klein<b>x<h>.pkl: a -> Treffer je Bild"""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import sys; pass
from strom import *
import subprocess, ctypes, cv2, openvino as ov, threading
pass
from detectors import MEAN,STD
sys.argv_=sys.argv
VID={'halle_5min':('halle_5min',1920,1080),'hartplatz':('hartplatz',1920,1080),'sand_17min':('sand_17min',1920,1080),'halle_21min':('halle_21min',1280,720),'halle_9min':('halle_9min',1920,1080)}
def main():
    name,b,h=sys.argv[1],int(sys.argv[2]),int(sys.argv[3]); d=lade(name); n,ab,erg=d; L=strom(d,name); f,w,hh=VID[name]; ms=512/w
    ox=0.0; oy=144-ms*hh/2
    auf={}; 
    for a,wo in L.wo.items():
        if wo is None: continue
        x=8*round(min(max(wo[0]*ms-b/2,0),512-b)/8); y=8*round(min(max(wo[1]*ms+oy-h/2,0),288-h)/8); auf[a]=(x,y)
    print(name,L.zahl,'Fenster, davon klein',len(auf),'von',sum(a%(3*ab)>=ab for a in L.gelaufen),'Lücken',flush=True)
    c=ov.Core(); m=c.read_model(DATEN+'/modelle/wasb.onnx'); m.reshape([1,9,h,b]); cm=c.compile_model(m,'CPU',{'INFERENCE_PRECISION_HINT':'bf16','NUM_STREAMS':4,'INFERENCE_NUM_THREADS':4}); q=ov.AsyncInferQueue(cm,6); aus={}
    mean=np.tile(MEAN,3).reshape(9,1,1)*255; std=np.tile(STD,3).reshape(9,1,1)*255; bild={}
    from alle_fenster import verfeinere
    def fertig(req,u):
        a,x0,y0,fr=u; hm3=req.get_output_tensor(0).data[0]; r=[]
        for k in range(3):
            hm=hm3[k]; t=[]
            if hm.max()>=.5:
                nn,lab=cv2.connectedComponents((hm>=.5).astype(np.uint8))
                for j in range(1,nn):
                    ys,xs=np.where(lab==j); p=hm[ys,xs]; g=float(p.sum()); uu=(float((p*xs).sum()/g)+x0-ox)/ms; vv=(float((p*ys).sum()/g)+y0-oy)/ms
                    fu,fv=verfeinere(*fr[k],w,hh,uu,vv); t.append((uu,vv,g,fu,fv))
            r.append((float(hm.max()),t))
        aus[a]=r
    q.set_callback(fertig); lib=ctypes.CDLL(DATEN+'/ein.so'); P=ctypes.c_void_p; lib.eingabe
    p=subprocess.Popen(['ffmpeg','-v','quiet','-threads','2','-i',DATEN+f'/videos/{f}.mp4','-fps_mode','passthrough','-f','rawvideo','-pix_fmt','yuv420p','-'],stdout=subprocess.PIPE,bufsize=w*hh*3); g=w*hh*3//2; ein={}
    noetig=set(a+k*ab for a in auf for k in range(3))
    for i in range(n):
        r=p.stdout.read(g)
        if len(r)<g: break
        if i in noetig:
            A=np.frombuffer(r,np.uint8); y=A[:w*hh].reshape(hh,w); u=A[w*hh:w*hh*5//4].reshape(hh//2,w//2); v=A[w*hh*5//4:].reshape(hh//2,w//2); z=np.empty((3,288,512),np.uint8)
            lib.eingabe(y.ctypes.data_as(P),u.ctypes.data_as(P),v.ctypes.data_as(P),w,hh,z.ctypes.data_as(P)); ein[i]=(z,(y,u,v))
        a=i-2*ab
        if a in auf:
            x0,y0=auf[a]; X=np.concatenate([ein[a+k*ab][0][:,y0:y0+h,x0:x0+b] for k in range(3)]).astype(np.float32); q.start_async({0:((X-mean)/std)[None].astype(np.float32)},(a,x0,y0,[ein[a+k*ab][1] for k in range(3)]))
        ein.pop(a,None)
    q.wait_all(); pickle.dump(aus,open(DATEN+f'/fenster/{name}.klein{b}x{h}.pkl','wb'))
    ganz=sum(len(t) for a in aus for m,t in erg[a]); kl=sum(len(t) for a in aus for m,t in aus[a]); gem=sum(any(np.hypot(p[0]-r[0],p[1]-r[1])<6 for r in aus[a][k][1]) for a in aus for k in range(3) for p in erg[a][k][1])
    # nur Treffer, die im Ausschnitt liegen
    drin=[(a,k,p) for a in aus for k in range(3) for p in erg[a][k][1] if auf[a][0]<=p[0]*ms<auf[a][0]+b and auf[a][1]<=p[1]*ms+oy<auf[a][1]+h]
    gd=sum(any(np.hypot(p[0]-r[0],p[1]-r[1])<6 for r in aus[a][k][1]) for a,k,p in drin)
    print(f'{name} {b}x{h}: Treffer ganzes Bild {ganz} (im Ausschnitt {len(drin)}), klein {kl}, gemeinsam {gem}, im Ausschnitt gemeinsam {gd}',flush=True)
if __name__=='__main__': main()
