"""记账本 API（FastAPI + SQLite）

设计要点：
- 单用户私用，静态 Bearer Token 鉴权，不做注册/多用户。
- 客户端离线记一笔时本地生成 uuid，联网后按 uuid 幂等上送；服务端按 updated_at 做 last-write-wins。
- 删除是软删除（deleted=1），保证多端同步时能拿到「已删除」这一事实。
"""
from __future__ import annotations

import os
import sqlite3
import time
import uuid as uuidlib
from contextlib import asynccontextmanager
from typing import Any, Optional

from fastapi import Depends, FastAPI, Header, HTTPException, Query
from pydantic import BaseModel, Field

DB_PATH = os.environ.get("LEDGER_DB", "/opt/ledger/data/ledger.db")
TOKEN_FILE = os.environ.get("LEDGER_TOKEN_FILE", "/opt/ledger/token")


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
            """
        )
        conn.commit()


@asynccontextmanager
async def lifespan(_: FastAPI):
    init_db()
    yield


app = FastAPI(title="记账本 API", version="1.0.0", lifespan=lifespan)


def get_db() -> sqlite3.Connection:
    conn = sqlite3.connect(DB_PATH, timeout=10)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode=WAL")
    try:
        yield conn
    finally:
        conn.close()


def auth(authorization: Optional[str] = Header(default=None)) -> None:
    token = read_token()
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="missing bearer token")
    if authorization[7:].strip() != token:
        raise HTTPException(status_code=403, detail="bad token")


class TxIn(BaseModel):
    uuid: str = Field(default="")
    type: int = Field(ge=0, le=1)
    amount: int = Field(gt=0, description="金额，单位：分")
    category: str = Field(min_length=1, max_length=20)
    note: str = Field(default="", max_length=60)
    day: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    created_at: int = 0
    updated_at: int = 0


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


def row_to_dict(r: sqlite3.Row) -> dict[str, Any]:
    return {k: r[k] for k in r.keys()}


@app.get("/api/v1/health")
def health() -> dict[str, Any]:
    with sqlite3.connect(DB_PATH) as conn:
        n = conn.execute("SELECT COUNT(*) FROM tx WHERE deleted=0").fetchone()[0]
    return {"ok": True, "version": "1.1.0", "records": n, "ts": int(time.time() * 1000)}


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

    db.execute(
        """
        INSERT INTO tx (uuid, type, amount, category, note, day, created_at, updated_at, deleted)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0)
        ON CONFLICT(uuid) DO UPDATE SET
            type=excluded.type,
            amount=excluded.amount,
            category=excluded.category,
            note=excluded.note,
            day=excluded.day,
            updated_at=excluded.updated_at,
            deleted=0
        """,
        (uid, payload.type, payload.amount, payload.category, payload.note, payload.day, created, updated),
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
    where = "deleted=0"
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
