# 构建与发布

## 本地构建

工具链是全项目共用的：JDK 21 在 `E:\Env\Languages\Java\jdk-21`，Android SDK 在 `E:\Env\SDKs\Android`，Gradle 用户目录在 `E:\Env\Data\Gradle`。已设好用户级环境变量 `JAVA_HOME`、`ANDROID_HOME`、`ANDROID_SDK_ROOT`、`GRADLE_USER_HOME`，新开的终端直接能构建，不用再手动指路径。

```powershell
.\scripts\build-apk.ps1
# 手动（脚本已自动设好下列变量，单独执行时需要）：
#   $env:JAVA_HOME="E:\Env\Languages\Java\jdk-21"
#   $env:ANDROID_HOME="E:\Env\SDKs\Android"
#   $env:ANDROID_SDK_ROOT="E:\Env\SDKs\Android"
#   $env:GRADLE_USER_HOME="E:\Env\Data\Gradle"
#   .\gradlew.bat --no-daemon assembleDebug
```

产物：`app\build\outputs\apk\debug\app-debug.apk`，另复制一份到 `dist\记账本-<版本号>.apk`。

其他平台可以直接执行 `./gradlew --no-daemon assembleDebug`（需要本机已配置 JDK 17+ 与 Android SDK）。

## 测试与检查

与 CI 相同的检查：

```bash
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
python3 -m unittest discover -s server/tests -v
```

服务端测试需要 `server/requirements.txt` 里的依赖和 `httpx`。

## 正式签名（CI 发布用）

打 tag 时 Release 工作流执行 `assembleRelease`，用 GitHub Secrets 里的固定 keystore 签名：

| Secret | 说明 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | keystore 文件的 base64（单行） |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 密码 |
| `ANDROID_KEY_ALIAS` | key 别名（本项目为 `ledger`） |
| `ANDROID_KEY_PASSWORD` | key 密码 |
| `GITEE_TOKEN` | 同步 Gitee Release 与附件用（可选，不填则跳过） |
| `GITEE_USERNAME` | Gitee 用户名（可选，默认 `The_Liyu`） |
| `GITEE_PROXY` | Gitee API/附件上传的代理地址（可选） |

本地打 release 包时可设置同名环境变量 `ANDROID_KEYSTORE_PATH`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 后执行 `./gradlew --no-daemon assembleRelease`；未设置时 release 配置不带签名，本地 `assembleDebug` 不受影响。

> 用新签名密钥发布的第一个版本无法覆盖安装旧的 debug 签名包，需要先卸载旧版；之后同一把密钥签名的版本可以正常升级。

## CI 与发布流程

| 工作流 | 触发 | 作用 |
| --- | --- | --- |
| `.github/workflows/ci.yml` | push / PR 到 `main` | `testDebugUnitTest lintDebug assembleDebug` + 服务端测试 |
| `.github/workflows/android-release.yml` | 推送 `v*` tag / 手动指定 tag | 构建签名 release APK、发布 GitHub Release，并同步到 Gitee Release |
| `.github/workflows/mirror-gitee.yml` | push `main` / tag / 手动 | 同步分支与 tag 到 Gitee 镜像仓库 |

Gitee 镜像仓库：`https://gitee.com/The_Liyu/ledger-app.git`。GitHub Actions 直连 Gitee 上传附件较慢（约 10 分钟），可通过 `GITEE_PROXY` 加速。

## 说明

- 发布版使用固定 release keystore 签名；本地 `scripts/build-apk.ps1` 打的仍是 debug 签名包。
- 同步只允许 HTTPS：明文 HTTP 已被 `network_security_config.xml` 全局禁止；自签名 HTTPS 可在「同步设置」里打开「允许自签名证书」。
- 本地 SQLite 数据库与服务器备份文件均未加密（依赖设备锁屏与服务器文件权限保护）；服务器备份下载只对管理员开放。
- 唯一的第三方运行依赖是 OkHttp（androidx 之外只有它）：WebDAV 要用 MKCOL 等自定义方法，Android 自带的 `HttpURLConnection` 只认七种标准方法。
- minSdk 26（Android 8.0），targetSdk 36；权限为 INTERNET / ACCESS_NETWORK_STATE / REQUEST_INSTALL_PACKAGES。
- 旧版本（1.0.0，纯本地）升级安装会保留本地数据，首启时把所有旧账自动补 uuid 并上传。
- 换 token：在「同步设置 → 自建服务器」里填新地址和 Token（服务器上的值：`sudo cat /opt/ledger/token`），不用重新打包。
- 自建服务器要配套 2.1：把 `server/app/main.py` 更新上去并 `sudo systemctl restart ledger-api`，否则设置同步会提示「服务器还不支持分类/预算同步」（账目同步不受影响）；本项目的服务器已升到 1.2.0。
- 换服务器/加域名：直接在「同步设置 → 自建服务器」里改地址与 Token，不用重打包；换域名后若证书是自签的，打开「允许自签名证书」开关。
