# English

Karma v0.4.5 is a Windows x64 **prerelease for testing** that stops image recognition from closing text editors. Windows hardware acceptance is pending; EXEs and setup still lack Authenticode signatures and may trigger SmartScreen.

**Image recognition**

- Pages of black-and-white text, such as documents in Word or WPS, code editors, and chats, were sometimes misread by the image model as explicit line art and closed. A result like that now counts in full only when a picture on the screen is explicit on its own; text and plain interface are never enough, in light and dark themes alike.
- Explicit pictures are detected as before. The check costs extra inferences only for screens that would otherwise be closed.
- Tested on this release's model with rendered Office, code-editor and chat screens: none of 840 full screens or 2,520 scrolled text areas are closed any more (17 and 12 before). Of 123 test pictures that were enforced before, 122 still are.

**Upgrading**

- v0.3.12 through v0.4.4 can update to this version from the console or automatically. v0.3.11 and earlier must run `Karma-windows-x64-test-v0.4.5-setup.exe` once and enter the administrator password. Existing local policy, evidence, and audit data are kept.

The Ed25519 signature authenticates upgrade contents; it does not replace Windows Authenticode. Have the supervisor keep the Windows administrator account and use a standard account daily.

Real Windows testing must still cover the items in [the image inference acceptance checklist](https://github.com/csbuddhist/Karma/blob/v0.4.5/docs/windows-onnx-acceptance.md), [the update acceptance checklist](https://github.com/csbuddhist/Karma/blob/v0.4.5/docs/windows-update-acceptance.md), and [the network enforcement acceptance checklist](https://github.com/csbuddhist/Karma/blob/v0.4.5/docs/windows-network-enforcement-acceptance.md).

# 简体中文

Karma v0.4.5 是 Windows x64 **测试预发布版**，图像识别不再误关文字编辑窗口。Windows 真机验收仍待完成；EXE 和安装器仍无 Authenticode 签名，可能触发 SmartScreen。

**图像识别**

- Word、WPS 文档、代码编辑器、聊天窗口等黑白文字画面，有时会被图像模型误判为色情线稿而被关闭。现在这类结果只有在屏幕上某张图片本身也被判为色情时才全额计分；文字和普通界面不会单独触发，浅色与深色主题相同。
- 色情图片的识别不受影响。只有原本会被关闭的画面才需要额外推理。
- 用本版模型测试渲染的 Office、代码编辑器和聊天画面：840 个整屏画面和 2,520 个滚动文字区域都不再被关闭（此前分别为 17 个和 12 个）；此前会被处置的 123 张测试图片中，122 张仍被处置。

**升级**

- v0.3.12 至 v0.4.4 可通过控制台或自动更新升级到此版本。v0.3.11 及更早版本需先运行一次 `Karma-windows-x64-test-v0.4.5-setup.exe` 并输入管理员密码。默认保留现有本地策略、证据和审计数据。

Ed25519 签名验证升级内容，不能替代 Windows Authenticode。建议监督人保管 Windows 管理员账户，日常使用标准账户。

Windows 真机仍需完成 [图像推理验收清单](https://github.com/csbuddhist/Karma/blob/v0.4.5/docs/windows-onnx-acceptance.md)、[升级验收清单](https://github.com/csbuddhist/Karma/blob/v0.4.5/docs/windows-update-acceptance.md) 和 [网络执行验收清单](https://github.com/csbuddhist/Karma/blob/v0.4.5/docs/windows-network-enforcement-acceptance.md)中的项目。
