"""Recognisable person (PLAN.md "Rich Sketch and light nets"): dlib's face descriptor of the drawn picture against the camera picture of the same
moment and against the other people. The face's place is the camera's (mesh points), so only the likeness is measured. On this computer only.
Usage: faces.py work_root clips_root tag[@step][,tag...] [half]  (step: camera frames a picture, 5 if not given; half: the clips' second halves only)  (work_root/<clip>/<tag>.rgb: 632 x 474, 6 a second; mesh.npy from prep.py)"""
import sys, os, numpy as np, cv2, dlib, importlib.util
P = os.path.join(os.path.dirname(importlib.util.find_spec('face_recognition_models').origin), 'models')   # dlib's own model files (its package needs pkg_resources)
S, C, tags = sys.argv[1], sys.argv[2], sys.argv[3].split(',')
sp = dlib.shape_predictor(P + '/shape_predictor_5_face_landmarks.dat'); net = dlib.face_recognition_model_v1(P + '/dlib_face_recognition_resnet_model_v1.dat'); det = dlib.get_frontal_face_detector()
CL = {'niklas': 'A', 'thaloundeskmtg': 'B', 'macmarcostationary': 'C', 'macmarcomoving': 'C', 'kirland': 'D'}; W, H = 632, 474
def cam(n, i):
    raw = np.memmap(f'{C}/{n}_640_480_30.yuv', np.uint8, 'r'); return cv2.resize(cv2.cvtColor(np.array(raw[i * 460800:(i + 1) * 460800]).reshape(720, 640), cv2.COLOR_YUV2RGB_I420), (W, H), interpolation=cv2.INTER_AREA)
def desc(im, shape): return np.array(net.compute_face_descriptor(im, shape))
D = {}; G = {}
for n in CL:
    m = np.load(f'{S}/{n}/mesh.npy'); R = []
    for i in range(len(m) // 2 + 14 if len(sys.argv) > 4 else 30, len(m), 10 if len(sys.argv) > 4 else 30):
        if np.isnan(m[i, 0, 0]): continue
        p = m[i, :, :2] * [W, H]; x0, y0 = p.min(0); x1, y1 = p.max(0); r = dlib.rectangle(int(x0), int(y0), int(x1), int(y1)); im = cam(n, i); s = sp(im, r); R.append((i, s, r, desc(im, s)))
    D[n] = R; G.setdefault(CL[n], []).extend(q[3] for q in R)
G = {k: np.mean(v, 0) for k, v in G.items()}
print('%-20s %-7s own dist  nearest other  right person  face found' % ('clip', 'tag'))
for t in tags:
    t, _, st = t.partition('@'); st = int(st or 5); al = []
    for n in CL:
        f = f'{S}/{n}/{t}.rgb'
        if not os.path.exists(f): continue
        v = np.memmap(f, np.uint8, 'r').reshape(-1, H, W, 3); o = []
        for i, s, r, d in D[n]:
            k = i // st
            if k >= len(v): continue
            im = np.ascontiguousarray(v[k]); q = desc(im, s); oth = min(np.linalg.norm(q - g) for p, g in G.items() if p != CL[n])
            fd = any(b.intersect(r).area() > 0.4 * r.area() for b in det(im, 1)); o.append((np.linalg.norm(q - d), oth, np.linalg.norm(q - G[CL[n]]) < oth, fd))
        o = np.array(o, float); al.append(o.mean(0)); print('%-20s %-7s %8.3f %14.3f %13.2f %11.2f' % (n, t, *o.mean(0)))
    print('%-20s %-7s %8.3f %14.3f %13.2f %11.2f' % ('MEAN', t, *np.mean(al, 0)))
