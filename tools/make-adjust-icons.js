#!/usr/bin/env node
/*
 * 0.4.235：稍后时长调节界面的图标。
 * 0.4.236：加了「轨道 + 6 条档位刻度」的尺子图。
 * 0.4.237：轨道加粗到 12px、滑块放大到 32px，刻度改成轨道里的 6 个白点。
 * 0.4.238：轨道 16px、滑块 40px、白点 10px，确认按钮 56px。三张图全部
 *          换新文件名 —— 这个固件按资源路径缓存图片，同名换内容不生效。
 * 0.4.244：两个白圆四周各加 2px 透明留白（滑块 40→44 盒、确认 56→60 盒）。
 *          原因：白圆原先正好内切在贴图边缘，这个固件把 3× 缩到 1× 时会
 *          丢掉最外一行/一列的半透明像素 —— 实机表现为确认按钮底部被水平
 *          线切平、滑块右边被竖直线切掉。留白后圆的抗锯齿边缘完全落在
 *          贴图内部，怎么裁最外一行都碰不到圆。视觉直径和位置都不变。
 *
 * 为什么预生成：
 *   - 白色圆滑块和「白圆 + 黑勾」确认按钮都需要精确的圆形和勾形；
 *     本固件的大尺寸 border-radius / 字形居中都没有验证过，画进 PNG
 *     最稳，也符合项目里图标一律预生成的约定。
 *   - 6 个白点如果各用一个静态 div，会让编译产物多几 KB；画进轨道图
 *     只占一个 <image> 节点，对这个固件的体积限制更划算。
 *
 *   adjust-knob-44.png     44×44 逻辑盒（3× 132×132），中间 40px 白圆
 *   adjust-confirm-60.png  60×60 逻辑盒（3× 180×180），中间 56px 白圆 + 黑勾
 *   adjust-rail-16-7.png   16×260 逻辑（3× 48×780）中灰轨道 + 7 个白点
 *
 * 几何（和 focus.ux 顶部 ADJUST_* 常量同步）：
 *   轨道 16×260，屏幕 x=98..114、y=125..385；滑块视觉直径 40px，行程 220px。
 *   白点 10px，中心在滑块中心的 7 个档位位置，局部 y=20 / 56.667 / 93.333 /
 *   130 / 166.667 / 203.333 / 240（从上到下依次是 60 / 50 / 40 / 30 / 20 / 10 / 5 分钟）。
 *
 * 用法：node tools/make-adjust-icons.js
 */
const fs = require('fs');
const path = require('path');
const { PNG } = require('pngjs');

const ROOT = path.dirname(__dirname);
const SCALE = 3;          // 3× 资源
const SS = 8;             // 超采样倍数（抗锯齿）
const ALPHA_LEVELS = 16;  // 量化 alpha，省 rpk
const PAD = 2;            // 白圆四周的透明留白（逻辑 px）

function dist(ax, ay, bx, by) {
  return Math.sqrt((ax - bx) ** 2 + (ay - by) ** 2);
}

// 点到线段的距离，用来画有圆头的勾。
function distToSegment(px, py, ax, ay, bx, by) {
  const dx = bx - ax;
  const dy = by - ay;
  const len2 = dx * dx + dy * dy;
  let t = len2 > 0 ? ((px - ax) * dx + (py - ay) * dy) / len2 : 0;
  if (t < 0) t = 0;
  if (t > 1) t = 1;
  return dist(px, py, ax + dx * t, ay + dy * t);
}

// size = 白圆直径；pad = 四周透明留白；盒子 = size + 2*pad。
function renderCircle(size, pad, drawCheck) {
  const box = size + pad * 2;
  const pw = box * SCALE;
  const ph = box * SCALE;
  const png = new PNG({ width: pw, height: ph });
  const cx = box / 2;
  const cy = box / 2;
  const r = size / 2;
  // 勾的折线按 44×44 的按钮盒标定，其他尺寸等比缩放，再整体平移 pad。
  const k = size / 44;
  const check = [
    [pad + 13.5 * k, pad + 22.5 * k],
    [pad + 19.5 * k, pad + 28.5 * k],
    [pad + 31.0 * k, pad + 15.5 * k]
  ];
  const half = 2.0 * k;
  const samples = SS * SS;

  for (let py = 0; py < ph; py++) {
    for (let px = 0; px < pw; px++) {
      let inCircle = 0;
      let inCheck = 0;
      for (let sy = 0; sy < SS; sy++) {
        for (let sx = 0; sx < SS; sx++) {
          const lx = (px + (sx + 0.5) / SS) / SCALE;
          const ly = (py + (sy + 0.5) / SS) / SCALE;
          if (dist(lx, ly, cx, cy) > r) continue;
          inCircle++;
          if (drawCheck) {
            let d = 1e9;
            for (let i = 0; i + 1 < check.length; i++) {
              const dd = distToSegment(
                lx, ly,
                check[i][0], check[i][1],
                check[i + 1][0], check[i + 1][1]
              );
              if (dd < d) d = dd;
            }
            if (d <= half) inCheck++;
          }
        }
      }
      const q = 255 / (ALPHA_LEVELS - 1);
      const a = Math.min(255, Math.round(
        Math.round((inCircle / samples) * 255) / q
      ) * q);
      const black = inCircle > 0 ? inCheck / inCircle : 0;
      const v = Math.round(255 * (1 - black));
      const i = (py * pw + px) * 4;
      png.data[i] = v;
      png.data[i + 1] = v;
      png.data[i + 2] = v;
      png.data[i + 3] = a;
    }
  }
  return png;
}

// 纵向灰轨道 + 6 个白色实心档位点。
// 轨道 16px 宽、两端半径 8（胶囊形）；白点 10px，中心在滑块中心的档位位置。
// 白点完全落在轨道内，所以 alpha 由轨道覆盖率决定，颜色按白点覆盖率在
// 灰 #8e8e93 和白色之间插值（抗锯齿）。
const RAIL_W = 16;
const RAIL_H = 260;
const RAIL_TRACK_R = 8;
const RAIL_DOT_R = 5;
const RAIL_DOT_CENTERS = [20, 56.667, 93.333, 130, 166.667, 203.333, 240];

function renderRail() {
  const pw = RAIL_W * SCALE;
  const ph = RAIL_H * SCALE;
  const png = new PNG({ width: pw, height: ph });
  const cx = RAIL_W / 2;
  const cy0 = RAIL_TRACK_R;
  const cy1 = RAIL_H - RAIL_TRACK_R;
  const samples = SS * SS;

  const inTrack = (lx, ly) => {
    const cy = Math.max(cy0, Math.min(cy1, ly));
    return Math.hypot(lx - cx, ly - cy) <= RAIL_TRACK_R;
  };
  const inDot = (lx, ly) => {
    for (let i = 0; i < RAIL_DOT_CENTERS.length; i++) {
      if (dist(lx, ly, cx, RAIL_DOT_CENTERS[i]) <= RAIL_DOT_R) return true;
    }
    return false;
  };

  for (let py = 0; py < ph; py++) {
    for (let px = 0; px < pw; px++) {
      let trackHits = 0;
      let dotHits = 0;
      for (let sy = 0; sy < SS; sy++) {
        for (let sx = 0; sx < SS; sx++) {
          const lx = (px + (sx + 0.5) / SS) / SCALE;
          const ly = (py + (sy + 0.5) / SS) / SCALE;
          if (!inTrack(lx, ly)) continue;
          trackHits++;
          if (inDot(lx, ly)) dotHits++;
        }
      }
      const q = 255 / (ALPHA_LEVELS - 1);
      const a = Math.min(255, Math.round(
        Math.round((trackHits / samples) * 255) / q
      ) * q);
      // 白点覆盖率；轨道内除白点外都是灰色。
      const white = trackHits > 0 ? dotHits / trackHits : 0;
      const i = (py * pw + px) * 4;
      png.data[i] = Math.round(142 + (255 - 142) * white);
      png.data[i + 1] = Math.round(142 + (255 - 142) * white);
      png.data[i + 2] = Math.round(147 + (255 - 147) * white);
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

// 旧版本的资源名从包里删掉，避免死资源继续占体积，也避免撞上固件的
// 「同名资源缓存」。
for (const old of [
  'adjust-thumb.png',
  'adjust-ruler.png',
  'adjust-knob.png',
  'adjust-rail.png',
  'adjust-confirm.png',
  'adjust-knob-40.png',
  'adjust-confirm-56.png',
  'adjust-rail-16.png'
]) {
  const p = path.join(ROOT, 'src', 'common', old);
  if (fs.existsSync(p)) {
    fs.unlinkSync(p);
    console.log('removed', old);
  }
}

save('adjust-knob-44.png', renderCircle(40, PAD, false));
save('adjust-confirm-60.png', renderCircle(56, PAD, true));
save('adjust-rail-16-7.png', renderRail());
