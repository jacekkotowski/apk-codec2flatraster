"""Borders when the camera moves, with the truth known (0.34): a still real scene (the first frame of a public clip) seen through a window that
moves along a path, 30 camera frames a second with camera noise; the app's filter (tools/pan/pan) makes a picture every `step` frames (the frames
between are gathered, as on the phone). Nothing in the scene moves, so a perfect filter keeps every border fixed to the scene:
  moved   - share of pixels whose colour differs from the previous picture's colour at the same place of the scene (the overlap only)
  static  - share of pixels whose colour differs visibly (by more than 30 in R + G + B) from the filter's picture of the same scene with the
            camera held still (same noise), at the same place of the scene: how far the moving picture is from what a still camera shows
  bits    - small islands (pieces of one colour under 5 pixels) per 1000 pixels
Paths: a still camera (the hold's own job: calm noise), slow pan, pan, fast pan, hand shake; 0.35: turn (the phone turned to and fro,
up to about 8 degrees, and a small drift) and hand (turned, nearer and further by up to 10%, and moved, as a phone held at arm's length).
Usage: synth.py out_folder [paths, comma-separated]"""
import sys, os, subprocess, numpy as np, cv2
O = sys.argv[1]; PAN = os.path.join(O, 'pan')
SRC = os.path.join(O, 'tacoma_part.yuv')
raw = np.fromfile(SRC, np.uint8, count=640 * 480 * 3 // 2).reshape(720, 640)
scene = cv2.cvtColor(raw, cv2.COLOR_YUV2RGB_I420)
scene = cv2.resize(scene, (1280, 960), interpolation=cv2.INTER_CUBIC)            # room to move: the window is 480 x 360 of it
WW, WH, S = 480, 360, 3                                                              # window, and source pixels per picture pixel at 160 x 120
rng = np.random.default_rng(5)

def path(kind, frames):
    """Per camera frame: the window's top-left place in the scene (x, y), its turn (degrees) and zoom (the window covers zoom times more
    scene), turned and zoomed about the window's middle."""
    t = np.arange(frames); ang = np.zeros(frames); zoom = np.ones(frames)
    if kind in ('turn', 'hand'):
        r = np.random.default_rng(7 if kind == 'turn' else 8)
        walk = lambda sd: cv2.GaussianBlur(np.cumsum(r.normal(0, sd, frames)).astype(np.float32).reshape(-1, 1), (1, 15), 5).ravel()
        ang = 8 * np.sin(2 * np.pi * t / 70) + walk(0.25)
        x, y = 400 + walk(0.6 * S), 300 + walk(0.4 * S)
        if kind == 'hand':
            zoom = 1 + 0.1 * np.sin(2 * np.pi * t / 90 + 1)
            x, y = 400 + 60 * np.sin(2 * np.pi * t / 80) + walk(1.0 * S), 300 + 40 * np.sin(2 * np.pi * t / 60) + walk(0.6 * S)
        return x, y, ang, zoom
    if kind == 'still': x = y = np.zeros(frames)
    elif kind == 'slow pan': x, y = t * 0.2 * S, t * 0.07 * S                       # about 3 picture pixels a picture at 2 a second
    elif kind == 'pan': x, y = t * 0.6 * S, t * 0.2 * S
    elif kind == 'fast pan': x, y = t * 1.6 * S, t * 0.5 * S
    else:                                                                            # hand shake: smoothed random walk
        v = np.cumsum(rng.normal(0, 0.35 * S, (frames, 2)), 0); v = cv2.GaussianBlur(v.astype(np.float32), (1, 9), 3)
        x, y = v[:, 0] - v[:, 0].min(), v[:, 1] - v[:, 1].min()
    return x + 40, y + 40, ang, zoom

def window(x, y, ang, zoom):
    """The 2 x 3 matrix from window pixels to scene pixels."""
    a = np.deg2rad(ang); R = zoom * np.array([[np.cos(a), -np.sin(a)], [np.sin(a), np.cos(a)]]); c = np.array([(WW - 1) / 2, (WH - 1) / 2])
    return np.hstack([R, (np.array([x, y]) + c - R @ c).reshape(2, 1)])

def clip(kind, frames, step, name):
    """Writes the clip; returns for each picture the 3 x 3 matrix from picture pixels (160 x 120) to scene pixels."""
    x, y, ang, zoom = path(kind, frames)
    if kind not in ('turn', 'hand'):
        x[::step] = np.round(x[::step] / S) * S; y[::step] = np.round(y[::step] / S) * S  # pictures fall on whole picture pixels
    noise = np.random.default_rng(11)
    with open(name, 'wb') as f:
        for i in range(frames):
            M = window(x[i], y[i], ang[i], zoom[i])
            win = cv2.warpAffine(scene, M, (WW, WH), flags=cv2.INTER_LINEAR | cv2.WARP_INVERSE_MAP).astype(np.float32)
            win = np.clip(win + noise.normal(0, 2.5, win.shape), 0, 255).astype(np.uint8)
            f.write(cv2.cvtColor(win, cv2.COLOR_RGB2YUV_I420).tobytes())
    P = np.array([[S, 0, (S - 1) / 2], [0, S, (S - 1) / 2], [0, 0, 1]])     # picture pixel to window pixel (the middle of its 3 x 3)
    return [np.vstack([window(x[i], y[i], ang[i], zoom[i]), [0, 0, 1]]) @ P for i in range(0, frames, step)]

def stillclip(name, x, y, ang, zoom, frames=120):
    """A still camera at one place (turned and zoomed as given), with the same noise as the moving clips."""
    noise = np.random.default_rng(11); M = window(x, y, ang, zoom)
    base = cv2.warpAffine(scene, M, (WW, WH), flags=cv2.INTER_LINEAR | cv2.WARP_INVERSE_MAP).astype(np.float32)
    with open(name, 'wb') as f:
        for i in range(frames):
            win = np.clip(base + noise.normal(0, 2.5, base.shape), 0, 255).astype(np.uint8)
            f.write(cv2.cvtColor(win, cv2.COLOR_RGB2YUV_I420).tobytes())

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

def overlap(a, b, Ma, Mb):
    """The pixels of a and b that show the same place of the scene (Ma, Mb: picture to scene), b's nearest pixel to each of a's."""
    h, w = a.shape[:2]; yy, xx = np.mgrid[0:h, 0:w]
    q = np.linalg.inv(Mb) @ Ma @ np.vstack([xx.ravel(), yy.ravel(), np.ones(h * w)])
    bx, by = np.round(q[0]).astype(int), np.round(q[1]).astype(int)
    ok = (bx >= 0) & (bx < w) & (by >= 0) & (by < h)
    return a.reshape(h * w, -1)[ok], b[by[ok], bx[ok]].reshape(int(ok.sum()), -1 if ok.any() else 3)

def rgb(lab, pal): return pal[lab].astype(int)

print('%-10s %-6s %-14s %7s %7s %7s' % ('path', 'pic/s', 'filter', 'moved', 'static', 'bits'))
KINDS = sys.argv[2].split(',') if len(sys.argv) > 2 else ['still', 'slow pan', 'pan', 'fast pan', 'shake', 'turn', 'hand']
for step in (15, 5):
    still = os.path.join(O, 's_still_%d.yuv' % step); Ms = clip('still', 120, step, still)
    for kind in KINDS:
        name = os.path.join(O, 's_%s_%d.yuv' % (kind.replace(' ', ''), step)); Mp = clip(kind, 120, step, name)
        if kind in ('turn', 'hand'):                                         # the still camera at the turning path's first place
            sname = os.path.join(O, 's_still%s_%d.yuv' % (kind, step)); x, y, ang, zoom = path(kind, 1)
            stillclip(sname, x[0], y[0], ang[0], zoom[0]); Ms = [np.vstack([window(x[0], y[0], ang[0], zoom[0]), [0, 0, 1]]) @ np.array([[S, 0, (S - 1) / 2], [0, S, (S - 1) / 2], [0, 0, 1]])]
        else: sname = still
        for label, hold, motion in (('as now', 12, 0), ('motion', 12, 1), ('no hold', 0, 0)):
            L, P = run(name, step, hold, motion); Ls, Ps = run(sname, step, hold, 0)
            mv, st = [], []
            for i in range(1, len(L)):
                a, b = overlap(rgb(L[i], P[i]), rgb(L[i - 1], P[i - 1]), Mp[i], Mp[i - 1])
                mv.append((np.abs(a - b).sum(1) > 0).mean())
                a, b = overlap(rgb(L[i], P[i]), rgb(Ls[i], Ps[i]), Mp[i], Ms[0])
                if len(a): st.append((np.abs(a - b).sum(1) > 30).mean())  # visibly different colour (the palettes of two runs can differ
                                                                            # slightly); a fast pan leaves the still camera's view
            print('%-10s %-6d %-14s %6.1f%% %6.1f%% %7.2f' % (kind, 30 // step, label, 100 * np.mean(mv), 100 * np.mean(st) if st else float('nan'), np.mean([islands(l) for l in L[1:]])))
