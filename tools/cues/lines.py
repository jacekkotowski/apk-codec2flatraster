"""Line maps for Ink.net (480 x 360 a picture; 64 a line, 128: in place of the app's own edges) from seg.py and teed.py.
lines.py work_root clips_root out_name variant clip [line pixels a picture]   variant: seg (borders between hair, skin and clothes, beside the app's edges), teed (TEED's lines and
those borders), obj (as teed, named objects before clutter)"""
import sys, numpy as np, cv2
S, C, out, var, n = sys.argv[1:6]; px = float(sys.argv[6]) if len(sys.argv) > 6 else 6000
raw = np.memmap(f'{C}/{n}_640_480_30.yuv', np.uint8, 'r')
def nb(c): p = np.pad(c, 1); return [p[1 + y:p.shape[0] - 1 + y, 1 + x:p.shape[1] - 1 + x] for y, x in ((-1, 0), (-1, 1), (0, 1), (1, 1), (1, 0), (1, -1), (0, -1), (-1, -1))]
def thin(c):                                                                 # Zhang and Suen, as jni/ink.h
    for r in range(8):
        for st in (0, 1):
            P = nb(c); B = sum(P); A = sum((P[i] == 0) & (P[(i + 1) % 8] == 1) for i in range(8)); a, b, d, f = P[0], P[2], P[4], P[6]
            c = np.where((c == 1) & (B >= 2) & (B <= 6) & (A == 1) & ((a * b * d == 0) & (b * d * f == 0) if st == 0 else (a * b * f == 0) & (a * d * f == 0)), 0, c).astype(np.uint8)
    return c
K = np.load(f'{S}/{n}/classes.npy'); B = np.load(f'{S}/{n}/boxes.npy'); E = np.clip((np.load(f'{S}/{n}/teed.npy').astype(np.float32) / 255 - 0.46) / 0.5, 0, 1); R = []   # TEED says 0.44 where there is nothing
for i, k in enumerate(K):
    k = np.where(k == 5, 4, k); s = np.stack([cv2.GaussianBlur((k == c).astype(np.float32), (0, 0), 2) for c in range(5)]).argmax(0)   # smooth borders; accessories go with the clothes
    pr = np.isin(s, (1, 2, 3, 4)); o = np.zeros(k.shape, np.uint8)
    b = np.zeros(k.shape, bool); b[:, 1:] |= (s[:, 1:] != s[:, :-1]) & pr[:, 1:] & pr[:, :-1]; b[1:] |= (s[1:] != s[:-1]) & pr[1:] & pr[:-1]; o[b] = 64
    if var != 'seg':
        e = E[i].copy(); W = np.ones(k.shape, np.float32)
        if var == 'obj':
            w = np.full(k.shape, 0.8, np.float32)
            for q in B[(B[:, 0] == i) & (B[:, 6] == 1)]: x0, y0, x1, y1 = (q[1:5] * 0.75).astype(int); w[max(0, y0 - 6):y1 + 6, max(0, x0 - 6):x1 + 6] = 1.4
            w[pr] = 1; W = cv2.GaussianBlur(w, (0, 0), 4)
        dens = cv2.GaussianBlur((e > 0.3).astype(np.float32), (0, 0), 9); e = e * np.clip(1.5 - 1.6 * dens, 0.3, 1)     # blinds and other fine patterns give way to lines that stand alone
        weak = e >= 0.35; g = cv2.GaussianBlur(e, (0, 0), 1.2); gx, gy = cv2.Sobel(g, cv2.CV_32F, 1, 0, scale=1 / 8), cv2.Sobel(g, cv2.CV_32F, 0, 1, scale=1 / 8)
        gxx, gyy, gxy = cv2.Sobel(gx, cv2.CV_32F, 1, 0, scale=1 / 8), cv2.Sobel(gy, cv2.CV_32F, 0, 1, scale=1 / 8), cv2.Sobel(gx, cv2.CV_32F, 0, 1, scale=1 / 8)
        q = np.sqrt((gxx - gyy) ** 2 / 4 + gxy ** 2); lam = (gxx + gyy) / 2 - q; a = 0.5 * np.arctan2(2 * gxy, gxx - gyy) + np.pi / 2   # lam: the curvature across the line, a: that direction
        dx, dy = np.cos(a).astype(np.float32), np.sin(a).astype(np.float32); Y, X = np.mgrid[0:k.shape[0], 0:k.shape[1]].astype(np.float32)
        ridge = (g > cv2.remap(g, X + dx, Y + dy, 1)) & (g >= cv2.remap(g, X - dx, Y - dy, 1)) & (lam < -0.02); c = (weak & ridge).astype(np.uint8)   # flat areas have no ridge
        im = cv2.resize(cv2.cvtColor(np.array(raw[i * 5 * 460800:(i * 5 + 1) * 460800]).reshape(720, 640), cv2.COLOR_YUV2BGR_I420), (480, 360), interpolation=cv2.INTER_AREA); bl = cv2.GaussianBlur(im.astype(np.float32), (0, 0), 1.5)
        con = np.zeros(k.shape, np.float32)                                   # the colour step across the line, 4 pixels each way
        for ch in range(3): con += np.abs(cv2.remap(bl[..., ch], X + 4 * dx, Y + 4 * dy, 1) - cv2.remap(bl[..., ch], X - 4 * dx, Y - 4 * dy, 1)) / 3
        c = thin(cv2.morphologyEx(c, cv2.MORPH_CLOSE, np.ones((3, 3), np.uint8))); P = nb(c); node = (c == 1) & (sum((P[j] == 0) & (P[(j + 1) % 8] == 1) for j in range(8)) >= 3)
        cut = c.copy(); cut[cv2.dilate(node.astype(np.uint8), np.ones((3, 3), np.uint8)) > 0] = 0   # a net of lines falls into its pieces
        m, l, st, _ = cv2.connectedComponentsWithStats(cut, connectivity=8); ln = st[:, 4]
        q = np.bincount(l.ravel(), (e * W * (0.35 + np.minimum(1, con / 40))).ravel(), m) / ln * np.minimum(1, ln / 50) ** 0.5; q[0] = 0; q[ln < 8] = 0; kp = np.zeros(m, bool); left = px
        for j in np.argsort(-q):                                             # the byte budget as line length: the clearest and longest lines first, named objects before clutter
            if q[j] <= 0 or left <= 0: break
            if ln[j] <= left: kp[j] = True; left -= ln[j]
        kl = kp[l]; o[kl | (cv2.dilate(kl.astype(np.uint8), np.ones((3, 3), np.uint8)) > 0) & (c == 1)] = 64; o |= 128      # and the junctions between the kept ones
    R.append(o)
np.array(R + [R[-1]], np.uint8).tofile(f'{S}/{n}/{out}.u8'); print(n, var, 'line share %.3f' % ((np.array(R) & 64) > 0).mean())
