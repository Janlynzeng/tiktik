<p align="center"><img src="src/common/logo-tiktik-round.png" width="88" alt="tiktik"></p>

# tiktik

> Small daily habits, right on time. A recurring habit reminder for Android phones and Xiaomi wearables.

[中文说明](README.md) · [Download latest release](https://github.com/Janlynzeng/tiktik/releases/latest)

Current version: **Phone 0.5.39** / **Band 0.4.371**

tiktik is a daily habit reminder: configure habits and reminder times on your Android phone, and get reminded on time. Paired with the tiktik quick app on a Xiaomi wearable, reminders are synced to your wrist, vibrate directly on the watch face, and support Done / Snooze / Skip, a habit library, watch-face customization, and queued reminders.

## Features

**Phone app (Android)**
- Habit management: add / edit / delete, multiple reminder times per day, weekday repetition, different times per weekday, per-habit enable switch.
- Precise reminders: local notification plus launch of the band reminder screen; works without the band, with optional persistent top banner and vibration on the phone.
- Snooze: 5–60 minute snooze with a draggable slider (both on the band and in the phone banner).
- Reminder protection: automatic repeat while a reminder is unhandled; Done / Snooze / Don't remind from the phone.
- Stats: check-in calendar plus per-habit metrics (current streak / total completed / longest streak).
- Permissions & sync: in-app checks for phone and band permissions, config version and delivery status, manual sync.
- 4 tabs: Status / Habits / Stats / Settings. The tiktik wordmark on the Status page is draggable with a bouncy spring-back animation.
- In-app updates: checks GitHub Releases for a new version on launch; when one is available the tiktik wordmark on the Status page bounces like an alarm, and tapping it opens a bottom-sheet with release notes and download options for the phone APK (system installer) and band rpk (saved to Downloads for AstroBox). Supports "Ignore this version" and a manual "Check for updates" entry at the bottom of Settings.
- No account required; habit data stays on the device. Update checks access the GitHub Releases API; the built-in anonymous install-counter endpoint is still a placeholder and sends no install-statistics requests.

**Band app (Xiaomi Vela quick app)**
- Watch face: time / date, current reminder (plus up to 3 queued reminders and a "more" list), customizable font / size / line spacing / date position / band color.
- Gestures: pull down fully and hold to fill the ring = Done; pull up and release = Snooze (5–60 min); pull up fully and hold 2 s = Skip. All sync back to the phone.
- Habit library: swipe left/right to enter; long-press to complete early; sorted as Due → Completed → Not today; skipped items show "Skipped today".
- Offline queue: Done / Snooze / Skip are recorded locally and sent when reconnected. The band app itself has no network access; configuration is pushed by the phone via the wearable SDK.
- Mis-touch guards for pull gestures, horizontal swipes, taps, exit gate, queue switching, permission page and settings sync.

## Compatibility

- **Phone app**: Android 8.0 (API 26) and above; adapted for Android 15 edge-to-edge and common Chinese ROM permission flows.
- **Band app**: currently **only works on Xiaomi Smart Band 11** (development and test device codename `PLB110`). Requires the Xiaomi Mi Fitness ("小米运动健康") app paired with the band.
- Phone and band communicate through the Xiaomi wearable SDK and require a matching package name and signing certificate. The phone APK also works standalone as a phone-only reminder.

## Download & Install

Download from **[Releases](https://github.com/Janlynzeng/tiktik/releases/latest)**:

| File | Description |
| --- | --- |
| `tiktik-phone-0.5.39.apk` | Android phone app (Android 8.0+) |
| `tiktik-band-0.4.371.rpk` (unchanged in 0.5.39; see [v0.5.38 Release](https://github.com/Janlynzeng/tiktik/releases/tag/v0.5.38)) | Xiaomi Vela quick app for the band |

### Phone app
1. Install the APK on your Android phone (allow installing apps from unknown sources).
2. Open tiktik and grant permissions as prompted:
   - **Notifications**: reminder alerts;
   - **Exact alarms**: fire reminders on time;
   - **Battery optimization / Autostart**: set battery optimization to unrestricted and allow autostart / background running (ColorOS and similar ROMs need autostart enabled for the service watchdog to recover the background service);
   - **Display over other apps (floating banner)**: persistent reminder banner when the band is offline;
   - **Full-screen notifications**: turn on the screen on the lock screen when a reminder fires;
   - **Band permissions** (device admin / band notifications): prompted when connecting the band.
3. To pair with the band: make sure Mi Fitness is connected to the band → tap "连接手环" (Connect band) on the Status page → grant permissions → tap "手动同步配置到手环" (Sync config to band).

### Band app
The band app is an `.rpk` quick app package. **It currently only works on Xiaomi Smart Band 11** and needs to be installed with the open-source tool **[AstroBox](https://github.com/AstralSightStudios/AstroBox-NG)** ([Releases](https://github.com/AstralSightStudios/AstroBox-NG/releases), licensed under AGPL-3.0):
1. Install AstroBox on your phone or computer (Android APK, Windows, macOS and Linux builds are available from Releases; website: <https://astrobox.online>);
2. Follow AstroBox's instructions to enable Bluetooth debugging on the band and connect it (keep the band connected in Mi Fitness);
3. Use AstroBox's local install option to install the downloaded `tiktik-band-0.4.371.rpk`.

> The band app currently only supports Xiaomi Smart Band 11; other devices are not yet supported. Installing third-party quick apps requires device support and the corresponding debugging feature to be enabled. If it cannot be installed, the phone app still works as a standalone reminder. The band app has no network access and receives configuration from the phone through the wearable SDK.

## Tips

- Band reminder screen: pull down fully and hold ~1.3 s until the ring fills = Done; pull up and release = Snooze (choose 5/10/20/30/40/50/60 min); pull up fully and hold 2 s = Skip.
- If the band is offline when you tap Snooze on the phone, the snooze is queued and fires at the original `until` time when the band reconnects.
- Swipe left/right on the Stats page to switch between Check-in calendar and Habit stats.

## Build from Source

### Requirements
- **Phone**: JDK 17, Android SDK Platform 35, Gradle Wrapper (bundled as `gradlew`).
- **Band**: Node.js, `npm`, `aiot-toolkit` (installed via `npm install`).

### Phone app
```bash
cd phone-app
./gradlew assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk (signed with the local debug key)
```
- Signing keys are not included in this repository. `assembleDebug` uses the automatically generated local debug key, which is directly installable for testing.
- `./gradlew assembleRelease` produces an unsigned release APK; configure your own keystore in `phone-app/app/build.gradle.kts` if you need a signed release.
- The Xiaomi wearable SDK `xms-wearable-lib_1.4_release.aar` is bundled under `phone-app/app/libs/`; see [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
- For phone ↔ band communication, both apps must use the same package name and matching certificates. The prebuilt APK and rpk in Releases are already signed with a matching pair and work together; if you build from source, sign both ends with your own matching certificates (certificates are not included in this repository).

### Band app
Build configuration is in `quickapp.config.js`. It uses production minification (the band enforces hard limits on single script and package size; the minified rpk is ~64–85 KB). Do not switch back to the uncompressed debug build, or the band may reboot during installation.

```bash
npm install
# Prepare your own Vela debug signing files first (certificates are NOT included):
#   sign/debug/private.pem
#   sign/debug/certificate.pem
npm run build
# Output: dist/com.tickoff.app.debug.<version>.rpk
```
- `sign/` is ignored by `.gitignore`; place your own certificates there or use certificates generated by the Vela development tools.
- Before installing, check `build/pages/focus/focus.js` (recommended < 300 KB) and `dist/*.rpk` (recommended < 90 KB).

## Repository Layout

```
phone-app/              Android phone project (Kotlin, single Activity)
  app/src/main/         Source & resources (wearable SDK AAR under app/libs/)
src/                    Xiaomi Vela quick app source for the band
tools/                  Icon / wordmark / band graphic generation scripts
licenses/               Third-party font licenses
quickapp.config.js      Band build & signing config
package.json            Band build scripts
THIRD_PARTY_NOTICES.md  Third-party components & trademark notice
README.md               Chinese README
README.en.md            English README (this file)
LICENSE                 MIT License
```

## FAQ

**Can I use only the phone APK?**
Yes — phone notifications, banner and vibration all work on their own. Band integration requires installing the band rpk as well and pairing.

**Why can't I install the band rpk?**
The band app currently only supports Xiaomi Smart Band 11 and is not available on other models yet; on Xiaomi Smart Band 11, install it via [AstroBox](https://github.com/AstralSightStudios/AstroBox-NG) with Bluetooth debugging / third-party quick apps enabled.

**I don't get reminders on the phone.**
Open Settings → permission check and make sure notifications, exact alarms, battery optimization and autostart (plus overlay / full-screen notification) are enabled. Some ColorOS / MIUI / Huawei ROMs also require manually allowing background running in the system battery settings.

**Phone and band don't sync / won't connect.**
Make sure Mi Fitness is connected to the band; both apps use package `com.tickoff.app` and must share the same signing certificate. Try "手动同步配置到手环" (manual sync) on the Status page.

## License

The project's own code is released under the [MIT License](LICENSE).
Third-party components (Xiaomi wearable SDK, fonts, etc.) are NOT covered by MIT; see [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

This project is not affiliated with Xiaomi. Xiaomi, Mi Band, and Mi Fitness are trademarks of their respective owners.
