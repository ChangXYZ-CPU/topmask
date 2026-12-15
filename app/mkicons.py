#!/usr/bin/env python3
# 生成上隐图标：上方 1/4 黑、下方 3/4 白（模拟挡板遮住屏幕顶部）
from PIL import Image, ImageDraw
import os

BASE = os.path.dirname(os.path.abspath(__file__))
sizes = {
    'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192,
}
for name, sz in sizes.items():
    img = Image.new('RGBA', (sz, sz), (255, 255, 255, 255))
    d = ImageDraw.Draw(img)
    # 顶部 1/4 黑色挡板
    cut = max(1, round(sz / 4))
    d.rectangle([0, 0, sz - 1, cut - 1], fill=(0, 0, 0, 255))
    # 一条细分割线，增强辨识
    d.line([0, cut, sz - 1, cut], fill=(120, 120, 120, 255), width=max(1, sz // 48))
    out = os.path.join(BASE, 'res', 'mipmap-' + name, 'ic_launcher.png')
    img.save(out)
    print(out, sz)
