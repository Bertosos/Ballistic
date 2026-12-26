"""Jedes Fenster eines Videos einmal echt rechnen (alle 3 Lagen); Ausgabe: je Fenster und Bild die Treffer (u, v, Summe, verfeinert)."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import sys, os, subprocess, ctypes, pickle, time, threading, queue
import numpy as np, cv2, openvino as ov
pass
from detectors import MEAN, STD
B,H=512,288
lib=ctypes.CDLL(DATEN+'/ein.so'); P=ctypes.c_void_p
cv2.setNumThreads(1)
def verfeinere(y,u,v,w,h,x,z,r=14):
    x0,y0=int(np.floor(x+0.5))-r,int(np.floor(z+0.5))-r; n=2*r+1
    if x0<0 or y0<0 or x0+n>w or y0+n>h: return x,z
    yy,xx=np.mgrid[0:n,0:n]; cy=np.minimum((yy+y0)//2,h//2-1); cx=np.minimum((xx+x0)//2,w//2-1)
    c=298*(y[y0:y0+n,x0:x0+n].astype(np.int32)-16)+128; d=u[cy,cx].astype(np.int32)-128; e=v[cy,cx].astype(np.int32)-128
    R=np.clip((c+409*e)>>8,0,255); G=np.clip((c-100*d-208*e)>>8,0,255); Bl=np.clip((c+516*d)>>8,0,255)
    s=(G+0.5*R-0.5*Bl).astype(np.float32)
    ring=np.concatenate([s[0],s[-1],s[:,0],s[:,-1]]); near=(xx-(x-x0))**2+(yy-(z-y0))**2<=49
    base,spread=float(np.median(ring)),float(ring.std()); peak=float(s[near].max())
    if peak-base<max(25.0,3*spread): return x,z
    m=(s>base+0.5*(peak-base)).astype(np.uint8); k_,lab,st,_=cv2.connectedComponentsWithStats(m)
    k=lab.ravel()[np.argmax(np.where(near,s,-1e9))]
    if k==0 or max(st[k,2],st[k,3])>1.6*r: return x,z
    sel=lab==k; ws=s[sel]-base
    return float(x0+(xx[sel]*ws).sum()/ws.sum()),float(y0+(yy[sel]*ws).sum()/ws.sum())
def main():
    video,out,w,h,fps=sys.argv[1],sys.argv[2],int(sys.argv[3]),int(sys.argv[4]),float(sys.argv[5])
    hint=sys.argv[6] if len(sys.argv)>6 else 'bf16'; limit=int(sys.argv[7]) if len(sys.argv)>7 else 10**9
    ab=max(1,int(fps/30+0.5)); ms=B/max(w,h); ox=B/2-ms*w/2; oy=H/2-ms*h/2
    c=ov.Core(); m=c.read_model(DATEN+'/modelle/wasb.onnx'); m.reshape([1,9,H,B])
    from openvino.preprocess import PrePostProcessor
    pp=PrePostProcessor(m); pp.input().tensor().set_element_type(ov.Type.u8); 
    pp.input().preprocess().convert_element_type(ov.Type.f32).mean([float(x) for x in np.tile(MEAN,3)*255]).scale([float(x) for x in np.tile(STD,3)*255])
    pp.input().tensor().set_layout(ov.Layout('NCHW')); m=pp.build()
    cm=c.compile_model(m,'CPU',{'INFERENCE_PRECISION_HINT':hint,'NUM_STREAMS':4,'INFERENCE_NUM_THREADS':4})
    q=ov.AsyncInferQueue(cm,6); erg={}; bild={}; lock=threading.Lock(); platz=threading.Semaphore(60)
    offen={}
    def fertig(req,ids):
        heat=req.get_output_tensor(0).data[0]; r=[]
        for k,i in enumerate(ids):
            hm=heat[k]; t=[]
            if hm.max()>=0.5:
                n,lab,st,_=cv2.connectedComponentsWithStats((hm>=0.5).astype(np.uint8))
                for j in range(1,n):
                    a,b_,ww,hh=st[j,:4]; sub=lab[b_:b_+hh,a:a+ww]==j; p=hm[b_:b_+hh,a:a+ww]*sub; g=float(p.sum())
                    uu=(float((p.sum(0)*np.arange(a,a+ww)).sum())/g-ox)/ms; vv=(float((p.sum(1)*np.arange(b_,b_+hh)).sum())/g-oy)/ms
                    fu,fv=verfeinere(*bild[i],w,h,uu,vv); t.append((uu,vv,g,fu,fv))
            r.append((float(hm.max()),t))
        with lock:
            erg[ids[0]]=r
            for i in ids:
                offen[i]-=1
                if offen[i]==0: del bild[i],offen[i]; platz.release()
    q.set_callback(fertig)
    p=subprocess.Popen(['ffmpeg','-v','error','-threads','2','-i',video,'-fps_mode','passthrough','-f','rawvideo','-pix_fmt','yuv420p','-'],stdout=subprocess.PIPE,bufsize=w*h*3)
    groesse=w*h*3//2; ein={}; n=0; t0=time.time()
    while n<limit:
        roh=p.stdout.read(groesse)
        if len(roh)<groesse: break
        a=np.frombuffer(roh,np.uint8); y=a[:w*h].reshape(h,w); u=a[w*h:w*h*5//4].reshape(h//2,w//2); v=a[w*h*5//4:].reshape(h//2,w//2)
        platz.acquire(); z=np.empty((3,H,B),np.uint8)
        lib.eingabe(y.ctypes.data_as(P),u.ctypes.data_as(P),v.ctypes.data_as(P),w,h,z.ctypes.data_as(P))
        with lock: bild[n]=(y,u,v); offen[n]=3  # Rand: Bilder am Anfang und Ende gehören zu weniger Fenstern
        ein[n]=z
        if n-2*ab>=0:
            ids=[n-2*ab,n-ab,n]; q.start_async({0:np.concatenate([ein[i] for i in ids])[None]},ids); 
            ein.pop(n-2*ab,None)
        n+=1
        if n<=2*ab:  # erste Bilder: k-tes Fenster fehlt
            pass
        # Bilder am Anfang: Bild i<ab nur 1 Fenster, i<2ab nur 2 Fenster
        if n-1<2*ab:
            with lock: offen[n-1]=1 if n-1<ab else 2
        if n%1000==0: print(n,round(time.time()-t0),'s',len(erg),flush=True)
        if n%10000==0:
            with lock: pickle.dump((n,ab,dict(erg)),open(out+'.teil','wb'))
    q.wait_all(); pickle.dump((n,ab,erg),open(out,'wb')); print('fertig',n,len(erg),round(time.time()-t0),'s')
if __name__=="__main__": main()
