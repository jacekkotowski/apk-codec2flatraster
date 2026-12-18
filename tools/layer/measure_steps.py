# Face and mouth box error of Steps.java's variants against the real frames (the real person on the key's room), and how much the warped face
# moves from picture to picture beyond what the real face does (tremble). Run in tools/layer/out after Steps.java.
import sys, numpy as np
F = np.load('frames.npy'); M = np.load('masks.npy'); P = np.load('pts.npy'); T = [int(v) for v in open('steps_T.txt').read().split()]
def load(p): v = np.fromfile(p, '<u4').reshape(120, 160); return np.dstack([(v >> 16) & 255, (v >> 8) & 255, v & 255]).astype(float)
room = load('room.bin'); L = [12, 13, 14, 15, 16, 17] + list(range(22, 30))
for d in sys.argv[1:]:
    face, mouth, extra = [], [], []; prev = prevr = None
    for k, t in enumerate(T, 1):
        target = np.where(M[t][..., None] == 1, F[t].astype(float), room); im = load('s_%s/warp_%d.bin' % (d, k))
        xs, ys = P[t, 0::2], P[t, 1::2]; x0, x1, y0, y1 = int(xs.min()) - 2, int(xs.max()) + 3, int(ys.min()) - 8, int(ys.max()) + 3
        a0, a1, b0, b1 = int(xs[L].min()) - 2, int(xs[L].max()) + 3, int(ys[L].min()) - 2, int(ys[L].max()) + 3
        face.append(np.abs(im - target)[y0:y1, x0:x1].mean()); mouth.append(np.abs(im - target)[b0:b1, a0:a1].mean())
        if prev is not None: extra.append(np.abs(im - prev)[y0:y1, x0:x1].mean() - np.abs(target - prevr)[y0:y1, x0:x1].mean())
        prev, prevr = im, target
    print('%-10s face box %.2f  mouth box %.2f  change between pictures beyond the real face %.2f' % (d, np.mean(face), np.mean(mouth), np.mean(extra)))
