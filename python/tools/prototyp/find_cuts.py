import cv2, numpy as np, sys
cap=cv2.VideoCapture(sys.argv[1]); prev=None; i=0; fps=cap.get(5); d=[]
while True:
    ok,f=cap.read()
    if not ok: break
    g=cv2.resize(cv2.cvtColor(f,cv2.COLOR_BGR2GRAY),(320,180)).astype(np.float32)
    if prev is not None: d.append(np.abs(g-prev).mean())
    else: d.append(0)
    prev=g; i+=1
d=np.array(d); med=np.median(d)
idx=np.argsort(d)[::-1][:25]
print('median',round(med,2)); print(sorted([(int(k),round(k/fps,2),round(float(d[k]),2)) for k in idx]))
np.save(sys.argv[2],d)
