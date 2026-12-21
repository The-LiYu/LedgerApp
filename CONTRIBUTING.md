# 贡献指南

感谢你愿意改进记账本（LedgerApp）。

## 提 Issue

- Bug 或功能建议请使用仓库的 Issue 模板。
- 提 Bug 时请写清：设备与 Android 版本、App 版本号、复现步骤、期望结果与实际结果；如有崩溃日志或截图请一并附上。
- 安全漏洞不要公开提 Issue，请按 [SECURITY.md](SECURITY.md) 的方式私下报告。
- 提交日志或截图前请遮住自己的账目内容、同步服务器地址与 Token。

## 本地开发

环境要求：JDK 17+、Android SDK（compileSdk 36）。

```bash
# Linux / macOS
./gradlew --no-daemon assembleDebug

# Windows
.\scripts\build-apk.ps1
```

生成的 debug APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

提交前建议跑一遍与 CI 相同的检查：

```bash
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
python3 -m unittest discover -s server/tests -v
```

服务端测试需要 `server/requirements.txt` 里的依赖和 `httpx`。

## 提交 Pull Request

1. 从 `main` 开分支开发，一次 PR 只做一件事。
2. 保持改动最小，不要顺手重构无关代码。
3. 提交前确保 `./gradlew --no-daemon assembleDebug` 通过。
4. 提交信息遵循 Conventional Commits，例如 `feat(ui): ...`、`fix(sync): ...`。
5. PR 描述里写清改了什么、怎么验证的；界面改动请附截图。

## 代码约定

- 客户端为 Kotlin + Jetpack Compose + Material 3，本地 SQLite 优先。
- 服务端在 `server/`，API 与客户端需要同步修改时请一起改，并在 README 中更新说明。
- 不提交 `local.properties`、`.venv/`、`dist/*.apk` 等本地产物。
- 不提交任何真实的服务器地址、Token、密码或个人账目数据。

提交 PR 即表示你同意以 [MIT + NO CLAUDE License (MITNC-1.0)](LICENSE) 授权你的贡献。
