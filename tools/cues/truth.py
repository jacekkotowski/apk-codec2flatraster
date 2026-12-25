"""Truthfulness: the face model reads the drawn picture and the camera picture of the same moment; the errors of the mouth's opening, the eyes' opening
and the gaze, in eye distances (gaze: eye widths). The second half of each clip only. truth.py work_root clips_root models_dir step tag[,tag...] clip[,clip...]
step: camera frames between two pictures of <tag>.rgb"""
import sys, numpy as np, cv2, mediapipe as mp
from mediapipe.tasks.python import vision, BaseOptions
S, C, D, st, tags, clips = sys.argv[1:7]; st = int(st); W, H = 632, 474
fl = vision.FaceLandmarker.create_from_options(vision.FaceLandmarkerOptions(base_options=BaseOptions(model_asset_path=f'{D}/face_landmarker.task'), num_faces=1, min_face_detection_confidence=0.3))
def read(im, c):
    x0, y0, x1, y1 = c; r = fl.detect(mp.Image(image_format=mp.ImageFormat.SRGB, data=cv2.resize(np.ascontiguousarray(im[y0:y1, x0:x1]), (384, 384), interpolation=cv2.INTER_CUBIC)))
    if not r.face_landmarks: return None
    p = np.array([(q.x, q.y) for q in r.face_landmarks[0]]) * [x1 - x0, y1 - y0]; d = lambda a, b: np.hypot(*(p[a] - p[b])); ed = np.hypot(*((p[33] + p[133]) / 2 - (p[362] + p[263]) / 2)); g = 0
    for a, b, i in ((33, 133, 468), (362, 263, 473)): u = p[b] - p[a]; g += ((p[i] - (p[a] + p[b]) / 2) @ u) / (u @ u) / 2
    return np.array([d(13, 14) / ed, (d(159, 145) + d(386, 374)) / 2 / ed, g])
print('%-20s %-7s read   mouth   eyes   gaze   | corr mouth eyes gaze' % ('clip', 'tag'))
for n in clips.split(','):
    m = np.load(f'{S}/{n}/mesh.npy')[:, :, :2] * [W, H]; raw = np.memmap(f'{C}/{n}_640_480_30.yuv', np.uint8, 'r'); V = {t: np.memmap(f'{S}/{n}/{t}.rgb', np.uint8, 'r').reshape(-1, H, W, 3) for t in tags.split(',')}; R = {t: [] for t in V}; ref = []; tot = 0
    for i in range(len(m) // 2 + 14, len(m) - 5, 6):
        if np.isnan(m[i, 0, 0]): continue
        c = m[i].mean(0); r = 1.1 * (m[i].max(0) - m[i].min(0)).max(); b = [int(max(0, c[0] - r)), int(max(0, c[1] - r)), int(min(W, c[0] + r)), int(min(H, c[1] + r))]
        a = read(cv2.resize(cv2.cvtColor(np.array(raw[i * 460800:(i + 1) * 460800]).reshape(720, 640), cv2.COLOR_YUV2RGB_I420), (W, H), interpolation=cv2.INTER_AREA), b)
        if a is None: continue
        tot += 1; ref.append(a)
        for t in V: q = read(V[t][min(len(V[t]) - 1, i // st)], b); R[t].append(q if q is not None else [np.nan] * 3)
    ref = np.array(ref)
    for t in V:
        q = np.array(R[t], float); ok = ~np.isnan(q[:, 0]); e = np.abs(q - ref)[ok].mean(0); k = [np.corrcoef(q[ok, j], ref[ok, j])[0, 1] for j in range(3)]; print('%-20s %-7s %.2f %7.3f %6.3f %6.3f   | %5.2f %5.2f %5.2f' % (n, t, ok.mean(), *e, *k))
