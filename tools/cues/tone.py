import sys,numpy as np,cv2
S,t=sys.argv[1:3]; W,H=632,474
for n in ['niklas','thaloundeskmtg','macmarcostationary','kirland','tacomanarrows']:
    raw=np.memmap(f'{S}/clips/{n}_640_480_30.yuv',np.uint8,'r'); m=np.memmap(f'{S}/work/{n}/{t}.rgb',np.uint8,'r').reshape(-1,H,W,3); k=40
    c=cv2.resize(cv2.cvtColor(np.array(raw[k*5*460800:(k*5+1)*460800]).reshape(720,640),cv2.COLOR_YUV2RGB_I420),(W,H),interpolation=cv2.INTER_AREA)
    a=cv2.GaussianBlur(c,(0,0),6).mean(2); b=cv2.GaussianBlur(np.array(m[k]),(0,0),6).mean(2)
    q=[np.median(b[(a>=l)&(a<l+32)]) if ((a>=l)&(a<l+32)).sum()>500 else -1 for l in range(0,256,32)]; print(n,'camera 16,48..240 ->',np.round(q).astype(int).tolist())
