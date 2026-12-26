"""Fenster aus den Videos schneiden: zum Eichen und (andere) zum Prüfen. Bilder wie am Handy verkleinert, von vorn gelesen."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import subprocess, ctypes, numpy as np, pickle, sys
lib=ctypes.CDLL(DATEN+'/ein.so'); P=ctypes.c_void_p
V={'halle_5min':('halle_5min',1920,1080,1),'hartplatz':('hartplatz',1920,1080,2),'sand_17min':('sand_17min',1920,1080,2),'halle_21min':('halle_21min',1280,720,1),'halle_9min':('halle_9min',1920,1080,1)}
name=sys.argv[1]; f,w,h,ab=V[name]; lo,hi=int(sys.argv[2]),int(sys.argv[3])   # nur dieser Bildbereich wird behalten
g=w*h*3//2; p=subprocess.Popen(['ffmpeg','-v','quiet','-threads','2','-i',DATEN+f'/videos/{f}.mp4','-fps_mode','passthrough','-f','rawvideo','-pix_fmt','yuv420p','-'],stdout=subprocess.PIPE,bufsize=g*2)
B=[]; n=0
while n<hi:
    r=p.stdout.read(g)
    if len(r)<g: break
    if n>=lo and (n-lo)%60<=2*ab:
        a=np.frombuffer(r,np.uint8); z=np.empty((3,288,512),np.uint8)
        lib.eingabe(a[:w*h].ctypes.data_as(P),a[w*h:].ctypes.data_as(P),a[w*h*5//4:].ctypes.data_as(P),w,h,z.ctypes.data_as(P)); B.append((n,z))
    n+=1
p.kill(); D=dict(B); out=[(i,np.concatenate([D[i],D[i+ab],D[i+2*ab]])) for i in D if (i-lo)%60==0 and i+2*ab in D]
np.savez(DATEN+f'/modelle/proben_{name}.npz',i=[a for a,_ in out],x=np.stack([b for _,b in out])); print(name,len(out))
