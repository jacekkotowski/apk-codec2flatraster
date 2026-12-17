"""The face picture's canvas (0.33): the app's FacePicture (as built into tools/face/out by run.sh) on the four key frames of tools/face/run.sh at
both picture sizes. Prints the error in the head outline (as in PLAN.md "0.31") and the FACE packet's bytes; the band figure is the error within 3
picture pixels of the old 48 x 60 canvas's border, where 0.31 cut the face straight. Figures of 2026-12-17 in PLAN.md "0.33" (the canvas sizes were
compared with a copy of FacePicture whose ratios came from system properties). Usage: edge.py work_folder 0"""
import sys, os, subprocess, numpy as np, cv2
here = os.path.dirname(os.path.abspath(__file__)); M = os.path.join(here, '..', 'mesh', 'out'); O = os.path.join(here, 'out')
wd = sys.argv[1]; feathers = [float(f) for f in sys.argv[2:]]
P_all = np.load(os.path.join(M, 'pts.npy'))
def outline(p):
    bx, by = p[8:12, 0].mean(), p[8:12, 1].mean(); ux, uy = bx - p[19, 0], by - p[19, 1]
    extra = [(bx + 0.5 * ux, by + 0.5 * uy), (bx + 1.1 * ux, by + 1.1 * uy), (p[20, 0] + 0.5 * ux, p[20, 1] + 0.5 * uy), (p[21, 0] + 0.5 * ux, p[21, 1] + 0.5 * uy)]
    return cv2.convexHull(np.vstack([p, np.array(extra)]).astype(np.float32))
rows = {}
for k in (43, 100, 150, 200):
    raw = np.fromfile(os.path.join(M, 'niklas_part.yuv'), np.uint8, count=640 * 480 * 3 // 2, offset=k * 640 * 480 * 3 // 2).reshape(720, 640)
    rgb = cv2.cvtColor(raw, cv2.COLOR_YUV2RGB_I420)
    det = cv2.resize(rgb, (320, 240), interpolation=cv2.INTER_AREA)
    rgba = np.dstack([det, np.full(det.shape[:2], 255, np.uint8)]); dp = os.path.join(wd, 'det_%d.rgba' % k); rgba.tofile(dp)
    P = P_all[k].reshape(30, 2) / 160.0; P[:, 1] = P[:, 1] * 160 / 120
    for W, H in ((160, 120), (320, 240)):
        pp = os.path.join(wd, 'pts_%d_%d.txt' % (k, W)); np.savetxt(pp, (P * [W, H]).reshape(1, -1), fmt='%.4f')
        real = cv2.resize(rgb, (W, H), interpolation=cv2.INTER_AREA).astype(float)
        hm = np.zeros((H, W), np.uint8); cv2.fillConvexPoly(hm, np.round(outline(P * [W, H]).reshape(-1, 2)).astype(np.int32), 1); hm = hm > 0
        # the canvas border in the picture: the eye centres' similarity, as FacePicture.toCanvas (ED 20, canvas 48 x 60, eyes on row 25)
        p = P * [W, H]; l, r = p[0:2].mean(0), p[2:4].mean(0)
        src = np.float32([l, r, l + [-(r - l)[1], (r - l)[0]]]); d = np.float32([[14, 25], [34, 25], [14, 45]])
        Mi = cv2.invertAffineTransform(cv2.getAffineTransform(src, d))
        border = np.zeros((H, W), np.uint8); cv2.polylines(border, [np.round(cv2.transform(np.float32([[[0, 0]], [[48, 0]], [[48, 60]], [[0, 60]]]), Mi).reshape(-1, 2)).astype(np.int32)], True, 1, 1)
        band = (cv2.dilate(border, np.ones((7, 7), np.uint8)) > 0) & hm
        for f in feathers:
            op = os.path.join(wd, 'out_%d_%d_%g.bin' % (k, W, f))
            r_ = subprocess.run(['java', '-Djava.library.path=' + O, '-cp', O, 'pl.flatraster.FaceDump', dp, os.path.join(O, 'k%d' % k, 'key_%d.bin' % W), pp, str(W), str(H), op], capture_output=True, text=True)
            nbytes = int(r_.stdout.split()[0])
            v = np.fromfile(op, '<u4').reshape(H, W); comp = np.dstack([(v >> 16) & 255, (v >> 8) & 255, v & 255]).astype(float)
            e = np.abs(comp - real); rows.setdefault((W, f), []).append((e[hm].mean(), e[band].mean(), nbytes))
            np.save(op[:-4] + '.npy', comp.astype(np.uint8))
for (W, f), v in sorted(rows.items()):
    v = np.array(v); print('%3d  feather %4g   head %.2f   border band %.2f   (%d B)' % (W, f, v[:, 0].mean(), v[:, 1].mean(), v[:, 2].mean()))
