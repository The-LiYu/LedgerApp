# 记账本（LedgerApp）

[![CI](https://github.com/The-LiYu/LedgerApp/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/The-LiYu/LedgerApp/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/The-LiYu/LedgerApp)](https://github.com/The-LiYu/LedgerApp/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](#下载安装)

原生 Android 记账 App：Kotlin + Jetpack Compose + Material 3，本地 SQLite 优先，联网时与自建云端 API 双向增量同步。

- [下载安装](#下载安装)
- [功能](#功能)
- [截图](#截图)
- [数据与同步](#数据与同步)
- [目录](#目录)
- [构建](#构建)
- [部署示例（自建服务器）](#部署示例自建服务器)
- [管理台（/admin）](#管理台admin)
- [贡献](#贡献)
- [开源许可](#开源许可)
- [更新日志](#更新日志)

## 下载安装

- 从 [Releases](https://github.com/The-LiYu/LedgerApp/releases/latest) 下载最新 APK（文件名为 `LedgerApp-v<版本号>.apk`）。
- 支持 Android 8.0（API 26）及以上；需要开启「允许安装未知来源应用」。
- 新版本由 Release 工作流使用固定 release keystore 签名（v2.3.2 及更早版本为 debug 签名）；新签名首个版本需先卸载旧版才能安装。
- 升级安装会保留本地账目与设置；覆盖安装需要与旧包使用同一签名。

## 功能

| 页面 | 能力 |
| --- | --- |
| 记一笔 | 左右滑动切换支出/收入；支出/收入切换、分类九宫格（顺序可自定义）、自绘数字键盘、日期（今天/昨天/任意日）、备注；顶部卡片第一行左右对半：左金额、右备注入口（点击聚焦后在输入法键盘上方填备注，不常驻大输入框），第二行放日期胶囊；空金额时给「上次这个分类记了多少」的一键填入提示；保存后留在本页继续记下一笔 |
| 账单 | 左右滑动换月份；按月份切换、按天分组、当日小计；顶部三格汇总：支出 / 收入 / 上月结余（上月结余按本月 1 号之前的累计结余自动算出，不计入本月收入），其下单独一块「本月剩余」（本月剩余 = 上月结余 + 本月收入 − 本月支出）；设了月预算时显示「还能花多少」进度条（超 80% 变黄、超支变红）；点条目可看详情、编辑、删除（有二次确认）；右上角显示同步状态，点一下可手动同步 |
| 统计 | 左右滑动换月份；本月结余大卡（含上月结转）+ 收入 / 支出 / 上月结余三格；近 6 个月支出走势柱状图 + 环比上月 + 日均；支出/收入分类占比条形图（按分类色板着色）；点某个分类弹出该分类本月全部账目，可编辑/删除 |
| 搜索 | 关键词搜分类/备注，全部/支出/收入筛选；点开可编辑、删除 |
| 设置 | 云端同步状态与手动同步、同步设置（自建服务器 / WebDAV，可测试连接）、月预算、分类管理入口、数据（导出 CSV / 从云端全量重拉）、本地笔数、版本与包名、检查更新与「自动检查更新」开关；开启时启动自动检查 GitHub 最新 Release 并下载 APK，完成后弹窗引导安装；分类与月预算跟账目一起同步 |

底部导航：账单 · 统计 · 记一笔（中间大圆）· 搜索 · 设置，整条 58dp，中间按钮 56dp。

## 截图

> 截图待补充：把图片放到 `docs/screenshots/` 后，替换下表中的占位。

| 记一笔 | 账单 | 统计 |
| --- | --- | --- |
| 待补充 | 待补充 | 待补充 |

| 搜索 | 设置 | 同步设置 |
| --- | --- | --- |
| 待补充 | 待补充 | 待补充 |

## 数据与同步

本地表 `tx(id, uuid, type, amount, category, note, day, created_at, updated_at, deleted, dirty)`，金额以「分」存整数；`uuid` 由客户端生成，是云端主键。

同步策略（本地优先，可离线记账）：

1. 进 App、保存一笔、删除一笔时触发同步；断网只是本地继续用，状态栏显示「离线 · n 笔待上传」。
2. 先推：`dirty=1` 的行逐条上送，普通行走 `POST /tx`（按 uuid 幂等），删除行走 `DELETE /tx/{uuid}`。
3. 后拉：按服务端 `updated_at` 水位增量拉 `GET /sync?since=`，合并规则是本地无则插入、云端更新更晚则覆盖、本地有未上传改动则保留本地。
4. 删除是软删除（墓碑），保证多端都能收到「这条删了」。

同步目标在 App 里可以换（设置 → 同步设置），两种模式：

| 模式 | 说明 |
| --- | --- |
| 自建服务器 | 默认。把 `server/` 部署到自己的机器上，填地址 + Token（服务器 `/opt/ledger/token`）；「逐笔推 + 水位增量拉」 |
| WebDAV | 坚果云 / Nextcloud / Alist / 群晖等，整库存成一个 JSON 快照文件 |

WebDAV 只有一个文件（默认 `ledger.json`，目录由「目录」字段决定，文件名只填名字不带路径）：`GET` 云端该文件（404 当空库）→ 按 uuid / updated_at 合并账目、按 `updated_at` 决定设置覆盖方向 → 本地有改动、云端为空或设置要推时，把整份快照 `PUT` 回去；目录逐层 `MKCOL` 自动建。本地干净且云端也齐时不重写文件，免得每次同步都刷一遍网盘版本。整库单文件在几千笔的量级下比「每笔一个文件」简单也更稳，代价是两端同时同步时后写覆盖。

快照的顶层按用途分键，账目和设置互不覆盖：

```json
{ "app": "ledgerbook", "version": 3, "saved_at": 1764748800000,
  "txs": [ ...账目，含墓碑... ],
  "settings": { ...分类自定义 / 排序 / 隐藏名单、月预算... } }
```

分类（自定义 / 排序 / 隐藏名单）和月预算也同步，整份 JSON 走「后写胜出」：

- 自建服务器：`GET /api/v1/settings` 读、`PUT /api/v1/settings` 写，服务端存在 `meta` 表里，`updated_at` 更旧的那份会被拒并回传服务端版本。
- WebDAV：设置就放在同一个 `ledger.json` 的 `settings` 键里，跟账目一次读写完成，不再另建 `settings.json`（2.1.0 留下的那个文件可以直接删）。
- 改分类、改预算时本地时间戳自动前推；2.1 之前就有自定义内容的老数据在首次同步时按「刚改过」处理，不会被另一台设备的出厂设置盖掉；新装机器什么都没改时不会往云端推空设置。

安全边界：

- 全局禁止明文 HTTP（`cleartextTrafficPermitted="false"`），同步地址必须使用 HTTPS；不再对内嵌证书做任何固定信任。
- 自签名 https 要单独打开「允许自签名证书」开关；它只影响那一台自配置后端。
- WebDAV 账号密码明文存在本机应用私有目录的 SharedPreferences（`ledger_sync_config`），已用 `res/xml/backup_rules.xml`、`data_extraction_rules.xml` 排除出系统备份与换机迁移。

后端在 `server/`，与服务器 `/opt/ledger/` 同源：

| 文件 | 作用 |
| --- | --- |
| `server/app/main.py` | FastAPI + sqlite3，Bearer Token 鉴权，`/health` `/sync` `POST /tx` `DELETE /tx/{uuid}` `/tx` `/stats`，2.1 起加 `GET/PUT /settings`（meta 表存整份设置） |
| `server/requirements.txt` | fastapi / uvicorn |
| `server/deploy/ledger-api.service` | systemd 单 worker，127.0.0.1:3011，内存上限 300M |
| `server/ledger_cert.pem` | 服务器自签证书副本（App 内嵌用） |

## 目录

```
app/src/main/java/com/ledgerbook/
  MainActivity.kt        单 Activity + 底部导航 + 同步触发
  model/Tx.kt            账目实体
  data/LedgerDb.kt       SQLiteOpenHelper（v2 含同步列，带 v1→v2 迁移）+ LedgerRepo
  data/SyncConfigStore.kt  同步方式与凭据（SharedPreferences）
  data/SettingsSync.kt   分类 / 月预算的整份快照与修改时间（LWW 同步用）
  net/Http.kt            公共 HTTP 层（OkHttp、超时、可选跳过证书校验）
  net/TxJson.kt          账目线上 JSON 格式（REST 与 WebDAV 共用）
  net/Api.kt             自建服务器的 REST 客户端（base + token 可配）
  net/WebDav.kt          WebDAV 整库快照客户端（GET / PUT / MKCOL + Basic）
  net/Sync.kt            同步引擎（按模式分发）+ 同步状态
  net/Updater.kt         检查 GitHub 最新 Release、下载 APK 并调起系统安装器
  net/UpdateVersion.kt   版本号比较（语义化数字段）
  ui/AddScreen.kt        记一笔
  ui/ListScreen.kt       账单（含云同步状态条）
  ui/StatScreen.kt       统计
  ui/SearchScreen.kt     搜索
  ui/SettingsScreen.kt   设置（同步/同步设置入口/分类入口/数据/关于）
  ui/SyncSettingsScreen.kt  同步设置页（模式、地址、凭据、测试连接）
  ui/BottomBar.kt        底部五项导航（中间大圆记一笔）
  ui/Common.kt           月份条、账目行等公共组件
  ui/Format.kt           金额/日期格式化、分类取色
  ui/Theme.kt            Material 3 主题（浅色 + 深色）
  ui/Categories.kt       支出/收入预置分类表
  data/CategoryStore.kt  分类存储（名字/图标/顺序/隐藏名单，SharedPreferences）
  ui/CategoryIcons.kt    图标库与常用分类建议
  ui/CategoryManageScreen.kt  分类管理页（新建/图标/排序/删除，含预置分类）
res/xml/network_security_config.xml  禁止明文 http，https 走系统 CA
res/xml/backup_rules.xml, data_extraction_rules.xml  同步配置不进备份/迁移
```

## 构建

工具链是全项目共用的：JDK 21 在 `E:\Env\Languages\Java\jdk-21`，Android SDK 在 `E:\Env\SDKs\Android`，Gradle 用户目录在 `E:\Env\Data\Gradle`。已设好用户级环境变量 `JAVA_HOME`、`ANDROID_HOME`、`ANDROID_SDK_ROOT`、`GRADLE_USER_HOME`，新开的终端直接能构建，不用再手动指路径。

```powershell
.\build-apk.ps1
# 手动（脚本已自动设好下列变量，单独执行时需要）：
#   $env:JAVA_HOME="E:\Env\Languages\Java\jdk-21"
#   $env:ANDROID_HOME="E:\Env\SDKs\Android"
#   $env:ANDROID_SDK_ROOT="E:\Env\SDKs\Android"
#   $env:GRADLE_USER_HOME="E:\Env\Data\Gradle"
#   .\gradlew.bat --no-daemon assembleDebug
```

产物：`app\build\outputs\apk\debug\app-debug.apk`，另复制一份到 `dist\记账本-<版本号>.apk`。

### 正式签名（CI 发布用）

打 tag 时 Release 工作流执行 `assembleRelease`，用 GitHub Secrets 里的固定 keystore 签名：

| Secret | 说明 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | keystore 文件的 base64（单行） |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 密码 |
| `ANDROID_KEY_ALIAS` | key 别名（本项目为 `ledger`） |
| `ANDROID_KEY_PASSWORD` | key 密码 |

本地打 release 包时可设置同名环境变量 `ANDROID_KEYSTORE_PATH`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 后执行 `./gradlew --no-daemon assembleRelease`；未设置时 release 配置不带签名，本地 `assembleDebug` 不受影响。

> 用新签名密钥发布的第一个版本无法覆盖安装旧的 debug 签名包，需要先卸载旧版；之后同一把密钥签名的版本可以正常升级。

## 说明

- 发布版使用固定 release keystore 签名；本地 `build-apk.ps1` 打的仍是 debug 签名包。
- 同步只允许 HTTPS：明文 HTTP 已被 `network_security_config.xml` 全局禁止；自签名 HTTPS 可在「同步设置」里打开「允许自签名证书」。
- 本地 SQLite 数据库与服务器备份文件均未加密（依赖设备锁屏与服务器文件权限保护）；服务器备份下载只对管理员开放。
- 唯一的第三方运行依赖是 OkHttp（androidx 之外只有它）：WebDAV 要用 MKCOL 等自定义方法，Android 自带的 `HttpURLConnection` 只认七种标准方法。
- minSdk 26（Android 8.0），targetSdk 36；权限只有 INTERNET / ACCESS_NETWORK_STATE。
- 旧版本（1.0.0，纯本地）升级安装会保留本地数据，首启时把所有旧账自动补 uuid 并上传。
- 换 token：在「同步设置 → 自建服务器」里填新地址和 Token（服务器上的值：`sudo cat /opt/ledger/token`），不用重新打包。
- 自建服务器要配套 2.1：把 `server/app/main.py` 更新上去并 `sudo systemctl restart ledger-api`，否则设置同步会提示「服务器还不支持分类/预算同步」（账目同步不受影响）；本项目的服务器已升到 1.2.0。
- 换服务器/加域名：直接在「同步设置 → 自建服务器」里改地址与 Token，不用重打包；换域名后若证书是自签的，打开「允许自签名证书」开关。

## 部署示例（自建服务器）

2.3.0 起客户端不再有「内置服务器」模式，下面以一台 Ubuntu 服务器上的 `server/app/main.py` 为例；主机、域名和凭据请换成自己的。

| 项 | 示例 |
| --- | --- |
| 主机 | Ubuntu 24.04，1 vCPU / 1 GB |
| 对外地址 | `https://<你的域名>/ledger/api/v1` |
| token | 服务器 `/opt/ledger/token`（客户端填「自建服务器」时用） |
| 进程 | systemd `ledger-api`，uvicorn 监听 `172.18.0.1:3011`（服务端 1.2.0，自带 `/admin` 管理台） |
| 数据 | `/opt/ledger/data/ledger.db`（SQLite） |
| 代码 | `/opt/ledger/app/main.py`，虚拟环境 `/opt/ledger/.venv` |

端口只对公网开放 22 / 443，443 交给 nginx 容器做反向代理，把 `/ledger/` 路径转发到 uvicorn。uvicorn 绑在 docker 网桥网关 `172.18.0.1` 上：容器里的 nginx 能连，公网直连 3011 进不来。部署在反向代理后面时设置 `LEDGER_TRUST_PROXY=1`，登录限速才会按 `X-Forwarded-For` 的客户端 IP 计算；直连时保持默认 `0`，避免伪造请求头绕过限速。

```bash
# 排查
systemctl status ledger-api
sudo journalctl -u ledger-api -n 50 --no-pager
curl -s https://<你的域名>/ledger/api/v1/health

# 更新代码
scp server/app/main.py <user>@<host>:/opt/ledger/app/main.py
ssh <user>@<host> 'sudo systemctl restart ledger-api'

# 改反代（先在宿主机改配置，再校验、再 reload）
sudo cp -a /etc/nginx/nginx.conf /etc/nginx/nginx.conf.bak-$(date +%s)
# …编辑 /etc/nginx/nginx.conf…
sudo nginx -t && sudo nginx -s reload
```

仓库里对应的产物：`server/deploy/ledger-api.azure.service`（systemd 单元）、`server/deploy/azure-nginx-location.conf`（nginx 443 server 块的反代片段）、`server/deploy/backup.sh` + `server/deploy/ledger-backup.cron`（每日备份与定时条目）。
### 每日备份

`/opt/ledger/bin/backup.sh` 每天 03:30（`/etc/cron.d/ledger-backup`，以 `ledger` 身份跑）给 SQLite 做一致性快照：

1. `sqlite3 .backup` 拿在线快照（读写并发时也一致，不锁库）；
2. `PRAGMA integrity_check` 校验，不通过就丢弃并返回非零；
3. 通过后 gzip 成 `/opt/ledger/backup/ledger-<时间戳>.db.gz`（640）；
4. 只保留最近 14 天，日志追加到 `/opt/ledger/backup/backup.log`。

```bash
# 手动备份一次
/opt/ledger/bin/backup.sh

# 看日志 / 列表
tail -5 /opt/ledger/backup/backup.log
ls -lh /opt/ledger/backup

# 还原（先停服务，覆盖回去，再起）
sudo systemctl stop ledger-api
gunzip -c /opt/ledger/backup/ledger-20261212-154825.db.gz | sudo tee /opt/ledger/data/ledger.db >/dev/null
sudo chown ledger:ledger /opt/ledger/data/ledger.db
sudo systemctl start ledger-api
```
## 管理台（/admin）

给同步后端配的网页控制台，服务端 1.2.0 起自带，不需要额外进程。

- 地址：`https://<你的域名>/ledger/admin`
- 初始密码在服务器 `/opt/ledger/admin-initial-password`（600 权限）。登录后到页面底部「修改密码」改成自己的，改完这个文件会自动删掉，页面顶部提醒同时消失。
- 会话：HMAC-SHA256 签名的 cookie（12 小时过期，HttpOnly + SameSite=Lax），带 cookie 的写操作还会校验同源；改密码后旧会话立即失效；登录失败 5 次锁 5 分钟（按 IP，反代后需设 `LEDGER_TRUST_PROXY=1`）。
- 密码存储：PBKDF2-HMAC-SHA256，20 万轮，随机 salt，不存明文。

能做的事：

1. **看数据**：账目笔数、已删除笔数、库文件大小、最近改动时间、设置更新时间、备份份数。
2. **管 token**：每台设备一枚，命名、启用/停用、删除，并显示最后使用时间；删掉或停用后该设备下一次同步立刻 403。`/opt/ledger/token` 里那枚「引导 token」在页面上只读展示，保留给 App 初次配置，避免一改就把手机踢下线。
3. **管备份**：列表、立即备份、下载、删除。每天 03:30 的自动备份照旧，保留 14 天。**不提供一键还原**，要还原走命令行（见上一节）。

接口（全部要 cookie 会话，除登录）：

| 方法 | 路径 | 作用 |
| --- | --- | --- |
| POST | `/admin/api/login` | 登录，下发 cookie |
| POST | `/admin/api/logout` | 退出 |
| POST | `/admin/api/password` | 改密码（校验原密码） |
| GET | `/admin/api/overview` | 概览数据 |
| GET/POST | `/admin/api/tokens` | 列表 / 新建（返回明文 token，只此一次） |
| POST | `/admin/api/tokens/{id}/enabled` | 启用或停用 |
| DELETE | `/admin/api/tokens/{id}` | 删除 |
| GET/POST | `/admin/api/backups` | 列表 / 立即备份 |
| GET/DELETE | `/admin/api/backups/{name}` | 下载 / 删除（文件名白名单校验，禁止路径穿越） |

页面是单文件 `server/app/admin/index.html`，原生 JS，没有构建步骤，改完直接覆盖 `/opt/ledger/app/admin/index.html` 刷新即可。部署位置和进程相关命令见上一节。

## 贡献

欢迎提 Issue 和 Pull Request。开发环境、提交规范与 PR 流程见 [CONTRIBUTING.md](CONTRIBUTING.md)；安全问题请按 [SECURITY.md](SECURITY.md) 私下报告。

## 开源许可

本项目以 [MIT License](LICENSE) 开源。

## 更新日志

- **2.4.1**：设置 → 关于新增「自动检查更新」开关（默认开启）；关闭后启动 App 不再自动检查和下载，仍可手动点「检查更新」。
- **2.4.0**：应用内更新——启动时静默检查 GitHub 最新 Release（`api.github.com/repos/The-LiYu/LedgerApp/releases/latest`），发现版本号更高就自动下载 APK 到应用目录，下载完成后弹窗确认安装（Android 8+ 首次需允许「安装未知应用」）；设置 → 关于里也可以手动检查更新。新增 `REQUEST_INSTALL_PACKAGES` 权限。
- **2.3.2**：修正账单页汇总布局——顶部三格为支出 / 收入 / 上月结余，下方卡片为「本月剩余」（上月结余 + 本月收入 − 本月支出），不再交换整块位置。
- **2.3.1**：账单页把「上月结余」块移到三格汇总上方，三格里的「结余」改名「本月剩余」（口径不变，仍含上月结转）。
- **2.3.0**：同步方式里去掉「内置服务器」——它把地址和 Token 写死在编译期，现在只剩「自建服务器 / WebDAV」两种；`BuildConfig.API_BASE` / `API_TOKEN`、`res/raw/ledger_cert.pem`，以及 `network_security_config.xml` 里对那个 IP 的固定信任一并删除，地址与凭据全部由用户在设置页自己填。老版本存过 `builtin` 的配置自动落到自建服务器，需要重新填一次地址和 Token（本地账目与设置不受影响）。
- **2.2.1**：换同步后端（含第一次配置）后，历史账目不再漏传——原来只推「本地改过」的行，新后端只会收到配置之后新记的几笔，管理台上就显示「账目只有 5 笔」。现在换目标（水位作废）时先整库拉一遍合并、再把本地全部账目推上去，之后照旧走增量；「保存并同步」同样触发这次全量对齐。
- **2.1.2**：修「设置同步失败：Value null of type org.json.JSONObject$1 cannot be converted to JSONObject」——服务端还没存过设置时 `GET /api/v1/settings` 返回 `{"settings":null}`，Android 自带 org.json 的 `optString` 会把 JSON null 变成字符串 `"null"`，再塞给 `JSONObject()` 就抛这个异常，导致「第一次上传设置」永远失败（账目同步不受影响，所以界面仍显示已同步）。现在按原始类型判断信封里的 `settings`（null / JSON 字符串 / JSON 对象都认），空值一律当作「云端还没有设置」。
- **2.1.1**：WebDAV 由两个文件合并成一个——账目与设置（分类 / 月预算）现在同存 `ledger.json`，顶层按 `txs` / `settings` 分键，一次 GET 读全、一次 PUT 写全，同步时不会再出现「账目写了一半、设置没写」；文件名只填名字不带路径，目录交给「目录」字段；2.1.0 生成的 `settings.json` 不再读写，云端留着可以直接删（内置 / 自建服务器仍是 `GET/PUT /api/v1/settings` 那条独立接口，不受影响）。
- **2.1.0**：分类（自定义 / 图标 / 排序 / 隐藏名单）和月预算也进同步——客户端打成一整份 JSON 按 `updated_at` 后写胜出；内置 / 自建服务器走新的 `GET/PUT /api/v1/settings`（`meta` 表，服务端已升级到 1.1.0），WebDAV 走同目录 `settings.json`；老数据首次同步按「刚改过」处理，不会被另一台设备的出厂设置覆盖，新装机器也不会推空设置；服务器没有 `/settings` 时只在设置页提示「服务器还不支持分类/预算同步」，不影响账目同步。
- **2.0.1**：修 WebDAV 测试连接报 `Expected one of [OPTIONS, GET, HEAD, POST, PUT, DELETE, TRACE, PATCH] but was MKCOL`——Android 自带的 `HttpURLConnection` 不允许 MKCOL 这类自定义方法，网络层整体换成 OkHttp（内置服务器、自建服务器的 REST 路径同样走 OkHttp，行为不变）。
- **2.0.0**：云同步可自配置——设置页新增「同步设置」，同步方式在**内置服务器 / 自建服务器 / WebDAV** 之间随时切换，填完地址与凭据可以「测试连接」再保存，保存即作废旧水位、立刻重同步一次；WebDAV 走整库 JSON 快照（先 GET 云端 ledger.json、按 uuid 与 updated_at 合并进本地、再把整库含墓碑 PUT 回去，目录逐层 MKCOL 自动建），坚果云 / Nextcloud / Alist / 群晖都能用；自配置后端放开明文 http，自签证书另有「允许自签名证书」开关（只作用于自配置那条连接，内置服务器的固定证书不受影响）；换目标按配置签名自动重置增量水位，不同后端的水位互不污染。
- **1.10.0**：写备注时备注框不再被输入法挡住——点开备注框后自绘数字键盘自动收起、底部导航让位，整页跟着键盘上移，备注框滚到键盘正上方；键盘上方只留「完成 / 保存」（保存成功自动收键盘）；选分类、改日期、切收支时也会顺手收掉键盘，数字键盘立刻回来。
- **1.9.1**：账单页加「上月结余」——三格汇总（支出/收入/结余）下面单独一块，显示本月 1 号之前所有账目的累计结余，结余 = 上月结余 + 本月收入 − 本月支出；上月结余不写入数据库、不重复结转，改历史账目会自动重算，也不进本月收入合计；统计页同步口径（结余含上月结转，并单独列出上月结余）。
- **1.8.3**：记一笔页切收支也改成两页对滑（分类格滑出/滑入，不再是瞬时替换），日期与备注区保持原地不动、不闪不丢焦点；「上次金额」提示改到 IO 线程查，切收支/换分类的那一帧不再被数据库查询卡住。
- **1.8.2**：修换页动画的闪帧与卡顿——账单页/统计页改成真正的两页对滑（旧页滑出、新页滑入，两页同时在场，不再有「内容瞬间替换」的一帧闪动），去掉逐帧透明度混合，改走 graphicsLayer 位移，300ms 缓出；记一笔页切收支改成「新内容一开始就摆在偏移位再滑回」，同样不再闪；换页动画进行中关掉非当前页的手势，连滑不会跳两月。
- **1.8.1**：滑动/切换加换页动画——记一笔页切支出收入、账单页与统计页换月份时，新内容从滑动那一侧滑入（22% 屏宽位移 + 轻微淡入，260ms）；底部五个标签切换加了 220ms 淡入淡出。
- **1.8.0**：加滑动手势——记一笔页左右滑动切换支出/收入（左滑收入、右滑支出）；账单页、统计页左右滑动切换月份（左滑下个月、右滑上个月）。手势阈值 56dp，纵向滚动与点击不受影响。
- **1.7.2**：预算条加「日均」——按含今天在内的剩余天数算每天最多能花多少（未来月份按整月天数，历史月份不显示）；超支时显示「预算已花完，每天 ¥0」并标出超支额。
- **1.7.1**：修趋势卡最高的那根柱把「11月」标签压出卡片的问题（行高改 68dp、柱子最高 44dp、标签底部对齐）；上月无记录时对比文案改成灰色，不再误判为「涨」。
- **1.7.0**：月预算（设置页可设/清除，账单页顶部显示已花、剩余与进度条，80% 起变黄、超支变红）；统计页加近 6 个月支出柱状图、环比上月与日均；设置页加「导出全部账目 CSV」（带 BOM，走系统分享）和「从云端全量重拉」（清同步水位后重拉，只合并不删除）；记一笔页空金额时显示该分类上次的金额，点一下填入；服务器加 ledger.db 每日备份（04:20，保留 7 份）。
- **1.6.2**：记一笔页去掉「分类 / 管理 ›」那一行（分类管理统一收进设置页），分类格直接跟在金额块下面，页面再省一行高度。
- **1.6.1**：底部导航加导航栏安全区（navigationBarsPadding），不再和系统手势小横线重叠；整条再降到 54dp、中间圆按钮 50dp；记一笔页分类卡片再缩小（图标 15sp、名称 11sp、竖向留白 5dp）。
- **1.6.0**：底部导航改版（整条压缩到 58dp，「记一笔」做成中间 56dp 大圆，两侧依次账单/统计、搜索/设置，新增设置页）；记一笔页整体紧凑化（金额 30sp、分类图标 17sp、键盘键 44dp、保存键 44dp），金额/分类/日期/备注一屏放得下不用滚。
- **1.5.0**：统计页点分类可查看该分类本月全部账目（底部面板，支持点开编辑/删除）；预置分类也能删除（记入本地隐藏名单，右上角「恢复默认」一键找回），分类列表不再显示「预置/自定义」标签。
- **1.4.0**：搜索页也能点开账目查看、编辑、删除（与账单页共用详情/删除确认弹窗）；记一笔保存后不再自动跳到账单页，改为留在本页并清空金额与备注，方便连续记账。
- **1.3.0**：分类管理独立成页（新建分类可挑图标、常用分类一键填入、整表上下移排序、预置分类只读）；界面整体重做配色与圆角（纸张底 + 墨绿 + 陶土色）、月份条与账目行改版、删除确认保留。
- **1.2.0**：自定义分类（记一笔页「＋」新增/管理，预置分类之外可自建，存 SharedPreferences）；删除账目增加二次确认弹窗，并提示「删除后会同步到云端」。
- **1.1.0**：接入云端同步（uuid、增量拉取、软删除墓碑、离线补传）、数据库 v2 迁移、自签证书单域名信任。
- **1.0.0**：纯本地四页 MVP。













