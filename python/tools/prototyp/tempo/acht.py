"""8-Bit-Fassungen vergleichen; Teile, die auf dem Chip in 16 Bit liefen, rechnen hier ersatzweise mit Kommazahlen."""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import os, sys, time, tempfile, numpy as np, onnx, openvino as ov, pickle
import baue; q=baue.q
from onnxruntime.quantization import QuantType, quantize, CalibrationMethod
from onnxruntime.quantization.execution_providers.qnn import get_qnn_qdq_config, qnn_preprocess_model
GRUND=DATEN+'/modelle/grund.onnx'
def grund():
    if not os.path.exists(GRUND):
        with tempfile.TemporaryDirectory() as t:
            q.simplify(DATEN+'/modelle/wasb.onnx',t+'/a'); q.rebuild(t+'/a',t+'/b'); src=t+'/c' if qnn_preprocess_model(t+'/b',t+'/c') else t+'/b'; onnx.save(onnx.load(src),GRUND)
def fassung(ziel,aussen,methode='MinMax',daten=None,extra=None):
    grund(); G=onnx.load(GRUND).graph; ex=[n.name for n in G.node if aussen(n)]
    cfg=get_qnn_qdq_config(GRUND,q.Reader(daten or baue.eich()),calibrate_method=getattr(CalibrationMethod,methode),activation_type=QuantType.QUInt8,weight_type=QuantType.QInt8,per_channel=True,nodes_to_exclude=ex,calibration_providers=None,**(extra or {}))
    quantize(GRUND,ziel,cfg); return len(ex)
def messe(modelle):
    c=ov.Core(); erg=[]
    ref=c.compile_model(DATEN+'/modelle/wasb.onnx','CPU',{'INFERENCE_PRECISION_HINT':'bf16','INFERENCE_NUM_THREADS':4})
    D={n:np.load(DATEN+f'/modelle/proben_{n}.npz')['x'][1::2] for n in baue.NAMEN}
    R={}
    f=DATEN+'/modelle/ref_alle.pkl'
    if os.path.exists(f): R=pickle.load(open(f,'rb'))
    else:
        for n,x in D.items(): R[n]=[q.peaks(ref(q.normalize(w[None]))[0][0]) for w in x]
        pickle.dump(R,open(f,'wb'))
    for m in modelle:
        k=c.compile_model(m,'CPU',{'INFERENCE_PRECISION_HINT':'bf16','INFERENCE_NUM_THREADS':4}); byt='uint8' in str(k.input(0).element_type) or 'u8' in str(k.input(0).element_type); s=''; T=[0,0,0]; t=time.time()
        for n,x in D.items():
            a=[0,0,0]
            for w,r in zip(x,R[n]):
                y=k(w[None] if byt else w[None].astype(np.float32)/255)[0][0]; y=y/255.0 if byt else y
                for p,o in zip(r,q.peaks(y)): a[0]+=len(p); a[1]+=len(o); a[2]+=sum(len(o)>0 and np.linalg.norm(o-u,axis=1).min()<2 for u in p)
            s+=f'{n} {a[2]}/{a[0]}+{a[1]-a[2]}  '; T=[u+v for u,v in zip(T,a)]
        print(os.path.basename(m).ljust(16),s,f'| {T[2]}/{T[0]} = {T[2]/T[0]:.1%}, zusätzlich {T[1]-T[2]}',round(time.time()-t),'s',flush=True)
if __name__=='__main__':
    import logging; logging.disable(logging.WARNING)
    w=lambda n:[i for i in n.input]
    has=lambda n,*p:any(any(i.startswith(s) for s in p) for i in n.input)
    messe([DATEN+'/modelle/u8.onnx'])
    G=None
    V={'a_ganz':(lambda n:False,'MinMax'),
       'b_ende':(lambda n:has(n,'final_layers') or n.op_type=='Sigmoid','MinMax'),
       'c_perz':(lambda n:False,'Percentile')}
    for v,(f,meth) in V.items():
        try: k=fassung(DATEN+f'/modelle/t_{v}.onnx',f,meth); print(v,'ausgenommen',k); messe([DATEN+f'/modelle/t_{v}.onnx'])
        except Exception as e: print(v,'geht nicht',str(e)[:300],flush=True)
