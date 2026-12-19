"""Patches and small patches (under 12 pixels) per picture in a tools/pan/pan output (0.42, the hold remembering the cleaned picture).
Usage: patches.py out.bin width height"""
import sys, numpy as np
import cv2
f, w, h = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
d = np.fromfile(f, np.uint8); s = w * h + 24; n = len(d) // s
res = []
for i in range(n):
    L = d[i * s:i * s + w * h].reshape(h, w); tot = small = 0
    for c in np.unique(L):
        k, lab = cv2.connectedComponents((L == c).astype(np.uint8), connectivity=4); k -= 1; sz = np.bincount(lab[L == c].ravel())[1:] if k else np.array([]); tot += k; small += int((sz < 12).sum())
    res.append((tot, small))
r = np.array(res); t = n // 3
print(f"{n} pictures: patches first third {r[:t,0].mean():.0f}, last third {r[-t:,0].mean():.0f}; small (<12 px) first third {r[:t,1].mean():.1f}, last third {r[-t:,1].mean():.1f}")
