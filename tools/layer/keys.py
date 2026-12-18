# Key pictures by time only against also when the head has turned or bent away from the key (step 2 of 0.37): the skull points' movement left
# over after the best shift, turn and scale, divided by the eye distance (PuppetDraw.stretch). Writes the key pictures and one points file per rule,
# runs KeyCmp, and prints the face box error (frames after the clip's fade-in, from frame 30) and the number of key pictures.
import sys, os, subprocess, numpy as np, cv2
F = np.load('frames.npy'); P = np.load('pts.npy'); B = np.load('body.npy'); M = np.load('masks.npy'); os.makedirs('keys', exist_ok=True)
SK = [0, 1, 2, 3, 8, 9, 10, 11, 18, 19, 20, 21]
def stretch(a, b):
    A = a.reshape(-1, 2)[SK]; C = b.reshape(-1, 2)[SK]; A0, C0 = A - A.mean(0), C - C.mean(0)
    za = A0[:, 0] + 1j * A0[:, 1]; zc = C0[:, 0] + 1j * C0[:, 1]; s = (np.conj(za) @ zc) / (np.conj(za) @ za)
    q = a.reshape(-1, 2); ed = np.hypot(*((q[0] + q[1]) / 2 - (q[2] + q[3]) / 2))
    return np.sqrt(np.mean(np.abs(zc - s * za) ** 2)) / ed
def key_img(f):
    if os.path.exists('keys/key_%d.bin' % f): return
    img = F[f].astype(np.int64).copy(); m = M[f]; b = 8
    for y in range(0, 120, b):
        for x in range(0, 160, b):
            bg = m[y:y + b, x:x + b] == 0
            if bg.any(): blk = img[y:y + b, x:x + b]; blk[bg] = blk[bg].mean(0).astype(np.int64)
    (img.astype(np.uint32) @ np.array([1 << 16, 1 << 8, 1], np.uint32) | 0xff000000).astype('<u4').tofile('keys/key_%d.bin' % f); m.astype(np.uint8).tofile('keys/mask_%d.bin' % f)
def load(p): v = np.fromfile(p, '<u4').reshape(120, 160); return np.dstack([(v >> 16) & 255, (v >> 8) & 255, v & 255]).astype(float)
ok = ~np.isnan(P[:, 0]) & ~np.isnan(B[:, 0]); step = 5          # 6 pictures a second
frames = [t for t in range(30, len(F), step) if ok[t]]
for thr, gap in [(None, 0), (None, 90), (None, 60), (None, 45), (0.10, 60), (0.08, 60), (0.06, 60), (0.08, 45), (0.10, 30), (0.08, 30)]:
    key = frames[0]; keys = [key]; lines = []; T = []
    for t in frames[1:]:
        if (thr is not None and t - key >= gap and stretch(P[key], P[t]) > thr) or (thr is None and gap and t - key >= gap): key = t; keys.append(t); continue   # this picture becomes a key
        key_img(key); T.append(t)
        lines.append(' '.join([str(key)] + ['%.3f' % v for v in np.concatenate([P[key], B[key], P[t], B[t]])]))
    key_img(key); name = 'k_%s_%d' % (thr, gap); open(name + '.txt', 'w').write('\n'.join(lines) + '\n')
    subprocess.run(['java', '-Djava.library.path=cls', '-cp', 'cls', 'pl.flatraster.KeyCmp', name + '.txt', name], check=True, stderr=subprocess.DEVNULL)
    err = []
    for k, t in enumerate(T, 1):
        m = M[t]; im = load('%s/warp_%d.bin' % (name, k))
        xs, ys = P[t, 0::2], P[t, 1::2]; x0, x1, y0, y1 = int(xs.min()) - 2, int(xs.max()) + 3, int(ys.min()) - 8, int(ys.max()) + 3
        err.append(np.abs(im - F[t].astype(float))[y0:y1, x0:x1].mean())
    e = np.array(err)
    print('rule %-12s key pictures %d in %.1f s (frames %s): face box %.1f, worst tenth %.1f' % (('time only' if not gap else 'every %.1f s' % (gap / 30)) if thr is None else 'stretch>%.2f, %.0f s apart' % (thr, gap / 30), len(keys), (frames[-1] - frames[0]) / 30, keys, e.mean(), np.sort(e)[-len(e) // 10:].mean()))
