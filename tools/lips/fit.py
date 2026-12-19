#!/usr/bin/env python3
"""Picture delay from lip closures (PLAN.md, lips): each 20 ms of the voice is called closed lips (quiet: a p or b closure; a hum strong below 400 Hz and weak
from 0.5 to 2 kHz: m) or open (a vowel, a t burst). A picture with the lips shut (inner gap under 1/30 of the eye distance) should fall on closed sound, one
open wide (over 1/8) on open sound. For each trial delay, the share of pictures that agree, allowing 30 ms either way for the lips' own movement.
python3 fit.py voice.raw mouth.csv"""
import sys, csv
import numpy as np
x = np.fromfile(sys.argv[1], dtype='<i2').astype(float); rows = [r for r in csv.DictReader(open(sys.argv[2])) if r['gap_in']]
N = 320; f = np.fft.rfftfreq(N, 1 / 16000); st = []
for i in range(0, len(x) - N, 160):                      # 10 ms steps
    S = np.abs(np.fft.rfft(x[i:i + N] * np.hanning(N))) ** 2
    tot = 10 * np.log10(S.sum() + 1); lo = 10 * np.log10(S[(f > 80) & (f < 400)].sum() + 1); mid = 10 * np.log10(S[(f > 500) & (f < 2000)].sum() + 1)
    st.append(0 if tot < 98 or mid - lo < -10 else 1)      # 0 closed, 1 open
st = np.array(st); on = np.nonzero(st)[0]; a, b = on[0] * 10 - 300, on[-1] * 10 + 300
pics = [(int(r['t']), float(r['gap_in']) / float(r['eyes'])) for r in rows]
pics = [(t, 0 if g < 1 / 30 else 1) for t, g in pics if a < t < b and (g < 1 / 30 or g > 1 / 8)]
res = []
for d in range(-300, 301, 10):
    ok = 0
    for t, s in pics:
        k = (t - d) // 10
        ok += any(0 <= j < len(st) and st[j] == s for j in range(k - 3, k + 4))
    res.append((ok / len(pics), d))
best = max(r[0] for r in res); ds = [d for s, d in res if s == best]
print(f"{len(pics)} pictures used; best agreement {best:.0%} for a picture delay of {min(ds)} to {max(ds)} ms" + "".join(f"\n  {d:5d} ms {s:4.0%} " + '#' * int(s * 30) for s, d in res if d % 50 == 0))
