# 项目结构

```
app/src/main/java/com/ledgerbook/
  MainActivity.kt        单 Activity + 底部导航 + 同步触发
  model/Tx.kt            账目实体
  data/LedgerDb.kt       SQLiteOpenHelper（v2 含同步列，带 v1→v2 迁移）+ LedgerRepo
  data/SyncMerge.kt      云端行合并决策（纯函数，可单测）
  data/SyncConfigStore.kt  同步方式与凭据（SharedPreferences）
  data/SettingsSync.kt   分类 / 月预算的整份快照与修改时间（LWW 同步用）
  net/Http.kt            公共 HTTP 层（OkHttp、超时、可选跳过证书校验）
  net/TxJson.kt          账目线上 JSON 格式（REST 与 WebDAV 共用）
  net/Api.kt             自建服务器的 REST 客户端（base + token 可配）
  net/WebDav.kt          WebDAV 整库快照客户端（GET / PUT / MKCOL + Basic）
  net/Sync.kt            同步引擎（按模式分发）+ 同步状态
  net/Updater.kt         检查最新 Release（优先 Gitee，失败回退 GitHub）、下载 APK 并调起系统安装器
  net/UpdateVersion.kt   版本号比较（语义化数字段）
  ui/AddScreen.kt        记一笔
  ui/ListScreen.kt       账单（含云同步状态条）
  ui/StatScreen.kt       统计
  ui/SearchScreen.kt     搜索
  ui/SettingsScreen.kt   设置（同步/同步设置入口/分类入口/数据/关于/更新）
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

## 顶层目录

| 路径 | 说明 |
| --- | --- |
| `app/` | Android 应用（Gradle 模块） |
| `server/` | FastAPI 同步后端、管理台、部署文件与测试 |
| `scripts/` | 本地构建脚本（`scripts/build-apk.ps1`） |
| `docs/` | 构建、同步、部署、项目结构与更新日志文档 |
| `.github/` | GitHub Actions CI/Release 工作流与 Issue/PR 模板 |
| `.workflow/` | Gitee Go 流水线（tag 触发构建并发布 Gitee Release） |

## 测试

- 客户端单测：`app/src/test/java/com/ledgerbook/`（金额/日期格式化、同步合并决策、版本号比较）
- 服务端测试：`server/tests/`（管理员会话、改密吊销旧会话、登录限速清理）

```bash
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
python3 -m unittest discover -s server/tests -v
```

更多开发约定见 [CONTRIBUTING.md](../CONTRIBUTING.md)。
