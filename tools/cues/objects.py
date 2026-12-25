"""Recognisable surroundings: of the objects EfficientDet-Lite0 finds in the camera picture (score 0.35 up), the share found in the drawn one (0.2 up)
with the same name and boxes overlapping by at least 0.5. Usage: objects.py work_root clips_root model tag[,tag...]"""
import sys, os, numpy as np, cv2, mediapipe as mp
from mediapipe.tasks.python import vision, BaseOptions
S, C, mod, tags = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4].split(','); W, H = 632, 474
det = vision.ObjectDetector.create_from_options(vision.ObjectDetectorOptions(base_options=BaseOptions(model_asset_path=mod), score_threshold=0.2))
def run(im): return [(d.categories[0].category_name, d.categories[0].score, np.array([d.bounding_box.origin_x, d.bounding_box.origin_y, d.bounding_box.origin_x + d.bounding_box.width, d.bounding_box.origin_y + d.bounding_box.height], float)) for d in det.detect(mp.Image(image_format=mp.ImageFormat.SRGB, data=np.ascontiguousarray(im))).detections]
def iou(a, b): i = np.prod(np.maximum(0, np.minimum(a[2:], b[2:]) - np.maximum(a[:2], b[:2]))); return i / (np.prod(a[2:] - a[:2]) + np.prod(b[2:] - b[:2]) - i)
T = {t: [] for t in tags}; names = {}
for n in ['niklas', 'thaloundeskmtg', 'macmarcostationary', 'macmarcomoving', 'kirland', 'tacomanarrows']:
    raw = np.memmap(f'{C}/{n}_640_480_30.yuv', np.uint8, 'r')
    for i in range(30, len(raw) // 460800, 30):
        c = [d for d in run(cv2.resize(cv2.cvtColor(np.array(raw[i * 460800:(i + 1) * 460800]).reshape(720, 640), cv2.COLOR_YUV2RGB_I420), (W, H), interpolation=cv2.INTER_AREA)) if d[1] >= 0.35]
        for t in tags:
            v = np.memmap(f'{S}/{n}/{t}.rgb', np.uint8, 'r').reshape(-1, H, W, 3); g = run(v[min(len(v) - 1, i // 5)])
            for q in c: ok = any(q[0] == e[0] and iou(q[2], e[2]) >= 0.5 for e in g); T[t].append(ok); names.setdefault(q[0], {}).setdefault(t, []).append(ok)
for t in tags: print('%-7s found %.2f of %d objects;' % (t, np.mean(T[t]), len(T[t])), ', '.join('%s %.2f (%d)' % (k, np.mean(v[t]), len(v[t])) for k, v in sorted(names.items(), key=lambda z: -len(z[1][t]))[:9]))
