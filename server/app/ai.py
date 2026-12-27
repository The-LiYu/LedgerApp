"""Only classify a fixed synthetic catalog. No free-form input or ledger access."""
import asyncio
import hmac
import json
import os
import time
from collections import deque
from pathlib import Path

import httpx
from fastapi import APIRouter, Depends, FastAPI, Header, HTTPException, Request, Response

MODEL = "gemini-3.5-flash-lite"
URL = f"https://generativelanguage.googleapis.com/v1beta/models/{MODEL}:generateContent"
EXAMPLES = ["烘焙课", "水彩课", "编程课", "网课", "教材", "题库", "自习室", "轮渡", "轻轨", "城际列车", "充电桩", "骑行卡", "演唱会", "话剧", "密室逃脱", "游乐园", "滑雪", "桌游", "寿司", "拉面", "披萨", "汉堡", "果汁", "甜品", "鲜花", "洗衣液", "背包", "耳机", "家政", "保洁", "换锁", "房屋维修"]
LABELS = ["餐饮", "交通", "购物", "居住", "娱乐", "学习", "其他"]
MAX_BODY = 128
# Conservative subset, not inferred from IP, device locale or a forwarded header.
FREE_REGIONS = {"US", "CA", "JP", "SG", "TW", "AU", "NZ", "KR"}


def configured_key():
    if (os.getenv("LEDGER_AI_ENABLED") != "1"
            or os.getenv("LEDGER_AI_FREE_ONLY_VERIFIED") != "1"
            or os.getenv("LEDGER_AI_TERMS_VERIFIED") != "1"
            or os.getenv("LEDGER_AI_SERVER_REGION") not in FREE_REGIONS
            or os.getenv("LEDGER_AI_USER_REGION") not in FREE_REGIONS):
        return None
    return os.getenv("GEMINI_API_KEY", "").strip() or None


def generation_body():
    schema = {"type": "array", "minItems": len(EXAMPLES), "maxItems": len(EXAMPLES),
              "items": {"type": "string", "enum": LABELS}}
    prompt = "给这些虚构消费场景逐一选择最合适的支出类别。按原顺序只返回分类数组。"
    return {
        "contents": [{"parts": [{"text": prompt + json.dumps(EXAMPLES, ensure_ascii=False)}]}],
        "generationConfig": {"responseMimeType": "application/json",
                             "responseJsonSchema": schema, "maxOutputTokens": 1024},
    }


async def classify(key):
    async with httpx.AsyncClient(timeout=6, trust_env=False, follow_redirects=False) as client:
        async with client.stream("POST", URL, headers={"x-goog-api-key": key},
                                 json=generation_body()) as result:
            if result.status_code in (403, 429):
                raise HTTPException(result.status_code, "classification unavailable")
            if result.status_code != 200:
                raise ValueError()
            raw = bytearray()
            async for block in result.aiter_bytes():
                if len(raw) + len(block) > 32768:
                    raise ValueError()
                raw.extend(block)
    candidate, = json.loads(raw)["candidates"]
    if candidate["finishReason"] != "STOP":
        raise ValueError()
    part, = candidate["content"]["parts"]
    labels = json.loads(part["text"])
    if (not isinstance(labels, list) or len(labels) != len(EXAMPLES)
            or any(label not in LABELS for label in labels)):
        raise ValueError()
    return dict(zip(EXAMPLES, labels))


# SiliconFlow is used only in the one-shot cache warmer; the serving
# process never has a provider credential or needs outbound network access.
SILICONFLOW_MODEL = "THUDM/GLM-Z1-9B-0414"
SILICONFLOW_URL = "https://api.siliconflow.cn/v1/chat/completions"
CATALOG_VERSION = "v1"
THINKING_BUDGET = 128
OUTPUT_LIMIT = 1024


def siliconflow_body():
    prompt = ("为下列虚构消费词逐项分类。0餐饮 1交通 2购物 3居住 4娱乐 5学习 6其他。"
              "直接回答，不解释。按顺序只返回 JSON 对象 {\"labels\":[整数编号,...]}，数组必须恰好有32项。"
              "词："
              + json.dumps(EXAMPLES, ensure_ascii=False))
    return {
        "model": SILICONFLOW_MODEL,
        "messages": [{"role": "user", "content": prompt}],
        "temperature": 0.2,
        "thinking_budget": THINKING_BUDGET,
        "max_tokens": OUTPUT_LIMIT,
        "stream": False,
    }


def validate_catalog(data):
    if (not isinstance(data, dict)
            or data.get("version") != CATALOG_VERSION
            or data.get("model") != SILICONFLOW_MODEL):
        raise ValueError("wrong catalog version or model")
    labels = data.get("labels")
    if (not isinstance(labels, dict) or set(labels) != set(EXAMPLES)
            or any(not isinstance(label, str) or label not in LABELS for label in labels.values())):
        raise ValueError("invalid catalog")
    return labels


def read_precomputed_catalog():
    if (os.getenv("LEDGER_AI_PROVIDER") != "siliconflow"
            or os.getenv("LEDGER_AI_ENABLED") != "1"
            or os.getenv("LEDGER_AI_FREE_ONLY_VERIFIED") != "1"):
        return None
    directory = os.getenv("CREDENTIALS_DIRECTORY")
    if not directory:
        return None
    try:
        with (Path(directory) / "catalog-v1").open("rb") as f:
            raw = f.read(4097)
        if len(raw) > 4096:
            return None
        return validate_catalog(json.loads(raw))
    except (OSError, ValueError, TypeError):
        return None


async def classify_siliconflow(key):
    async with httpx.AsyncClient(timeout=40, trust_env=False, follow_redirects=False) as client:
        async with client.stream("POST", SILICONFLOW_URL,
                                 headers={"Authorization": "Bearer " + key},
                                 json=siliconflow_body()) as result:
            if result.status_code != 200:
                raise ValueError("provider HTTP " + str(result.status_code))
            raw = bytearray()
            async for block in result.aiter_bytes():
                if len(raw) + len(block) > 32768:
                    raise ValueError("provider response too large")
                raw.extend(block)
    result = json.loads(raw)
    if result.get("model") != SILICONFLOW_MODEL:
        raise ValueError("provider returned unexpected model")
    choice, = result["choices"]
    if choice["finish_reason"] != "stop":
        raise ValueError("incomplete provider response")
    content = choice["message"]["content"].strip()
    if content.startswith("```json") and content.endswith("```"):
        content = content[7:-3].strip()
    parsed = json.loads(content)
    values = parsed["labels"]
    if not isinstance(values, list) or len(values) != len(EXAMPLES):
        raise ValueError("incorrect number of labels")
    if any(type(value) is not int or not 0 <= value < len(LABELS) for value in values):
        raise ValueError("invalid catalog")
    catalog = {"version": CATALOG_VERSION, "model": SILICONFLOW_MODEL,
               "labels": dict(zip(EXAMPLES, (LABELS[value] for value in values)))}
    validate_catalog(catalog)
    usage = result.get("usage") or {}
    return catalog, {"prompt_tokens": usage.get("prompt_tokens"),
                     "completion_tokens": usage.get("completion_tokens"),
                     "reasoning_tokens": (usage.get("completion_tokens_details") or {}).get("reasoning_tokens")}


async def validate_request(request):
    if request.headers.get("content-type", "").split(";")[0].strip() != "application/json":
        raise HTTPException(415, "expected JSON")
    length = request.headers.get("content-length", "")
    if not length.isdecimal() or len(length) > 3 or int(length) > MAX_BODY:
        raise HTTPException(413, "invalid size")
    raw = bytearray()
    async for block in request.stream():
        if len(raw) + len(block) > MAX_BODY:
            raise HTTPException(413, "invalid size")
        raw.extend(block)
    # One canonical body. Reject duplicate keys, extra fields and custom prompts.
    if request.url.query or raw != b'{"catalog":"v1","confirmed":true}':
        raise HTTPException(400, "expected confirmed catalog v1")


def ai_router(auth):
    router = APIRouter(prefix="/api/v1/ai")
    calls = deque()
    cached = None
    busy = False

    @router.get("/health")
    def health():
        configured = bool(read_precomputed_catalog()) if os.getenv("LEDGER_AI_PROVIDER") == "siliconflow" else bool(configured_key())
        return {"ok": True, "configured": configured}

    @router.post("/categories", dependencies=[Depends(auth)])
    async def categories(request: Request, response: Response):
        nonlocal cached, busy
        # Single worker, single event loop. Global limit across all credentials.
        now = time.monotonic()
        while calls and now - calls[0] >= 60:
            calls.popleft()
        if len(calls) >= 6:
            raise HTTPException(429, "rate limited")
        calls.append(now)
        await validate_request(request)
        if os.getenv("LEDGER_AI_PROVIDER") == "siliconflow":
            precomputed = read_precomputed_catalog()
            if precomputed is None:
                raise HTTPException(503, "classification disabled or cache unavailable")
            response.headers["Cache-Control"] = "no-store"
            return precomputed
        key = configured_key()
        if not key:
            raise HTTPException(503, "classification disabled")
        response.headers["Cache-Control"] = "no-store"
        if cached is None:
            if busy:
                raise HTTPException(429, "busy")
            busy = True
            try:
                cached = await asyncio.wait_for(classify(key), timeout=8)
            except HTTPException:
                raise
            except (asyncio.TimeoutError, httpx.TimeoutException):
                raise HTTPException(504, "classification timeout") from None
            except Exception:
                # Never return/log provider bodies, exceptions or headers.
                raise HTTPException(502, "classification unavailable") from None
            finally:
                busy = False
        return cached

    return router


def standalone_auth(authorization: str = Header(default="")):
    """Same Bearer protocol, separate systemd credential on AI-only installations."""
    if not authorization.startswith("Bearer "):
        raise HTTPException(401, "missing bearer token")
    directory = os.getenv("CREDENTIALS_DIRECTORY")
    if not directory:
        raise HTTPException(503, "authentication unavailable")
    try:
        expected = (Path(directory) / "ledger-token").read_bytes().strip()
    except OSError:
        raise HTTPException(503, "authentication unavailable") from None
    if not expected or not hmac.compare_digest(authorization[7:].encode(), expected):
        raise HTTPException(403, "bad token")


standalone = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)
standalone.include_router(ai_router(standalone_auth))
