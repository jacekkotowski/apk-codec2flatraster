"""Flicker where the scene stands still (0.34): on the kirland clip (still camera, a person moving, the exposure settling in the first second),
the share of pixels whose colour changed between two pictures, counted only where the camera's picture did not change (blurred difference of
at most 4 levels, widened by 2 pixels). The hold's own job; motion compensation must not undo it. Needs measure.py's runs. Usage: stillpart.py out"""
import sys, os, numpy as np, cv2
O = sys.argv[1]; W, H = 640, 480; fs = W * H * 3 // 2
raw = np.fromfile(os.path.join(O, 'kirland_part.yuv'), np.uint8)
for step in (15, 5):
    for w, h in ((160, 120), (320, 240)):
        Y = [cv2.resize(raw[i * fs:i * fs + W * H].reshape(H, W), (w, h), interpolation=cv2.INTER_AREA).astype(np.float32) for i in range(0, 120, step)]
        res = {}
        for name, hold, mo in (('as now', 12, 0), ('motion', 12, 1), ('no hold', 0, 0)):
            d = np.fromfile(os.path.join(O, 'r_kirla_%d_%d_%d_%d.bin' % (step, w, hold, mo)), np.uint8); s = w * h + 24; n = len(d) // s
            L = [d[i * s:i * s + w * h].reshape(h, w) for i in range(n)]
            fl = []
            for i in range(1, n):
                still = cv2.dilate((cv2.GaussianBlur(np.abs(Y[i] - Y[i - 1]), (5, 5), 1.5) > 4).astype(np.uint8), np.ones((5, 5), np.uint8)) == 0
                if still.sum() >= 200: fl.append(((L[i] != L[i - 1]) & still).sum() / still.sum())
            res[name] = np.mean(fl)
        print('%d pic/s %d wide: ' % (30 // step, w) + ', '.join('%s %.2f%%' % (k, 100 * v) for k, v in res.items()))
