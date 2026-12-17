# Error of the warped key picture against the real frames, in a box around the face and around the mouth, for each folder of warps given.
# Run by run.sh from its work folder (frames.npy, pts.npy, T.npy, and one warp_<k>.bin per target in each folder).
import sys, numpy as np
F = np.load('frames.npy'); P = np.load('pts.npy'); T = np.load('T.npy'); key = int(open('key.txt').read())
def load(p): v = np.fromfile(p, '<u4').reshape(120, 160); return np.dstack([(v >> 16) & 255, (v >> 8) & 255, v & 255]).astype(float)
L = [12, 13, 14, 15, 16, 17] + list(range(22, 30))
for d in ['key'] + sys.argv[1:]:
    face, mouth, mv = [], [], []
    for k, t in enumerate(T, 1):
        xs, ys = P[t, 0::2], P[t, 1::2]; real = F[t].astype(float)
        im = F[key].astype(float) if d == 'key' else load('%s/warp_%d.bin' % (d, k))
        x0, x1, y0, y1 = int(xs.min()) - 2, int(xs.max()) + 3, int(ys.min()) - 8, int(ys.max()) + 3
        a0, a1, b0, b1 = int(xs[L].min()) - 2, int(xs[L].max()) + 3, int(ys[L].min()) - 2, int(ys[L].max()) + 3
        face.append(np.abs(im - real)[y0:y1, x0:x1].mean()); mouth.append(np.abs(im - real)[b0:b1, a0:a1].mean())
    f = np.array(face); print('%-8s face box: mean %.1f, worst tenth %.1f   mouth box: mean %.1f' % (d, f.mean(), np.sort(f)[-len(f) // 10:].mean(), np.mean(mouth)))
