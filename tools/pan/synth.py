"""Borders when the camera moves, with the truth known (0.34): a still real scene (the first frame of a public clip) seen through a window that
moves along a path, 30 camera frames a second with camera noise; the app's filter (tools/pan/pan) makes a picture every `step` frames (the frames
between are gathered, as on the phone). Nothing in the scene moves, so a perfect filter keeps every border fixed to the scene:
  moved   - share of pixels whose colour differs from the previous picture's colour at the same place of the scene (the overlap only)
  static  - share of pixels whose colour differs visibly (by more than 30 in R + G + B) from the filter's picture of the same scene with the
            camera held still (same noise), at the same place of the scene: how far the moving picture is from what a still camera shows
  bits    - small islands (pieces of one colour under 5 pixels) per 1000 pixels
Paths: a still camera (the hold's own job: calm noise), slow pan, pan, fast pan, hand shake. Usage: synth.py out_folder"""
import sys, os, subprocess, numpy as np, cv2
O = sys.argv[1]; PAN = os.path.join(O, 'pan')
SRC = os.path.join(O, 'tacoma_part.yuv')
raw = np.fromfile(SRC, np.uint8, count=640 * 480 * 3 // 2).reshape(720, 640)
scene = cv2.cvtColor(raw, cv2.COLOR_YUV2RGB_I420)
scene = cv2.resize(scene, (1280, 960), interpolation=cv2.INTER_CUBIC)            # room to move: the window is 480 x 360 of it
WW, WH, S = 480, 360, 3                                                              # window, and source pixels per picture pixel at 160 x 120
rng = np.random.default_rng(5)

def path(kind, frames):
    t = np.arange(frames)
    if kind == 'still': x = y = np.zeros(frames)
    elif kind == 'slow pan': x, y = t * 0.2 * S, t * 0.07 * S                       # about 3 picture pixels a picture at 2 a second
    elif kind == 'pan': x, y = t * 0.6 * S, t * 0.2 * S
    elif kind == 'fast pan': x, y = t * 1.6 * S, t * 0.5 * S
    else:                                                                            # hand shake: smoothed random walk
        v = np.cumsum(rng.normal(0, 0.35 * S, (frames, 2)), 0); v = cv2.GaussianBlur(v.astype(np.float32), (1, 9), 3)
        x, y = v[:, 0] - v[:, 0].min(), v[:, 1] - v[:, 1].min()
    return x + 40, y + 40

def clip(kind, frames, step, name):
    x, y = path(kind, frames)
    x[::step] = np.round(x[::step] / S) * S; y[::step] = np.round(y[::step] / S) * S  # pictures fall on whole picture pixels
    noise = np.random.default_rng(11)
    with open(name, 'wb') as f:
        for i in range(frames):
            M = np.float32([[1, 0, -x[i]], [0, 1, -y[i]]])
            win = cv2.warpAffine(scene, M, (WW, WH), flags=cv2.INTER_LINEAR).astype(np.float32)
            win = np.clip(win + noise.normal(0, 2.5, win.shape), 0, 255).astype(np.uint8)
            f.write(cv2.cvtColor(win, cv2.COLOR_RGB2YUV_I420).tobytes())
    return (x[::step] / S).astype(int), (y[::step] / S).astype(int)

def run(name, step, hold, motion, w=160, h=120):
    out = name + '.%d.%d.bin' % (hold, motion)
    subprocess.run([PAN, name, str(WW), str(WH), '120', str(step), str(w), str(h), '8', str(hold), '1', '0', '2', '0', out, str(motion)], check=True)
    d = np.fromfile(out, np.uint8); s = w * h + 24; n = len(d) // s
    return [d[i * s:i * s + w * h].reshape(h, w) for i in range(n)], [d[i * s + w * h:(i + 1) * s].reshape(8, 3) for i in range(n)]

def islands(lab):
    c = 0
    for k in np.unique(lab):
        n, _, st, _ = cv2.connectedComponentsWithStats((lab == k).astype(np.uint8), connectivity=4)
        c += int((st[1:, cv2.CC_STAT_AREA] < 5).sum())
    return 1000.0 * c / lab.size

def overlap(a, b, dx, dy):
    """The parts of a and b that show the same place of the scene: a's pixel (x, y) is b's (x + dx, y + dy)."""
    h, w = a.shape[:2]
    x0, x1, y0, y1 = max(0, -dx), min(w, w - dx), max(0, -dy), min(h, h - dy)
    if x1 <= x0 or y1 <= y0: return a[:0, :0], b[:0, :0]
    return a[y0:y1, x0:x1], b[y0 + dy:y1 + dy, x0 + dx:x1 + dx]

def rgb(lab, pal): return pal[lab].astype(int)

print('%-10s %-6s %-14s %7s %7s %7s' % ('path', 'pic/s', 'filter', 'moved', 'static', 'bits'))
for step in (15, 5):
    still = os.path.join(O, 's_still_%d.yuv' % step); sx, sy = clip('still', 120, step, still)
    for kind in ('still', 'slow pan', 'pan', 'fast pan', 'shake'):
        name = os.path.join(O, 's_%s_%d.yuv' % (kind.replace(' ', ''), step)); px, py = clip(kind, 120, step, name)
        for label, hold, motion in (('as now', 12, 0), ('motion', 12, 1), ('no hold', 0, 0)):
            L, P = run(name, step, hold, motion); Ls, Ps = run(still, step, hold, 0)
            mv, st = [], []
            for i in range(1, len(L)):
                a, b = overlap(rgb(L[i], P[i]), rgb(L[i - 1], P[i - 1]), px[i] - px[i - 1], py[i] - py[i - 1])
                mv.append((np.abs(a - b).sum(2) > 0).mean())
                a, b = overlap(rgb(L[i], P[i]), rgb(Ls[i], Ps[i]), px[i] - sx[0], py[i] - sy[0])
                if a.size: st.append((np.abs(a - b).sum(2) > 30).mean())  # visibly different colour (the palettes of two runs can differ
                                                                            # slightly); a fast pan leaves the still camera's view
            print('%-10s %-6d %-14s %6.1f%% %6.1f%% %7.2f' % (kind, 30 // step, label, 100 * np.mean(mv), 100 * np.mean(st) if st else float('nan'), np.mean([islands(l) for l in L[1:]])))
