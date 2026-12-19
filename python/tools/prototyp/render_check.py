import sys, subprocess, numpy as np, cv2
sys.path.insert(0,'/home/user/Ballistic/python')
from ballistic.io import Calibration
from ballistic.trajectory import analyze_track
from ballistic.court import COURT_LINES, call_ball, half_court, Side
FPS=59.983
cal=Calibration.load('calib.json'); cam=cal.camera
uv=np.load('uv2.npy')
bounces=[]
for a,b in ((0,420),(530,1420)):
    t=np.arange(a,b)/FPS; res=analyze_track(cam,t,uv[a:b])
    for c in res.bounce_candidates:
        if c.ok:
            x,y=c.pos[:2]; side=Side.NEAR if y<0 else Side.FAR
            lc=call_ball(x,y,half_court(side))
            bounces.append(dict(frame=c.frame+a,pos=c.pos,kmh=np.linalg.norm(c.incoming.v_anchor)*3.6,call=lc))
for bb in bounces: print(bb['frame'], np.round(bb['pos'][:2],2), round(bb['kmh']), bb['call'])
W,H=1280,720; s=W/1920
p=subprocess.Popen(['ffmpeg','-v','error','-y','-f','rawvideo','-pix_fmt','bgr24','-s',f'{W}x{H}','-r',str(FPS),'-i','-',
   '-i','test1.mp4','-map','0:v','-map','1:a?','-c:v','libx264','-preset','veryfast','-crf','24','-pix_fmt','yuv420p','-c:a','aac','-shortest','kontrolle.mp4'],stdin=subprocess.PIPE)
cap=cv2.VideoCapture('test1.mp4')
lines=[]
for (x0,y0),(x1,y1) in COURT_LINES:
    pts=np.c_[np.linspace(x0,x1,30),np.linspace(y0,y1,30),np.zeros(30)]
    lines.append((cam.project(pts)*s).astype(np.int32))
i=0
while True:
    ok,img=cap.read()
    if not ok: break
    img=cv2.resize(img,(W,H),interpolation=cv2.INTER_AREA)
    cv2.polylines(img,lines,False,(0,200,255),1,cv2.LINE_AA)
    for j in range(max(0,i-12),i+1):
        if not np.isnan(uv[j,0]):
            r=2 if j<i else 5
            cv2.circle(img,(int(uv[j,0]*s),int(uv[j,1]*s)),r,(0,255,255),-1 if j<i else 2,cv2.LINE_AA)
    for bb in bounces:
        age=i-bb['frame']
        if 0<=age<150:
            q=(cam.project([bb['pos']])[0]*s).astype(int)
            col=(0,220,0) if bb['call'].is_in else (0,0,255)
            cv2.ellipse(img,tuple(q),(14,5),0,0,360,col,2,cv2.LINE_AA)
            txt=f"{'IN' if bb['call'].is_in else 'OUT'}  {bb['kmh']:.0f} km/h"
            cv2.putText(img,txt,(q[0]+16,q[1]+5),cv2.FONT_HERSHEY_SIMPLEX,0.7,(0,0,0),4,cv2.LINE_AA)
            cv2.putText(img,txt,(q[0]+16,q[1]+5),cv2.FONT_HERSHEY_SIMPLEX,0.7,col,2,cv2.LINE_AA)
            if age<90:
                x,y=bb['pos'][:2]
                info=f"Aufsprung x={x:+.2f} m  y={y:+.2f} m  ({-y-6.40:+.2f} m hinter Aufschlaglinie)"
                cv2.putText(img,info,(20,H-25),cv2.FONT_HERSHEY_SIMPLEX,0.7,(0,0,0),4,cv2.LINE_AA)
                cv2.putText(img,info,(20,H-25),cv2.FONT_HERSHEY_SIMPLEX,0.7,(255,255,255),2,cv2.LINE_AA)
    cv2.putText(img,f"Ballistic Test  Bild {i}",(W-300,H-25),cv2.FONT_HERSHEY_SIMPLEX,0.6,(255,255,255),1,cv2.LINE_AA)
    p.stdin.write(img.tobytes()); i+=1
p.stdin.close(); p.wait()
print('fertig', i)
