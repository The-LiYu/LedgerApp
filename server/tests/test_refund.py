import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from app import main  # noqa: E402


class RefundTest(unittest.TestCase):
    def test_sync_write_field_bounds(self):
        path = Path(tempfile.mkdtemp(prefix="bounds-")) / "ledger.db"
        with patch.object(main, "DB_PATH", str(path)), patch.object(main, "read_token", return_value="test"):
            main.init_db()
            client = TestClient(main.app, base_url="http://testserver/api/v1/")
            client.headers["Authorization"] = "Bearer test"
            base = dict(uuid="a", type=0, amount=800, category="餐饮", day="2026-01-05")
            self.assertEqual(422, client.post("tx", json=dict(base, uuid="x" * 37)).status_code)
            self.assertEqual(422, client.post("tx", json=dict(base, amount=100_000_000_000)).status_code)
            self.assertEqual(200, client.post("tx", json=dict(base, amount=99_999_999_999)).status_code)
            future = int(main.time.time() * 1000) + main.MAX_FUTURE_SKEW_MS + 1000
            self.assertEqual(422, client.post("tx", json=dict(base, updated_at=future)).status_code)
            self.assertEqual(422, client.post("tx", json=dict(base, created_at=future)).status_code)
            self.assertEqual(422, client.post("tx", json=dict(base, updated_at=-1)).status_code)
            past = int(main.time.time() * 1000) - 1000
            self.assertEqual(200, client.post("tx", json=dict(base, updated_at=past)).status_code)
            self.assertEqual(422, client.put("settings", json={
                "settings": "{}", "updated_at": future,
            }).status_code)
            self.assertEqual(200, client.put("settings", json={
                "settings": "{}", "updated_at": past,
            }).status_code)

    def test_budget_exclusion_preserves_expense_and_category(self):
        path = Path(tempfile.mkdtemp(prefix="budget-")) / "ledger.db"
        with patch.object(main, "DB_PATH", str(path)), patch.object(main, "read_token", return_value="test"):
            main.init_db()
            client = TestClient(main.app, base_url="http://testserver/api/v1/")
            client.headers["Authorization"] = "Bearer test"
            tx = dict(uuid="a", type=0, amount=800, category="餐饮", day="2026-01-05")
            self.assertFalse(client.post("tx", json=tx).json()["budget_excluded"])
            self.assertTrue(client.post("tx", json=dict(tx, budget_excluded=True)).json()["budget_excluded"])
            client.post("tx", json=dict(tx, note="旧客户端"))
            self.assertTrue(client.get("sync").json()[0]["budget_excluded"])
            stats = client.get("stats").json()
            self.assertEqual(800, stats["expenseCents"])
            self.assertEqual([dict(type=0, category="餐饮", sumCents=800, count=1)], stats["categories"])
            self.assertFalse(client.post("tx", json=dict(tx, type=1)).json()["budget_excluded"])

    def test_refund_sync_and_totals(self):
        path = Path(tempfile.mkdtemp(prefix="refund-")) / "ledger.db"
        with patch.object(main, "DB_PATH", str(path)), patch.object(main, "read_token", return_value="test"):
            main.init_db()
            client = TestClient(main.app, base_url="http://testserver/api/v1/")
            client.headers["Authorization"] = "Bearer test"
            tx = dict(uuid="a", type=0, amount=800, category="餐饮", day="2026-01-05")
            self.assertFalse(client.post("tx", json=tx).json()["refunded"])
            self.assertTrue(client.post("tx", json=dict(tx, refunded=True)).json()["refunded"])
            self.assertTrue(client.post("tx", json=dict(tx, note="旧客户端")).json()["refunded"])
            self.assertEqual(800, client.get("tx").json()[0]["amount"])
            self.assertTrue(client.get("sync").json()[0]["refunded"])
            stats = client.get("stats?month=2026-01").json()
            self.assertEqual((0, 0, []), (stats["expenseCents"], stats["incomeCents"], stats["categories"]))
            client.post("tx", json=dict(tx, refunded=False))
            self.assertEqual(800, client.get("stats").json()["expenseCents"])
            client.post("tx", json=dict(tx, type=1, refunded=True))
            self.assertEqual(800, client.get("stats").json()["incomeCents"])
