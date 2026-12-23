#!/usr/bin/env node
/*
 * 顶部 belly 的源图（top-belly.png）。
 *
 * 几何：屏幕 212×520；大弧圆心 (106,400)、外沿半径 120；同心半径
 * R = 120 + 12 = 132；卡片顶边 T(x) = 520 - (400 + sqrt(R² - (x-106)²))。
 * 这张图覆盖内容坐标 -16..12（top: -16, height: 28），T(x) 以下涂黑。
 *
 * 说明（0.4.234 起）：
 *   - 这张图只作为 tools/make-seam-belly.js 的输入——最终下发的是把顶部和
 *     底部烘在一起的 seam-belly.png。这里是「顶部唯一权威来源」，belly
 *     脚本对它做逐字节复制，保证顶边一个字节都不变。
 *   - 底部和卡片边缘的形状已经不在这个脚本里：
 *       seam-belly 的底部黑区 → tools/make-seam-belly.js
 *       卡片边缘（颜色可自定义） → tools/make-card-shape.js
 *
 * 用法：node tools/make-seam-concentric.js
 */
const fs = require('fs');
const path = require('path');
const { PNG } = require('pngjs');

const ROOT = path.dirname(__dirname);
const W = 212;
const CX = 106;
const CY = 400;
const R_ARC = 120;
const D = 12;
const R = R_ARC + D;
const SCALE = 2;
const SS = 4;

const bottomBoundary = (x) => CY + Math.sqrt(Math.max(0, R * R - (x - CX) ** 2));
const topBoundary = (x) => 520 - bottomBoundary(x);

function render(w, h, inside, color) {
  const pw = w * SCALE;
  const ph = h * SCALE;
  const png = new PNG({ width: pw, height: ph });
  for (let py = 0; py < ph; py++) {
    for (let px = 0; px < pw; px++) {
      let hits = 0;
      for (let sy = 0; sy < SS; sy++) {
        for (let sx = 0; sx < SS; sx++) {
          const lx = (px + (sx + 0.5) / SS) / SCALE;
          const ly = (py + (sy + 0.5) / SS) / SCALE;
          if (inside(lx, ly)) hits++;
        }
      }
      const i = (py * pw + px) * 4;
      png.data[i] = color[0];
      png.data[i + 1] = color[1];
      png.data[i + 2] = color[2];
      png.data[i + 3] = Math.round((hits / (SS * SS)) * 255);
    }
  }
  return png;
}

// 顶 belly：top -16、高 28 → 内容坐标 -16..12；T 以下涂黑
const topBellyTop = -16;
const topBellyH = 28;
const png = render(W, topBellyH, (x, ly) => {
  return topBellyTop + ly > topBoundary(x);
}, [0, 0, 0]);
const out = path.join(ROOT, 'src', 'common', 'top-belly.png');
fs.writeFileSync(out, PNG.sync.write(png));
console.log('top-belly.png', `${png.width}x${png.height}`, fs.statSync(out).size, 'B');
