#!/usr/bin/env python3
"""Turn the blue "pressed" icons orange, inside the user's own decoded APK.

Usage: recolor.py <decoded-apk-folder>
"""
import glob
import os
import sys
import warnings

import numpy as np
from PIL import Image

warnings.simplefilter('ignore')
if len(sys.argv) != 2:
    sys.exit(__doc__)

EXTRA = {
    'rvf_check_on.png', 'rvf_timer_1.png', 'rvf_timer_2.png', 'rvf_camera_timer_b.png',
    'rvf_zoom_minus_focus.png', 'rvf_zoom_plus_focus.png', 'rvf_zoom_point_press.png',
}
count = 0
for path in glob.glob(os.path.join(sys.argv[1], 'res/drawable*/rvf_*.png')):
    name = os.path.basename(path)
    # compiled 9-patch files must keep their metadata: never rewrite them
    if name.endswith('.9.png') or not (name.endswith('_f.png') or name in EXTRA):
        continue
    img = Image.open(path).convert('RGBA')
    alpha = img.getchannel('A')
    hsv = np.asarray(img.convert('RGB').convert('HSV')).copy()
    mask = (hsv[..., 1] > 40) & (hsv[..., 0] > 50) & (hsv[..., 0] < 190)
    if not mask.any():
        continue
    hsv[..., 0][mask] = 22
    hsv[..., 1][mask] = np.minimum(255, hsv[..., 1][mask].astype(int) * 115 // 100)
    hsv[..., 2][mask] = np.minimum(255, hsv[..., 2][mask].astype(int) * 112 // 100)
    out = Image.fromarray(hsv, 'HSV').convert('RGB').convert('RGBA')
    out.putalpha(alpha)
    out.save(path)
    count += 1
print('recolor: %d icons' % count)
