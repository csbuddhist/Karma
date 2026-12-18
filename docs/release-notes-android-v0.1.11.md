# English

Karma Android v0.1.11 is a **developer preview** that detects pictures on grayscale screens. It installs over v0.1.0–v0.1.10 and keeps the administrator password, rules, activity log, and detected images.

**Changes**

- Pictures without color are now cropped from the screenshot and checked on their own. This covers every picture on a grayscale screen (the system's color correction, bedtime mode, or a phone's black-and-white display) and black-and-white pictures on a normal screen. Before, an explicit picture in a web page could go undetected once the screen was gray.
- A picture that looks risky is checked a second time from a different view, and the average of both results counts, so that ordinary photos are closed less often. On a grayscale screen, photos of people in swimwear are still closed more often than in color. If an app was closed by mistake, the administrator can review the picture under Administrator → **Detected images**.

**User manual**

- The illustrated manual in Simplified Chinese is attached again: `karma-android-manual-zh.pdf` and `karma-android-manual-zh.html` (a single file; open it in a browser after downloading).

**Installation**

Download `Karma-android-v0.1.11.apk`, check it against `SHA256SUMS-android-v0.1.11.txt`, and open it on the phone. It is signed by the same certificate as earlier versions (SHA-256 `2b6e9836d496091e8607bbabf6b4f7dda856e656cddefa5f6d6adb1936129bd7`), so it installs as an update. On v0.1.4 and later, Status → Updates → "Check for updates now" installs it without the administrator password; on v0.1.3, use Administrator → Updates. New installations follow the steps in the [README](https://github.com/csbuddhist/Karma/blob/android-v0.1.11/README.en.md#android-developer-preview).

Verified on an Android 15 emulator: a grayscale web page with a public-domain nude painting stayed open on v0.1.10 and is closed by this version, while a grayscale street photo stays open; updating from v0.1.10 resumed protection. Real-device testing against [the Android acceptance checklist](https://github.com/csbuddhist/Karma/blob/android-v0.1.11/docs/android-acceptance.md) is still in progress. Keep the administrator password and recovery codes with the supervisor, not with the person using the phone.

# 简体中文

Karma Android v0.1.11 是**开发预览版**，可以识别灰度屏幕上的图片。可直接覆盖安装 v0.1.0–v0.1.10，管理员密码、规则、活动日志和检测图片都会保留。

**更新内容**

- 没有颜色的图片现在会从截图中裁出来单独识别。包括灰度屏幕上的所有图片（系统“颜色校正”、睡眠模式或手机的黑白显示模式），以及正常屏幕上的黑白图片。此前屏幕变成灰色后，网页中的色情图片可能识别不出来。
- 看起来有风险的图片会换一种视角再识别一次，取两次结果的平均值，以减少普通照片被误关。在灰度屏幕上，穿泳装的人物照片仍比彩色时更容易被关闭。如果应用被误关，管理员可以在“管理员 → **检测图片**”中查看当时的画面。

**使用说明书**

- 附件中再次提供简体中文图文说明书：`karma-android-manual-zh.pdf` 和 `karma-android-manual-zh.html`（单个文件，下载后用浏览器打开）。

**安装**

下载 `Karma-android-v0.1.11.apk`，用 `SHA256SUMS-android-v0.1.11.txt` 核对后在手机上打开。本版本与此前版本使用同一证书签名（SHA-256 `2b6e9836d496091e8607bbabf6b4f7dda856e656cddefa5f6d6adb1936129bd7`），会作为更新安装。v0.1.4 及以上可在“状态 → 更新”中点击“立即检查更新”安装，无需管理员密码；v0.1.3 请在“管理员 → 更新”中检查。全新安装请按 [README](https://github.com/csbuddhist/Karma/blob/android-v0.1.11/README.md#android-版开发预览) 中的步骤操作。

已在 Android 15 模拟器上验证：含公有领域裸体油画的灰度网页，在 v0.1.10 上不会被关闭，本版本会关闭；灰度街景照片不受影响；从 v0.1.10 更新后保护自动恢复。[Android 验收清单](https://github.com/csbuddhist/Karma/blob/android-v0.1.11/docs/android-acceptance.md)中的真机验收仍在进行。管理员密码和恢复码请由监督人保管，不要交给使用这部手机的人。
