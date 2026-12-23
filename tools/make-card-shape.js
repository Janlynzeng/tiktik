#!/usr/bin/env node
/*
 * 0.4.234：色带颜色可自定义 —— 卡片边缘的「黑色形状」贴片。
 *
 * 旧的 seam-concentric-*.png 把色带颜色烘进了 PNG（圆外是暗青、圆内透明），
 * 所以手机改颜色时必须重新生成图片。现在反过来：
 *   - 这两张图只画「卡片内部」为黑色、圆外透明；
 *   - 模板里在它们下面垫一层 background-color 绑用户颜色的 div。
 * 合起来就是：圆内黑色（卡片）、圆外是用户选的颜色。任意颜色都只改一个
 * hex，不需要新图片，也不会碰到「同名资源不更新」的缓存问题。
 *
 * 几何（和 focus.ux / tools/make-seam-belly.js 完全一致）：
 *   屏幕 212×520；大弧圆心 (106, 400)，外沿半径 120。
 *   同心半径 R = 120 + 12 = 132。
 *   B(x) = 400 + sqrt(R² - (x-106)²)     卡片底边（y 越大越靠下）
 *   T(x) = 520 - B(x)                     卡片顶边（上下镜像）
 *
 * 两张图都是 212×44（2× 输出 424×88），覆盖内容层上下各 44px：
 *   card-shape-bottom.png  黑色 = 圆内（y < B(x)），圆外透明
 *   card-shape-top.png     黑色 = 圆内（y > T(x)），圆外透明
 *
 * 用法：node tools/make-card-shape.js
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
const R = R_ARC + D;    // 132
const SCALE = 2;
const SS = 4;
const H = 44;           // 内容层上下各 44px

const bottomBoundary = (x) => CY + Math.sqrt(Math.max(0, R * R - (x - CX) ** 2));
const topBoundary = (x) => 520 - bottomBoundary(x);

// inside(x, y)：该逻辑点是否属于「卡片内部」（涂黑）
function render(inside) {
  const pw = W * SCALE;
  const ph = H * SCALE;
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
      png.data[i] = 0;
      png.data[i + 1] = 0;
      png.data[i + 2] = 0;
      png.data[i + 3] = Math.round((hits / (SS * SS)) * 255);
    }
  }
  return png;
}

function save(name, png) {
  const p = path.join(ROOT, 'src', 'common', name);
  fs.writeFileSync(p, PNG.sync.write(png));
  console.log(name, `${png.width}x${png.height}`, fs.statSync(p).size, 'B');
}

// 底部：贴片覆盖内容坐标 476..520（bottom: 0, height: 44）
save('card-shape-bottom.png', render((x, ly) => {
  return 520 - H + ly < bottomBoundary(x);
}));

// 顶部：贴片覆盖内容坐标 0..44（top: 0, height: 44）
save('card-shape-top.png', render((x, ly) => {
  return ly > topBoundary(x);
}));
