# Landmarks of the first 240 frames of the clip; saves 160x120 RGB frames and the 30 face points (in 160x120 pixels).
import sys, numpy as np, cv2, mediapipe as mp
from mediapipe.tasks.python import vision, BaseOptions
IDX = [33, 133, 362, 263, 159, 145, 386, 374, 70, 105, 300, 334, 61, 291, 13, 14, 0, 17, 1, 152, 234, 454, 37, 267, 84, 314, 82, 312, 87, 317]
clip, model, out = sys.argv[1:4]
W, H, n = 640, 480, 240
raw = np.fromfile(clip, np.uint8)
lm = vision.FaceLandmarker.create_from_options(vision.FaceLandmarkerOptions(base_options=BaseOptions(model_asset_path=model), running_mode=vision.RunningMode.VIDEO))
frames, pts = [], []
for i in range(n):
    f = raw[i * W * H * 3 // 2:(i + 1) * W * H * 3 // 2].reshape(H * 3 // 2, W)
    rgb = cv2.cvtColor(f, cv2.COLOR_YUV2RGB_I420)
    r = lm.detect_for_video(mp.Image(image_format=mp.ImageFormat.SRGB, data=np.ascontiguousarray(rgb)), i * 33)
    small = cv2.resize(rgb, (160, 120), interpolation=cv2.INTER_AREA)
    frames.append(small)
    pts.append([c for k in IDX for c in (r.face_landmarks[0][k].x * 160, r.face_landmarks[0][k].y * 120)] if r.face_landmarks else None)
np.save(out + '/frames.npy', np.array(frames))
np.save(out + '/pts.npy', np.array([p if p else [np.nan] * 60 for p in pts], np.float32))
print('frames', len(frames), 'with face', sum(p is not None for p in pts))
