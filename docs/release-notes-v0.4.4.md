# English

Karma v0.4.4 is a Windows x64 **prerelease for testing** that makes it easier to delete remembered window titles. Windows hardware acceptance is pending; EXEs and setup still lack Authenticode signatures and may trigger SmartScreen.

**Remembered window titles**

- On the Content Recognition page, the delete button next to **Misjudged** in the remembered-title list now needs only the ordinary administrator session. It no longer asks for the super password, even when one is set.
- Deleting a title only removes it early. Every remembered title is deleted automatically 5 hours after it was remembered anyway, and image recognition can remember the same title again later.
- **Misjudged** still requires the super password once one is set, because it permanently stops a title from being remembered. Turning off **Remember window titles** also still requires it. Each deletion is still recorded in the audit log as "Remembered title deleted".

**Upgrading**

- v0.3.12 through v0.4.3 can update to this version from the console or automatically. v0.3.11 and earlier must run `Karma-windows-x64-test-v0.4.4-setup.exe` once and enter the administrator password. Existing local policy, evidence, and audit data are kept.

The Ed25519 signature authenticates upgrade contents; it does not replace Windows Authenticode. Have the supervisor keep the Windows administrator account and use a standard account daily.

Real Windows testing must still cover the items in [the update acceptance checklist](https://github.com/csbuddhist/Karma/blob/v0.4.4/docs/windows-update-acceptance.md) and [the network enforcement acceptance checklist](https://github.com/csbuddhist/Karma/blob/v0.4.4/docs/windows-network-enforcement-acceptance.md).

# 简体中文

Karma v0.4.4 是 Windows x64 **测试预发布版**，让删除已记住的窗口标题更方便。Windows 真机验收仍待完成；EXE 和安装器仍无 Authenticode 签名，可能触发 SmartScreen。

**记住窗口标题**

- “内容识别”页已记住标题列表中，**误判** 旁边的删除按钮现在只需普通管理员会话即可使用；即使设置了超级密码，也不再要求输入超级密码。
- 删除只是提前移除这条标题：每条已记住标题本来就会在记录 5 小时后自动删除，之后图像识别仍可能再次记住同一标题。
- 设置超级密码后，**误判** 仍需验证超级密码，因为它会让该标题以后永远不再被记住；关闭“记住窗口标题”也仍需超级密码。每次删除仍会写入审计日志“删除已记住的标题”。

**升级**

- v0.3.12 至 v0.4.3 可通过控制台或自动更新升级到此版本。v0.3.11 及更早版本需先运行一次 `Karma-windows-x64-test-v0.4.4-setup.exe` 并输入管理员密码。默认保留现有本地策略、证据和审计数据。

Ed25519 签名验证升级内容，不能替代 Windows Authenticode。建议监督人保管 Windows 管理员账户，日常使用标准账户。

Windows 真机仍需完成 [升级验收清单](https://github.com/csbuddhist/Karma/blob/v0.4.4/docs/windows-update-acceptance.md) 和 [网络执行验收清单](https://github.com/csbuddhist/Karma/blob/v0.4.4/docs/windows-network-enforcement-acceptance.md)中的项目。
