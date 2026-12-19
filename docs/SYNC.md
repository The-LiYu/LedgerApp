# 数据与同步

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

## 服务端接口与文件

后端在 `server/`，与服务器 `/opt/ledger/` 同源：

| 文件 | 作用 |
| --- | --- |
| `server/app/main.py` | FastAPI + sqlite3，Bearer Token 鉴权，`/health` `/sync` `POST /tx` `DELETE /tx/{uuid}` `/tx` `/stats`，2.1 起加 `GET/PUT /settings`（meta 表存整份设置） |
| `server/requirements.txt` | fastapi / uvicorn |
| `server/deploy/ledger-api.service` | systemd 单 worker，127.0.0.1:3011，内存上限 300M |
| `server/ledger_cert.pem` | 服务器自签证书文件 |

部署步骤与管理台见 [DEPLOY.md](DEPLOY.md)。
