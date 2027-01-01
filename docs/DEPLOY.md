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

端口只对公网开放 22 / 443，443 交给 nginx 容器做反向代理，把 `/ledger/` 路径转发到 uvicorn。uvicorn 绑在 docker 网桥网关 `172.18.0.1` 上：容器里的 nginx 能连，公网直连 3011 进不来。部署在反向代理后面时设置 `LEDGER_TRUST_PROXY=1`，登录限速才会按 nginx 写入的 `X-Real-IP`（`$remote_addr`）计算；`X-Forwarded-For` 只取最右一跳且必须是合法 IP，不信任客户端可伪造的最左项；nginx 应覆盖 `X-Forwarded-For` 为 `$remote_addr`。直连时保持默认 `0`，避免伪造请求头绕过限速。

```bash
# 排查（health 只返回 {"ok":true}，不暴露版本或账目数量）
systemctl status ledger-api
sudo journalctl -u ledger-api -n 50 --no-pager
curl -s https://<你的域名>/ledger/api/v1/health

# 更新代码前先备份当前版本。main.py 依赖同包的 ai.py 和 httpx。
scp server/requirements.txt <user>@<host>:/opt/ledger/
ssh <user>@<host> '/opt/ledger/.venv/bin/pip install -r /opt/ledger/requirements.txt'
scp server/app/ai.py server/app/main.py <user>@<host>:/opt/ledger/app/
ssh <user>@<host> 'sudo systemctl restart ledger-api'

# 改反代（先在宿主机改配置，再校验、再 reload）
sudo cp -a /etc/nginx/nginx.conf /etc/nginx/nginx.conf.bak-$(date +%s)
# …编辑 /etc/nginx/nginx.conf…
sudo nginx -t && sudo nginx -s reload
```

仓库里对应的产物：`server/deploy/ledger-api.azure.service`（systemd 单元）、`server/deploy/azure-nginx-location.conf`（nginx 443 server 块的反代片段）、`server/deploy/backup.sh` + `server/deploy/ledger-backup.cron`（每日备份与定时条目）。

## 已搁置的 AI 分类服务（仅存档）

「一句话」入口已移除，客户端相关 AI 代码 `SentenceDialog.kt`、`AiCatalog.kt`、`SentenceDraft.kt` 已删除，主同步服务 `app.main:app` 不再挂载 `/api/v1/ai/*` 路由。`server/app/ai.py` 及以下独立服务说明仅作将来恢复时参考；搁置期间若线上曾部署 `ledger-ai.service` 或插入 `azure-ai-only.conf` 两条路径，应停用服务并移除对应反代路径。

「记一笔 → 一句话」使用本地 VoiceParser，输入一笔包含金额的文字即可预览。点「填入草稿」只会替换当前新建表单，核对后点「保存」才写入 SQLite。已有同步行为不变。语音入口仍使用系统语音识别和原有本地规则。

每次打开时 AI 默认关闭。开启后还要点「确认仅请求虚构例句分类表」。使用已配置的 HTTPS 自建服务和 Bearer 令牌，拒绝跳转、明文和跳过证书校验。可点「改用独立服务」临时填写地址（到 `/api/v1`）和独立令牌，没有合格的 REST 配置时直接显示这两个输入框。退出对话框即丢弃，不改同步目标。不要在 App 输入 Gemini 密钥。

- `POST /api/v1/ai/categories` 仅接受固定的 UTF-8 JSON 字节串 `{"catalog":"v1","confirmed":true}`，不含额外空格。上限 128 字节，每个单进程全局每分钟 6 次，单次上游总超时 8 秒。只调用固定模型，禁止重定向和自动切换模型。拒绝访问、限流、超时或响应异常时继续本地解析。
- 后端仅把代码内 32 个虚构例句一起交给模型，验证全部分类后在进程内缓存。手机在本地匹配，只对归入「其他」的支出建议仍可用的分类。不要向此接口发送真实金额、日期、商户、备注、身份、原文、自定义分类或匹配编号。若调整词表，客户端和服务端必须一起更新协议版本。
- `GET /api/v1/ai/health` 的 `configured` 只描述配置条件，不访问模型，也不能证明服务可用。
- [免费层定价](https://ai.google.dev/gemini-api/docs/pricing#gemini-3.5-flash-lite)列有 `gemini-3.5-flash-lite`。按[附加条款](https://ai.google.dev/gemini-api/terms)，免费服务的输入输出可能用于产品改进并由人工审阅，不得提交敏感、个人或机密信息。仅用于符合条款的成年开发者专业或商业场景。个人消费场景、可能面向未成年人的应用，以及向欧洲经济区、英国或瑞士用户提供免费服务的情形均保持关闭。
- 部署者须核实服务器和每个实际用户的[可用地区](https://ai.google.dev/gemini-api/docs/available-regions)、使用资格、当前模型可用性以及项目未关联付费账单。单用户部署通过 `LEDGER_AI_SERVER_REGION` 和 `LEDGER_AI_USER_REGION` 指定已核实的两位地区码，仅接受代码内保守子集。这是部署者声明，不会自动检测位置。变更地区、用户或计费状态前先停用。不支持的地区（含香港）或任何不确定情形均不可开启，不得使用代理绕过。
- 默认拒绝模型请求。只有上述条件全部满足并经复核，且服务端的 `LEDGER_AI_FREE_ONLY_VERIFIED`、`LEDGER_AI_TERMS_VERIFIED`、`LEDGER_AI_ENABLED` 均为 `1`，才会读取仅由受保护的服务端环境提供的 `GEMINI_API_KEY`。不得在代码、命令行、Git、日志或客户端保存密钥。403、429 不重试或改用其他模型。

### 硅基流动：一次预生成、长期本地缓存（推荐）

应用不直接调用模型，API 仍只允许固定的 v1 虚构例句请求。使用官方价格页标为免费的 `THUDM/GLM-Z1-9B-0414`；每次重新生成前核实[官方定价](https://www.siliconflow.cn/pricing)，模型价格改变时不要发起调用。预生成固定的分类表时请求 `thinking_budget=128`、`max_tokens=1024`，但上游是否严格遵守思考预算以返回 usage 为准。只接收经过模型 ID、版本、长度和标签白名单验证的完整结果。

- 在有网络的授权服务器运行 `python -m app.warm_catalog /tmp/catalog-v1.json`，密钥通过隐藏输入提供，仅保留生成完成的固定虚构词分类表，不保留模型密钥、原始响应或思考内容。不自动重试、不自动调用收费模型。
- 核对分类结果后，使用 `sudo install -o root -g root -m 0600 /tmp/catalog-v1.json /etc/ledger-ai/catalog-v1.json`。在 `/etc/systemd/system/ledger-ai.service.d/20-siliconflow.conf` 部署 `server/deploy/ledger-ai-siliconflow.conf`，执行 `sudo systemctl daemon-reload && sudo systemctl restart ledger-ai` 并验证 health 的 configured 为 true 及授权分类接口。
- 运行中的服务只有本地网桥访问权限，不持有上游密钥、不调用上游；每次从 systemd 加载的只读缓存读取，重启仍有效。缓存无效、缺失或未启用则拒绝并由客户端回退本地解析。更新分类表时重新生成、校验后原子替换，再重启服务。撤销时移除本次 drop-in 并重启即可恢复原禁用状态。
- Android 中仍使用独立服务 HTTPS 地址（`https://<你的域名>/ledger/api/v1`）和既有独立服务访问令牌（不是模型平台 API Key）。只允许本人访问，不分享令牌或模型密钥。

本次 Azure 验收（2026-12-27）：生成 32 项分类共 21.01 秒；请求思考预算 128，但提供商实际报告 1070 思考 tokens，未严格遵守该上限。已验证线上授权接口三次均返回 32 项一致缓存，耗时 225、223、17 ms；未授权 401，额外文本 400，旧同步入口仍为 404。原配置备份位于服务器 `/etc/ledger-ai/pre-siliconflow.*/`。服务无模型密钥、无外网权限，不会在日常记账时产生上游调用。

以下 Gemini 配置仅为之前的受限方案参考，当前仍保持禁用。

### 仅部署分类接口

主同步服务 `app.main:app` 不再挂载 AI 路由。恢复时使用独立实例 `app.ai:standalone`，避免向同步服务重新开放 AI 路径；若旧同步服务已下线，同样使用独立实例。

1. 核实端口空闲和 Docker 网桥地址，备份 Nginx、相关防火墙配置及已有服务文件。把 `app/ai.py` 放入 `/opt/ledger-ai/app/`，以独立虚拟环境 `/opt/ledger-ai/.venv` 安装 `requirements.txt`。无需 SQLite 或管理员账户。
2. 在仅 root 可读的 `/etc/ledger-ai/token` 中安全生成独立随机 Bearer 令牌（目录 0700，文件 0600），由 systemd LoadCredential 传入。安装 `server/deploy/ledger-ai.service`，核实地区配置。示例针对未开放地区，禁用 Gemini 并限制网络仅能访问本地网桥和回环。
3. 只允许现有 HTTPS 反代容器经指定网桥访问内部端口。启动服务，在对应 443 虚拟主机插入 `server/deploy/azure-ai-only.conf` 两条精确路径，保留原 `/ledger/` 规则。先执行 `nginx -t` 再平滑重载。若容器 IP 变动需复核窄范围防火墙规则。
4. 验证 HTTPS 健康检查、未认证 401、已认证合成请求关闭时 503、超限 413 和旧路径原状态。回滚时仅撤销两条新增路径，检查配置再重载，停用独立服务并撤销本次网桥规则。配置存在后续修改时不可整份覆盖。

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
