# English

Karma Android v0.1.10 is a **developer preview** that corrects the privacy text on the first-run setup page. It installs over v0.1.0–v0.1.9 and keeps the administrator password, rules, activity log, and detected images.

**Changes**

- The setup page no longer says that Karma never saves screenshots. That has not been true since v0.1.9, which keeps an encrypted copy of the screen on the phone when an app is closed for a prohibited image. How images are detected, saved, and exported has not changed, and nothing is uploaded. Saving can be turned off under Administrator → **Detected images**.

**User manual**

- An illustrated manual in Simplified Chinese is attached: `karma-android-manual-zh.pdf` and `karma-android-manual-zh.html` (a single file; open it in a browser after downloading).

Please tell the person using the phone that these screens are saved.

**Installation**

Download `Karma-android-v0.1.10.apk`, check it against `SHA256SUMS-android-v0.1.10.txt`, and open it on the phone. It is signed by the same certificate as earlier versions (SHA-256 `2b6e9836d496091e8607bbabf6b4f7dda856e656cddefa5f6d6adb1936129bd7`), so it installs as an update. On v0.1.4 and later, Status → Updates → "Check for updates now" installs it without the administrator password; on v0.1.3, use Administrator → Updates. New installations follow the steps in the [README](https://github.com/csbuddhist/Karma/blob/android-v0.1.10/README.en.md#android-developer-preview).

Verified on an Android 15 emulator: a new installation shows the corrected text, and updating from v0.1.9 kept the administrator password and resumed protection. Real-device testing against [the Android acceptance checklist](https://github.com/csbuddhist/Karma/blob/android-v0.1.10/docs/android-acceptance.md) is still in progress. Keep the administrator password and recovery codes with the supervisor, not with the person using the phone.

# 简体中文

Karma Android v0.1.10 是**开发预览版**，更正了首次设置页面上的隐私说明。可直接覆盖安装 v0.1.0–v0.1.9，管理员密码、规则、活动日志和检测图片都会保留。

**更新内容**

- 首次设置页面不再写“从不保存截图”。从 v0.1.9 起，因非法图片而关闭应用时，当时的画面会加密保存在本机，这句话已不准确。图片的检测、保存和导出方式没有变化，也不会上传任何内容。可在“管理员 → **检测图片**”中关闭保存。

**使用说明书**

- 附件中提供简体中文图文说明书：`karma-android-manual-zh.pdf` 和 `karma-android-manual-zh.html`（单个文件，下载后用浏览器打开）。

请告知使用这部手机的人：这些画面会被保存。

**安装**

下载 `Karma-android-v0.1.10.apk`，用 `SHA256SUMS-android-v0.1.10.txt` 核对后在手机上打开。本版本与此前版本使用同一证书签名（SHA-256 `2b6e9836d496091e8607bbabf6b4f7dda856e656cddefa5f6d6adb1936129bd7`），会作为更新安装。v0.1.4 及以上可在“状态 → 更新”中点击“立即检查更新”安装，无需管理员密码；v0.1.3 请在“管理员 → 更新”中检查。全新安装请按 [README](https://github.com/csbuddhist/Karma/blob/android-v0.1.10/README.md#android-版开发预览) 中的步骤操作。

已在 Android 15 模拟器上验证：全新安装时显示更正后的文字；从 v0.1.9 更新后，管理员密码仍然有效，保护自动恢复。[Android 验收清单](https://github.com/csbuddhist/Karma/blob/android-v0.1.10/docs/android-acceptance.md)中的真机验收仍在进行。管理员密码和恢复码请由监督人保管，不要交给使用这部手机的人。
