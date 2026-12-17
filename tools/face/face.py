"""0.31 measurement: a separate small "face picture" against the face as it is in today's key picture.

The face picture: the camera frame at the models' size (long side 320, as Landmarks gives it on the phone), turned and scaled so the eye centres land
at fixed places of a small canvas (eye distance ED pixels), smoothed (bilateral), cut to K colours of its own (k-means), cleaned (3 x 3 majority),
everything outside the head outline one colour, coded by the Exact coder's prototype (tools/coder/flatcoder.py, byte-identical with jni/flatcode.c).
On playback it is sampled back into the picture over the key (bilinear, soft edge). Error: mean absolute difference (0 to 255) against the real
frame in the head outline, at the picture's size. Usage: face.py clip.yuv pts.npy key work_folder"""
import sys, os, numpy as np, cv2
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'coder'))
import flatcoder

clip, ptsf, key, wd = sys.argv[1], sys.argv[2], int(sys.argv[3]), sys.argv[4]
raw = np.fromfile(clip, np.uint8, count=640 * 480 * 3 // 2, offset=key * 640 * 480 * 3 // 2).reshape(720, 640)
rgb = cv2.cvtColor(raw, cv2.COLOR_YUV2RGB_I420)
P = np.load(ptsf)[key].reshape(30, 2) / 160.0                   # picture fractions (x) and (y * 4/3 ... both / width): points were in 160 x 120 pixels
P[:, 1] = P[:, 1] * 160 / 120                                   # now both coordinates are fractions of their own side

def outline(p):
    """Head outline in the same coordinates as p (pixels): the face points plus the anchors above the face that PuppetDraw.headAnchors uses."""
    bx, by = p[8:12, 0].mean(), p[8:12, 1].mean(); ux, uy = bx - p[19, 0], by - p[19, 1]
    extra = [(bx + 0.5 * ux, by + 0.5 * uy), (bx + 1.1 * ux, by + 1.1 * uy), (p[20, 0] + 0.5 * ux, p[20, 1] + 0.5 * uy), (p[21, 0] + 0.5 * ux, p[21, 1] + 0.5 * uy)]
    return cv2.convexHull(np.vstack([p, np.array(extra)]).astype(np.float32))

def similarity(p, ed, cw, ey):
    """2 x 3 map from picture pixels to the canvas: eye centres to (cw/2 -+ ed/2, ey)."""
    l, r = p[0:2].mean(0), p[2:4].mean(0)
    src = np.float32([l, r, l + [-(r - l)[1], (r - l)[0]]]); d = np.float32([[cw / 2 - ed / 2, ey], [cw / 2 + ed / 2, ey], [cw / 2 - ed / 2, ey + ed]])
    return cv2.getAffineTransform(src, d)

def face_picture(frame, p, ed, k):
    cw, ch, ey = int(round(ed * 2.4)), int(round(ed * 3.0)), int(round(ed * 1.25))
    M = similarity(p, ed, cw, ey)
    can = cv2.warpAffine(frame, M, (cw, ch), flags=cv2.INTER_AREA if hasattr(cv2, 'INTER_AREA') else cv2.INTER_LINEAR, borderMode=cv2.BORDER_REPLICATE)
    hull = cv2.transform(outline(p).reshape(-1, 1, 2), M).reshape(-1, 2)
    mask = np.zeros((ch, cw), np.uint8); cv2.fillConvexPoly(mask, np.round(hull).astype(np.int32), 1)
    sm = cv2.bilateralFilter(can, 5, 24, 3)
    px = sm[mask > 0].reshape(-1, 3).astype(np.float32)
    _, lab, cen = cv2.kmeans(px, k, None, (cv2.TERM_CRITERIA_EPS + cv2.TERM_CRITERIA_MAX_ITER, 30, 0.5), 3, cv2.KMEANS_PP_CENTERS)
    order = np.argsort(cen @ [0.3, 0.59, 0.11]); rank = np.empty(k, int); rank[order] = np.arange(k); cen = cen[order]   # colours from dark to light
    L = np.full((ch, cw), k, np.uint8); L[mask > 0] = rank[lab.ravel()]
    for _ in range(1):                                          # 3 x 3 majority: lone pixels cost the most bits and say the least
        pad = np.pad(L, 1, mode='edge'); votes = np.stack([pad[dy:dy + ch, dx:dx + cw] for dy in range(3) for dx in range(3)])
        cnt = np.stack([(votes == c).sum(0) for c in range(k + 1)]); maj = cnt.argmax(0)
        L = np.where((mask > 0) & (cnt.max(0) >= 5) & (maj < k), maj, L).astype(np.uint8)
    pal = np.vstack([np.clip(cen, 0, 255), [[0, 0, 0]]]).astype(np.uint8)
    data = flatcoder.encode_key(L.ravel().tobytes(), cw, ch, pal.ravel().tobytes())
    return data, L, pal, M, mask

def paste(keyimg, L, pal, M, mask, W, H, scale):
    """The face picture sampled back into the picture (W x H) over the key: bilinear on its colours, soft edge 1 canvas pixel."""
    col = pal[L].astype(np.float32); a = cv2.GaussianBlur((mask > 0).astype(np.float32) * (L < len(pal) - 1), (3, 3), 0.8)
    Mi = cv2.invertAffineTransform(M); S = np.float32([[scale, 0, 0], [0, scale, 0]])                       # canvas -> frame pixels -> picture pixels
    Mp = np.vstack([S, [0, 0, 1]])[:2] @ np.vstack([Mi, [0, 0, 1]])
    c = cv2.warpAffine(col, Mp, (W, H), flags=cv2.INTER_LINEAR); al = cv2.warpAffine(a, Mp, (W, H), flags=cv2.INTER_LINEAR)[..., None]
    return (keyimg * (1 - al) + c * al).astype(np.uint8)

det = cv2.resize(rgb, (320, 240), interpolation=cv2.INTER_AREA)   # what Landmarks gives the models on the phone
pd = P * [320, 240]
rows, res = [], []
for W, H in ((160, 120), (320, 240)):
    v = np.fromfile(os.path.join(wd, 'key_%d.bin' % W), '<u4').reshape(H, W); keyimg = np.dstack([(v >> 16) & 255, (v >> 8) & 255, v & 255]).astype(np.uint8)
    real = cv2.resize(rgb, (W, H), interpolation=cv2.INTER_AREA).astype(float)
    hm = np.zeros((H, W), np.uint8); cv2.fillConvexPoly(hm, np.round(outline(P * [W, H]).reshape(-1, 2)).astype(np.int32), 1); hm = hm > 0
    e0 = np.abs(keyimg.astype(float) - real)[hm].mean()
    res.append((W, 'key picture as now', '-', '-', e0))
    out = {}
    for ed in (16, 20, 24):
        for k in (6, 8, 12, 16):
            data, L, pal, M, mask = face_picture(det, pd, ed, k)
            comp = paste(keyimg, L, pal, M, mask, W, H, W / 320)
            e = np.abs(comp.astype(float) - real)[hm].mean()
            res.append((W, 'face picture ED %d, %dx%d' % (ed, L.shape[1], L.shape[0]), k, len(data), e)); out[(ed, k)] = comp
    np.save(os.path.join(wd, 'comp_%d.npy' % W), np.array([keyimg, real.astype(np.uint8)] + [out[(20, k)] for k in (6, 8, 12, 16)] + [out[(16, 8)], out[(24, 12)]]))
for r in res: print('%3d  %-30s K %-3s %5s B   error %.1f' % r)
