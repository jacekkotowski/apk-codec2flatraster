import sys,numpy as np,cv2
S,out,t=sys.argv[1:4]; W,H=632,474; R=[]
for it in sys.argv[4:]:
    n,a,b,st=it.split(':'); a,b,st=int(a),int(b),int(st); raw=np.memmap(f'{S}/clips/{n}_640_480_30.yuv',np.uint8,'r'); m=np.memmap(f'{S}/work/{n}/{t}.rgb',np.uint8,'r').reshape(-1,H,W,3)
    ks=range(a,b,st)
    R.append(np.hstack([cv2.resize(cv2.cvtColor(np.array(raw[k*5*460800:(k*5+1)*460800]).reshape(720,640),cv2.COLOR_YUV2BGR_I420),(316,237)) for k in ks])); R.append(np.hstack([cv2.resize(m[k][:,:,::-1],(316,237),interpolation=cv2.INTER_AREA) for k in ks]))
cv2.imwrite(out,np.vstack(R),[1,90])
