"""Modellfassungen für den KI-Chip bauen: baue.py <ziel> <bits> [--h 288] [--gemischt Muster,...]"""
import os, sys
_H = os.path.dirname(os.path.abspath(__file__)); DATEN = os.environ.get("BALLISTIC_DATEN", "/home/user/daten")
sys.path[:0] = [_H, os.path.join(_H, ".."), os.path.join(_H, "..", "..", "..")]
import sys, os, tempfile, argparse, numpy as np, onnx
pass
import quantize_wasb as q
from onnxruntime.quantization import QuantType, quantize, CalibrationMethod
from onnxruntime.quantization.execution_providers.qnn import get_qnn_qdq_config, qnn_preprocess_model
NAMEN=('halle_5min','hartplatz','sand_17min','halle_21min')
def eich(k=6,zeilen=None):
    out=[]
    for n in NAMEN:
        x=np.load(DATEN+f'/modelle/proben_{n}.npz')['x'][::2]; x=x[np.linspace(0,len(x)-1,k).astype(int)]
        ab,h=(zeilen or {}).get(n,(0,288)); out+=[w[None][:,:,ab:ab+h] for w in x]
    return out
def bau(ziel,bits,h=288,b=512,gemischt=None,methode='MinMax',daten=None):
    q.IH,q.IW=h,b
    with tempfile.TemporaryDirectory() as t:
        A,Bm,C,D=(os.path.join(t,x+'.onnx') for x in 'abcd'); m=onnx.load(DATEN+'/modelle/wasb.onnx')
        if (h,b)!=(288,512):
            for v in (m.graph.input[0],m.graph.output[0]): v.type.tensor_type.shape.dim[2].dim_value=h; v.type.tensor_type.shape.dim[3].dim_value=b
        onnx.save(m,A+'0'); q.simplify(A+'0',A); q.rebuild(A,Bm)
        if qnn_preprocess_model(Bm,C): Bm=C
        u8=dict(rmin=np.array(0.0,np.float32),rmax=np.array(1.0,np.float32))
        over={'input':[dict(quant_type=QuantType.QUInt8,**u8)],'heat':[dict(quant_type=QuantType.QUInt8,**u8)]}
        G=onnx.load(Bm).graph; last=next(n.input[0] for n in G.node if n.op_type=='Sigmoid')
        if bits==16:
            over['input'][0]['convert']=dict(quant_type=QuantType.QUInt16,**u8); over[last]=[dict(quant_type=QuantType.QUInt16,convert=dict(quant_type=QuantType.QUInt8))]
        elif gemischt:
            for n in G.node:  # Ausgaben dieser Knoten in 16 Bit
                if any(g(n) for g in gemischt) and n.op_type!='Sigmoid' : over[n.output[0]]=[dict(quant_type=QuantType.QUInt16)]
        cfg=get_qnn_qdq_config(Bm,q.Reader(daten or eich()),calibrate_method=getattr(CalibrationMethod,methode),activation_type=QuantType.QUInt16 if bits==16 else QuantType.QUInt8,
            weight_type=QuantType.QInt8,per_channel=True,init_overrides=over,add_qtype_converts=True)
        quantize(Bm,D,cfg); q.byte_io(D,ziel)
def pruef(modelle,h=288,ab=None,k=14):
    """Treffer (über 50 %) gegen das Original mit Kommazahlen, an anderen Fenstern als beim Eichen."""
    import onnxruntime as ort, cv2, time
    so=ort.SessionOptions(); so.intra_op_num_threads=3
    F=ort.InferenceSession(DATEN+'/modelle/wasb.onnx',so,providers=['CPUExecutionProvider']); M={m:ort.InferenceSession(m,so,providers=['CPUExecutionProvider']) for m in modelle}
    erg={m:{} for m in modelle}
    for n in NAMEN:
        x=np.load(DATEN+f'/modelle/proben_{n}.npz')['x'][1::2]; ref=pickle_ref(F,n,x); c={m:[0,0,0] for m in modelle}; best=[i for i in range(len(x)) if any(len(p) for p in ref[i])][:k]
        for i in best:
            for m in modelle:
                y=M[m].run(None,{'input':x[i][None]})[0][0]/255.0
                for p,r in zip(ref[i],q.peaks(y)):
                    c[m][0]+=len(p); c[m][1]+=len(r); c[m][2]+=sum(len(r)>0 and np.linalg.norm(r-u,axis=1).min()<2 for u in p)
        for m in modelle: erg[m][n]=c[m]
    for m in modelle: print(os.path.basename(m).ljust(24),' '.join(f"{n}: {c[2]}/{c[0]} (+{c[1]-c[2]})" for n,c in erg[m].items()),'| zusammen %d/%d, zusätzlich %d'%(sum(c[2] for c in erg[m].values()),sum(c[0] for c in erg[m].values()),sum(c[1]-c[2] for c in erg[m].values())),flush=True)
def pickle_ref(F,n,x):
    import pickle; f=DATEN+f'/modelle/ref_{n}.pkl'
    if os.path.exists(f): return pickle.load(open(f,'rb'))
    r=[q.peaks(F.run(None,{'input':q.normalize(w[None])})[0][0]) for w in x]; pickle.dump(r,open(f,'wb')); return r
if __name__=='__main__':
    import time
    t=time.time(); bau(DATEN+'/modelle/u16.onnx',16); print('u16 gebaut',round(time.time()-t)); t=time.time(); bau(DATEN+'/modelle/u8.onnx',8); print('u8 gebaut',round(time.time()-t))
