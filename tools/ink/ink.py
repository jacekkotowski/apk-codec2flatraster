#!/usr/bin/env python3
"""Ink lines on the Puppet background: do they show more of the room for their bytes? (PLAN-puppet-next.md 2a; rule in PLAN.md "Ink lines".)

Today's key picture keeps the person as seen and the room as a coarse colour map (block 8 at 160 x 120, PuppetDraw.keyBlock), drawn smooth.
The ink variant draws the same room and adds thin dark lines for the room's strong edges, sent as a two-colour map by the app's coder
(InkBytes.java, Exact.encodeMap), so its extra cost is only the line map.

For key frames of the five real clips (every 30th frame), at 320 x 240 and only outside the person (pose model mask, widened):
  outline F   outlines seen in the received picture against the strong outlines of the frame (both by the same Canny at a coarse scale,
              2 pixel tolerance); higher is better
  GMSD        gradient magnitude similarity deviation (Xue et al. 2014) against the frame; lower is better
  colour      mean CIELAB difference after a blur (sigma 2); lower is better
Writes out/results.txt and out/sheet_<clip>.png (not committed: people in the clips).
Usage: ink.py <work folder with InkBytes classes in cls/>"""
import os, sys, subprocess, itertools
import numpy as np, cv2

HERE = os.path.dirname(os.path.abspath(__file__))
R = os.path.normpath(os.path.join(HERE, '..', '..'))
O = os.path.join(HERE, 'out')
CLIPS = [('niklas', os.path.join(R, 'tools/mesh/out/niklas_part.yuv'), 640, 480, 'talking head, office'),
         ('thal', os.path.join(R, 'tools/mesh/out/t2/thal_part.yuv'), 640, 480, 'desk meeting, small faces'),
         ('kirland', os.path.join(R, 'tools/pan/out/kirland_part.yuv'), 640, 480, 'still camera'),
         ('tacoma', os.path.join(R, 'tools/pan/out/tacoma_part.yuv'), 640, 480, 'small camera movement'),
         ('pixel', os.path.join(R, 'tools/pan/out/pixel_part.yuv'), 320, 240, 'phone in the hand')]
PW, PH, BLOCK, K = 160, 120, 8, 8            # the app's picture, key block and default colours
DW, DH = 320, 240                            # where it is judged
MODEL = os.path.join(R, 'tools/layer/out/models/pose_landmarker_lite.task')
VARIANTS = [(ew, lo, hi, ln) for ew in (160, 120) for (lo, hi) in ((30, 80), (50, 120), (80, 160)) for ln in (8, 16)]


def frames(path, w, h, step=30):
    n = os.path.getsize(path) // (w * h * 3 // 2)
    raw = np.memmap(path, np.uint8, 'r')
    for i in range(0, n, step):
        yield i, cv2.cvtColor(np.array(raw[i * w * h * 3 // 2:(i + 1) * w * h * 3 // 2]).reshape(h * 3 // 2, w), cv2.COLOR_YUV2RGB_I420)


def person_masks(imgs):
    import mediapipe as mp
    from mediapipe.tasks.python import vision, BaseOptions
    pl = vision.PoseLandmarker.create_from_options(vision.PoseLandmarkerOptions(base_options=BaseOptions(model_asset_path=MODEL),
                                                   running_mode=vision.RunningMode.IMAGE, output_segmentation_masks=True, num_poses=4))
    out = []
    for rgb in imgs:
        r = pl.detect(mp.Image(image_format=mp.ImageFormat.SRGB, data=np.ascontiguousarray(rgb)))
        m = np.zeros(rgb.shape[:2], np.float32)
        for s in (r.segmentation_masks or []): m = np.maximum(m, np.squeeze(s.numpy_view()))
        out.append((cv2.resize(m, (PW, PH), interpolation=cv2.INTER_AREA) > 0.5).astype(np.uint8))
    return out


def room(rgb, mask):
    """Today's room: posterize to K colours at 160 x 120, each 8 x 8 square takes the colour of its first background pixel (as
    PuppetDraw.fillBackground), squares with no background take a neighbour's; drawn smooth at 320 x 240."""
    small = cv2.resize(rgb, (PW, PH), interpolation=cv2.INTER_AREA)
    px = small.reshape(-1, 3).astype(np.float32)
    _, lab, cen = cv2.kmeans(px, K, None, (cv2.TERM_CRITERIA_EPS + cv2.TERM_CRITERIA_MAX_ITER, 20, 0.5), 3, cv2.KMEANS_PP_CENTERS)
    post = cen[lab.ravel()].reshape(PH, PW, 3)
    bw, bh = PW // BLOCK, PH // BLOCK
    col = np.zeros((bh, bw, 3), np.float32); has = np.zeros((bh, bw), bool)
    for by in range(bh):
        for bx in range(bw):
            m = mask[by * BLOCK:(by + 1) * BLOCK, bx * BLOCK:(bx + 1) * BLOCK] == 0
            if m.any():
                yy, xx = np.argwhere(m)[0]; col[by, bx] = post[by * BLOCK + yy, bx * BLOCK + xx]; has[by, bx] = True
    while not has.all() and has.any():
        nh = has.copy()
        for by in range(bh):
            for bx in range(bw):
                if has[by, bx]: continue
                for qx, qy in ((bx - 1, by), (bx + 1, by), (bx, by - 1), (bx, by + 1)):
                    if 0 <= qx < bw and 0 <= qy < bh and has[qy, qx]: col[by, bx] = col[qy, qx]; nh[by, bx] = True; break
        has = nh
    return np.clip(cv2.resize(col, (DW, DH), interpolation=cv2.INTER_LINEAR), 0, 255).astype(np.uint8)


def thin(e):
    return cv2.ximgproc.thinning(e * 255) // 255 if hasattr(cv2, 'ximgproc') else _zs(e)


def _zs(e):
    sys.path.insert(0, os.path.join(R, 'tools', 'edge'))
    import keypic
    return keypic._thin(e)


def ink_map(rgb, mask, ew, lo, hi, ln):
    """The sender's line map: grey at ew x (ew*3/4), bilateral filter, Canny, thinned, fragments shorter than ln pixels dropped, nothing on
    the person (mask widened by 2 pixels)."""
    eh = ew * 3 // 4
    g = cv2.cvtColor(cv2.resize(rgb, (ew, eh), interpolation=cv2.INTER_AREA), cv2.COLOR_RGB2GRAY)
    g = cv2.bilateralFilter(g, 5, 40, 5)
    e = (cv2.Canny(g, lo, hi) > 0).astype(np.uint8)
    pm = cv2.dilate(cv2.resize(mask, (ew, eh), interpolation=cv2.INTER_NEAREST), np.ones((5, 5), np.uint8))
    e[pm > 0] = 0
    e = thin(e)
    n, lab, st, _ = cv2.connectedComponentsWithStats(e, connectivity=8)
    keep = np.zeros(n, bool); keep[1:] = st[1:, cv2.CC_STAT_AREA] >= ln
    return keep[lab].astype(np.uint8)


def draw_ink(wash, e):
    """Thin dark semi-transparent lines over the wash, as the player's puppet lines: the line pixels darkened to 45%."""
    up = cv2.resize(e, (DW, DH), interpolation=cv2.INTER_NEAREST) > 0
    out = wash.astype(np.float32); out[up] *= 0.45
    return out.astype(np.uint8)


def outlines(rgb):
    g = cv2.GaussianBlur(cv2.cvtColor(rgb, cv2.COLOR_RGB2GRAY), (0, 0), 1.5)
    e = (cv2.Canny(g, 40, 100) > 0).astype(np.uint8)
    n, lab, st, _ = cv2.connectedComponentsWithStats(e, connectivity=8)
    keep = np.zeros(n, bool); keep[1:] = st[1:, cv2.CC_STAT_AREA] >= 20
    return keep[lab]


def outline_f(ref, got, bg):
    a = ref & bg; b = got & bg
    if a.sum() == 0 or b.sum() == 0: return 0.0
    da = cv2.distanceTransform((~a).astype(np.uint8), cv2.DIST_L2, 3); db = cv2.distanceTransform((~b).astype(np.uint8), cv2.DIST_L2, 3)
    rec = np.mean(db[a] <= 2); pre = np.mean(da[b] <= 2)
    return 0.0 if rec + pre == 0 else 2 * rec * pre / (rec + pre)


def gmsd(ref, got, bg):
    def gm(x):
        x = cv2.cvtColor(x, cv2.COLOR_RGB2GRAY).astype(np.float32)
        return np.hypot(cv2.Sobel(x, cv2.CV_32F, 1, 0, ksize=3) / 4, cv2.Sobel(x, cv2.CV_32F, 0, 1, ksize=3) / 4)
    a, b = gm(ref), gm(got); c = 170.0
    s = (2 * a * b + c) / (a * a + b * b + c)
    return float(np.std(s[bg]))


def colour(ref, got, bg):
    la = cv2.cvtColor(cv2.GaussianBlur(ref, (0, 0), 2).astype(np.float32) / 255, cv2.COLOR_RGB2Lab)
    lb = cv2.cvtColor(cv2.GaussianBlur(got, (0, 0), 2).astype(np.float32) / 255, cv2.COLOR_RGB2Lab)
    return float(np.mean(np.linalg.norm(la - lb, axis=2)[bg]))


def sizes(maps, work):
    f = os.path.join(O, 'maps.bin')
    with open(f, 'wb') as fh:
        for m in maps:
            fh.write(np.array([m.shape[1], m.shape[0]], '<u2').tobytes()); fh.write(b'\0'); fh.write(m.astype(np.uint8).tobytes())
    r = subprocess.run(['java', '-Djava.library.path=' + os.path.join(work, 'cls'), '-cp', os.path.join(work, 'cls'), 'pl.flatraster.InkBytes', f],
                       capture_output=True, text=True, check=True)
    return [int(v) for v in r.stdout.split()]


def main():
    work = sys.argv[1]; os.makedirs(O, exist_ok=True)
    rows, lines = {}, []
    for name, path, w, h, what in CLIPS:
        if not os.path.exists(path): lines.append('%s: clip missing, skipped' % name); continue
        fr = list(frames(path, w, h)); idx = [i for i, _ in fr]; imgs = [im for _, im in fr]
        masks = person_masks(imgs)
        data = []
        for rgb, m in zip(imgs, masks):
            ref = cv2.resize(rgb, (DW, DH), interpolation=cv2.INTER_AREA)
            bg = cv2.resize(cv2.dilate(m, np.ones((5, 5), np.uint8)), (DW, DH), interpolation=cv2.INTER_NEAREST) == 0
            data.append((rgb, m, ref, bg, room(rgb, m), outlines(ref)))
        maps = [ink_map(d[0], d[1], *v) for v in VARIANTS for d in data]
        by = sizes(maps, work)
        base = [(outline_f(d[5], outlines(d[4]), d[3]), gmsd(d[2], d[4], d[3]), colour(d[2], d[4], d[3])) for d in data]
        res = {'base': (np.mean([b[0] for b in base]), np.mean([b[1] for b in base]), np.mean([b[2] for b in base]), 0.0)}
        for vi, v in enumerate(VARIANTS):
            f_, g_, c_, b_ = [], [], [], []
            for di, d in enumerate(data):
                e = maps[vi * len(data) + di]; got = draw_ink(d[4], e)
                f_.append(outline_f(d[5], outlines(got), d[3])); g_.append(gmsd(d[2], got, d[3])); c_.append(colour(d[2], got, d[3]))
                b_.append(by[vi * len(data) + di])
            res[v] = (np.mean(f_), np.mean(g_), np.mean(c_), float(np.median(b_)))
        rows[name] = res
        bgshare = np.mean([d[3].mean() for d in data])
        lines.append('%s (%s): %d key frames, room %.0f%% of the picture' % (name, what, len(data), 100 * bgshare))
        # a sheet for looking: frame, today, best-guess variant (120, 50/120, 16) for the middle key frame
        d = data[len(data) // 2]; e = ink_map(d[0], d[1], 120, 50, 120, 16)
        sheet = np.concatenate([d[2], d[4], draw_ink(d[4], e)], axis=1)
        cv2.imwrite(os.path.join(O, 'sheet_%s.png' % name), cv2.cvtColor(cv2.resize(sheet, (sheet.shape[1] * 2, sheet.shape[0] * 2), interpolation=cv2.INTER_NEAREST), cv2.COLOR_RGB2BGR))
    lines.append('')
    lines.append('%-26s' % 'variant' + ''.join('%-30s' % n for n in rows))
    lines.append('%-26s' % '(edge w, canny, min len)' + ''.join('%-30s' % 'F     GMSD   colour  bytes' for _ in rows))
    for v in ['base'] + VARIANTS:
        lab = 'today (no lines)' if v == 'base' else '%d, %d/%d, %d' % v
        lines.append('%-26s' % lab + ''.join('%.3f %.3f %6.2f %6.0f       ' % rows[n][v] for n in rows))
    txt = '\n'.join(lines); print(txt); open(os.path.join(O, 'results.txt'), 'w').write(txt + '\n')


if __name__ == '__main__':
    main()
