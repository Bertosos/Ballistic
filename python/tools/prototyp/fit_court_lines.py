import cv2, numpy as np, json, sys
bg=cv2.imread(sys.argv[1])
hsv=cv2.cvtColor(bg,cv2.COLOR_BGR2HSV)
white=((hsv[:,:,2]>150)&(hsv[:,:,1]<70)).astype(np.uint8)
# approximate lines (x1,y1,x2,y2)
approx={
 'near_baseline':(30,854,1900,885),
 'near_service':(600,684,1350,691),
 'center_near':(972,600,972,684),
 'left_singles':(190,853,830,579),
 'right_singles':(1755,878,1122,582),
 'left_doubles':(0,830,760,580),
 'right_doubles':(1920,850,1200,583),
 'far_service':(780,591,1180,592),
 'far_baseline':(700,578,1250,579),
}
out={}
vis=bg.copy()
for name,(x1,y1,x2,y2) in approx.items():
    p1=np.array([x1,y1],float); p2=np.array([x2,y2],float)
    d=(p2-p1)/np.linalg.norm(p2-p1); nrm=np.array([-d[1],d[0]])
    band=int(sys.argv[2]) if len(sys.argv)>2 else 8
    for it in range(3):
        ys,xs=np.nonzero(white)
        P=np.stack([xs,ys],1).astype(float)
        s=(P-p1)@d; e=(P-p1)@nrm
        L=np.linalg.norm(p2-p1)
        m=(s>-5)&(s<L+5)&(np.abs(e)<band)
        Q=P[m]
        if len(Q)<20: print(name,'too few',len(Q)); break
        c=Q.mean(0); u,sv,vt=np.linalg.svd(Q-c); dd=vt[0]
        nn=np.array([-dd[1],dd[0]])
        res=(Q-c)@nn
        p1=c+((p1-c)@dd)*dd; p2=c+((p2-c)@dd)*dd
        d=dd if dd@d>0 else -dd; nrm=np.array([-d[1],d[0]])
        band=max(3,band*0.6)
    out[name]={'p1':p1.tolist(),'p2':p2.tolist(),'n':int(len(Q)),'rms':float(np.std(res))}
    print(f"{name:14s} n={len(Q):5d} rms={np.std(res):.2f}  {p1.round(1)} -> {p2.round(1)}")
    cv2.line(vis,tuple(p1.astype(int)),tuple(p2.astype(int)),(0,0,255),1)
json.dump(out,open('lines.json','w'),indent=1)
cv2.imwrite('lines.png',vis)
