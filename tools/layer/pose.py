# Person masks (MediaPipe's pose model with its segmentation mask on, as the phone's key picture uses) and the 8 body points of the first 240 frames
# of the talking-head clip of tools/mesh, at 160 x 120. Writes masks.npy (240 x 120 x 160, 1 = person) and body.npy (240 x 16, NaN when none).
import sys, numpy as np, cv2, mediapipe as mp
from mediapipe.tasks.python import vision, BaseOptions
BODY = [11, 12, 13, 14, 15, 16, 23, 24]
clip, model, out = sys.argv[1:4]
W, H, n = 640, 480, 240
raw = np.fromfile(clip, np.uint8, count=n * W * H * 3 // 2)
pl = vision.PoseLandmarker.create_from_options(vision.PoseLandmarkerOptions(base_options=BaseOptions(model_asset_path=model), running_mode=vision.RunningMode.IMAGE, output_segmentation_masks=True))
masks, body = [], []
for i in range(n):
    rgb = cv2.cvtColor(raw[i * W * H * 3 // 2:(i + 1) * W * H * 3 // 2].reshape(H * 3 // 2, W), cv2.COLOR_YUV2RGB_I420)
    r = pl.detect(mp.Image(image_format=mp.ImageFormat.SRGB, data=np.ascontiguousarray(rgb)))
    m = r.segmentation_masks[0].numpy_view() if r.segmentation_masks else np.zeros((H, W), np.float32)
    m = np.squeeze(m)
    masks.append((cv2.resize(m, (160, 120), interpolation=cv2.INTER_NEAREST) > 0.5).astype(np.uint8))
    body.append([c for k in BODY for c in (r.pose_landmarks[0][k].x * 160, r.pose_landmarks[0][k].y * 120)] if r.pose_landmarks else [np.nan] * 16)
np.save(out + '/masks.npy', np.array(masks)); np.save(out + '/body.npy', np.array(body, np.float32))
print('frames', n, 'person share %.2f' % np.mean(masks), 'with body', int(np.sum(~np.isnan(np.array(body)[:, 0]))))
