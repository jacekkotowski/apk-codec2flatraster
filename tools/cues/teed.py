"""TEED's edge strength of each picture at the line map's size. teed.py work_root clips_root teed_repo clip"""
import sys, time, numpy as np, cv2, torch
S, C, T, n = sys.argv[1:5]; sys.path.insert(0, T)
import types; q = types.ModuleType('utils.img_processing'); q.count_parameters = lambda m: 0; sys.modules['utils.img_processing'] = q   # it wants kornia for nothing used here
from ted import TED
torch.set_num_threads(1); net = TED(); net.load_state_dict(torch.load(f'{T}/checkpoints/BIPED/7/7_model.pth', map_location='cpu', weights_only=True)); net.eval()
raw = np.memmap(f'{C}/{n}_640_480_30.yuv', np.uint8, 'r'); N = len(raw) // 460800; O = []; t = time.time()
with torch.no_grad():
    for i in range(0, N, 5):
        im = cv2.cvtColor(np.array(raw[i * 460800:(i + 1) * 460800]).reshape(720, 640), cv2.COLOR_YUV2BGR_I420).astype(np.float32) - np.array([104.007, 116.669, 122.679], np.float32)
        p = torch.sigmoid(net(torch.from_numpy(im.transpose(2, 0, 1)[None]))[-1])[0, 0].numpy(); O.append((cv2.resize(p, (480, 360), interpolation=cv2.INTER_AREA) * 255).astype(np.uint8))
np.save(f'{S}/{n}/teed.npy', np.array(O)); print(n, 'TEED %.0f ms a picture (one thread)' % (1000 * (time.time() - t) / len(O)), 'share over 0.5: %.3f' % (np.array(O) > 127).mean())
