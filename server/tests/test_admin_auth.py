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

from fastapi.testclient import TestClient  # noqa: E402

from app import main  # noqa: E402


class AdminAuthTest(unittest.TestCase):
    def setUp(self):
        name = self.id().rsplit(".", 1)[-1]
        main.DB_PATH = str(TMP / f"{name}.db")
        main.INITIAL_PW_FILE = TMP / f"{name}-initial-password"
        main.LOGIN_FAILS.clear()

    def _initial_password(self) -> str:
        text = main.INITIAL_PW_FILE.read_text(encoding="utf-8")
        for line in text.splitlines():
            if line.startswith("密码:"):
                return line.split(":", 1)[1].strip()
        raise AssertionError("初始密码文件格式不对")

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


if __name__ == "__main__":
    unittest.main()
