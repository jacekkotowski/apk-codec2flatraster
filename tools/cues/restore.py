"""Test C: a small net on the receiver that turns the drawn head into a natural one, using only what the player already has (its own drawing and the
eyes' places). One net a person: trained on the first half of a clip, tested on the second (one second left out between them).
restore.py train work_root clips_root tag clip minutes [threads]     -> work_root/<clip>/net.pt
restore.py apply work_root clips_root tag clip net_clip out_tag      -> work_root/<clip>/<out_tag>.rgb (the whole clip drawn, heads restored)
<tag>.rgb: the player's pictures, 632 x 474, 15 a second (RunClip, every 2nd frame)."""
import sys, time, numpy as np, cv2, torch, torch.nn as nn, torch.nn.functional as F
W, H, CW, CH, ED = 632, 474, 128, 160, 32
mode, S, C, tag, n = sys.argv[1:6]
class Net(nn.Module):
    def __init__(s, w=(20, 40, 72, 112)):
        super().__init__(); c = lambda a, b, st=1: nn.Sequential(nn.Conv2d(a, b, 3, st, 1), nn.LeakyReLU(0.1), nn.Conv2d(b, b, 3, 1, 1), nn.LeakyReLU(0.1))
        s.a = c(3, w[0]); s.b = c(w[0], w[1], 2); s.c = c(w[1], w[2], 2); s.d = c(w[2], w[3], 2); s.e = c(w[3], w[3])
        s.u = c(w[3] + w[2], w[2]); s.v = c(w[2] + w[1], w[1]); s.w = c(w[1] + w[0], w[0]); s.o = nn.Conv2d(w[0], 3, 3, 1, 1)
        nn.init.zeros_(s.o.weight); nn.init.zeros_(s.o.bias)
    def forward(s, x):
        up = lambda t: F.interpolate(t, scale_factor=2, mode='bilinear', align_corners=False)
        a = s.a(x); b = s.b(a); c = s.c(b); d = s.d(c); d = d + s.e(d); y = s.u(torch.cat([up(d), c], 1)); y = s.v(torch.cat([up(y), b], 1)); y = s.w(torch.cat([up(y), a], 1)); return x + s.o(y)
def places(n):
    m = np.load(f'{S}/{n}/mesh.npy')[:, :, :2] * [W, H]; L, R = (m[:, 33] + m[:, 133]) / 2, (m[:, 362] + m[:, 263]) / 2; o = []
    for l, r in zip(L, R):
        if np.isnan(l[0]): o.append(None); continue
        d = r - l; z = ED / np.hypot(*d); a = np.arctan2(d[1], d[0]); c, s = z * np.cos(a), z * np.sin(a); mx, my = (l + r) / 2; o.append(np.array([[c, s, CW / 2 - c * mx - s * my], [-s, c, 72 + s * mx - c * my]]))
    return o
P = places(n); raw = np.memmap(f'{C}/{n}_640_480_30.yuv', np.uint8, 'r'); V = np.memmap(f'{S}/{n}/{tag}.rgb', np.uint8, 'r').reshape(-1, H, W, 3)
cam = lambda i: cv2.resize(cv2.cvtColor(np.array(raw[i * 460800:(i + 1) * 460800]).reshape(720, 640), cv2.COLOR_YUV2RGB_I420), (W, H), interpolation=cv2.INTER_AREA)
crop = lambda im, m: cv2.warpAffine(im, m, (CW, CH), flags=cv2.INTER_AREA if m[0, 0] < 0.7 else cv2.INTER_LINEAR, borderMode=cv2.BORDER_REPLICATE)
ten = lambda a: torch.from_numpy(np.ascontiguousarray(np.stack(a).transpose(0, 3, 1, 2))).float() / 255
Y, X = np.mgrid[0:CH, 0:CW]; r = (np.abs(X - CW / 2) / 50) ** 2.4 + (np.abs(Y - 78) / 70) ** 2.4; soft = np.clip((1.1 - r) / 0.45, 0, 1).astype(np.float32)   # the head, fading out into the drawing
if mode == 'train':
    torch.manual_seed(1); rng = np.random.default_rng(1); torch.set_num_threads(int(sys.argv[7]) if len(sys.argv) > 7 else 2)
    ks = [k for k in range(12, len(V) // 2 - 8) if P[2 * k] is not None]; A = ten([crop(np.array(V[k]), P[2 * k]) for k in ks]); B = ten([crop(cam(2 * k), P[2 * k]) for k in ks])
    M = torch.from_numpy(0.15 + soft)[None, None]; net = Net(); print(n, len(ks), 'pictures,', sum(p.numel() for p in net.parameters()), 'parameters', flush=True)
    lim = 60 * float(sys.argv[6]); t0 = time.time(); opt = torch.optim.AdamW(net.parameters(), 2e-3, weight_decay=1e-3); i = 0; run = []
    while time.time() - t0 < lim:
        for g in opt.param_groups: g['lr'] = 2e-3 * 0.5 * (1 + np.cos(np.pi * min(1, (time.time() - t0) / lim))) + 1e-5
        j = rng.integers(0, len(ks), 8); dx, dy = rng.integers(-6, 7, 2); q = lambda t: torch.roll(t, (int(dy), int(dx)), (2, 3)); g = torch.from_numpy(rng.uniform(0.85, 1.15, (8, 1, 1, 1))).float()
        x, y, m = q(A[j]) * g, q(B[j]) * g, q(M); o = net(x); e = (o - y).abs(); loss = (m * e).mean(); a, b = o, y; mm = m
        for lv in range(3): loss = loss + 0.7 * ((mm[..., 1:] * ((a[..., 1:] - a[..., :-1]) - (b[..., 1:] - b[..., :-1])).abs()).mean() + (mm[..., 1:, :] * ((a[..., 1:, :] - a[..., :-1, :]) - (b[..., 1:, :] - b[..., :-1, :])).abs()).mean()); a, b, mm = F.avg_pool2d(a, 2), F.avg_pool2d(b, 2), F.avg_pool2d(mm, 2)
        opt.zero_grad(); loss.backward(); opt.step(); run.append(loss.item()); i += 1
    torch.save({k: v.half() for k, v in net.state_dict().items()}, f'{S}/{n}/net.pt'); print(n, i, 'steps, loss %.4f to %.4f' % (np.mean(run[:20]), np.mean(run[-50:])))
else:
    torch.set_num_threads(1); net = Net(); net.load_state_dict({k: v.float() for k, v in torch.load(f'{S}/{sys.argv[6]}/net.pt', weights_only=True).items()}); net.eval(); tm = []
    with open(f'{S}/{n}/{sys.argv[7]}.rgb', 'wb') as f, torch.no_grad():
        for k in range(len(V)):
            im = np.array(V[k]); m = P[2 * k] if 2 * k < len(P) else None
            if m is not None:
                t = time.time(); o = net(ten([crop(im, m)]))[0].numpy().transpose(1, 2, 0); tm.append(time.time() - t); d = np.concatenate([o * 255, soft[..., None]], 2).astype(np.float32)
                b = cv2.warpAffine(d, m, (W, H), flags=cv2.INTER_CUBIC | cv2.WARP_INVERSE_MAP); w = np.clip(b[..., 3:], 0, 1); im = np.clip(im * (1 - w) + b[..., :3] * w, 0, 255).astype(np.uint8)
            f.write(im.tobytes())
    print(n, 'net of', sys.argv[6], 'net time %.0f ms a picture (one thread)' % (1000 * np.median(tm)))
