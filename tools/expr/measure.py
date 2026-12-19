#!/usr/bin/env python3
"""Expression-code measurement (PLAN.md "Start here", 2026-12-19), step 2. Reads marks.py's .npz files, groups them by person
(leave one person out), and compares two ways to send the face at 5 pictures a second with a key every 10 s:
  points: the 30 face points (Landmarks.FACE_IDX) in units of width / 320, coded with tools/edge/motion.py (step 1 unit);
  codes:  the key's 30 points, then per picture the head's place (eye-corner centre, eye distance, roll), turn (yaw, pitch) and
          12 expression scores; the 30 points are rebuilt as key + M (x - x_key) in the eye frame, M learnt on the other people.
Errors are in eye distances. Code cost: zero-order entropy of the quantised changes, pooled over all clips (an adaptive coder
costs a little more). Usage: measure.py person=a.npz,b.npz ... [--dump dir] (dump: true and rebuilt points per clip, for drawing)"""
import sys, os, math
import numpy as np
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'edge'))
import motion  # noqa: E402

FACE_IDX = [33, 133, 362, 263, 159, 145, 386, 374, 70, 105, 300, 334, 61, 291, 13, 14, 0, 17, 1, 152, 234, 454, 37, 267, 84, 314, 82, 312, 87, 317]
LIPEYE = list(range(0, 8)) + list(range(12, 18)) + list(range(22, 30))
CODES = ['eyeBlinkLeft', 'eyeBlinkRight', 'jawOpen', 'mouthClose', 'mouthSmileLeft', 'mouthSmileRight', 'mouthFunnel', 'mouthPucker',
         'mouthLowerDownLeft', 'mouthUpperUpLeft', 'browInnerUp', 'browDownLeft']
FPS, KEY = 5, 50
QC, QA, QP, QR = 16, math.radians(1), 0.5, 0.01      # code levels per 1; angle step; place step (units); roll step (rad)

def load(path, names_all):
    d = np.load(path)
    w, h = int(d['w']), int(d['h'])
    names = list(d['names'])
    p = d['pts'][:, FACE_IDX, :2].astype(np.float64)
    u = np.stack([p[..., 0] * 320, p[..., 1] * 320 * h / w], -1)
    codes = d['bs'][:, [names.index(c) for c in names_all]].astype(np.float64)
    R = d['mat'][:, :3, :3].astype(np.float64)
    R /= np.linalg.norm(R[:, :, 0], axis=1)[:, None, None]
    yaw = np.arctan2(R[:, 0, 2], R[:, 2, 2]); pitch = np.arcsin(np.clip(-R[:, 1, 2], -1, 1))
    return dict(u=u, codes=codes, yaw=yaw, pitch=pitch, t=d['t'], name=os.path.basename(path)[:-4])

def frame(u):
    c = (u[:, 0] + u[:, 3]) / 2; d = u[:, 3] - u[:, 0]
    ed = np.hypot(d[:, 0], d[:, 1]); roll = np.arctan2(d[:, 1], d[:, 0])
    return c, ed, roll

def to_eye(u, c, ed, roll):
    v = u - c[:, None]; cs, sn = np.cos(-roll)[:, None], np.sin(-roll)[:, None]
    return np.stack([v[..., 0] * cs - v[..., 1] * sn, v[..., 0] * sn + v[..., 1] * cs], -1) / ed[:, None, None]

def from_eye(a, c, ed, roll):
    cs, sn = np.cos(roll)[:, None], np.sin(roll)[:, None]
    v = a * ed[:, None, None]
    return np.stack([v[..., 0] * cs - v[..., 1] * sn, v[..., 0] * sn + v[..., 1] * cs], -1) + c[:, None]

def quant(cl):
    q = dict(cl)
    q['codes'] = np.rint(cl['codes'] * QC) / QC
    q['yaw'] = np.rint(cl['yaw'] / QA) * QA; q['pitch'] = np.rint(cl['pitch'] / QA) * QA
    c, ed, roll = frame(cl['u'])
    q['c'] = np.rint(c / QP) * QP; q['ed'] = np.rint(ed / QP) * QP; q['roll'] = np.rint(roll / QR) * QR
    return q

def feats(q):
    y, p = q['yaw'], q['pitch']
    return np.concatenate([q['codes'], np.stack([y, p, y * y, p * p, y * p], 1)], 1)

def keys(n):
    return np.arange(n) // KEY * KEY

def pairs(q):
    k = keys(len(q['u'])); c, ed, roll = frame(q['u'])
    A = to_eye(q['u'], c, ed, roll); X = feats(q)
    return (X - X[k]), (A - A[k]).reshape(len(A), -1), A, X, k

def fit(train, lam=1e-3):
    dX = np.concatenate([pairs(q)[0] for q in train]); dA = np.concatenate([pairs(q)[1] for q in train])
    return np.linalg.solve(dX.T @ dX + lam * len(dX) * np.eye(dX.shape[1]), dX.T @ dA)

def rebuild(q, M):
    dX, _, A, X, k = pairs(q)
    Ak = A[k]                                          # the key's points as the player has them (the key's own coding error ignored: < 0.5 unit)
    Ah = Ak + (dX @ M).reshape(Ak.shape) if M is not None else Ak
    return from_eye(Ah, q['c'], q['ed'], q['roll'])

def errors(q, uh):
    c, ed, roll = frame(q['u'])
    e = np.hypot(*(uh - q['u']).transpose(2, 0, 1)) / ed[:, None]
    op = lambda u: np.hypot(*(u[:, 15] - u[:, 14]).T) / ed
    return dict(p90=np.percentile(e[:, LIPEYE], 90), mean=e[:, LIPEYE].mean(), mouth=np.median(np.abs(op(uh) - op(q['u']))),
                mouth90=np.percentile(np.abs(op(uh) - op(q['u'])), 90))

def points_bits(cl):
    motion.N = (30,)
    e = motion.MotionEncoder(step=1.0); tot = 0
    for i, u in enumerate(cl['u']):
        if i % KEY == 0: e.reset()
        tot += len(e.encode([u]))
    keyb = 0
    for i in range(0, len(cl['u']), KEY):
        e.reset(); keyb += len(e.encode([cl['u'][i]]))
    return 8 * tot, 8 * keyb

def entropy_bits(sym):
    v, c = np.unique(sym, return_counts=True); p = c / c.sum()
    return -(c * np.log2(p)).sum()

def code_bits(qs):
    """Pooled zero-order entropy of the changes from the picture before (within a key's span); the key's own picture is the key points."""
    chans = []
    for q in qs:
        n = len(q['u']); k = keys(n); first = np.arange(n) == k
        cols = [np.rint(q['codes'] * QC), np.rint(q['yaw'] / QA)[:, None], np.rint(q['pitch'] / QA)[:, None],
                np.rint(q['c'] / QP), np.rint(q['ed'] / QP)[:, None], np.rint(q['roll'] / QR)[:, None]]
        Z = np.concatenate(cols, 1)
        D = np.diff(Z, axis=0, prepend=Z[:1])
        D[first, :] = 0          # yaw, pitch and codes at a key: sent with the key (counted below as 7 bits each)
        chans.append(D[~first])
    D = np.concatenate(chans)
    bits = sum(entropy_bits(D[:, j]) for j in range(D.shape[1]))
    nkeys = sum(len(range(0, len(q['u']), KEY)) for q in qs)
    return bits + nkeys * 7 * (len(CODES) + 2), D

def main():
    groups = {}
    for a in sys.argv[1:]:
        if '=' in a:
            g, fs = a.split('='); groups[g] = [load(f, CODES) for f in fs.split(',')]
    qs = {g: [quant(c) for c in cl] for g, cl in groups.items()}
    allq = [q for g in qs for q in qs[g]]
    cb, D = code_bits(allq)
    secs = sum(len(q['u']) for q in allq) / FPS
    rows = []
    for g in groups:
        M = fit([q for h in qs if h != g for q in qs[h]])
        for cl, q in zip(groups[g], qs[g]):
            pb, kb = points_bits(cl)
            s = len(cl['u']) / FPS
            ek = errors(cl, rebuild(q, None)); ec = errors(cl, rebuild(q, M))
            rows.append((cl['name'], s, pb / s, kb / s, ek, ec))
            print(f"{cl['name']:20s} {s:5.1f} s  points {pb / s:6.0f} bit/s (keys {kb / s:4.0f})   key only: lip/eye p90 {ek['p90']:.3f} mouth {ek['mouth']:.3f}"
                  f"   codes: p90 {ec['p90']:.3f} mean {ec['mean']:.3f} mouth {ec['mouth']:.3f} (p90 {ec['mouth90']:.3f})")
    keybits = sum(r[3] * r[1] for r in rows)
    print(f"codes cost: {cb / secs:.0f} bit/s pooled + key points {keybits / secs:.0f} bit/s = {(cb + keybits) / secs:.0f} bit/s;"
          f" points {sum(r[2] * r[1] for r in rows) / secs:.0f} bit/s")
    per = [entropy_bits(D[:, j]) / secs for j in range(D.shape[1])]
    print('per channel bit/s:', ' '.join(f'{x:.0f}' for x in per))
    med = lambda k: np.median([r[5][k] for r in rows])
    print(f"medians: p90 {med('p90'):.3f} (rule 0.05), mouth {med('mouth'):.3f} (rule 0.03)")

if __name__ == '__main__':
    main()
