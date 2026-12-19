#!/usr/bin/env python3
"""Ink lines in dim rooms (0.43.1): the 90th percentile of the edge strength in the room (bilateral filter, Sobel |gx|+|gy|, 160 x 120) on the
five clips as they are and darkened to 30% with sensor noise (sigma 2 grey levels), and the line pixels found with the fixed Canny 80/160
against thresholds that follow the room's contrast: high = clamp(K * P90, 40, 160), low = high / 2. Prints one line a clip and K."""
import os, sys
import numpy as np, cv2
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ink  # noqa: E402

def strength(g, room):
    gx = cv2.Sobel(g, cv2.CV_32F, 1, 0, ksize=3); gy = cv2.Sobel(g, cv2.CV_32F, 0, 1, ksize=3)
    return np.percentile((np.abs(gx) + np.abs(gy))[room], 90)

def lines(g, m, lo, hi):
    e = (cv2.Canny(g, lo, hi) > 0).astype(np.uint8)
    e[cv2.dilate(m, np.ones((5, 5), np.uint8)) > 0] = 0
    e = ink.thin(e); n, lab, st, _ = cv2.connectedComponentsWithStats(e, connectivity=8)
    return int(st[1:, cv2.CC_STAT_AREA][st[1:, cv2.CC_STAT_AREA] >= 8].sum())

rng = np.random.default_rng(1)
rows = []
for name, path, w, h, what in ink.CLIPS:
    fr = [im for _, im in ink.frames(path, w, h)]; ms = ink.person_masks(fr)
    for dim in (False, True):
        p90, nf, nk = [], [], {}
        for im, m in zip(fr, ms):
            g = cv2.cvtColor(cv2.resize(im, (160, 120), interpolation=cv2.INTER_AREA), cv2.COLOR_RGB2GRAY).astype(np.float32)
            if dim: g = g * 0.3 + rng.normal(0, 2, g.shape)
            g = cv2.bilateralFilter(np.clip(g, 0, 255).astype(np.uint8), 5, 40, 5)
            room = cv2.dilate(m, np.ones((5, 5), np.uint8)) == 0
            s = strength(g, room); p90.append(s); nf.append(lines(g, m, 80, 160))
            for K in (1.0, 1.5, 2.0, 3.0):
                hi = int(np.clip(K * s, 40, 160)); nk.setdefault(K, []).append(lines(g, m, hi // 2, hi))
        rows.append('%-8s %-6s P90 %5.0f  fixed %5.0f  ' % (name, 'dim' if dim else 'as is', np.median(p90), np.mean(nf)) + '  '.join('K%.1f %5.0f' % (K, np.mean(v)) for K, v in nk.items()))
print('\n'.join(rows))
