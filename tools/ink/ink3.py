#!/usr/bin/env python3
"""The app's ink lines (InkRun.java: Ink and jni/ink.h, as on the phone) on the five clips, keys every 30 frames as in ink2.py. Prints bytes,
kind and time per key; writes out/app_<clip>.png: frame | today's room | room with the app's lines, enlarged smooth (not committed)."""
import os, sys, subprocess
import numpy as np, cv2
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ink, ink2  # noqa: E402

def main():
    work = sys.argv[1]
    for name, path, w, h, what in ink.CLIPS:
        if not os.path.exists(path): continue
        fr = list(ink.frames(path, w, h)); imgs = [im for _, im in fr]; masks = ink.person_masks(imgs)
        d = os.path.join(ink.O, 'run_' + name); os.makedirs(d, exist_ok=True)
        for i, (im, m) in enumerate(zip(imgs, masks)):
            rgba = cv2.cvtColor(cv2.resize(im, (320, 240), interpolation=cv2.INTER_AREA), cv2.COLOR_RGB2RGBA)
            rgba.tofile(os.path.join(d, 'rgba_%d.bin' % i)); m.astype(np.uint8).tofile(os.path.join(d, 'mask_%d.bin' % i))
        with open(os.path.join(d, 'cam.txt'), 'w') as f:
            for i in range(1, len(imgs)):
                M = ink2.camera(imgs[i - 1], imgs[i], masks[i - 1], masks[i])
                z = float(np.hypot(M[0, 0], M[1, 0])); t = float(np.arctan2(M[1, 0], M[0, 0]))
                c = np.array([(ink.PW - 1) / 2, (ink.PH - 1) / 2]); dd = M[:, :2] @ c + M[:, 2] - c
                f.write('%f %f %f %f\n' % (dd[0], dd[1], t, z))
        open(os.path.join(d, 'n.txt'), 'w').write('%d 320 240 %d %d' % (len(imgs), ink.PW, ink.PH))
        r = subprocess.run(['java', '-Djava.library.path=' + os.path.join(work, 'cls'), '-cp', os.path.join(work, 'cls'), 'pl.flatraster.InkRun', d], capture_output=True, text=True, check=True)
        rows = [l.split() for l in r.stdout.split('\n') if l.strip()]
        later = [int(x[0]) for x in rows[1:]]
        print('%-8s first %4s B (%s) | later median %4.0f B, max %4d, %d of %d as changes | time per key %s ms' % (name, rows[0][0], rows[0][1], np.median(later), max(later),
              sum(x[1] == 'change' for x in rows[1:]), len(later), '/'.join(x[2] for x in rows)))
        i = len(imgs) - 1; mp = np.fromfile(os.path.join(d, 'map_%d.bin' % i), np.uint8)
        small = cv2.resize(imgs[i], (ink.PW, ink.PH), interpolation=cv2.INTER_AREA)
        room = cv2.resize(ink.room(imgs[i], masks[i]), (ink.PW, ink.PH), interpolation=cv2.INTER_AREA)
        lined = room.astype(np.float32)
        if mp.size == ink.PW * ink.PH: lined[(mp.reshape(ink.PH, ink.PW) > 0) & (masks[i] == 0)] *= 115 / 256
        big = lambda x: cv2.resize(np.clip(x, 0, 255).astype(np.uint8), (ink.PW * 4, ink.PH * 4), interpolation=cv2.INTER_CUBIC)
        cv2.imwrite(os.path.join(ink.O, 'app_%s.png' % name), cv2.cvtColor(np.concatenate([big(small), big(room), big(lined)], axis=1), cv2.COLOR_RGB2BGR))

if __name__ == '__main__':
    main()
