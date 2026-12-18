"""Do the colours follow the scene on real clips (0.35)? The app's filter (tools/pan/pan) on public clips; an independent estimate of where
each pixel went between two pictures (OpenCV's dense optical flow, Farneback, on the camera frames the pictures were made from, at the
picture's size) is the yardstick. Only pixels whose flow is consistent both ways (to within a pixel) count.
  follow - share of those pixels whose colour differs from the previous picture's colour where the flow says they came from: borders that
           stay on their things give few; borders left behind or frayed give many (the camera's noise breaking through adds to all alike)
  sure   - share of the picture whose flow was consistent
  points - the same judged at matched feature points instead (ORB on the full camera frames, matched both ways and clearly better than
           the second best, then a homography fitted with RANSAC to drop false matches only if most points agree with one): the flow
           fails on moves of more than a few pixels (on the phone clip it reported no movement on half the picture where the camera had
           moved by up to a third of it, which favours keeping colours where they were), points do not
Usage: follow.py out_folder [pan binaries to compare as name=path ...] (default: this folder's pan with motion off and on, and no hold)."""
import sys, os, subprocess, numpy as np, cv2
O = sys.argv[1]
CLIPS = [('pixel_part.yuv', 320, 240, 'phone in the hand, big moves'), ('tacoma_part.yuv', 640, 480, 'small camera movement')]
BINS = [a.split('=', 1) for a in sys.argv[2:]]

def run(binary, clip, W, H, step, w, h, hold, motion, tag):
    out = os.path.join(O, 'f_%s_%s_%d_%d_%d_%d.bin' % (tag, clip[:5], step, w, hold, motion)); fr = out + '.frames'
    subprocess.run([binary, os.path.join(O, clip), str(W), str(H), '120', str(step), str(w), str(h), '8', str(hold), '1', '0', '2', '0', out, str(motion)],
                   check=True, env=dict(os.environ, PAN_FRAMES=fr))
    d = np.fromfile(out, np.uint8); s = w * h + 24; n = len(d) // s
    L = [d[i * s:i * s + w * h].reshape(h, w) for i in range(n)]; P = [d[i * s + w * h:(i + 1) * s].reshape(8, 3).astype(int) for i in range(n)]
    return [p[l] for l, p in zip(L, P)], ([int(x) for x in open(fr).read().split()] if os.path.exists(fr) else None)   # the frames are the same in every run

def flows(clip, W, H, frames, w, h):
    d = np.memmap(os.path.join(O, clip), np.uint8, 'r'); fs = W * H * 3 // 2
    Y = [cv2.resize(np.array(d[i * fs:i * fs + W * H]).reshape(H, W), (w, h), interpolation=cv2.INTER_AREA) for i in frames]
    par = dict(pyr_scale=0.5, levels=5, winsize=15, iterations=3, poly_n=5, poly_sigma=1.2, flags=0)
    out = []
    for i in range(1, len(Y)):
        fwd = cv2.calcOpticalFlowFarneback(Y[i], Y[i - 1], None, **par)          # where each pixel of picture i was in picture i - 1
        bwd = cv2.calcOpticalFlowFarneback(Y[i - 1], Y[i], None, **par)
        yy, xx = np.mgrid[0:h, 0:w].astype(np.float32); px, py = xx + fwd[..., 0], yy + fwd[..., 1]
        back = cv2.remap(bwd, px, py, cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT, borderValue=1e6)
        ok = (np.hypot(fwd[..., 0] + back[..., 0], fwd[..., 1] + back[..., 1]) < 1) & (px >= 0) & (py >= 0) & (px <= w - 1) & (py <= h - 1)
        out.append((np.clip(np.round(px), 0, w - 1).astype(int), np.clip(np.round(py), 0, h - 1).astype(int), ok))
    return out

def points(clip, W, H, frames, w, h):
    """Matched feature points between each picture's frame and the previous one, in picture pixels: (present x, y, previous x, y)."""
    d = np.memmap(os.path.join(O, clip), np.uint8, 'r'); fs = W * H * 3 // 2
    Y = [np.array(d[i * fs:i * fs + W * H]).reshape(H, W) for i in frames]
    orb = cv2.ORB_create(1500); bf = cv2.BFMatcher(cv2.NORM_HAMMING)
    K = [orb.detectAndCompute(y, None) for y in Y]; out = []
    for i in range(1, len(Y)):
        (k1, d1), (k0, d0) = K[i], K[i - 1]
        if d1 is None or d0 is None: out.append(np.zeros((0, 4), int)); continue
        fwd = bf.knnMatch(d1, d0, k=2); bwd = {m.queryIdx: m.trainIdx for m in bf.match(d0, d1)}
        pairs = [(m.queryIdx, m.trainIdx) for m, n2 in (x for x in fwd if len(x) == 2) if m.distance < 0.8 * n2.distance and bwd.get(m.trainIdx) == m.queryIdx]
        p = np.array([[*k1[a].pt, *k0[b].pt] for a, b in pairs]).reshape(-1, 4) * [w / W, h / H, w / W, h / H]
        out.append(np.clip(np.round(p), 0, [w - 1, h - 1, w - 1, h - 1]).astype(int))
    return out

print('%-28s %-6s %-5s %-10s %7s %6s %7s %6s' % ('clip', 'pic/s', 'width', 'filter', 'follow', 'sure', 'points', 'pairs'))
for clip, W, H, what in CLIPS:
    for step in (15, 5):
        for w, h in ((160, 120), (320, 240)):
            runs = [(name, path, 12, 1) for name, path in BINS] or [('as 0.33', os.path.join(O, 'pan'), 12, 0), ('motion', os.path.join(O, 'pan'), 12, 1)]
            runs.append(('no hold', os.path.join(O, 'pan'), 0, 0))
            F = None
            for name, binary, hold, motion in runs:
                C, frames = run(binary, clip, W, H, step, w, h, hold, motion, name.replace(' ', '').replace('.', ''))
                if F is None: F = flows(clip, W, H, frames, w, h); Q = points(clip, W, H, frames, w, h)
                diff = [((C[i] != C[i - 1][py, px]).any(2) & ok).sum() / max(ok.sum(), 1) for i, (px, py, ok) in zip(range(1, len(C)), F)]
                sure = np.mean([ok.mean() for _, _, ok in F])
                pd = np.concatenate([(C[i][q[:, 1], q[:, 0]] != C[i - 1][q[:, 3], q[:, 2]]).any(1) for i, q in zip(range(1, len(C)), Q)])
                print('%-28s %-6d %-5d %-10s %6.1f%% %5.0f%% %6.1f%% %6d' % (what, 30 // step, w, name, 100 * np.mean(diff), 100 * sure, 100 * pd.mean(), len(pd)))
