# English

Karma Android v0.1.9 is a **developer preview** that keeps an encrypted copy of the screen when an app is closed for a prohibited image, so the administrator can review what was detected. It installs over v0.1.0–v0.1.8 and keeps the administrator password, rules, and activity log.

**Detected images**

- When Karma closes an app for a prohibited image, it saves that whole screen, which can include other content visible at the time. Closing the app again during the cooldown does not save another copy. All other screenshots are still processed in memory only.
- Images are encrypted with AES-256-GCM in Karma's private storage, under a key protected by the Android Keystore. At most 500 images and 200 MB are kept; the oldest are deleted first. Nothing is uploaded.
- **Saving is on by default, including after an update from an earlier version.** Administrator → **Detected images** shows how many are stored and can turn saving off or delete them all.
- **Export as ZIP** asks for the administrator password again, then saves a ZIP file where you choose. It contains the images and an `index.csv` with the time, app, reason, and risk. **The ZIP file is not encrypted**: keep it where only you can reach it and delete it when you are done.
- Saving, exporting, deleting, and turning saving off are recorded in the activity log.

**Wording**

- The block notice now says "Prohibited image detected" instead of "Explicit image detected". What is detected has not changed.

Please tell the person using the phone that these screens are saved.

**Installation**

Download `Karma-android-v0.1.9.apk`, check it against `SHA256SUMS-android-v0.1.9.txt`, and open it on the phone. It is signed by the same certificate as earlier versions (SHA-256 `2b6e9836d496091e8607bbabf6b4f7dda856e656cddefa5f6d6adb1936129bd7`), so it installs as an update. On v0.1.4 and later, Status → Updates → "Check for updates now" installs it without the administrator password; on v0.1.3, use Administrator → Updates. New installations follow the steps in the [README](https://github.com/csbuddhist/Karma/blob/android-v0.1.9/README.en.md#android-developer-preview).

Verified on an Android 15 emulator, using a test build that assigned a high risk score to a harmless page: the app was closed, one image was saved, a wrong password was refused, and the exported ZIP opened with the correct image and index. Real-device testing against [the Android acceptance checklist](https://github.com/csbuddhist/Karma/blob/android-v0.1.9/docs/android-acceptance.md) is still in progress. Keep the administrator password and recovery codes with the supervisor, not with the person using the phone.

# 简体中文

Karma Android v0.1.9 是**开发预览版**：因非法图片而关闭应用时，会加密保存当时的画面，供管理员查看检测到了什么。可直接覆盖安装 v0.1.0–v0.1.8，管理员密码、规则和活动日志都会保留。

**检测图片**

- Karma 因非法图片关闭应用时，会保存当时的整个屏幕画面，其中可能包含屏幕上的其他内容。冷却期内再次关闭不会重复保存。其余截图仍只在内存中处理。
- 图片以 AES-256-GCM 加密后保存在 Karma 的私有目录，密钥由 Android Keystore 保护。最多保存 500 张、200 MB，超出时先删除最早的。不会上传任何内容。
- **保存功能默认开启，从旧版本更新后也是如此。** “管理员 → **检测图片**”中可查看数量、关闭保存或全部删除。
- **导出为压缩包**需要再次输入管理员密码，然后把 ZIP 保存到你选择的位置，其中包含图片和 `index.csv`（时间、应用、原因、风险分）。**压缩包本身没有加密**，请保存在只有你能访问的位置，用完后删除。
- 保存、导出、删除和关闭保存都会写入活动日志。

**文案**

- 拦截提示由“检测到露骨图片”改为“检测到非法图片”，识别范围没有变化。

请告知使用这部手机的人：这些画面会被保存。

**安装**

下载 `Karma-android-v0.1.9.apk`，用 `SHA256SUMS-android-v0.1.9.txt` 核对后在手机上打开。本版本与此前版本使用同一证书签名（SHA-256 `2b6e9836d496091e8607bbabf6b4f7dda856e656cddefa5f6d6adb1936129bd7`），会作为更新安装。v0.1.4 及以上可在“状态 → 更新”中点击“立即检查更新”安装，无需管理员密码；v0.1.3 请在“管理员 → 更新”中检查。全新安装请按 [README](https://github.com/csbuddhist/Karma/blob/android-v0.1.9/README.md#android-版开发预览) 中的步骤操作。

已在 Android 15 模拟器上验证（使用把普通网页判为高风险的测试包）：应用被关闭并保存一张图片，错误密码被拒绝，导出的 ZIP 可以打开，图片和索引正确。[Android 验收清单](https://github.com/csbuddhist/Karma/blob/android-v0.1.9/docs/android-acceptance.md)中的真机验收仍在进行。管理员密码和恢复码请由监督人保管，不要交给使用这部手机的人。
