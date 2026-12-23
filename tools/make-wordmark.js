#!/usr/bin/env node
/*
 * 手机端状态页字标（wordmark）资源生成脚本。
 *
 * 源图：tools/wordmark-source.jpg（2048×2048，白底黑字 "tiktik"）
 * 输出：phone-app/app/src/main/res/drawable-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/logo_tiktik_wordmark.png
 *
 * 做法：
 *   1. 用 macOS 自带 sips 把 JPG 转成 PNG（pngjs 不能直接读 JPG）。
 *   2. 按亮度检出墨迹包围盒（白底 ≈ 255，墨迹 ≈ 10）。
 *   3. 找出「tik」两组之间最窄的那个字距（源图里只有 29px，比组内字距都小），
 *      在中点插入 GAP_EXTRA_DP 对应的透明列，把两组拉开。
 *   4. 每个输出像素做区域平均（box filter）降采样，得到平滑的 alpha 通道。
 *   5. 颜色统一为 App 文字色 #0A0A0A，背景透明。
 *
 * 显示尺寸：墨迹高 40dp，组内间距保持原样，两组之间额外加宽 8dp。
 *
 * 用法：
 *   node tools/make-wordmark.js
 */
const fs = require('fs');
const path = require('path');
const os = require('os');
const { execFileSync } = require('child_process');
const { PNG } = require('pngjs');

const ROOT = path.dirname(__dirname);
const SRC_JPG = path.join(__dirname, 'wordmark-source.jpg');
const RES = path.join(ROOT, 'phone-app/app/src/main/res');

const INK_RGB = [10, 10, 10]; // #0A0A0A
const DISPLAY_H_DP = 40;
const GAP_EXTRA_DP = 8; // 「tik」两组之间额外加宽

const DENSITIES = [
  { name: 'mdpi', scale: 1 },
  { name: 'hdpi', scale: 1.5 },
  { name: 'xhdpi', scale: 2 },
  { name: 'xxhdpi', scale: 3 },
  { name: 'xxxhdpi', scale: 4 },
];

function loadSource() {
  const tmp = path.join(os.tmpdir(), `tickoff-wordmark-${process.pid}.png`);
  execFileSync('sips', ['-s', 'format', 'png', SRC_JPG, '--out', tmp], {
    stdio: 'ignore',
  });
  const png = PNG.sync.read(fs.readFileSync(tmp));
  fs.unlinkSync(tmp);
  return png;
}

// 白底黑字 → 墨迹 alpha：lum ≤ 40 视为实心，lum ≥ 240 视为全透明
function alphaAt(data, i) {
  const lum = 0.2126 * data[i] + 0.7152 * data[i + 1] + 0.0722 * data[i + 2];
  if (lum >= 240) return 0;
  if (lum <= 40) return 255;
  return Math.round(((240 - lum) / 200) * 255);
}

function findInkBox(png) {
  const { width, height, data } = png;
  let minX = width;
  let minY = height;
  let maxX = -1;
  let maxY = -1;
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const i = (y * width + x) * 4;
      if (alphaAt(data, i) > 8) {
        if (x < minX) minX = x;
        if (x > maxX) maxX = x;
        if (y < minY) minY = y;
        if (y > maxY) maxY = y;
      }
    }
  }
  if (maxX < 0) throw new Error('源图里没有找到墨迹');
  return { x: minX, y: minY, w: maxX - minX + 1, h: maxY - minY + 1 };
}

// 逐列找墨迹段，返回每个字母的 [start, end]
function columnRuns(png, box) {
  const { width, data } = png;
  const runs = [];
  let start = -1;
  for (let x = box.x; x < box.x + box.w; x++) {
    let has = false;
    for (let y = box.y; y < box.y + box.h; y++) {
      if (alphaAt(data, (y * width + x) * 4) > 8) {
        has = true;
        break;
      }
    }
    if (has && start < 0) start = x;
    if (!has && start >= 0) {
      runs.push([start, x - 1]);
      start = -1;
    }
  }
  if (start >= 0) runs.push([start, box.x + box.w - 1]);
  return runs;
}

// 「tik」两组之间的空隙：源图里最窄的那个字距
function findWordSplit(runs) {
  let best = null;
  for (let i = 1; i < runs.length; i++) {
    const gap = runs[i][0] - runs[i - 1][1] - 1;
    if (!best || gap < best.gap) {
      best = { gap, split: Math.round((runs[i - 1][1] + runs[i][0]) / 2) };
    }
  }
  if (!best) throw new Error('没有找到两组之间的空隙');
  return best;
}

// 在源分辨率下插入透明列（两组之间额外加宽）
function buildExtendedAlpha(png, box, split, extraSrc) {
  const { width, data } = png;
  const leftLen = split - box.x;
  const rightLen = box.x + box.w - split;
  const extW = leftLen + extraSrc + rightLen;
  const alpha = Buffer.alloc(extW * box.h);
  for (let y = 0; y < box.h; y++) {
    const sy = box.y + y;
    for (let x = 0; x < extW; x++) {
      let sx;
      if (x < leftLen) sx = box.x + x;
      else if (x < leftLen + extraSrc) continue; // 插入的透明列
      else sx = box.x + (x - extraSrc);
      alpha[y * extW + x] = alphaAt(data, (sy * width + sx) * 4);
    }
  }
  return { alpha, w: extW, h: box.h };
}

// 区域平均降采样（box filter），alpha 平滑，RGB 固定为 INK_RGB
function resizeAlpha(ext, dstW, dstH) {
  const { alpha, w: extW, h: extH } = ext;
  const out = Buffer.alloc(dstW * dstH);
  const sx = extW / dstW;
  const sy = extH / dstH;
  for (let dy = 0; dy < dstH; dy++) {
    const y0 = dy * sy;
    const y1 = y0 + sy;
    const iy0 = Math.floor(y0);
    const iy1 = Math.min(extH, Math.ceil(y1));
    for (let dx = 0; dx < dstW; dx++) {
      const x0 = dx * sx;
      const x1 = x0 + sx;
      const ix0 = Math.floor(x0);
      const ix1 = Math.min(extW, Math.ceil(x1));
      let sum = 0;
      let area = 0;
      for (let y = iy0; y < iy1; y++) {
        const wy = Math.min(y + 1, y1) - Math.max(y, y0);
        if (wy <= 0) continue;
        for (let x = ix0; x < ix1; x++) {
          const wx = Math.min(x + 1, x1) - Math.max(x, x0);
          if (wx <= 0) continue;
          const w = wx * wy;
          sum += alpha[y * extW + x] * w;
          area += w;
        }
      }
      let a = area > 0 ? Math.round(sum / area) : 0;
      if (a < 4) a = 0; // 压掉 JPEG 噪点
      out[dy * dstW + dx] = a;
    }
  }
  return out;
}

function writePng(alpha, w, h, file) {
  const png = new PNG({ width: w, height: h });
  for (let i = 0; i < w * h; i++) {
    const o = i * 4;
    png.data[o] = INK_RGB[0];
    png.data[o + 1] = INK_RGB[1];
    png.data[o + 2] = INK_RGB[2];
    png.data[o + 3] = alpha[i];
  }
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, PNG.sync.write(png));
  console.log(`${path.relative(ROOT, file)}  ${w}×${h}  ${fs.statSync(file).size} B`);
}

const src = loadSource();
const box = findInkBox(src);
const runs = columnRuns(src, box);
const { gap, split } = findWordSplit(runs);
const extraSrc = Math.round((GAP_EXTRA_DP * box.h) / DISPLAY_H_DP);
console.log('墨迹包围盒:', box, '比例', (box.w / box.h).toFixed(4));
console.log(`两组空隙 ${gap}px，分割点 ${split}，额外加宽 ${GAP_EXTRA_DP}dp = ${extraSrc}px`);

const ext = buildExtendedAlpha(src, box, split, extraSrc);
const extAspect = ext.w / ext.h;

for (const { name, scale } of DENSITIES) {
  const h = Math.round(DISPLAY_H_DP * scale);
  const w = Math.max(1, Math.round(h * extAspect));
  const alpha = resizeAlpha(ext, w, h);
  writePng(alpha, w, h, path.join(RES, `drawable-${name}`, 'logo_tiktik_wordmark.png'));
}
