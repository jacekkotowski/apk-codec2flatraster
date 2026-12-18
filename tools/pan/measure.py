"""Borders when the camera moves (0.34): the app's filter (tools/pan/pan, built from jni/flat.c) on public clips, as now (hold, no motion
compensation), with motion compensation, and with no hold at all (every picture decided afresh: nothing stale, but it flickers).
Measures per picture, averaged:
  stale  - share of pixels whose colour differs from the no-hold picture of the same moment (old colours kept where the scene has changed);
           the palette does not depend on the hold, so the two can be compared pixel by pixel
  flick  - share of pixels whose colour changed since the previous picture, where the scene did not change (the camera's noise breaking
           through): measured on the clip with a still camera only (kirland)
  bits   - small islands: connected pieces of one colour smaller than 5 pixels, per 1000 pixels (frayed borders break into such pieces)
Usage: measure.py out_folder (run.sh fetches the clips and builds pan)."""
import sys, os, subprocess, numpy as np, cv2
O = sys.argv[1]; PAN = os.path.join(O, 'pan')
CLIPS = [('pixel_part.yuv', 320, 240, 'phone in the hand, big moves'), ('tacoma_part.yuv', 640, 480, 'small camera movement'), ('kirland_part.yuv', 640, 480, 'still camera')]

def run(clip, W, H, step, w, h, hold, motion):
    out = os.path.join(O, 'r_%s_%d_%d_%d_%d.bin' % (clip[:5], step, w, hold, motion))
    subprocess.run([PAN, os.path.join(O, clip), str(W), str(H), '120', str(step), str(w), str(h), '8', str(hold), '1', '0', '2', '0', out, str(motion)], check=True)
    d = np.fromfile(out, np.uint8); s = w * h + 24; n = len(d) // s
    return [d[i * s:i * s + w * h].reshape(h, w) for i in range(n)], [d[i * s + w * h:(i + 1) * s].reshape(8, 3) for i in range(n)]

def islands(lab):
    c = 0
    for k in np.unique(lab):
        n, _, st, _ = cv2.connectedComponentsWithStats((lab == k).astype(np.uint8), connectivity=4)
        c += int((st[1:, cv2.CC_STAT_AREA] < 5).sum())
    return 1000.0 * c / lab.size

rows = []
for clip, W, H, what in CLIPS:
    for step in (15, 5):
        for w, h in ((160, 120), (320, 240)):
            fresh, _ = run(clip, W, H, step, w, h, 0, 0)
            for name, hold, motion in (('as now', 12, 0), ('motion', 12, 1), ('no hold', 0, 0)):
                L, _ = run(clip, W, H, step, w, h, hold, motion)
                stale = np.mean([(a != b).mean() for a, b in zip(L[1:], fresh[1:])])
                flick = np.mean([(a != b).mean() for a, b in zip(L[1:], L[:-1])])
                bits = np.mean([islands(a) for a in L[1:]])
                rows.append((what, 30 // step, w, name, stale, flick, bits))
print('%-28s %-6s %-5s %-8s %7s %7s %7s' % ('clip', 'pic/s', 'width', 'filter', 'stale', 'flick', 'bits'))
for r in rows: print('%-28s %-6d %-5d %-8s %6.1f%% %6.1f%% %7.2f' % (r[0], r[1], r[2], r[3], 100 * r[4], 100 * r[5], r[6]))
