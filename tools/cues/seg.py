"""What a net understands of each picture (sender): MediaPipe's multiclass segmentation (hair, body skin, face skin, clothes, other) as person mask
and classes, and the named objects of EfficientDet-Lite0. seg.py work_root clips_root models_dir clip"""
import sys, time, numpy as np, cv2, mediapipe as mp
from mediapipe.tasks.python import vision, BaseOptions
S, C, D, n = sys.argv[1:5]; raw = np.memmap(f'{C}/{n}_640_480_30.yuv', np.uint8, 'r'); N = len(raw) // 460800
sg = vision.ImageSegmenter.create_from_options(vision.ImageSegmenterOptions(base_options=BaseOptions(model_asset_path=f'{D}/selfie_multiclass_256x256.tflite'), output_category_mask=True, output_confidence_masks=True))
ob = vision.ObjectDetector.create_from_options(vision.ObjectDetectorOptions(base_options=BaseOptions(model_asset_path=f'{D}/efficientdet_lite0.tflite'), score_threshold=0.3))
K = []; M = []; B = []; A = open(f'{S}/{n}/cat.u8', 'wb'); ts = to = 0
for i in range(0, N, 5):
    im = cv2.cvtColor(np.array(raw[i * 460800:(i + 1) * 460800]).reshape(720, 640), cv2.COLOR_YUV2RGB_I420); m = mp.Image(image_format=mp.ImageFormat.SRGB, data=np.ascontiguousarray(im))
    t = time.time(); r = sg.segment(m); p = np.stack([np.squeeze(q.numpy_view()) for q in r.confidence_masks]); ts += time.time() - t; A.write(np.squeeze(r.category_mask.numpy_view()).astype(np.uint8).tobytes())   # cat.u8: what the phone gets
    big = np.stack([cv2.resize(q, (480, 360), interpolation=cv2.INTER_AREA) for q in p]); K.append(big.argmax(0).astype(np.uint8)); M.append((cv2.resize(p[0], (320, 240), interpolation=cv2.INTER_AREA) < 0.5).astype(np.uint8))
    t = time.time(); r = ob.detect(m); to += time.time() - t
    for d in r.detections: b = d.bounding_box; B.append([i // 5, b.origin_x, b.origin_y, b.origin_x + b.width, b.origin_y + b.height, d.categories[0].score, d.categories[0].category_name != 'person'])
np.save(f'{S}/{n}/classes.npy', np.array(K)); np.array(M + [M[-1]], np.uint8).tofile(f'{S}/{n}/mask2.u8'); np.save(f'{S}/{n}/boxes.npy', np.array(B, float).reshape(-1, 7))
print(n, 'segmentation %.0f ms, objects %.0f ms a picture' % (1000 * ts / len(K), 1000 * to / len(K)), 'class shares', np.bincount(np.array(K).ravel(), minlength=6) * 100 // np.array(K).size)
