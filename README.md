<p align="center"><img src="src/common/logo-tiktik-round.png" width="88" alt="tiktik"></p>

# tiktik

> 每天的小习惯，到点提醒你。手机 + 小米穿戴设备的每日习惯提醒工具。

[English README](README.en.md) · [下载最新版本](https://github.com/Janlynzeng/tiktik/releases/latest)

当前版本：**手机 0.5.39** / **手环 0.4.371**

tiktik 是一个「每日习惯提醒」小工具：在手机上配置习惯和提醒时间，到点由 Android 手机提醒；配合小米穿戴设备上的 tiktik 手环端，可以把提醒同步到手腕，在表盘直接震动，并支持完成 / 稍后 / 跳过、习惯库、表盘自定义和排队提醒。

## 功能

**手机端（Android）**
- 习惯管理：添加 / 编辑 / 删除、一天多个提醒时段、按星期重复、按不同星期设置不同时间、单条启用 / 停用开关。
- 精确提醒：到点通知并拉起手环提醒页；手环未连接时手机本地通知仍会提醒，并可按设置显示常驻悬浮横幅与震动。
- 稍后：支持 5–60 分钟稍后的滑块调节（手环端与手机端悬浮横幅一致）。
- 提醒保护：未完成时可自动重复提醒；支持从手机端直接标记已完成 / 稍后 / 不再提醒。
- 统计：打卡日历 + 每个习惯的「当前连续 / 累计完成 / 最长连续」三栏统计。
- 权限与同步：应用内一键检查手机授权与手环授权、查看配置版本与送达状态、手动同步配置。
- 4 个页签：状态 / 习惯 / 统计 / 设置；状态页 tiktik 字标支持拖动并带 Q 弹回弹效果。
- 应用内更新：每次打开自动检查 GitHub Releases 上的新版本；有新版本时状态页 tiktik 字标会像闹钟一样弹跳，轻点打开更新弹窗查看更新说明，并可下载手机 APK（调起系统安装）或手环 rpk（保存到 Downloads 后用 AstroBox 安装）；支持「忽略此版本」；设置页底部有手动「检查更新」入口。
- 无需注册账号，习惯数据保存在本机；应用检查更新时会访问 GitHub Releases API，内置的匿名安装统计端点仍是占位地址，不会发出安装统计请求。

**手环端（Xiaomi Vela 快应用）**
- 表盘：显示时间 / 日期、当前提醒（以及排队提醒最多 3 条 + 「还有 N 条」列表），字体 / 字号 / 行距 / 日期位置 / 色带可自定义。
- 提醒手势：下拉拉满按住画圈完成；上拉松手进入稍后调节层（5–60 分钟）；上拉拉满按住 2 秒跳过；下拉完成 / 上拉稍后 / 跳过都会同步回手机。
- 习惯库：左右滑动进入，长按提前完成，自动排序为「待完成 → 已完成 → 今天不提醒」，今日已跳过显示「今日已跳过」。
- 离线可用：手环本地记录完成 / 稍后 / 跳过，断线重连后补发；手环端不联网，配置由手机通过穿戴 SDK 同步。
- 防误触：区分上下拉 / 横滑 / 点按；退出闸、队列切换、权限页与设置页同步。

## 兼容性

- **手机端**：Android 8.0（API 26）及以上；已适配 Android 15 edge-to-edge 与国产 ROM 权限引导。
- **手环端**：目前**仅支持并在小米手环 11 上使用**（开发与测试设备代号 `PLB110`）；需要在手机上安装并登录「小米运动健康」且已连接手环。
- 手机端与手环端通过小米穿戴 SDK 通信，需要**包名和签名证书匹配**；仅安装 APK 也可作为纯手机提醒使用。

## 下载与安装

到 **[Releases](https://github.com/Janlynzeng/tiktik/releases/latest)** 下载：

| 文件 | 说明 |
| --- | --- |
| `tiktik-phone-0.5.39.apk` | 手机端安装包（Android 8.0+） |
| `tiktik-band-0.4.371.rpk`（未随 0.5.39 更新，见 [v0.5.38 Release](https://github.com/Janlynzeng/tiktik/releases/tag/v0.5.38)） | 手环端安装包（Xiaomi Vela 快应用） |

### 手机端安装
1. 在 Android 手机上打开上面的 APK 安装（需允许「安装未知来源应用」）。
2. 打开 tiktik，按引导授予需要的权限：
   - **通知**：到点提醒；
   - **精确闹钟**：准点响铃，不被系统延后；
   - **电池优化 / 自启动**：「电池优化」设为不限制，并在系统设置里允许自启动 / 后台运行（ColorOS 等系统需要允许「自启动」才能在看门狗机制下自动恢复后台服务）；
   - **显示在其他应用上层（悬浮横幅）**：手环离线时显示常驻提醒横幅；
   - **全屏通知（锁屏亮屏）**：锁屏 / 息屏时亮屏显示提醒；
   - **手环权限**（设备管理 / 手环通知）：连接手环时由 App 引导授予。
3. 需要手环联动时：确认「小米运动健康」已连接手环 → 在 tiktik 状态页点「连接手环」→ 按提示授权 → 点「手动同步配置到手环」。

### 手环端安装
手环端是 `.rpk` 快应用包，**目前只能在小米手环 11 上使用**，需要通过开源工具 **[AstroBox](https://github.com/AstralSightStudios/AstroBox-NG)**（[Releases 下载](https://github.com/AstralSightStudios/AstroBox-NG/releases)，以 AGPL-3.0 开源）安装：
1. 在手机或电脑上安装 AstroBox（Android APK 以及 Windows / macOS / Linux 版本可从 Releases 下载；官网：<https://astrobox.online>）；
2. 按 AstroBox 的指引开启手环的蓝牙调试并连接手环（保持「小米运动健康」与手环已连接）；
3. 在 AstroBox 中选择本地安装，选取下载的 `tiktik-band-0.4.371.rpk` 安装。

> 手环端目前仅支持小米手环 11；其他设备暂未适配。安装第三方快应用需要设备支持并开启相应调试功能；如果无法安装，手机端仍可独立使用提醒功能。手环端没有联网能力，安装后由手机通过穿戴 SDK 下发配置。

## 使用提示

- 手环提醒页：下拉到底按住约 1.3 秒画满圆环 = 完成；上拉松手 = 稍后（可拖到 5/10/20/30/40/50/60 分钟）；上拉到底按住 2 秒画满圆环 = 跳过。
- 手环离线时在手机上点「稍后」会排队，手环端联网后按 `until` 时间补弹，不会早响或漏响。
- 统计页左右滑动可在「打卡日历 / 习惯统计」之间切换。

## 从源码构建

### 环境要求
- **手机端**：JDK 17、Android SDK Platform 35、Gradle Wrapper（仓库自带 `gradlew`）。
- **手环端**：Node.js、`npm`、`aiot-toolkit`（`npm install` 自动安装）。

### 手机端
```bash
cd phone-app
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk（使用本机自动生成的调试签名）
```
- 公开仓库不包含签名密钥。`assembleDebug` 会自动使用本机调试签名，可直接安装测试。
- `./gradlew assembleRelease` 生成未签名 release 包；如需签名发布，请自备 keystore 并在 `phone-app/app/build.gradle.kts` 中配置签名。
- 依赖的小米穿戴 SDK `xms-wearable-lib_1.4_release.aar` 已放在 `phone-app/app/libs/`，详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。
- 如需让手机端与手环端互通，两端需要使用配套的包名和一致的签名证书。Releases 中预编译的 APK 与 rpk 已使用配套证书签名，可直接配合使用；若从源码自行构建，请为两端使用同一套自己的签名证书（公开仓库不提供证书）。

### 手环端
打包配置见 `quickapp.config.js`，使用 production 压缩模式（手环对单个脚本与安装包大小有硬上限，压缩后的 rpk 约 64–85 KB；请不要改回未压缩的 debug 构建，否则安装时手环可能直接重启）。

```bash
npm install
# 先准备自己的 Vela 调试签名文件（仓库不分发证书）：
#   sign/debug/private.pem
#   sign/debug/certificate.pem
npm run build
# 产物：dist/com.tickoff.app.debug.<版本>.rpk
```
- `sign/` 已被 `.gitignore` 忽略，请放入自己的签名证书或使用 Vela 开发工具生成的调试证书。
- 安装前建议检查 `build/pages/focus/focus.js`（建议 < 300 KB）与 `dist/*.rpk`（建议 < 90 KB）。

## 目录结构

```
phone-app/               Android 手机端工程（Kotlin，单 Activity）
  app/src/main/          源码与资源（含小米穿戴 SDK AAR 在 app/libs/）
src/                     Xiaomi Vela 手环端快应用源码
tools/                   图标 / 字标 / 手环图形资源生成脚本
licenses/                第三方字体许可证
quickapp.config.js       手环端构建与签名配置
package.json             手环端构建脚本
THIRD_PARTY_NOTICES.md   第三方组件与商标说明
README.md                中文说明（本文件）
README.en.md             English README
LICENSE                  MIT 许可证
```

## 常见问题

**Q：只装手机 APK 能用吗？**
可以，纯手机提醒 + 通知 + 悬浮横幅 / 震动都可用；手环联动需要额外安装手环端 rpk 并配对。

**Q：为什么手环端装不上？**
手环端目前仅支持小米手环 11，其他型号暂不可用；在小米手环 11 上需要通过 [AstroBox](https://github.com/AstralSightStudios/AstroBox-NG) 安装，并开启蓝牙调试 / 允许安装第三方快应用。

**Q：手机收不到提醒？**
请在设置 → 权限检查中确认通知、精确闹钟、电池优化、自启动（以及悬浮窗 / 全屏通知）均已开启；部分 ColorOS / MIUI / 华为系统还需要在系统管家 / 电池设置中手动允许后台运行。

**Q：手机与手环不同步 / 连不上？**
确认「小米运动健康」已连接手环；两端包名均为 `com.tickoff.app` 且签名一致；可先在状态页点「手动同步配置到手环」。

## 许可

本项目自身代码采用 [MIT License](LICENSE) 开源。
第三方组件（小米穿戴 SDK、字体等）不受 MIT 许可覆盖，详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。

本项目与小米集团无关联；Xiaomi、小米手环、小米运动健康等商标归其权利人所有。
