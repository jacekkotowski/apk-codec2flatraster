#!/usr/bin/env python3
"""Expression-code measurement (PLAN.md "Start here", 2026-12-19), step 1: MediaPipe's face points, expression scores and head
matrix for every `step`-th frame of an I420 clip. Usage: marks.py clip.yuv w h step model.task out.npz"""
import sys, os
import numpy as np, cv2, mediapipe as mp
from mediapipe.tasks import python as mpt
from mediapipe.tasks.python import vision

clip, w, h, step, model, out = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4]), sys.argv[5], sys.argv[6]
o = vision.FaceLandmarkerOptions(base_options=mpt.BaseOptions(model_asset_path=model), output_face_blendshapes=True,
                                 output_facial_transformation_matrixes=True, num_faces=1, running_mode=vision.RunningMode.VIDEO)
fl = vision.FaceLandmarker.create_from_options(o)
fs = w * h * 3 // 2
n = os.path.getsize(clip) // fs
P, B, M, T = [], [], [], []
with open(clip, 'rb') as f:
    for i in range(0, n, step):
        f.seek(i * fs)
        y = np.frombuffer(f.read(fs), np.uint8)
        rgb = np.ascontiguousarray(cv2.cvtColor(y.reshape(h * 3 // 2, w), cv2.COLOR_YUV2RGB_I420))
        t = int(i * 1000 / 30)
        r = fl.detect_for_video(mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb), t)
        if not r.face_landmarks:
            continue
        P.append([(p.x, p.y, p.z) for p in r.face_landmarks[0]])
        B.append([b.score for b in r.face_blendshapes[0]])
        M.append(np.array(r.facial_transformation_matrixes[0]))
        T.append(t)
names = [b.category_name for b in r.face_blendshapes[0]] if P else []
np.savez(out, pts=np.array(P, np.float32), bs=np.array(B, np.float32), mat=np.array(M, np.float32), t=np.array(T), w=w, h=h, names=np.array(names))
print(out, len(T), 'of', len(range(0, n, step)), 'frames with a face')
sys.stdout.flush(); os._exit(0)
