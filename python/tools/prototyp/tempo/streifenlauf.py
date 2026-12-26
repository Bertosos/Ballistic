"""Ganzer neuer Ablauf echt gerechnet: Streifen im ersten Durchgang, kleiner Ausschnitt in den Lücken. streifenlauf.py <name> [modell] [hint]
Läuft Bild für Bild wie am Handy; das Netz rechnet genau die Fenster, die die Fensterwahl verlangt.
Mit REGEL=<Name aus varianten.py> gilt diese Regel für den Ausschnitt, Ergebnis <name>.<regel>.pkl. Fenster im ganzen Bild kommen dann aus alle_fenster.py, falls
der Streifen 288 Zeilen hat; so dauert es nur Minuten."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import sys; pass
from variante import *
import subprocess, ctypes, cv2, openvino as ov, time
from ballistic.camera import Camera
import ballistic.windows as W
from detectors import MEAN,STD
from alle_fenster import verfeinere
VID={'sand_neu':('sand_neu',1920,1080),'halle_5min':('halle_5min',1920,1080),'hartplatz':('hartplatz',1920,1080),'sand_17min':('sand_17min',1920,1080),'halle_21min':('halle_21min',1280,720),'halle_9min':('halle_9min',1920,1080)}
def kamera(name):
    z=open(paket(name)).read(4000).split('\n'); c=np.array(z[2].split()[1:],float); w,h=(int(x) for x in z[1].split()[2:4])
    return Camera(np.array([[c[0],0,w/2],[0,c[0],h/2],[0,0,1.]]),c[1:10].reshape(3,3),c[10:13],w,h)
def lauf(name,modell=DATEN+'/modelle/wasb.onnx',aus=None,ganz=False,grenze=10**9,threads=4,melde=2000):
    f,w,hh=VID[name]; fps=FPS[name]; ms=512/w; top,H=(0,288) if ganz else W.strip(kamera(name)); oy=144-ms*hh/2-top; kb,kh=W.SMALL
    c=ov.Core(); byt=not modell.endswith('wasb.onnx'); netze={}
    mean=np.tile(MEAN,3).reshape(1,9,1,1).astype(np.float32)*255; std=np.tile(STD,3).reshape(1,9,1,1).astype(np.float32)*255
    def netz(b,h):
        if (b,h) not in netze:
            if byt: pf=modell[:-5]+f'_{b}x{h}.onnx'; pf=pf if os.path.exists(pf) else modell; m=pf
            else: m=c.read_model(modell); m.reshape([1,9,h,b])
            netze[b,h]=c.compile_model(m,'CPU',{'INFERENCE_PRECISION_HINT':'bf16','INFERENCE_NUM_THREADS':threads,'PERFORMANCE_HINT':'LATENCY'})
        return netze[b,h]
    lib=ctypes.CDLL(DATEN+'/ein.so'); P=ctypes.c_void_p; treffer={}; ein={}; bild={}; zahl=[0,0]; auf={}
    def run(a,wo):
        klein=wo is not None and not ganz; b,h=(kb,kh) if klein else (512,H); x0=y0=0
        if not klein and a in fertig:
            zahl[0]+=1
            for k,(m,t) in enumerate(fertig[a]): treffer.setdefault(a+k*C.stride,[]).extend(t); C.found(a+k*C.stride,[(p[0],p[1]) for p in t])
            return
        if klein: x0=8*round(min(max(wo[0]*ms-b/2,0),512-b)/8); y0=8*round(min(max(wo[1]*ms+oy-h/2,0),H-h)/8)
        X=np.concatenate([ein[a+k*C.stride][:,y0:y0+h,x0:x0+b] for k in range(3)])[None]; y=netz(b,h)(X if byt else (X.astype(np.float32)-mean)/std)[0][0]
        y=y/255.0 if byt else y; zahl[klein]+=1
        for k in range(3):
            i=a+k*C.stride; hm=y[k]
            if klein: auf.setdefault(a,(x0,y0,[[],[],[]]))
            if hm.max()<.5: continue
            nn,lab,st,_=cv2.connectedComponentsWithStats((hm>=.5).astype(np.uint8)); t=[]
            for j in range(1,nn):
                q0,q1,q2,q3=st[j,:4]; p=hm[q1:q1+q3,q0:q0+q2]*(lab[q1:q1+q3,q0:q0+q2]==j); g=float(p.sum()); uu=(float((p.sum(0)*np.arange(q0,q0+q2)).sum()/g)+x0)/ms; vv=(float((p.sum(1)*np.arange(q1,q1+q3)).sum()/g)+y0-oy)/ms
                t.append((uu,vv,g,*verfeinere(*bild[i],w,hh,uu,vv)))
            if klein: auf[a][2][k]=t
            treffer.setdefault(i,[]).extend(t); C.found(i,[(p[0],p[1]) for p in t])
    regel=os.environ.get('REGEL'); Art=W.WindowChooser; fertig={}
    if regel:
        import varianten; aus=regel; fertig=lade(name)[2] if H==288 else {}
        class Art(W.WindowChooser):
            def _where(c,ids): wo=W.WindowChooser._where(c,ids); return wo if wo is None else varianten.REGELN[regel](c,ids,wo)
    C=Art(fps,w,run); g=w*hh*3//2
    p=subprocess.Popen(['ffmpeg','-v','quiet','-threads','2','-i',DATEN+f'/videos/{f}.mp4','-fps_mode','passthrough','-f','rawvideo','-pix_fmt','yuv420p','-'],stdout=subprocess.PIPE,bufsize=g*2); n=0; frei=0; t0=time.time()
    while n<grenze:
        r=p.stdout.read(g)
        if len(r)<g: break
        A=np.frombuffer(r,np.uint8); y=A[:w*hh].reshape(hh,w); u=A[w*hh:w*hh*5//4].reshape(hh//2,w//2); v=A[w*hh*5//4:].reshape(hh//2,w//2); z=np.empty((3,288,512),np.uint8)
        lib.eingabe(y.ctypes.data_as(P),u.ctypes.data_as(P),v.ctypes.data_as(P),w,hh,z.ctypes.data_as(P)); ein[n]=z[:,top:top+H]; bild[n]=(y,u,v); C.add(n); n+=1
        while frei<C.done: del ein[frei],bild[frei]; frei+=1
        if n%melde==0: print(name,n,round(time.time()-t0),'s',zahl,flush=True)
    C.finish(); L=Lauf((n,C.stride,{}),fps); L.treffer=treffer; L.zahl=sum(zahl); K=L.kandidaten(); aus=aus or 'neu'
    pickle.dump((K,zahl,(top,H)),open(DATEN+f'/fenster/{name}.{aus}.pkl','wb')); pickle.dump(auf,open(DATEN+f'/fenster/{name}.{aus}.auf.pkl','wb')); # auf: je kleinem Fenster die Ecke und die Treffer
    print(name,'fertig',n,'Bilder,',zahl,'Fenster (Streifen, klein), Streifen',top,H,round(time.time()-t0),'s',flush=True)
if __name__=='__main__':
    lauf(sys.argv[1],*(sys.argv[2:4] or []))
