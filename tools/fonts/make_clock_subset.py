#!/usr/bin/env python3
"""把字体裁成表盘时钟用的数字子集，并统一垂直度量。

用法:
  make_clock_subset.py <输入字体> <输出ttf> "<字体家族名>"

处理:
  1. 可变字体固定到 wght=700
  2. 只保留 0-9 和冒号
  3. 所有数字统一缩放到 670/1000 em 高（以 Pally 为基准）
  4. 数字做成等宽（advance 取最大），字形在字身框内保持原相对位置
  5. 四个字体使用完全相同的 hhea / OS/2 垂直度量，保证基线一致
  6. 裁掉布局/可变表、hinting，精简 name 表
最后打印 JSON：每字体的 advance 和每个数字的 xMin/xMax，
供手环端做「墨迹光学居中」补偿。
"""
import json
import sys

from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
from fontTools import subset
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.pens.transformPen import TransformPen

TARGET_DIGIT_HEIGHT = 670  # units / 1000 em，Pally 的数字高度
ASCENDER = 980
DESCENDER = -280
TEXT = '0123456789:'

src, out, family = sys.argv[1], sys.argv[2], sys.argv[3]

font = TTFont(src)
if 'fvar' in font:
    instantiateVariableFont(font, {'wght': 700}, inplace=True)

opts = subset.Options()
opts.layout_features = []
opts.no_hinting = True
opts.desubroutinize = True
opts.drop_tables += ['GSUB', 'GPOS', 'GDEF', 'STAT', 'MVAR', 'avar', 'DSIG',
                     'hdmx', 'VDMX', 'LTSH', 'gasp', 'kern', 'prep', 'fpgm', 'cvt ']
opts.name_IDs = ['1', '2', '4', '6']
opts.name_languages = ['0x409']
sub = subset.Subsetter(opts)
sub.populate(text=TEXT)
sub.subset(font)

glyf = font['glyf']
hmtx = font['hmtx']
cmap = font.getBestCmap()
digits = [cmap[ord(c)] for c in '0123456789']

for name in font.getGlyphOrder():
    glyf[name].recalcBounds(glyf)

# 1) 统一数字高度：所有字形一起等比缩放
height = max(glyf[g].yMax - glyf[g].yMin for g in digits)
scale = TARGET_DIGIT_HEIGHT / float(height)
glyph_set = font.getGlyphSet()
for name in font.getGlyphOrder():
    pen = TTGlyphPen(glyph_set)
    glyph_set[name].draw(TransformPen(pen, (scale, 0, 0, scale, 0, 0)))
    glyf[name] = pen.glyph()
    glyf[name].recalcBounds(glyf)
    old_adv = hmtx[name][0]
    hmtx[name] = (int(round(old_adv * scale)), int(round(glyf[name].xMin)))

# 2) 数字等宽
target_adv = max(hmtx[g][0] for g in digits)
for g in digits:
    adv = hmtx[g][0]
    dx = (target_adv - adv) / 2.0
    glyph = glyf[g]
    if dx:
        if glyph.isComposite():
            for comp in glyph.components:
                comp.x += int(round(dx))
        else:
            coords, end_pts, flags = glyph.getCoordinates(glyf)
            coords.translate((dx, 0))
            glyph.coordinates = coords
        glyph.recalcBounds(glyf)
    hmtx[g] = (target_adv, int(round(glyph.xMin)))

# 3) 统一垂直度量
hhea = font['hhea']
hhea.ascent = ASCENDER
hhea.descent = DESCENDER
hhea.lineGap = 0
os2 = font['OS/2']
os2.sTypoAscender = ASCENDER
os2.sTypoDescender = DESCENDER
os2.sTypoLineGap = 0
os2.usWinAscent = ASCENDER
os2.usWinDescent = -DESCENDER
os2.sCapHeight = TARGET_DIGIT_HEIGHT
os2.usWeightClass = 700

# 4) 字体名
name = font['name']
for nid, value in ((1, family), (2, 'Regular'), (4, family), (6, family + ' Regular')):
    name.setName(value, nid, 3, 1, 0x409)
    name.setName(value, nid, 1, 0, 0)

font.save(out)

# 5) 导出光学居中数据
font = TTFont(out)
glyf = font['glyf']
cmap = font.getBestCmap()
hmtx = font['hmtx']
metrics = {
    'adv': hmtx[cmap[ord('0')]][0],
    'xMin': [int(glyf[cmap[ord(c)]].xMin) for c in '0123456789'],
    'xMax': [int(glyf[cmap[ord(c)]].xMax) for c in '0123456789'],
}
print(json.dumps({'file': out, 'family': family,
                  'digitHeight': max(glyf[cmap[ord(c)]].yMax for c in '0123456789'),
                  'metrics': metrics}))
