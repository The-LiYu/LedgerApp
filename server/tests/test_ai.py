import json
import os
import sys
import tempfile
import unittest
from contextlib import closing
from pathlib import Path
from unittest.mock import patch

import httpx
from fastapi import FastAPI
from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app import ai, main

PATH = "/api/v1/ai/categories"
BODY = b'{"catalog":"v1","confirmed":true}'
HEADERS = {"Authorization": "Bearer test", "Content-Type": "application/json"}
ENV = dict(LEDGER_AI_ENABLED="1", LEDGER_AI_FREE_ONLY_VERIFIED="1",
           LEDGER_AI_TERMS_VERIFIED="1", LEDGER_AI_SERVER_REGION="JP",
           LEDGER_AI_USER_REGION="JP", GEMINI_API_KEY="synthetic-test-only")


class AiTest(unittest.TestCase):
    def setUp(self):
        self.enterContext(patch.dict(os.environ, ENV))
        self.enterContext(patch.object(main, "read_token", return_value="test"))
        app = FastAPI()
        app.include_router(ai.ai_router(main.auth))
        self.client = TestClient(app, headers=HEADERS)
        self.addCleanup(self.client.close)
        self.requests = []
        self.labels = ["其他"] * len(ai.EXAMPLES)
        self.status = 200
        self.finish = "STOP"

        def handler(request):
            self.requests.append(request)
            if self.status == 504:
                raise httpx.ReadTimeout("synthetic-error")
            return httpx.Response(self.status, json={"candidates": [{
                "finishReason": self.finish, "content": {"parts": [{"text": json.dumps(self.labels)}]}
            }]})

        factory = httpx.AsyncClient
        self.enterContext(patch.object(ai.httpx, "AsyncClient", side_effect=lambda **kwargs:
                                      factory(transport=httpx.MockTransport(handler), **kwargs)))

    def post(self, body=BODY):
        return self.client.post(PATH, content=body)

    def test_real_router_and_region_gate(self):
        with patch.dict(os.environ, LEDGER_AI_SERVER_REGION="HK"):
            with closing(TestClient(main.app)) as client:
                self.assertEqual(client.get("/api/v1/ai/health").status_code, 404)
                self.assertEqual(client.post(PATH, content=BODY).status_code, 404)
                self.assertEqual(client.post(PATH, headers=HEADERS, content=BODY).status_code, 404)
        for name in ENV:
            with patch.dict(os.environ, {name: ""}):
                self.assertIsNone(ai.configured_key())
        for code in ("GB", "CH", "DE", "CN", "HK", "unknown"):
            with patch.dict(os.environ, LEDGER_AI_USER_REGION=code):
                self.assertIsNone(ai.configured_key())
        self.assertFalse(self.requests)

    def test_standalone(self):
        with tempfile.TemporaryDirectory() as root, patch.dict(
                os.environ, CREDENTIALS_DIRECTORY=root, LEDGER_AI_ENABLED="0"):
            Path(root, "ledger-token").write_text("test")
            with TestClient(ai.standalone) as client:
                self.assertEqual(client.get("/api/v1/ai/health").json(), {"ok": True, "configured": False})
                self.assertEqual(client.get("/api/v1/sync").status_code, 404)
                self.assertEqual(client.post(PATH, headers={"Authorization": "Bearer bad"}).status_code, 403)
                self.assertEqual(client.post(PATH, headers=HEADERS, content=BODY).status_code, 503)
        self.assertFalse(self.requests)

    def test_forbid_arbitrary_input_and_rate_limit(self):
        for raw in (b'{"text":"example"}', b'{"catalog":"v1","confirmed":false}',
                    BODY[:-1] + b',"model":"other"}', b'not-json'):
            response = self.post(raw)
            self.assertEqual(response.status_code, 400)
            self.assertNotIn(raw, response.content)
        self.assertEqual(self.post(b"x" * 129).status_code, 413)
        self.assertEqual(self.client.post(PATH + "?prompt=anything", content=BODY).status_code, 400)
        self.assertEqual(self.post().status_code, 429)
        self.assertFalse(self.requests)

    def test_only_synthetic_catalog_cached(self):
        for _ in range(2):
            self.assertEqual(self.post().json(), dict.fromkeys(ai.EXAMPLES, "其他"))
        request, = self.requests
        self.assertEqual(str(request.url), ai.URL)
        self.assertEqual(json.loads(request.content), ai.generation_body())
        self.assertNotIn("authorization", request.headers)
        self.assertEqual(request.headers["x-goog-api-key"], ENV["GEMINI_API_KEY"])

    def test_provider_failures_no_retry_or_leaks(self):
        for i, status in enumerate([429, 403, 504, 500], 1):
            self.status = status
            response = self.post()
            self.assertEqual(response.status_code, 502 if status == 500 else status)
            self.assertNotIn("synthetic", response.text)
            self.assertEqual(len(self.requests), i)

    def test_invalid_output(self):
        self.finish = "MAX_TOKENS"
        self.assertEqual(self.post().status_code, 502)
        self.finish = "STOP"
        self.labels[-1] = "unexpected"
        self.assertEqual(self.post().status_code, 502)
        self.labels.pop()
        self.assertEqual(self.post().status_code, 502)


class SiliconFlowCatalogTest(unittest.TestCase):
    def test_model_budget_and_response_validation(self):
        import asyncio
        body = ai.siliconflow_body()
        self.assertEqual(body["model"], "THUDM/GLM-Z1-9B-0414")
        self.assertEqual(body["thinking_budget"], 128)
        self.assertEqual(body["max_tokens"], 1024)
        requests = []
        def handler(request):
            requests.append(request)
            return httpx.Response(200, json={
                "model": ai.SILICONFLOW_MODEL,
                "choices": [{"finish_reason": "stop", "message": {
                    "content": json.dumps({"labels": [6] * len(ai.EXAMPLES)})}}],
                "usage": {"completion_tokens_details": {"reasoning_tokens": 128}}})
        factory = httpx.AsyncClient
        with patch.object(ai.httpx, "AsyncClient", side_effect=lambda **kwargs:
                          factory(transport=httpx.MockTransport(handler), **kwargs)):
            catalog, usage = asyncio.run(ai.classify_siliconflow("synthetic-test-key"))
        self.assertEqual(ai.validate_catalog(catalog), dict.fromkeys(ai.EXAMPLES, "其他"))
        self.assertEqual(usage["reasoning_tokens"], 128)
        request, = requests
        self.assertEqual(str(request.url), ai.SILICONFLOW_URL)
        self.assertEqual(json.loads(request.content), body)
        self.assertEqual(request.headers["authorization"], "Bearer synthetic-test-key")
        catalog["labels"]["arbitrary"] = "其他"
        with self.assertRaises(ValueError):
            ai.validate_catalog(catalog)

    def test_persistent_cache_serves_without_upstream_or_key(self):
        with tempfile.TemporaryDirectory() as root, patch.dict(os.environ, {
            "CREDENTIALS_DIRECTORY": root, "LEDGER_AI_PROVIDER": "siliconflow",
            "LEDGER_AI_ENABLED": "1", "LEDGER_AI_FREE_ONLY_VERIFIED": "1",
            "GEMINI_API_KEY": "", "SILICONFLOW_API_KEY": ""
        }):
            f = Path(root, "catalog-v1")
            catalog = {"version": ai.CATALOG_VERSION, "model": ai.SILICONFLOW_MODEL,
                       "labels": dict.fromkeys(ai.EXAMPLES, "其他")}
            Path(root, "ledger-token").write_text("test")
            f.write_text(json.dumps(catalog), encoding="utf-8")
            with patch.object(ai, "classify", side_effect=AssertionError("unexpected upstream")), \
                    patch.object(ai, "classify_siliconflow", side_effect=AssertionError("unexpected upstream")):
                for _ in range(2):
                    app = FastAPI()
                    app.include_router(ai.ai_router(ai.standalone_auth))
                    with TestClient(app) as client:
                        self.assertTrue(client.get("/api/v1/ai/health").json()["configured"])
                        self.assertEqual(client.post(PATH, content=BODY).status_code, 401)
                        self.assertEqual(client.post(PATH, headers=HEADERS, content=BODY).json(), catalog["labels"])
                        self.assertEqual(client.post(PATH, headers=HEADERS, content=b'{"text":"private"}').status_code, 400)
                f.write_text("{}", encoding="utf-8")
                app = FastAPI()
                app.include_router(ai.ai_router(ai.standalone_auth))
                with TestClient(app) as client:
                    self.assertFalse(client.get("/api/v1/ai/health").json()["configured"])
                    self.assertEqual(client.post(PATH, headers=HEADERS, content=BODY).status_code, 503)
