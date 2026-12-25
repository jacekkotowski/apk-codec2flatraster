import sys,numpy as np,cv2,subprocess
S,out=sys.argv[1:3]; tags=[t.split(':') for t in sys.argv[3].split(',')]; W,H=632,474; n1=len(tags)+1
P=subprocess.Popen(['ffmpeg','-v','error','-y','-f','rawvideo','-pix_fmt','bgr24','-s',f'{W*n1}x{H+30}','-r','15','-i','-','-c:v','libx264','-crf','24','-pix_fmt','yuv420p','-movflags','+faststart',out],stdin=subprocess.PIPE)
for n in sys.argv[4:]:
    raw=np.memmap(f'{S}/clips/{n}_640_480_30.yuv',np.uint8,'r'); V=[np.memmap(f'{S}/work/{n}/{t}.rgb',np.uint8,'r').reshape(-1,H,W,3) for t,_ in tags]
    for k in range(20,len(V[0])):
        i=2*k; f=np.full((H+30,W*n1,3),255,np.uint8); f[30:,:W]=cv2.resize(cv2.cvtColor(np.array(raw[i*460800:(i+1)*460800]).reshape(720,640),cv2.COLOR_YUV2BGR_I420),(W,H),interpolation=cv2.INTER_AREA)
        for j,v in enumerate(V): f[30:,W*(j+1):W*(j+2)]=v[k][:,:,::-1]
        for j,l in enumerate(['Camera']+[t[1] for t in tags]): cv2.putText(f,l,(W*j+8,21),cv2.FONT_HERSHEY_SIMPLEX,.6,(0,0,0),1,cv2.LINE_AA)
        P.stdin.write(f.tobytes())
P.stdin.close(); P.wait()
