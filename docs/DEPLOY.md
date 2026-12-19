# 部署示例（自建服务器）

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

## 每日备份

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

页面是单文件 `server/app/admin/index.html`，原生 JS，没有构建步骤，改完直接覆盖 `/opt/ledger/app/admin/index.html` 刷新即可。
