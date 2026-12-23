#!/usr/bin/env node
/*
 * 0.4.296：设置页「蓝牙通道」状态图标。
 *
 * 生成两枚 16px 逻辑盒（3× 48×48）的蓝牙符号：
 *   bt-16-blue.png   通道已连接（#58A6FF）
 *   bt-16-white.png  通道未连接（#FFFFFF）
 *
 * 为什么预生成两枚、按颜色分文件：
 *   - 这个固件的 <image> 没有 tint / filter，颜色只能烘进 PNG。
 *   - 固件按资源路径缓存图片，同名换内容不生效；两个状态必须是两个
 *     不同路径，不能靠改同名文件内容切色。
 *
 * 几何：16px 盒，四周 1px 透明留白（3× 缩放会丢最外沿半透明像素，
 * 留白保证符号不会贴边被裁）。符号占中间 14px，按 24 单位 viewBox
 * 绘制：竖线 + 上下两组折线，圆头圆角。
 *
 * 用法：node tools/make-bt-icon.js
 */
const fs = require('fs');
const path = require('path');
const { PNG } = require('pngjs');

const ROOT = path.dirname(__dirname);
const BOX = 16;            // 逻辑 px
const PAD = 1;             // 四周透明留白
const SCALE = 3;           // 3× 资源
const SS = 8;              // 超采样
const ALPHA_LEVELS = 16;   // 量化 alpha，省体积
const VIEW = 24;           // 符号坐标系
const STROKE = 2.6;        // 符号坐标系里的线宽

const k = (BOX - PAD * 2) / VIEW;
const HALF = (STROKE * k) / 2;

function toBox(v) {
  return PAD + v * k;
}

// 蓝牙符号的三段折线（24 单位 viewBox）。
const PATHS = [
  [[12, 2], [12, 22]],
  [[12, 2], [19, 8], [5, 18]],
  [[12, 22], [19, 16], [5, 6]]
].map((seg) => seg.map(([x, y]) => [toBox(x), toBox(y)]));

function distToSegment(px, py, ax, ay, bx, by) {
  const dx = bx - ax;
  const dy = by - ay;
  const len2 = dx * dx + dy * dy;
  let t = len2 > 0 ? ((px - ax) * dx + (py - ay) * dy) / len2 : 0;
  if (t < 0) t = 0;
  if (t > 1) t = 1;
  const qx = ax + dx * t;
  const qy = ay + dy * t;
  return Math.hypot(px - qx, py - qy);
}

function inGlyph(px, py) {
  for (let i = 0; i < PATHS.length; i++) {
    const seg = PATHS[i];
    for (let j = 0; j + 1 < seg.length; j++) {
      const d = distToSegment(
        px, py,
        seg[j][0], seg[j][1],
        seg[j + 1][0], seg[j + 1][1]
      );
      if (d <= HALF) return true;
    }
  }
  return false;
}

function render(r, g, b) {
  const pw = BOX * SCALE;
  const ph = BOX * SCALE;
  const png = new PNG({ width: pw, height: ph });
  const samples = SS * SS;
  const q = 255 / (ALPHA_LEVELS - 1);

  for (let py = 0; py < ph; py++) {
    for (let px = 0; px < pw; px++) {
      let hits = 0;
      for (let sy = 0; sy < SS; sy++) {
        for (let sx = 0; sx < SS; sx++) {
          const lx = (px + (sx + 0.5) / SS) / SCALE;
          const ly = (py + (sy + 0.5) / SS) / SCALE;
          if (inGlyph(lx, ly)) hits++;
        }
      }
      const a = Math.min(255, Math.round(
        Math.round((hits / samples) * 255) / q
      ) * q);
      const i = (py * pw + px) * 4;
      png.data[i] = r;
      png.data[i + 1] = g;
      png.data[i + 2] = b;
      png.data[i + 3] = a;
    }
  }
  return png;
}

function save(name, png) {
  const p = path.join(ROOT, 'src', 'common', name);
  fs.writeFileSync(p, PNG.sync.write(png));
  console.log(name, `${png.width}x${png.height}`, fs.statSync(p).size, 'B');
}

save('bt-16-blue.png', render(0x58, 0xa6, 0xff));
save('bt-16-white.png', render(0xff, 0xff, 0xff));
