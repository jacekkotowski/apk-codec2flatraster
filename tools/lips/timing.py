#!/usr/bin/env python3
"""Delay between the voice and the lips in a Puppet recording (PLAN.md, lips step 1).
python3 timing.py voice.raw mouth.csv
The voice's loudness (dB, 10 ms steps) is read at each picture's time minus a trial delay and correlated with the lip gap; the delay with the best
correlation is how much later the picture is than the sound (positive: the picture comes late)."""
import sys, csv
import numpy as np

x = np.fromfile(sys.argv[1], dtype='<i2').astype(float)
F = 160
e = np.array([np.sqrt(np.mean(x[i:i + F] ** 2)) for i in range(0, len(x) - F, F)])
db = 20 * np.log10(e + 1)
loud = np.clip(db - 45, 0, None)            # vowel loudness above the room and the closures
rows = [r for r in csv.DictReader(open(sys.argv[2])) if r['gap_in'] != '']
t = np.array([int(r['t']) for r in rows]); gi = np.array([float(r['gap_in']) for r in rows]); go = np.array([float(r['gap_out']) for r in rows])
d = np.diff(t)
print(f"{len(t)} pictures, gaps between pictures: median {np.median(d):.0f} ms, {np.sum(d > 300)} longer than 300 ms (longest {d.max()} ms), {1000 * (len(t) - 1) / (t[-1] - t[0]):.1f} pictures a second")
print(f"lip gap: inner 0 to {gi.max():.2f} px, outer {go.min():.2f} to {go.max():.2f} px; eye distance {np.mean([float(r['eyes']) for r in rows]):.1f} px")
on = np.nonzero(db > 55)[0] * 10              # the part with speech: from the first loud 10 ms to the last, with 300 ms either side
speech = (t > on[0] - 300) & (t < on[-1] + 300)
print(f"speech from {on[0]} to {on[-1]} ms")
def at(ms):
    i = np.clip((ms / 10).astype(int), 0, len(loud) - 1); return loud[i]
best = None
print("delay  corr(inner)  corr(outer)")
for lag in range(-500, 501, 20):
    a = at(t[speech] - lag)
    c1 = np.corrcoef(a, gi[speech])[0, 1]; c2 = np.corrcoef(a, go[speech])[0, 1]
    if lag % 100 == 0: print(f"{lag:5d}  {c1:10.2f}  {c2:10.2f}")
    if best is None or c1 + c2 > best[0]: best = (c1 + c2, lag, c1, c2)
print(f"best: picture {best[1]} ms later than the sound (inner {best[2]:.2f}, outer {best[3]:.2f})")
lag = best[1]
print("\n  time  lip gap  voice dB at (time - delay)")
for ti, g in zip(t, gi):
    v = db[min(len(db) - 1, max(0, (ti - lag) // 10))]
    print(f"{ti:6d}  {g:5.2f} {'#' * int(g * 4):18s} {v:5.1f} {'*' * int(max(0, v - 40) / 2)}")
