"""记账本 API（FastAPI + SQLite）

设计要点：
- 单用户私用，Bearer Token 鉴权；token 可多枚管理（每台设备一枚），文件 token 保留为引导用。
- 客户端离线记一笔时本地生成 uuid，联网后按 uuid 幂等上送；服务端按 updated_at 做 last-write-wins。
- 删除是软删除（deleted=1），保证多端同步时能拿到「已删除」这一事实。
- /admin 是给管理员用的网页控制台：账号密码登录（cookie 会话），管 token、看数据、下载/删除备份。
"""
from __future__ import annotations

import base64
import hashlib
import hmac
import ipaddress
import os
import re
import secrets
import sqlite3
import subprocess
import time
import uuid as uuidlib
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any, Optional
from urllib.parse import urlsplit

from fastapi import Depends, FastAPI, Header, HTTPException, Query, Request, Response
from fastapi.responses import FileResponse, RedirectResponse
from pydantic import BaseModel, Field, field_validator

DB_PATH = os.environ.get("LEDGER_DB", "/opt/ledger/data/ledger.db")
TOKEN_FILE = os.environ.get("LEDGER_TOKEN_FILE", "/opt/ledger/token")
BACKUP_DIR = Path(os.environ.get("LEDGER_BACKUP_DIR", "/opt/ledger/backup"))
BACKUP_SCRIPT = os.environ.get("LEDGER_BACKUP_SCRIPT", "/opt/ledger/bin/backup.sh")
ADMIN_KEY_FILE = Path(os.environ.get("LEDGER_ADMIN_KEY", "/opt/ledger/admin.key"))
INITIAL_PW_FILE = Path(os.environ.get("LEDGER_INITIAL_PW", "/opt/ledger/admin-initial-password"))
ADMIN_HTML = Path(__file__).resolve().parent / "admin" / "index.html"

VERSION = "1.2.0"
COOKIE_NAME = "ledger_admin"
SESSION_HOURS = 12
PBKDF2_ITERS = 200_000
BACKUP_RE = re.compile(r"^ledger-\d{8}-\d{6}\.db\.gz$")
MAX_FUTURE_SKEW_MS = 5 * 60 * 1000
LOGIN_WINDOW = 300
LOGIN_MAX_FAILS = 5
LOGIN_MAX_KEYS = 4096
# 只有部署在可信反向代理后面时才读取代理写入的客户端 IP；直连时用连接地址
TRUST_PROXY = os.environ.get("LEDGER_TRUST_PROXY", "0") == "1"
LOGIN_FAILS: dict[str, list[float]] = {}


def read_token() -> str:
    with open(TOKEN_FILE, "r", encoding="utf-8") as f:
        return f.read().strip()


def init_db() -> None:
    os.makedirs(os.path.dirname(DB_PATH), exist_ok=True)
    with sqlite3.connect(DB_PATH) as conn:
        conn.executescript(
            """
            CREATE TABLE IF NOT EXISTS tx (
                uuid        TEXT PRIMARY KEY,
                type        INTEGER NOT NULL,
                amount      INTEGER NOT NULL,
                category    TEXT NOT NULL,
                note        TEXT NOT NULL DEFAULT '',
                day         TEXT NOT NULL,
                created_at  INTEGER NOT NULL,
                updated_at  INTEGER NOT NULL,
                deleted     INTEGER NOT NULL DEFAULT 0
            );
            CREATE INDEX IF NOT EXISTS idx_tx_day ON tx(day);
            CREATE INDEX IF NOT EXISTS idx_tx_updated ON tx(updated_at);

            -- 键值表：目前只放客户端设置（分类顺序/图标、月预算）这一整份 JSON
            CREATE TABLE IF NOT EXISTS meta (
                key        TEXT PRIMARY KEY,
                value      TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            );

            -- 管理员账号（目前只有 admin 一个）；session_version 改密码时递增，让旧 cookie 失效
            CREATE TABLE IF NOT EXISTS admin (
                username        TEXT PRIMARY KEY,
                pass_hash       TEXT NOT NULL,
                salt            TEXT NOT NULL,
                updated_at      INTEGER NOT NULL,
                session_version INTEGER NOT NULL DEFAULT 1
            );

            -- 设备 token，可多枚，可单独停用
            CREATE TABLE IF NOT EXISTS api_token (
                id           INTEGER PRIMARY KEY AUTOINCREMENT,
                name         TEXT NOT NULL,
                token        TEXT NOT NULL UNIQUE,
                enabled      INTEGER NOT NULL DEFAULT 1,
                created_at   INTEGER NOT NULL,
                last_used_at INTEGER NOT NULL DEFAULT 0
            );
            """
        )
        if "refunded" not in {row[1] for row in conn.execute("PRAGMA table_info(tx)")}:
            conn.execute("ALTER TABLE tx ADD COLUMN refunded INTEGER NOT NULL DEFAULT 0")
        if "budget_excluded" not in {row[1] for row in conn.execute("PRAGMA table_info(tx)")}:
            conn.execute("ALTER TABLE tx ADD COLUMN budget_excluded INTEGER NOT NULL DEFAULT 0")
        admin_cols = {row[1] for row in conn.execute("PRAGMA table_info(admin)")}
        if "session_version" not in admin_cols:
            conn.execute(
                "ALTER TABLE admin ADD COLUMN session_version INTEGER NOT NULL DEFAULT 1"
            )
        conn.commit()


def hash_password(password: str, salt_hex: str) -> str:
    dk = hashlib.pbkdf2_hmac("sha256", password.encode(), bytes.fromhex(salt_hex), PBKDF2_ITERS)
    return dk.hex()


def verify_password(password: str, salt_hex: str, expected: str) -> bool:
    return hmac.compare_digest(hash_password(password, salt_hex), expected)


def ensure_admin() -> None:
    """首次启动建 admin 账号，随机初始密码写到一个只有本机能读的文件里。"""
    with sqlite3.connect(DB_PATH) as conn:
        row = conn.execute("SELECT COUNT(*) FROM admin").fetchone()
        if row and row[0] > 0:
            return
        password = secrets.token_urlsafe(12)
        salt = secrets.token_hex(16)
        conn.execute(
            "INSERT INTO admin (username, pass_hash, salt, updated_at) VALUES (?, ?, ?, ?)",
            ("admin", hash_password(password, salt), salt, int(time.time())),
        )
        conn.commit()
    INITIAL_PW_FILE.parent.mkdir(parents=True, exist_ok=True)
    INITIAL_PW_FILE.write_text(
        f"用户名: admin\n密码: {password}\n（登录 /admin 后请立即修改，改完这个文件会被删掉）\n",
        encoding="utf-8",
    )
    os.chmod(INITIAL_PW_FILE, 0o600)
    print(f"[ledger] 已创建管理员账号 admin，初始密码见 {INITIAL_PW_FILE}", flush=True)


def admin_key() -> bytes:
    if ADMIN_KEY_FILE.exists():
        return bytes.fromhex(ADMIN_KEY_FILE.read_text(encoding="utf-8").strip())
    ADMIN_KEY_FILE.parent.mkdir(parents=True, exist_ok=True)
    key = secrets.token_bytes(32)
    ADMIN_KEY_FILE.write_text(key.hex(), encoding="utf-8")
    os.chmod(ADMIN_KEY_FILE, 0o600)
    return key


def sign(raw: str) -> str:
    return hmac.new(admin_key(), raw.encode(), hashlib.sha256).hexdigest()


def make_session(username: str, session_version: int = 1) -> str:
    raw = f"{username}|{session_version}|{int(time.time()) + SESSION_HOURS * 3600}"
    b64 = base64.urlsafe_b64encode(raw.encode()).decode().rstrip("=")
    return f"{b64}.{sign(raw)}"


def parse_session(value: Optional[str]) -> Optional[tuple[str, int]]:
    if not value or "." not in value:
        return None
    b64, sig = value.rsplit(".", 1)
    try:
        raw = base64.urlsafe_b64decode(b64 + "=" * (-len(b64) % 4)).decode()
    except Exception:
        return None
    if not hmac.compare_digest(sig, sign(raw)):
        return None
    username, sep1, rest = raw.partition("|")
    version_s, sep2, exp = rest.partition("|")
    if not sep1 or not sep2 or not version_s.isdigit() or not exp.isdigit():
        return None
    if int(exp) < time.time():
        return None
    return (username, int(version_s)) if username else None


def require_admin(request: Request) -> str:
    parsed = parse_session(request.cookies.get(COOKIE_NAME))
    if not parsed:
        raise HTTPException(status_code=401, detail="请先登录")
    username, session_version = parsed
    with sqlite3.connect(DB_PATH) as conn:
        row = conn.execute(
            "SELECT session_version FROM admin WHERE username=?", (username,)
        ).fetchone()
    if row is None:
        raise HTTPException(status_code=401, detail="账号不存在")
    if row[0] != session_version:
        raise HTTPException(status_code=401, detail="登录已失效，请重新登录")
    return username


def set_session_cookie(request: Request, response: Response, username: str, version: int) -> None:
    secure = request.headers.get("x-forwarded-proto", "").lower() == "https"
    response.set_cookie(
        COOKIE_NAME,
        make_session(username, version),
        max_age=SESSION_HOURS * 3600,
        httponly=True,
        secure=secure,
        samesite="lax",
        path="/",
    )


def _expected_scheme(request: Request) -> str:
    if TRUST_PROXY:
        proto = request.headers.get("x-forwarded-proto", "").split(",")[0].strip().lower()
        if proto in ("http", "https"):
            return proto
    return request.url.scheme.lower()


def _origin_parts(value: str) -> Optional[tuple[str, str, int]]:
    try:
        parsed = urlsplit(value.strip())
        if parsed.scheme not in ("http", "https") or not parsed.hostname:
            return None
        if parsed.username is not None or parsed.password is not None:
            return None
        port = parsed.port
    except ValueError:
        return None
    scheme = parsed.scheme.lower()
    default_port = 443 if scheme == "https" else 80
    return scheme, parsed.hostname.lower(), port if port is not None else default_port


def _host_parts(value: str) -> Optional[tuple[str, int]]:
    try:
        parsed = urlsplit("//" + value.strip())
        if parsed.path not in ("", "/") or parsed.query or parsed.fragment:
            return None
        if parsed.username is not None or parsed.password is not None or not parsed.hostname:
            return None
        return parsed.hostname.lower(), parsed.port if parsed.port is not None else -1
    except ValueError:
        return None


def guard_origin(request: Request) -> None:
    """带 cookie 的写操作只接受同源请求，挡掉跨站表单。"""
    source = request.headers.get("origin") or request.headers.get("referer") or ""
    origin = _origin_parts(source)
    host = _host_parts(request.headers.get("host", ""))
    if origin is None or host is None:
        raise HTTPException(status_code=403, detail="跨站请求已拒绝")
    scheme, origin_host, origin_port = origin
    expected_scheme = _expected_scheme(request)
    host_name, host_port = host
    expected_port = host_port if host_port != -1 else (443 if expected_scheme == "https" else 80)
    if scheme != expected_scheme or origin_host != host_name or origin_port != expected_port:
        raise HTTPException(status_code=403, detail="跨站请求已拒绝")


@asynccontextmanager
async def lifespan(_: FastAPI):
    init_db()
    ensure_admin()
    BACKUP_DIR.mkdir(parents=True, exist_ok=True)
    yield


app = FastAPI(
    title="记账本 API",
    version=VERSION,
    lifespan=lifespan,
    docs_url=None,
    redoc_url=None,
    openapi_url=None,
)


def get_db() -> sqlite3.Connection:
    conn = sqlite3.connect(DB_PATH, timeout=10)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode=WAL")
    try:
        yield conn
    finally:
        conn.close()


def auth(authorization: Optional[str] = Header(default=None)) -> None:
    """接受文件里的引导 token，或 api_token 表里任一启用的 token。"""
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="missing bearer token")
    token = authorization[7:].strip()
    try:
        bootstrap = read_token()
    except OSError:
        bootstrap = ""
    if bootstrap and hmac.compare_digest(token, bootstrap):
        return
    now = int(time.time() * 1000)
    with sqlite3.connect(DB_PATH) as conn:
        row = conn.execute(
            "SELECT id, last_used_at FROM api_token WHERE token=? AND enabled=1", (token,)
        ).fetchone()
        if row is None:
            raise HTTPException(status_code=403, detail="bad token")
        # 一分钟内重复用不反复写库
        if now - int(row[1]) > 60_000:
            conn.execute("UPDATE api_token SET last_used_at=? WHERE id=?", (now, row[0]))
            conn.commit()


class TxIn(BaseModel):
    uuid: str = Field(default="", max_length=36)
    type: int = Field(ge=0, le=1)
    amount: int = Field(gt=0, le=99_999_999_999, description="金额，单位：分")
    category: str = Field(min_length=1, max_length=20)
    note: str = Field(default="", max_length=60)
    day: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    created_at: int = Field(default=0, ge=0)
    updated_at: int = Field(default=0, ge=0)
    refunded: Optional[bool] = None
    budget_excluded: Optional[bool] = None

    @field_validator("created_at", "updated_at")
    @classmethod
    def _not_future(cls, value: int) -> int:
        if value > int(time.time() * 1000) + MAX_FUTURE_SKEW_MS:
            raise ValueError("timestamp too far in the future")
        return value


class TxOut(BaseModel):
    uuid: str
    type: int
    amount: int
    category: str
    note: str
    day: str
    created_at: int
    updated_at: int
    deleted: int
    refunded: bool
    budget_excluded: bool


def row_to_dict(r: sqlite3.Row) -> dict[str, Any]:
    return {k: r[k] for k in r.keys()}


@app.get("/api/v1/health")
def health() -> dict[str, Any]:
    return {"ok": True}


@app.get("/api/v1/sync", response_model=list[TxOut], dependencies=[Depends(auth)])
def sync(
    since: int = Query(default=0, ge=0, description="只返回 updated_at > since 的记录，单位毫秒"),
    limit: int = Query(default=2000, ge=1, le=5000),
    db: sqlite3.Connection = Depends(get_db),
) -> list[dict[str, Any]]:
    rows = db.execute(
        "SELECT * FROM tx WHERE updated_at > ? ORDER BY updated_at ASC LIMIT ?",
        (since, limit),
    ).fetchall()
    return [row_to_dict(r) for r in rows]


@app.post("/api/v1/tx", response_model=TxOut, dependencies=[Depends(auth)])
def upsert_tx(payload: TxIn, db: sqlite3.Connection = Depends(get_db)) -> dict[str, Any]:
    now = int(time.time() * 1000)
    uid = payload.uuid or str(uuidlib.uuid4())
    created = payload.created_at or now
    updated = payload.updated_at or now

    existing = db.execute("SELECT * FROM tx WHERE uuid=?", (uid,)).fetchone()
    if existing is not None and existing["updated_at"] > updated:
        # 服务端更新，客户端提交的是旧数据：保持服务端
        return row_to_dict(existing)

    refunded = payload.refunded
    if refunded is None:
        # 旧客户端未发送此字段，编辑时保留已有标记。
        refunded = bool(existing and existing["refunded"])
    budget_excluded = payload.budget_excluded
    if budget_excluded is None:
        budget_excluded = bool(existing and existing["budget_excluded"])
    db.execute(
        """
        INSERT INTO tx (uuid, type, amount, category, note, day, created_at, updated_at, deleted, refunded, budget_excluded)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)
        ON CONFLICT(uuid) DO UPDATE SET
            type=excluded.type,
            amount=excluded.amount,
            category=excluded.category,
            note=excluded.note,
            day=excluded.day,
            updated_at=excluded.updated_at,
            refunded=excluded.refunded,
            budget_excluded=excluded.budget_excluded,
            deleted=0
        """,
        (uid, payload.type, payload.amount, payload.category, payload.note, payload.day, created, updated,
         payload.type == 0 and refunded, payload.type == 0 and budget_excluded),
    )
    db.commit()
    row = db.execute("SELECT * FROM tx WHERE uuid=?", (uid,)).fetchone()
    return row_to_dict(row)


@app.delete("/api/v1/tx/{tx_uuid}", response_model=TxOut, dependencies=[Depends(auth)])
def delete_tx(tx_uuid: str, db: sqlite3.Connection = Depends(get_db)) -> dict[str, Any]:
    now = int(time.time() * 1000)
    row = db.execute("SELECT * FROM tx WHERE uuid=?", (tx_uuid,)).fetchone()
    if row is None:
        raise HTTPException(status_code=404, detail="not found")
    db.execute("UPDATE tx SET deleted=1, updated_at=? WHERE uuid=?", (now, tx_uuid))
    db.commit()
    return row_to_dict(db.execute("SELECT * FROM tx WHERE uuid=?", (tx_uuid,)).fetchone())


@app.get("/api/v1/tx", response_model=list[TxOut], dependencies=[Depends(auth)])
def list_month(
    month: Optional[str] = Query(default=None, pattern=r"^\d{4}-\d{2}$"),
    db: sqlite3.Connection = Depends(get_db),
) -> list[dict[str, Any]]:
    if month:
        rows = db.execute(
            "SELECT * FROM tx WHERE deleted=0 AND day LIKE ? ORDER BY day DESC, created_at DESC",
            (f"{month}%",),
        ).fetchall()
    else:
        rows = db.execute(
            "SELECT * FROM tx WHERE deleted=0 ORDER BY day DESC, created_at DESC"
        ).fetchall()
    return [row_to_dict(r) for r in rows]


@app.get("/api/v1/stats", dependencies=[Depends(auth)])
def stats(
    month: Optional[str] = Query(default=None, pattern=r"^\d{4}-\d{2}$"),
    db: sqlite3.Connection = Depends(get_db),
) -> dict[str, Any]:
    where = "deleted=0 AND refunded=0"
    args: tuple = ()
    if month:
        where += " AND day LIKE ?"
        args = (f"{month}%",)

    totals = {"expense": 0, "income": 0}
    for row in db.execute(f"SELECT type, SUM(amount) s FROM tx WHERE {where} GROUP BY type", args):
        totals["income" if row["type"] == 1 else "expense"] = row["s"] or 0

    cats = []
    for row in db.execute(
        f"SELECT type, category, SUM(amount) s, COUNT(*) n FROM tx WHERE {where} "
        "GROUP BY type, category ORDER BY s DESC",
        args,
    ):
        cats.append(
            {"type": row["type"], "category": row["category"], "sumCents": row["s"], "count": row["n"]}
        )

    return {
        "month": month,
        "expenseCents": totals["expense"],
        "incomeCents": totals["income"],
        "balanceCents": totals["income"] - totals["expense"],
        "categories": cats,
    }


class SettingsIn(BaseModel):
    """整份客户端设置（JSON 字符串），按 updated_at 走 last-write-wins。"""

    settings: str = Field(min_length=1, max_length=200_000)
    updated_at: int = Field(default=0, ge=0)

    @field_validator("updated_at")
    @classmethod
    def _not_future(cls, value: int) -> int:
        if value > int(time.time() * 1000) + MAX_FUTURE_SKEW_MS:
            raise ValueError("timestamp too far in the future")
        return value


@app.get("/api/v1/settings", dependencies=[Depends(auth)])
def get_settings(db: sqlite3.Connection = Depends(get_db)) -> dict[str, Any]:
    row = db.execute("SELECT value, updated_at FROM meta WHERE key='settings'").fetchone()
    if row is None:
        return {"settings": None, "updated_at": 0}
    return {"settings": row["value"], "updated_at": row["updated_at"]}


@app.put("/api/v1/settings", dependencies=[Depends(auth)])
def put_settings(payload: SettingsIn, db: sqlite3.Connection = Depends(get_db)) -> dict[str, Any]:
    row = db.execute("SELECT value, updated_at FROM meta WHERE key='settings'").fetchone()
    if row is not None and row["updated_at"] > payload.updated_at:
        # 服务端更新，客户端提交的是旧设置：返回服务端这份，让客户端自己覆盖本地
        return {"settings": row["value"], "updated_at": row["updated_at"], "saved": False}

    db.execute(
        """
        INSERT INTO meta (key, value, updated_at) VALUES ('settings', ?, ?)
        ON CONFLICT(key) DO UPDATE SET value=excluded.value, updated_at=excluded.updated_at
        """,
        (payload.settings, payload.updated_at),
    )
    db.commit()
    return {"settings": payload.settings, "updated_at": payload.updated_at, "saved": True}


# ---------------------------------------------------------------- 管理控制台

class LoginIn(BaseModel):
    username: str = Field(min_length=1, max_length=32)
    password: str = Field(min_length=1, max_length=128)


class PasswordIn(BaseModel):
    old: str = Field(min_length=1, max_length=128)
    new: str = Field(min_length=8, max_length=128)


class TokenIn(BaseModel):
    name: str = Field(min_length=1, max_length=32)


class EnabledIn(BaseModel):
    enabled: bool


def _valid_ip(value: str) -> str:
    candidate = value.strip()
    if not candidate or len(candidate) > 64:
        return ""
    try:
        return str(ipaddress.ip_address(candidate))
    except ValueError:
        return ""


def _client_ip(request: Request) -> str:
    if TRUST_PROXY:
        # nginx 用 $remote_addr 覆盖 X-Real-IP；XFF 从左到右可被客户端伪造，只取最右一跳。
        real = _valid_ip(request.headers.get("x-real-ip", ""))
        if real:
            return real
        fwd = request.headers.get("x-forwarded-for", "")
        for hop in reversed(fwd.split(",")):
            parsed = _valid_ip(hop)
            if parsed:
                return parsed
    return request.client.host if request.client else "?"


def _prune_login_fails(now: float) -> None:
    for ip in list(LOGIN_FAILS):
        hits = [t for t in LOGIN_FAILS[ip] if now - t < LOGIN_WINDOW]
        if hits:
            LOGIN_FAILS[ip] = hits
        else:
            del LOGIN_FAILS[ip]
    while len(LOGIN_FAILS) > LOGIN_MAX_KEYS:
        LOGIN_FAILS.pop(next(iter(LOGIN_FAILS)))


def _record_login_fail(ip: str, now: Optional[float] = None) -> None:
    now = time.time() if now is None else now
    _prune_login_fails(now)
    hits = LOGIN_FAILS.get(ip)
    if hits is not None:
        hits.append(now)
        return
    while len(LOGIN_FAILS) >= LOGIN_MAX_KEYS:
        LOGIN_FAILS.pop(next(iter(LOGIN_FAILS)))
    LOGIN_FAILS[ip] = [now]


def _check_login_rate(ip: str) -> None:
    now = time.time()
    _prune_login_fails(now)
    hits = LOGIN_FAILS.get(ip, [])
    if len(hits) >= LOGIN_MAX_FAILS:
        raise HTTPException(status_code=429, detail="密码错误次数过多，请 5 分钟后再试")


@app.get("/admin")
@app.get("/admin/")
def admin_page() -> FileResponse:
    if not ADMIN_HTML.exists():
        raise HTTPException(status_code=500, detail="管理界面文件缺失")
    return FileResponse(ADMIN_HTML, media_type="text/html; charset=utf-8")


@app.get("/admin/api/me")
def admin_me(request: Request) -> dict[str, Any]:
    return {"username": require_admin(request)}


@app.post("/admin/api/login")
def admin_login(payload: LoginIn, request: Request, response: Response) -> dict[str, Any]:
    guard_origin(request)
    ip = _client_ip(request)
    _check_login_rate(ip)
    with sqlite3.connect(DB_PATH) as conn:
        row = conn.execute(
            "SELECT pass_hash, salt, session_version FROM admin WHERE username=?",
            (payload.username,),
        ).fetchone()
    if row is None or not verify_password(payload.password, row[1], row[0]):
        _record_login_fail(ip)
        raise HTTPException(status_code=401, detail="用户名或密码不对")
    LOGIN_FAILS.pop(ip, None)
    set_session_cookie(request, response, payload.username, row[2])
    if INITIAL_PW_FILE.exists():
        return {"username": payload.username, "initialPasswordPending": True}
    return {"username": payload.username, "initialPasswordPending": False}


@app.post("/admin/api/logout")
def admin_logout(request: Request, response: Response) -> dict[str, Any]:
    require_admin(request)
    response.delete_cookie(COOKIE_NAME, path="/")
    return {"ok": True}


@app.post("/admin/api/password")
def admin_password(payload: PasswordIn, request: Request, response: Response) -> dict[str, Any]:
    guard_origin(request)
    username = require_admin(request)
    with sqlite3.connect(DB_PATH) as conn:
        row = conn.execute(
            "SELECT pass_hash, salt, session_version FROM admin WHERE username=?", (username,)
        ).fetchone()
        if row is None or not verify_password(payload.old, row[1], row[0]):
            raise HTTPException(status_code=403, detail="原密码不对")
        salt = secrets.token_hex(16)
        new_version = row[2] + 1
        conn.execute(
            "UPDATE admin SET pass_hash=?, salt=?, updated_at=?, session_version=? "
            "WHERE username=?",
            (hash_password(payload.new, salt), salt, int(time.time()), new_version, username),
        )
        conn.commit()
    if INITIAL_PW_FILE.exists():
        INITIAL_PW_FILE.unlink(missing_ok=True)
    # 旧 cookie 全部失效，当前会话换发新 cookie，免得改完就被踢下线
    set_session_cookie(request, response, username, new_version)
    return {"ok": True}


@app.get("/admin/api/overview")
def admin_overview(request: Request) -> dict[str, Any]:
    require_admin(request)
    with sqlite3.connect(DB_PATH) as conn:
        live = conn.execute("SELECT COUNT(*) FROM tx WHERE deleted=0").fetchone()[0]
        tomb = conn.execute("SELECT COUNT(*) FROM tx WHERE deleted=1").fetchone()[0]
        last = conn.execute("SELECT MAX(updated_at) FROM tx").fetchone()[0] or 0
        settings_ts = conn.execute(
            "SELECT updated_at FROM meta WHERE key='settings'"
        ).fetchone()
        enabled_tokens = conn.execute(
            "SELECT COUNT(*) FROM api_token WHERE enabled=1"
        ).fetchone()[0]
    backups = sorted(
        [p for p in BACKUP_DIR.glob("ledger-*.db.gz") if BACKUP_RE.match(p.name)],
        key=lambda p: p.stat().st_mtime,
        reverse=True,
    )
    latest = backups[0] if backups else None
    return {
        "version": VERSION,
        "records": live,
        "deleted": tomb,
        "lastUpdatedAt": last,
        "settingsUpdatedAt": settings_ts[0] if settings_ts else 0,
        "dbBytes": os.path.getsize(DB_PATH) if os.path.exists(DB_PATH) else 0,
        "tokenCount": enabled_tokens,
        "backupCount": len(backups),
        "latestBackup": latest.name if latest else None,
        "latestBackupAt": int(latest.stat().st_mtime * 1000) if latest else 0,
        "initialPasswordPending": INITIAL_PW_FILE.exists(),
    }


@app.get("/admin/api/tokens")
def admin_tokens(request: Request) -> dict[str, Any]:
    require_admin(request)
    with sqlite3.connect(DB_PATH) as conn:
        rows = conn.execute(
            "SELECT id, name, token, enabled, created_at, last_used_at FROM api_token ORDER BY id DESC"
        ).fetchall()
    items = [
        {
            "id": r[0],
            "name": r[1],
            "token": r[2],
            "prefix": r[2][:8],
            "enabled": bool(r[3]),
            "createdAt": r[4],
            "lastUsedAt": r[5],
        }
        for r in rows
    ]
    try:
        bootstrap = read_token()
    except OSError:
        bootstrap = ""
    return {
        "items": items,
        "bootstrap": {"prefix": bootstrap[:8], "enabled": bool(bootstrap)},
    }


@app.post("/admin/api/tokens")
def admin_token_create(payload: TokenIn, request: Request) -> dict[str, Any]:
    guard_origin(request)
    require_admin(request)
    token = secrets.token_hex(32)
    now = int(time.time() * 1000)
    with sqlite3.connect(DB_PATH) as conn:
        cur = conn.execute(
            "INSERT INTO api_token (name, token, enabled, created_at, last_used_at) VALUES (?, ?, 1, ?, 0)",
            (payload.name.strip(), token, now),
        )
        conn.commit()
        new_id = cur.lastrowid
    return {"id": new_id, "name": payload.name.strip(), "token": token}


@app.post("/admin/api/tokens/{token_id}/enabled")
def admin_token_toggle(token_id: int, payload: EnabledIn, request: Request) -> dict[str, Any]:
    guard_origin(request)
    require_admin(request)
    with sqlite3.connect(DB_PATH) as conn:
        cur = conn.execute(
            "UPDATE api_token SET enabled=? WHERE id=?", (1 if payload.enabled else 0, token_id)
        )
        conn.commit()
        if cur.rowcount == 0:
            raise HTTPException(status_code=404, detail="token 不存在")
    return {"ok": True, "enabled": payload.enabled}


@app.delete("/admin/api/tokens/{token_id}")
def admin_token_delete(token_id: int, request: Request) -> dict[str, Any]:
    guard_origin(request)
    require_admin(request)
    with sqlite3.connect(DB_PATH) as conn:
        cur = conn.execute("DELETE FROM api_token WHERE id=?", (token_id,))
        conn.commit()
        if cur.rowcount == 0:
            raise HTTPException(status_code=404, detail="token 不存在")
    return {"ok": True}


def _backup_files() -> list[Path]:
    if not BACKUP_DIR.exists():
        return []
    files = [p for p in BACKUP_DIR.glob("ledger-*.db.gz") if BACKUP_RE.match(p.name)]
    return sorted(files, key=lambda p: p.stat().st_mtime, reverse=True)


@app.get("/admin/api/backups")
def admin_backups(request: Request) -> dict[str, Any]:
    require_admin(request)
    items = []
    for p in _backup_files():
        st = p.stat()
        items.append({"name": p.name, "bytes": st.st_size, "createdAt": int(st.st_mtime * 1000)})
    return {"items": items, "dir": str(BACKUP_DIR)}


@app.post("/admin/api/backups")
def admin_backup_now(request: Request) -> dict[str, Any]:
    guard_origin(request)
    require_admin(request)
    if not os.path.exists(BACKUP_SCRIPT):
        raise HTTPException(status_code=500, detail="备份脚本不存在")
    before = {p.name for p in _backup_files()}
    started = time.time()
    proc = subprocess.run(
        ["bash", BACKUP_SCRIPT], capture_output=True, text=True, timeout=120
    )
    output = (proc.stdout or "") + (proc.stderr or "")
    created = [p.name for p in _backup_files() if p.name not in before]
    if proc.returncode != 0:
        raise HTTPException(status_code=500, detail=f"备份失败：{output.strip()[-300:]}")
    return {
        "ok": True,
        "created": created[0] if created else None,
        "output": output.strip(),
        "seconds": round(time.time() - started, 2),
    }


def _safe_backup(name: str) -> Path:
    if not BACKUP_RE.match(name):
        raise HTTPException(status_code=400, detail="文件名不合法")
    path = BACKUP_DIR / name
    if not path.exists():
        raise HTTPException(status_code=404, detail="备份不存在")
    return path


@app.get("/admin/api/backups/{name}")
def admin_backup_download(name: str, request: Request) -> FileResponse:
    require_admin(request)
    path = _safe_backup(name)
    return FileResponse(path, media_type="application/gzip", filename=name)


@app.delete("/admin/api/backups/{name}")
def admin_backup_delete(name: str, request: Request) -> dict[str, Any]:
    guard_origin(request)
    require_admin(request)
    path = _safe_backup(name)
    path.unlink()
    return {"ok": True}