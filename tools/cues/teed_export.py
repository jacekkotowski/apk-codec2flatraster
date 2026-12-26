"""TEED's weights in the order jni/teed.h reads them, and its own answer on one picture for the C test.
teed_export.py teed_repo out.bin [picture.rgb w h answer.f32]"""
import sys, types, numpy as np, torch
T, out = sys.argv[1:3]; sys.path.insert(0, T); q = types.ModuleType('utils.img_processing'); q.count_parameters = lambda m: 0; sys.modules['utils.img_processing'] = q
from ted import TED
net = TED(); net.load_state_dict(torch.load(f'{T}/checkpoints/BIPED/7/7_model.pth', map_location='cpu', weights_only=True)); net.eval(); d = net.state_dict(); o = []; used = set()
for n in ['block_1.conv1', 'block_1.conv2', 'block_2.conv1', 'block_2.conv2', 'side_1.conv', 'pre_dense_3.conv', 'dblock_3.denselayer1.conv1', 'dblock_3.denselayer1.conv2', 'up_block_1.features.0', 'up_block_1.features.2',
          'up_block_2.features.0', 'up_block_2.features.2', 'up_block_3.features.0', 'up_block_3.features.2', 'up_block_3.features.3', 'up_block_3.features.5', 'block_cat.DWconv1', 'block_cat.DWconv2']:
    for p in ('weight', 'bias'): o.append(d[f'{n}.{p}'].numpy().ravel()); used.add(f'{n}.{p}')
assert used == set(d), set(d) - used
o = np.concatenate(o).astype('<f4'); o.tofile(out); print(len(o), 'weights')
if len(sys.argv) > 3:
    import time; torch.set_num_threads(3)
    w, h = int(sys.argv[4]), int(sys.argv[5]); im = np.fromfile(sys.argv[3], np.uint8).reshape(h, w, 3)[:, :, ::-1].astype(np.float32) - np.array([104.007, 116.669, 122.679], np.float32)
    with torch.no_grad(): t = time.time(); r = torch.sigmoid(net(torch.from_numpy(im.transpose(2, 0, 1)[None].copy()))[-1])[0, 0].numpy(); print('%.0f ms' % (1000 * (time.time() - t)))
    r.astype('<f4').tofile(sys.argv[6])
