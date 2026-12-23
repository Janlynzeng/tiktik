#!/usr/bin/env node
/*
 * 0.4.231 起：表盘卡片上下两条接缝的黑色“肚皮”合成一张图。
 *
 * 为什么要合成一张：0.4.226/0.4.229 实测过，这个固件在内容层之外
 * 只画「第一个 belly 层的第一张图」——两个兄弟层、或一个层里两张图，
 * 底部那份永远不会渲染。0.4.230 用「一个层 + 一张图」放红块验证通过，
 * 所以这里把顶部和底部都烘进同一张 PNG。
 *
 * 几何（和 focus.ux / tools/make-seam-concentric.js 完全一致）：
 *   屏幕 212×520；大弧圆心 (106, 400)，外沿半径 120。
 *   同心半径 R = 120 + 12 = 132。
 *   B(x) = 400 + sqrt(R² - (x-106)²)     卡片底边（y 越大越靠下）
 *   T(x) = 520 - B(x)                     卡片顶边（上下镜像）
 *
 * 图 212×548（2× 输出 424×1096），对应 .seam-belly 盒子 top -16 / 高 548，
 * 即内容坐标 -16..532：
 *   顶部 0..56px（设备像素）= top-belly.png 的逐字节复制：
 *       内容坐标 -16..12，T(x) 以下涂黑（可见段是内容层顶边以上的 12px）。
 *   底部从设备像素 1056 开始 = 内容坐标 512..532：
 *       B(x) 以上涂黑，只在中段（B>520）可见，即底边向下鼓 12px。
 *   中间整段透明。
 *
 * 顶部为什么必须逐字节复制：用户要求顶部视觉和实现都不能动。直接读
 * top-belly.png 拷贝像素，而不是用同一套公式重画，保证顶部一个字节不差。
 *
 * 用法：node tools/make-seam-belly.js
 *
 * 0.4.232：输出文件名从 belly-test.png 改成 seam-belly.png。0.4.231 换上
 * 黑色弧后实机仍显示 0.4.230 的红块，怀疑固件按资源路径缓存了同名图，
 * 换名强制重新加载。像素内容与 0.4.231 完全一致。
 */
const fs = require('fs');
const path = require('path');
const { PNG } = require('pngjs');

const ROOT = path.dirname(__dirname);
const W = 212;          // 逻辑宽
const CX = 106;
const CY = 400;
const R_ARC = 120;      // 大弧外沿
const D = 12;           // 同心间距
const R = R_ARC + D;    // 132
const SCALE = 2;        // 2× 资源
const SS = 4;           // 每像素每轴采样数

const BOX_TOP = -16;    // .seam-belly 的 top
const H = 548;          // .seam-belly 的 height
const BOTTOM_TOP = 512; // 底部黑区起始（内容坐标）
const BOTTOM_H = 20;    // 内容坐标 512..532

const DEV_W = W * SCALE;
const DEV_H = H * SCALE;

const bottomBoundary = (x) => CY + Math.sqrt(Math.max(0, R * R - (x - CX) ** 2));

// 顶部：直接读现有的 top-belly.png，逐字节复制（保证顶部零变化）。
const topBelly = PNG.sync.read(fs.readFileSync(path.join(ROOT, 'src', 'common', 'top-belly.png')));
if (topBelly.width !== DEV_W || topBelly.height !== 56) {
  throw new Error(`top-belly.png 尺寸异常：${topBelly.width}x${topBelly.height}，期望 ${DEV_W}x56`);
}
const topRows = topBelly.height;

const png = new PNG({ width: DEV_W, height: DEV_H });

// 全透明打底（PNG 缓冲区默认就是 0，这里显式写一遍避免依赖默认值）。
png.data.fill(0);

// 1) 顶部逐字节拷贝。
png.data.set(topBelly.data, 0);

// 2) 底部：内容坐标 512..532 里，B(x) 以上涂黑。
const py0 = (BOTTOM_TOP - BOX_TOP) * SCALE;      // 1056
const py1 = py0 + BOTTOM_H * SCALE;              // 1096
for (let py = py0; py < py1; py++) {
  for (let px = 0; px < DEV_W; px++) {
    let hits = 0;
    for (let sy = 0; sy < SS; sy++) {
      for (let sx = 0; sx < SS; sx++) {
        const lx = (px + (sx + 0.5) / SS) / SCALE;
        // 设备像素 → 内容坐标（盒子 top = -16）
        const cy = (py + (sy + 0.5) / SS) / SCALE + BOX_TOP;
        if (cy < bottomBoundary(lx)) hits++;
      }
    }
    if (hits === 0) continue;
    const i = (py * DEV_W + px) * 4;
    png.data[i] = 0;
    png.data[i + 1] = 0;
    png.data[i + 2] = 0;
    png.data[i + 3] = Math.round((hits / (SS * SS)) * 255);
  }
}

const out = path.join(ROOT, 'src', 'common', 'seam-belly.png');
fs.writeFileSync(out, PNG.sync.write(png));
console.log('seam-belly.png', `${png.width}x${png.height}`, fs.statSync(out).size, 'B');
console.log(`顶部逐字节复制 top-belly.png 的 ${topRows} 行；底部黑区内容坐标 ${BOTTOM_TOP}..${BOTTOM_TOP + BOTTOM_H}`);
