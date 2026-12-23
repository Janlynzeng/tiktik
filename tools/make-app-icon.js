#!/usr/bin/env node
/*
 * 手环应用图标（manifest.icon）生成脚本。
 *
 * 设计来源：手机端 phone-app/app/src/main/res/drawable/ic_launcher.xml
 *   - 108×108 viewBox
 *   - 底色 #F5F5F5 铺满
 *   - 黑色圆：#0A0A0A，圆心 (54,54)，半径 36
 *   - 白色对勾：stroke 8，圆头圆角，(39,54) → (49,64) → (69,43)
 *
 * 手环 manifest.icon 用 144×144 PNG（与旧 logo.png 同尺寸）。
 *
 * 用法：
 *   node tools/make-app-icon.js                 # 生成正式资源 src/common/logo-tiktik-round.png（反色圆形 D）
 *   node tools/make-app-icon.js --preview A B   # 生成 preview/ 下的候选预览
 */
const fs = require('fs');
const path = require('path');
const { PNG } = require('pngjs');

const ROOT = path.dirname(__dirname);
const SIZE = 144;          // 输出尺寸
const SS = 4;              // 超采样倍数
const W = SIZE * SS;

// 把 108 单位坐标换算到超采样画布
const k = W / 108;
const px = (v) => v * k;

function createCanvas(bg) {
  const png = new PNG({ width: W, height: W });
  for (let y = 0; y < W; y++) {
    for (let x = 0; x < W; x++) {
      const i = (y * W + x) * 4;
      png.data[i] = bg[0];
      png.data[i + 1] = bg[1];
      png.data[i + 2] = bg[2];
      png.data[i + 3] = bg[3];
    }
  }
  return png;
}

function blend(png, x, y, rgb, a) {
  const i = (y * W + x) * 4;
  const srcA = a / 255;
  const dstA = png.data[i + 3] / 255;
  const outA = srcA + dstA * (1 - srcA);
  if (outA <= 0) return;
  for (let c = 0; c < 3; c++) {
    png.data[i + c] = Math.round(
      (rgb[c] * srcA + png.data[i + c] * dstA * (1 - srcA)) / outA
    );
  }
  png.data[i + 3] = Math.round(outA * 255);
}

// 覆盖式画圆（抗锯齿：按像素中心到圆心的距离算覆盖率）
function fillCircle(png, cx, cy, r, rgb, alpha = 255) {
  const X0 = Math.max(0, Math.floor(px(cx - r) - 2));
  const X1 = Math.min(W - 1, Math.ceil(px(cx + r) + 2));
  const Y0 = Math.max(0, Math.floor(px(cy - r) - 2));
  const Y1 = Math.min(W - 1, Math.ceil(px(cy + r) + 2));
  const R = px(r);
  const CX = px(cx);
  const CY = px(cy);
  for (let y = Y0; y <= Y1; y++) {
    for (let x = X0; x <= X1; x++) {
      const d = Math.hypot(x + 0.5 - CX, y + 0.5 - CY);
      const cov = Math.max(0, Math.min(1, R - d + 0.5));
      if (cov > 0) blend(png, x, y, rgb, Math.round(cov * alpha));
    }
  }
}

// 画一条圆头圆角折线（超采样画布上已经足够细腻，这里按距离场算覆盖率）
function strokePolyline(png, pts, width, rgb) {
  const R = px(width) / 2;
  const P = pts.map(([x, y]) => [px(x), px(y)]);
  const X0 = Math.max(0, Math.floor(Math.min(...P.map((p) => p[0])) - R - 2));
  const X1 = Math.min(W - 1, Math.ceil(Math.max(...P.map((p) => p[0])) + R + 2));
  const Y0 = Math.max(0, Math.floor(Math.min(...P.map((p) => p[1])) - R - 2));
  const Y1 = Math.min(W - 1, Math.ceil(Math.max(...P.map((p) => p[1])) + R + 2));
  for (let y = Y0; y <= Y1; y++) {
    for (let x = X0; x <= X1; x++) {
      const p0 = [x + 0.5, y + 0.5];
      let d = Infinity;
      // 线段距离
      for (let i = 0; i < P.length - 1; i++) {
        d = Math.min(d, segDist(p0, P[i], P[i + 1]));
      }
      // 端点圆头
      for (const e of [P[0], P[P.length - 1]]) {
        d = Math.min(d, Math.hypot(p0[0] - e[0], p0[1] - e[1]));
      }
      const cov = Math.max(0, Math.min(1, R - d + 0.5));
      if (cov > 0) blend(png, x, y, rgb, Math.round(cov * 255));
    }
  }
}

function segDist(p, a, b) {
  const vx = b[0] - a[0];
  const vy = b[1] - a[1];
  const wx = p[0] - a[0];
  const wy = p[1] - a[1];
  const L2 = vx * vx + vy * vy;
  let t = L2 > 0 ? (wx * vx + wy * vy) / L2 : 0;
  t = Math.max(0, Math.min(1, t));
  return Math.hypot(p[0] - (a[0] + t * vx), p[1] - (a[1] + t * vy));
}

function downsample(png) {
  const out = new PNG({ width: SIZE, height: SIZE });
  const n = SS * SS;
  for (let y = 0; y < SIZE; y++) {
    for (let x = 0; x < SIZE; x++) {
      let r = 0, g = 0, b = 0, a = 0;
      for (let sy = 0; sy < SS; sy++) {
        for (let sx = 0; sx < SS; sx++) {
          const i = ((y * SS + sy) * W + (x * SS + sx)) * 4;
          const sa = png.data[i + 3] / 255;
          r += png.data[i] * sa;
          g += png.data[i + 1] * sa;
          b += png.data[i + 2] * sa;
          a += sa;
        }
      }
      const i = (y * SIZE + x) * 4;
      if (a > 0) {
        out.data[i] = Math.round(r / a);
        out.data[i + 1] = Math.round(g / a);
        out.data[i + 2] = Math.round(b / a);
        out.data[i + 3] = Math.round((a / n) * 255);
      } else {
        out.data[i] = out.data[i + 1] = out.data[i + 2] = 0;
        out.data[i + 3] = 0;
      }
    }
  }
  return out;
}

const LIGHT = [0xf5, 0xf5, 0xf5, 255];
const BLACK = [0x0a, 0x0a, 0x0a, 255];
const WHITE = [0xff, 0xff, 0xff, 255];
const CLEAR = [0, 0, 0, 0];

const CHECK = [[39, 54], [49, 64], [69, 43]];
const STROKE = 8;

function variantA() {
  // 完全照搬手机图标：浅灰方底 + 黑圆 + 白勾
  const png = createCanvas(LIGHT);
  fillCircle(png, 54, 54, 36, BLACK);
  strokePolyline(png, CHECK, STROKE, WHITE);
  return downsample(png);
}

function variantB() {
  // 只保留标志：透明底 + 黑圆 + 白勾（黑圆边缘加 1.5 单位浅灰描边，黑底上也能看出圆形）
  const png = createCanvas(CLEAR);
  fillCircle(png, 54, 54, 36 + 1.5, LIGHT);
  fillCircle(png, 54, 54, 36, BLACK);
  strokePolyline(png, CHECK, STROKE, WHITE);
  return downsample(png);
}

function variantC() {
  // 反色版：透明底 + 浅灰圆 + 黑勾
  const png = createCanvas(CLEAR);
  fillCircle(png, 54, 54, 36, LIGHT);
  strokePolyline(png, CHECK, STROKE, BLACK);
  return downsample(png);
}

// 反色圆形版（0.4.335 定稿）：白色圆铺满整个图标画布（直径 = 画布，
// 与手环上其它应用图标的占位一致），黑勾按手机图标里「勾 / 圆」的比例
// 同步放大 1.5 倍，保持同样的视觉比例。
const ROUND_CHECK = [[31.5, 54], [46.5, 69], [76.5, 37.5]];
const ROUND_STROKE = 12;

function variantD() {
  const png = createCanvas(CLEAR);
  fillCircle(png, 54, 54, 54, WHITE);
  strokePolyline(png, ROUND_CHECK, ROUND_STROKE, BLACK);
  return downsample(png);
}

const VARIANTS = { A: variantA, B: variantB, C: variantC, D: variantD };

function save(png, file) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, PNG.sync.write(png));
  console.log('wrote', path.relative(ROOT, file), png.width + 'x' + png.height,
    fs.statSync(file).size + ' B');
}

// 生成黑底/白底对照预览图（方便在电脑上判断）
function contactSheet(pngs) {
  const gap = 16;
  const cell = SIZE * 2;         // 图标按 2× 放大检查
  const outW = cell * pngs.length + gap * (pngs.length + 1);
  const outH = cell * 2 + gap * 3;
  const out = new PNG({ width: outW, height: outH });
  const put = (bg) => {
    for (let y = 0; y < outH; y++) {
      for (let x = 0; x < outW; x++) {
        const i = (y * outW + x) * 4;
        out.data[i] = bg[0]; out.data[i + 1] = bg[1];
        out.data[i + 2] = bg[2]; out.data[i + 3] = 255;
      }
    }
  };
  // 上排黑底、下排白底
  for (let y = 0; y < outH; y++) {
    for (let x = 0; x < outW; x++) {
      const i = (y * outW + x) * 4;
      const dark = y < gap + cell;
      out.data[i] = dark ? 0 : 255;
      out.data[i + 1] = dark ? 0 : 255;
      out.data[i + 2] = dark ? 0 : 255;
      out.data[i + 3] = 255;
    }
  }
  pngs.forEach((png, idx) => {
    for (let row = 0; row < 2; row++) {
      const ox = gap + idx * (cell + gap);
      const oy = gap + row * (cell + gap);
      for (let y = 0; y < cell; y++) {
        for (let x = 0; x < cell; x++) {
          const sx = Math.min(SIZE - 1, Math.floor(x / 2));
          const sy = Math.min(SIZE - 1, Math.floor(y / 2));
          const si = (sy * SIZE + sx) * 4;
          const a = png.data[si + 3] / 255;
          const di = ((oy + y) * outW + (ox + x)) * 4;
          for (let c = 0; c < 3; c++) {
            out.data[di + c] = Math.round(png.data[si + c] * a + out.data[di + c] * (1 - a));
          }
        }
      }
    }
  });
  return out;
}

const args = process.argv.slice(2);
if (args[0] === '--preview') {
  const names = args.slice(1).length ? args.slice(1) : ['A', 'B', 'C'];
  const pngs = names.map((n) => {
    if (!VARIANTS[n]) throw new Error('unknown variant ' + n);
    return VARIANTS[n]();
  });
  names.forEach((n, i) => save(pngs[i], path.join(ROOT, 'preview', `app-icon-${n}.png`)));
  save(contactSheet(pngs), path.join(ROOT, 'preview', `app-icon-compare.png`));
} else {
  save(variantD(), path.join(ROOT, 'src', 'common', 'logo-tiktik-round.png'));
}
