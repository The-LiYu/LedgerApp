"""管理员会话与鉴权测试（python -m unittest discover -s server/tests）。"""
import os
import sys
import tempfile
import unittest
from pathlib import Path

TMP = Path(tempfile.mkdtemp(prefix="ledger-test-"))
os.environ["LEDGER_DB"] = str(TMP / "ledger.db")
os.environ["LEDGER_TOKEN_FILE"] = str(TMP / "token")
os.environ["LEDGER_BACKUP_DIR"] = str(TMP / "backup")
os.environ["LEDGER_ADMIN_KEY"] = str(TMP / "admin.key")
os.environ["LEDGER_INITIAL_PW"] = str(TMP / "admin-initial-password")

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from fastapi import HTTPException  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402
from starlette.requests import Request  # noqa: E402

from app import main  # noqa: E402


class AdminAuthTest(unittest.TestCase):
    def setUp(self):
        name = self.id().rsplit(".", 1)[-1]
        main.DB_PATH = str(TMP / f"{name}.db")
        main.INITIAL_PW_FILE = TMP / f"{name}-initial-password"
        main.LOGIN_FAILS.clear()
        self._trust_proxy = main.TRUST_PROXY

    def tearDown(self):
        main.TRUST_PROXY = self._trust_proxy

    def _initial_password(self) -> str:
        text = main.INITIAL_PW_FILE.read_text(encoding="utf-8")
        for line in text.splitlines():
            if line.startswith("密码:"):
                return line.split(":", 1)[1].strip()
        raise AssertionError("初始密码文件格式不对")

    def test_main_docs_hidden_and_health_minimal(self):
        with TestClient(main.app) as client:
            for path in ("/docs", "/redoc", "/openapi.json"):
                self.assertEqual(404, client.get(path).status_code)
            response = client.get("/api/v1/health")
            self.assertEqual(200, response.status_code)
            self.assertEqual({"ok": True}, response.json())

    def test_session_roundtrip_and_tamper(self):
        token = main.make_session("admin", 3)
        self.assertEqual(("admin", 3), main.parse_session(token))
        self.assertIsNone(main.parse_session(token[:-1] + ("0" if token[-1] != "0" else "1")))
        self.assertIsNone(main.parse_session("bad"))

    def test_password_change_revokes_old_session(self):
        with TestClient(main.app) as client:
            old_pw = self._initial_password()
            r = client.post(
                "/admin/api/login",
                json={"username": "admin", "password": old_pw},
                headers={"origin": "http://testserver"},
            )
            self.assertEqual(200, r.status_code)
            old_cookies = dict(client.cookies)
            self.assertEqual(200, client.get("/admin/api/me").status_code)

            r = client.post(
                "/admin/api/password",
                json={"old": old_pw, "new": "new-password-123"},
                headers={"origin": "http://testserver"},
            )
            self.assertEqual(200, r.status_code)
            # 当前会话换发新 cookie，继续可用
            self.assertEqual(200, client.get("/admin/api/me").status_code)

            with TestClient(main.app) as stale:
                stale.cookies.update(old_cookies)
                self.assertEqual(401, stale.get("/admin/api/me").status_code)

            with TestClient(main.app) as again:
                r = again.post(
                    "/admin/api/login",
                    json={"username": "admin", "password": old_pw},
                    headers={"origin": "http://testserver"},
                )
                self.assertEqual(401, r.status_code)
                r = again.post(
                    "/admin/api/login",
                    json={"username": "admin", "password": "new-password-123"},
                    headers={"origin": "http://testserver"},
                )
                self.assertEqual(200, r.status_code)

    def test_login_rate_limit_and_prune(self):
        main.LOGIN_FAILS["1.2.3.4"] = [main.time.time()] * 5
        with self.assertRaises(Exception):
            main._check_login_rate("1.2.3.4")
        main.LOGIN_FAILS["old"] = [0.0]
        main._prune_login_fails(main.time.time())
        self.assertNotIn("old", main.LOGIN_FAILS)

    def _request(self, headers=None, client=("10.0.0.1", 1234)):
        return Request({
            "type": "http",
            "method": "POST",
            "scheme": "http",
            "server": ("testserver", 80),
            "path": "/admin/api/login",
            "query_string": b"",
            "root_path": "",
            "headers": [(k.lower().encode(), v.encode()) for k, v in (headers or {}).items()],
            "client": client,
        })

    def test_proxy_ip_ignores_spoofed_forwarded_for_left(self):
        main.TRUST_PROXY = True
        self.assertEqual(
            "203.0.113.5",
            main._client_ip(self._request({
                "X-Real-IP": "203.0.113.5",
                "X-Forwarded-For": "1.2.3.4, 203.0.113.5",
            })),
        )
        self.assertEqual(
            "203.0.113.5",
            main._client_ip(self._request({"X-Forwarded-For": "1.2.3.4, 203.0.113.5"})),
        )
        self.assertEqual(
            "198.51.100.9",
            main._client_ip(self._request({
                "X-Real-IP": "not-an-ip",
                "X-Forwarded-For": "198.51.100.9, not-an-ip",
            })),
        )
        self.assertEqual(
            "10.0.0.1",
            main._client_ip(self._request({
                "X-Real-IP": "not-an-ip",
                "X-Forwarded-For": "not-an-ip",
            })),
        )

    def test_login_fail_table_is_bounded(self):
        old_limit = main.LOGIN_MAX_KEYS
        main.LOGIN_MAX_KEYS = 2
        try:
            for ip in ("1.1.1.1", "2.2.2.2", "3.3.3.3"):
                main._record_login_fail(ip, 1000.0)
            self.assertEqual(2, len(main.LOGIN_FAILS))
            self.assertNotIn("1.1.1.1", main.LOGIN_FAILS)
        finally:
            main.LOGIN_MAX_KEYS = old_limit

    def test_guard_origin_requires_exact_origin(self):
        main.TRUST_PROXY = False
        for headers in (
            {"host": "testserver", "origin": "http://testserver"},
            {"host": "testserver", "origin": "http://testserver:80"},
            {"host": "testserver", "referer": "http://testserver/admin/"},
        ):
            main.guard_origin(self._request(headers))
        for headers in (
            {"host": "testserver"},
            {"host": "testserver", "origin": "http://testserver.evil.com"},
            {"host": "testserver", "origin": "https://testserver"},
            {"host": "testserver", "origin": "http://testserver:8080"},
            {"host": "testserver", "origin": "null"},
            {"host": "testserver", "origin": "http://user@testserver"},
        ):
            with self.assertRaises(HTTPException) as ctx:
                main.guard_origin(self._request(headers))
            self.assertEqual(403, ctx.exception.status_code)

    def test_guard_origin_uses_forwarded_protocol_behind_proxy(self):
        main.TRUST_PROXY = True
        headers = {
            "host": "ledger.example.com",
            "x-forwarded-proto": "https",
            "origin": "https://ledger.example.com",
        }
        main.guard_origin(self._request(headers))
        with self.assertRaises(HTTPException) as ctx:
            main.guard_origin(self._request({**headers, "origin": "http://ledger.example.com"}))
        self.assertEqual(403, ctx.exception.status_code)


if __name__ == "__main__":
    unittest.main()
