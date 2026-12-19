#!/usr/bin/env python3
"""Ink lines sent once and kept (PLAN.md "Ink lines, kept"): the sender and the player both keep the last line map, move it with the
camera between key pictures (shift, turn, zoom: what the points already carry), and each later key sends only the change, coded by the
app's coder as a delta map (Exact.encodeMapDelta). The sender keeps an old line pixel while the new frame still has an edge within 2
pixels, and adds new edge fragments (at least LEN pixels) that lie more than 2 pixels from every kept line.

Fixed variant (the best look for its bytes in ink.py): line map 160 x 120, Canny 80/160, fragments of at least 8 pixels.
For every key after the first, against fresh lines drawn from that frame alone: bytes, outline F, GMSD, colour (as ink.py).
Writes out/results2.txt and out/kept_<clip>.png (fresh | kept for the last key; not committed: people in the clips)."""
import os, sys
import numpy as np, cv2
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ink  # noqa: E402

EW, LO, HI, LEN = 160, 80, 160, 8
EH = EW * 3 // 4


def camera(a, b, ma, mb):
    """Similarity transform (2 x 3, map pixels) taking frame a's room to frame b's: corners tracked with optical flow outside both people."""
    ga = cv2.cvtColor(cv2.resize(a, (ink.DW, ink.DH), interpolation=cv2.INTER_AREA), cv2.COLOR_RGB2GRAY)
    gb = cv2.cvtColor(cv2.resize(b, (ink.DW, ink.DH), interpolation=cv2.INTER_AREA), cv2.COLOR_RGB2GRAY)
    room = (cv2.resize(cv2.dilate(ma | mb, np.ones((7, 7), np.uint8)), (ink.DW, ink.DH), interpolation=cv2.INTER_NEAREST) == 0).astype(np.uint8)
    p = cv2.goodFeaturesToTrack(ga, 300, 0.01, 6, mask=room)
    if p is None or len(p) < 8: return np.float32([[1, 0, 0], [0, 1, 0]])
    q, st, _ = cv2.calcOpticalFlowPyrLK(ga, gb, p, None, winSize=(21, 21), maxLevel=3)
    ok = st.ravel() == 1
    if ok.sum() < 8: return np.float32([[1, 0, 0], [0, 1, 0]])
    M, _ = cv2.estimateAffinePartial2D(p[ok], q[ok], method=cv2.RANSAC, ransacReprojThreshold=2.0)
    if M is None: return np.float32([[1, 0, 0], [0, 1, 0]])
    M = M.astype(np.float32); M[:, 2] *= EW / ink.DW                       # to line-map pixels
    return M


def kept(prev_w, fresh):
    """The new line map: old lines the frame still supports, plus new fragments away from them."""
    k5 = np.ones((5, 5), np.uint8)
    keep = prev_w & cv2.dilate(fresh, k5)
    new = fresh & (cv2.dilate(prev_w, k5) == 0)
    n, lab, st, _ = cv2.connectedComponentsWithStats(new.astype(np.uint8), connectivity=8)
    ok = np.zeros(n, bool); ok[1:] = st[1:, cv2.CC_STAT_AREA] >= LEN
    return (keep | ok[lab]).astype(np.uint8)


def main():
    work = sys.argv[1]; os.makedirs(ink.O, exist_ok=True)
    out = []
    for name, path, w, h, what in ink.CLIPS:
        if not os.path.exists(path): out.append('%s: clip missing' % name); continue
        fr = list(ink.frames(path, w, h)); imgs = [im for _, im in fr]
        masks = ink.person_masks(imgs)
        fresh = [ink.ink_map(im, m, EW, LO, HI, LEN) for im, m in zip(imgs, masks)]
        recs, sent = [], [fresh[0]]                                         # sent: the map both sides hold after each key
        recs.append((0, None, fresh[0]))
        for i in range(1, len(imgs)):
            M = camera(imgs[i - 1], imgs[i], masks[i - 1], masks[i])
            pw = cv2.warpAffine(sent[-1], M, (EW, EH), flags=cv2.INTER_NEAREST, borderValue=0)
            s = kept(pw, fresh[i])
            recs.append((1, pw, s)); sent.append(s)
        recs += [(0, None, f) for f in fresh]                               # fresh lines, each as a key of its own, for comparison
        by = sizes(recs, work)
        n = len(imgs); kb, fb = by[:n], by[n:]
        F = {'kept': [], 'fresh': []}; G = {'kept': [], 'fresh': []}; C = {'kept': [], 'fresh': []}
        for i in range(1, n):
            ref = cv2.resize(imgs[i], (ink.DW, ink.DH), interpolation=cv2.INTER_AREA)
            bg = cv2.resize(cv2.dilate(masks[i], np.ones((5, 5), np.uint8)), (ink.DW, ink.DH), interpolation=cv2.INTER_NEAREST) == 0
            wash = ink.room(imgs[i], masks[i]); ol = ink.outlines(ref)
            for key, mp in (('kept', sent[i]), ('fresh', fresh[i])):
                got = ink.draw_ink(wash, mp)
                F[key].append(ink.outline_f(ol, ink.outlines(got), bg)); G[key].append(ink.gmsd(ref, got, bg)); C[key].append(ink.colour(ref, got, bg))
        out.append('%-8s %d keys | first key %4d B | later keys: kept median %4.0f B (max %4d), fresh median %4.0f B | F kept %.3f fresh %.3f | '
                   'GMSD kept %.3f fresh %.3f | colour kept %.2f fresh %.2f' % (name, n, kb[0], np.median(kb[1:]), max(kb[1:]), np.median(fb[1:]),
                   np.mean(F['kept']), np.mean(F['fresh']), np.mean(G['kept']), np.mean(G['fresh']), np.mean(C['kept']), np.mean(C['fresh'])))
        i = n - 1; wash = ink.room(imgs[i], masks[i])
        sheet = np.concatenate([ink.draw_ink(wash, fresh[i]), ink.draw_ink(wash, sent[i])], axis=1)
        cv2.imwrite(os.path.join(ink.O, 'kept_%s.png' % name), cv2.cvtColor(cv2.resize(sheet, (sheet.shape[1] * 2, sheet.shape[0] * 2), interpolation=cv2.INTER_NEAREST), cv2.COLOR_RGB2BGR))
    txt = '\n'.join(out); print(txt); open(os.path.join(ink.O, 'results2.txt'), 'w').write(txt + '\n')


def sizes(recs, work):
    import subprocess
    f = os.path.join(ink.O, 'maps2.bin')
    with open(f, 'wb') as fh:
        for mode, prev, m in recs:
            fh.write(np.array([m.shape[1], m.shape[0]], '<u2').tobytes()); fh.write(bytes([mode]))
            if mode == 1: fh.write(prev.astype(np.uint8).tobytes())
            fh.write(m.astype(np.uint8).tobytes())
    r = subprocess.run(['java', '-Djava.library.path=' + os.path.join(work, 'cls'), '-cp', os.path.join(work, 'cls'), 'pl.flatraster.InkBytes', f],
                       capture_output=True, text=True, check=True)
    return [int(v) for v in r.stdout.split()]


if __name__ == '__main__':
    main()
