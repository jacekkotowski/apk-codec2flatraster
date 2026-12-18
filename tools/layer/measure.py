# Error of the one-layer (0.36) and two-layer (0.37) warps against what a perfect player would show: the real frame's person (its own mask) on the
# key's room (room.bin), in the face box, along the person's outline (5 pixels each side), in the room near the person (up to 20 pixels out) and
# over the whole picture (8 pixel margin). Run by run.sh in its work folder.
import sys, numpy as np, cv2
F = np.load('frames.npy'); M = np.load('masks.npy'); P = np.load('pts.npy'); T = np.load('T.npy')
def load(p): v = np.fromfile(p, '<u4').reshape(120, 160); return np.dstack([(v >> 16) & 255, (v >> 8) & 255, v & 255]).astype(float)
room = load('room.bin'); k5 = np.ones((11, 11), np.uint8); k20 = np.ones((41, 41), np.uint8)
res = {d: {'face': [], 'edge': [], 'near': [], 'all': []} for d in ('one', 'two')}
for k, t in enumerate(T, 1):
    m = M[t]; target = np.where(m[..., None] == 1, F[t].astype(float), room)
    edge = (cv2.dilate(m, k5) - cv2.erode(m, k5)) > 0; near = (cv2.dilate(m, k20) > 0) & (m == 0)
    xs, ys = P[t, 0::2], P[t, 1::2]; x0, x1, y0, y1 = int(xs.min()) - 2, int(xs.max()) + 3, int(ys.min()) - 8, int(ys.max()) + 3
    for d in res:
        e = np.abs(load('%s/warp_%d.bin' % (d, k)) - target).mean(2)
        res[d]['face'].append(e[y0:y1, x0:x1].mean()); res[d]['edge'].append(e[edge].mean()); res[d]['near'].append(e[near].mean()); res[d]['all'].append(e[8:-8, 8:-8].mean())
for d in res:
    r = res[d]; f = np.array(r['face'])
    print('%-4s face box %.1f (worst tenth %.1f)  outline %.1f  room near the person %.1f  whole picture %.1f' % (d, f.mean(), np.sort(f)[-len(f) // 10:].mean(), np.mean(r['edge']), np.mean(r['near']), np.mean(r['all'])))
