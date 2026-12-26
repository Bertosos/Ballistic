"""Spieler ueber den Ball finden, wo Kasten oder Mensch fehlt: ersatz.py <video-kuerzel> <Messdaten.txt> <Video>."""
import os
import sys; sys.path[:0]=[os.path.dirname(os.path.abspath(__file__)),os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")]
import subprocess, time, pickle
from merkmale import *
import messdaten as md, cv2
from ballistic.camera_motion import rotate_points
from ai_edge_litert.interpreter import Interpreter
v,mess,video=sys.argv[1:4]
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from haltung import before, frame_times
TIMES = frame_times(video)  # genaue Bildzeiten; aus der Bildrate gerechnet läge der Sprung oft ein Bild daneben
m=md.read(mess); d,rows=load(v); fps,W,H,N=d["fps"],d["w"],d["h"],d["bilder"]
net=Interpreter(S+"modell/gelenke.tflite",num_threads=2); net.allocate_tensors(); inp=net.get_input_details()[0]["index"]
def sel(sh): return [o["index"] for o in net.get_output_details() if tuple(o["shape"])==sh][0]
LM,PE=sel((1,195)),sel((1,1))
def crop(img,cx,cy,side):
    s=side/256; n=min(8,max(1,int(np.ceil(s)))); g=(np.arange(256*n)+.5)/n*s-.5
    u,w=np.meshgrid((cx-side/2+g).astype(np.float32),(cy-side/2+g).astype(np.float32))
    p=cv2.remap(img,u,w,cv2.INTER_LINEAR if n==1 else cv2.INTER_NEAREST,borderMode=cv2.BORDER_CONSTANT)
    if n>1: p=p.reshape(256,n,256,n,3).mean((1,3))
    return (p[:,:,::-1]/255.).astype(np.float32)[None]
def run(img,cx,cy,side):
    net.set_tensor(inp,crop(img,cx,cy,side)); net.invoke(); return net.get_tensor(LM)[0].reshape(39,5).copy(),float(net.get_tensor(PE).ravel()[0])
def flat(p,i):
    p=m.lens.undistort(np.array([p],float)); return p if m.turn is None else rotate_points(p,-m.turn[min(i,N-1)],m.camera.focal_px,m.camera.width,m.camera.height)
def guess(e):
    """Kasten des Spielers am Ball beim Treffer: (Mitte x, Mitte y, Hoehe) im Videobild."""
    hit=e["t"]*fps; b=min(e["ball"],key=lambda q:abs(q[0]-hit),default=None)
    if b is None or abs(b[0]-hit)>.25*fps: return None
    side=1 if e["seite"]=="hinten" else -1; y=e["ort"][1]; y=y if 6<abs(y)<17 and (y>0)==(side>0) else side*12.5
    p=flat(b[1:],int(b[0])); c,(r,)=m.camera.ray(p); s=(y-c[1])/r[1]; q=c+s*r
    if s<=0: return None
    f=m.camera.project([[q[0],y,0.],[q[0],y,1.8]]); hgt=f[0,1]-f[1,1]
    return b[1],b[2]+(f[0,1]+f[1,1])/2-p[0,1],hgt
SEQ=[-12,-9,-6]; out={}; k=0
ALLE=[dict(e=e) for e in hits(d) if e['punkt']]
for r in ALLE:
    e=r["e"]
    if e['nr'] in out: continue
    ok=[q for q in(-12,-9,-6) if np.isfinite(e["bx"][q+14,0]) and e["pe"][q+14]>=.5]
    if len(ok)>=2: continue
    g=guess(e)
    if g is None: out[e["nr"]]=None; continue
    hit=int(np.floor(e["t"]*fps+.5)); idx=[max(0,hit+int(np.floor(q/30*fps+.5))) for q in SEQ]; fr=sorted(set(idx)); first=fr[0]; sl="+".join(f"eq(n\\,{i-first})" for i in fr)
    raw=subprocess.run(["ffmpeg","-v","error","-threads","2","-ss",f"{before(TIMES, first):.6f}","-i",video,"-frames:v",str(len(fr)),"-vf",f"select='{sl}'","-fps_mode","passthrough","-f","rawvideo","-pix_fmt","bgr24","-"],capture_output=True).stdout
    img=np.frombuffer(raw,np.uint8); img=img[:len(img)//(W*H*3)*W*H*3].reshape(-1,H,W,3)
    lm=np.full((21,39,5),np.nan,np.float32); pe=np.zeros(21,np.float32); cx,cy,hh=g; found=False; log=[]
    for q,i in zip(SEQ,idx):
        if fr.index(i)>=len(img): continue
        im=img[fr.index(i)]
        tries=[(cx,cy,1.5*hh)] if found else [(cx,cy,2.0*hh),(cx-.6*hh,cy,1.7*hh),(cx+.6*hh,cy,1.7*hh)]
        for a in tries:
            L,p=run(im,*a); k+=1
            if p<.5: continue
            sc=a[2]/256; px=a[0]+(L[:33,0]-128)*sc; py=a[1]+(L[:33,1]-128)*sc
            nx=np.mean(px[[11,12,23,24]]); top,bot=py[0],max(py[27:33]); hn=(bot-top)*1.12
            if not .6*hh<hn<1.5*hh: continue
            if not found:
                L2,p2=run(im,nx,(top+bot)/2-.04*hn,1.5*hn); k+=1  # noch einmal genau auf den Spieler
                if p2>=.5: L,p=L2,p2; a=(nx,(top+bot)/2,1.5*hn)
            lm[q+14]=L; pe[q+14]=p; cx,cy,hh2=nx,(top+bot)/2,hn; hh=np.clip(hn,.75*hh,1.3*hh); found=True; break
        log.append(round(float(pe[q+14]),2))
    out[e["nr"]]=(lm,pe,g)
pickle.dump(out,open(S+f"dev/e3_{v}.pkl","wb"))
c={}
for r in rows:
    e=r["e"]
    if e is None or e["nr"] not in out: continue
    o=out[e["nr"]]; q=None
    if o is not None:
        e2=dict(e,lm=o[0],pe=o[1]); X=canon(dict(r,e=e2)); z=X[:,12,2]-X[:,11,2]; z=z[np.isfinite(z)]; q=float(np.median(z)) if len(z)>=2 else None
    a="kein Ball" if o is None else "nicht gefunden" if q is None else "klein" if abs(q)<.1 else "richtig" if (q>0)==(r["art"]=="vorhand") else "falsch"
    key=(r["seite"],r["art"] if r["art"] not in("vorhand","rueckhand") else "schlag",a if r["art"] in("vorhand","rueckhand") else "benannt" if q is not None and abs(q)>=.1 else "offen"); c[key]=c.get(key,0)+1
print(v,"Netzlaeufe",k,"bei",len(out),"Schlaegen",c)
