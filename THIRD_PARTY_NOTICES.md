# Third-Party Notices / 第三方组件说明

本项目自身代码以 MIT 许可证发布（见 `LICENSE`）。以下第三方组件**不属于** MIT 许可范围，其版权归各自权利人所有。

## 1. 小米穿戴 SDK（`phone-app/app/libs/xms-wearable-lib_1.4_release.aar`）

- 包名：`com.xiaomi.xms.wearable`（包含 `classes.jar`、AIDL 接口、`AndroidManifest.xml` 等，约 100 KB）
- 用途：手机端通过小米穿戴 SDK 连接、发现穿戴设备，收发消息与查询权限。
- 版权：归小米 / 原权利人所有。
- 许可说明：该 AAR 文件内部**未附带** LICENSE、NOTICE 或其它许可文本，本项目无法确认其再分发条款；此处按原样（as-is）随源码提供，仅供构建本项目使用。
- 该 AAR 不是 MIT 许可的一部分，你对其使用、复制、再分发需自行遵守原权利人的条款。
- 如权利人认为此处分发不妥，请通过 GitHub Issues 联系移除。

说明：构建出的手机 APK 中同样包含该 SDK 的编译产物。

## 2. 字体文件

手环端及手机端使用的字体文件遵循各自的许可，许可全文位于 `licenses/`：

- Chillax — `licenses/Chillax-FFL.txt`
- Pally — `licenses/Pally-FFL.txt`
- Outfit — `licenses/OFL-Outfit.txt`
- Space Grotesk — `licenses/OFL-SpaceGrotesk.txt`

## 3. 构建工具与依赖（未随仓库分发）

- AndroidX（`core-ktx`、`appcompat`）：通过 Gradle 从 Maven 拉取，遵循 Apache License 2.0。
- `aiot-toolkit`、`@aiot-toolkit/jsc`：通过 npm 安装，遵循其各自许可。

## 4. 商标声明

tiktik / Tickoff 与小米、小米手环、小米运动健康无关联。Xiaomi、小米手环、小米运动健康等名称与标识归小米集团所有，本项目仅为兼容该生态而使用相关接口。
