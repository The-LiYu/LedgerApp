# 安全策略

## 报告漏洞

请不要在公开 Issue 中披露安全问题。

请通过 GitHub 仓库的 **Security → Report a vulnerability** 私下报告，并尽量附上：

- 受影响的版本或提交
- 复现步骤与影响范围
- 如有修复建议，一并说明

确认后会尽快修复并在合适时公开说明。

## 使用提醒

- Release 工作流发布的 APK 使用固定 release keystore 签名；本地 `scripts/build-apk.ps1` 打的仍是 debug 签名包，仅供自用或测试。请核对下载来源与签名后再安装。
- 同步服务器的 Token、管理员密码和 WebDAV 应用密码只保存在本机应用私有配置中，不进系统备份；应用禁止明文 HTTP，请使用 HTTPS 同步。
- 自建服务器请使用 HTTPS；如使用自签名证书，确认来源可靠后再打开「允许自签名证书」。
- 不要把真实的服务器地址、Token、密码、账目数据库或备份文件提交到仓库、Issue 或 PR 中。
