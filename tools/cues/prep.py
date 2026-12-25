"""Per clip: face points of every frame (video mode, 320x240 nearest pixel as Landmarks.toRgba), body points and person mask at the picture frames."""
import sys,os,numpy as np,cv2,mediapipe as mp
from mediapipe.tasks.python import vision,BaseOptions
S,name=sys.argv[1:3]; IDX=[33,133,362,263,159,145,386,374,70,105,300,334,61,291,13,14,0,17,1,152,234,454,37,267,84,314,82,312,87,317]
raw=np.memmap(f'{S}/clips/{name}_640_480_30.yuv',np.uint8,'r'); N=len(raw)//460800; O=f'{S}/work/{name}'; os.makedirs(O,exist_ok=True)
B=lambda f:BaseOptions(model_asset_path=f'{S}/models/{f}'); V=vision.RunningMode
fl=vision.FaceLandmarker.create_from_options(vision.FaceLandmarkerOptions(base_options=B('face_landmarker.task'),running_mode=V.VIDEO,num_faces=1))
po=vision.PoseLandmarker.create_from_options(vision.PoseLandmarkerOptions(base_options=B('pose_landmarker_lite.task'),running_mode=V.VIDEO,num_poses=1))
ps=vision.PoseLandmarker.create_from_options(vision.PoseLandmarkerOptions(base_options=B('pose_landmarker_lite.task'),running_mode=V.IMAGE,num_poses=1,output_segmentation_masks=True))
F=np.full((N,60),np.nan,'<f4'); D=np.full((N,16),np.nan,'<f4'); M=np.zeros((N//5+1,240,320),np.uint8)
body=[11,12,13,14,15,16,23,24]
full=np.full((N,478,3),np.nan,'f4')
for i in range(N):
    im=cv2.cvtColor(np.array(raw[i*460800:(i+1)*460800]).reshape(720,640),cv2.COLOR_YUV2RGB_I420)[::2,::2]
    m=mp.Image(image_format=mp.ImageFormat.SRGB,data=np.ascontiguousarray(im)); t=i*1000//30
    r=fl.detect_for_video(m,t)
    if r.face_landmarks: full[i]=[(q.x,q.y,q.z) for q in r.face_landmarks[0]]; F[i]=full[i][IDX,:2].ravel()
    if i%5==0:
        r=po.detect_for_video(m,t)
        if r.pose_landmarks: D[i]=[v for k in body for v in (r.pose_landmarks[0][k].x,r.pose_landmarks[0][k].y)]
        r=ps.detect(m)
        if r.segmentation_masks: M[i//5]=np.squeeze(r.segmentation_masks[0].numpy_view())>0.5
F.tofile(O+'/face.f32'); D.tofile(O+'/body.f32'); M.tofile(O+'/mask.u8'); np.save(O+'/mesh.npy',full)
print(name,N,'faces %.2f'%(~np.isnan(F[:,0])).mean(),'mask %.2f'%M.mean())
