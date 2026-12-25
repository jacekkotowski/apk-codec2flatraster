import sys,numpy as np,cv2
S=sys.argv[1]; out=sys.argv[2]; tags=sys.argv[3].split(','); W,H=632,474; rows=[]
for it in sys.argv[4:]:
    n,k=it.split(':'); k=int(k)
    raw=np.memmap(f'{S}/clips/{n}_640_480_30.yuv',np.uint8,'r'); i=k*5
    r=[cv2.resize(cv2.cvtColor(np.array(raw[i*460800:(i+1)*460800]).reshape(720,640),cv2.COLOR_YUV2BGR_I420),(W,H),interpolation=cv2.INTER_AREA)]
    for t in tags: m=np.memmap(f'{S}/work/{n}/{t}.rgb',np.uint8,'r').reshape(-1,H,W,3); r.append(m[min(k,len(m)-1)][:,:,::-1])
    rows.append(np.hstack(r))
cv2.imwrite(out,np.vstack(rows),[1,90])
