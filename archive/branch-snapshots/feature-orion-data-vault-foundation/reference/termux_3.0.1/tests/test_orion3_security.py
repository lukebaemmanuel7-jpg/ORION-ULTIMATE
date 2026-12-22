import tempfile
import unittest
from pathlib import Path
from modules.security_gateway import gateway as g
from modules.security_gateway.secure_storage import read_json, write_json, PREFIX
from modules.task_engine import engine as tasks

class Orion30SecurityTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.old_data, self.old_db = g.DATA_DIR, g.DB_PATH
        g.DATA_DIR = self.root / "security"
        g.DB_PATH = g.DATA_DIR / "users.sqlite3"
        self.old_task_db = tasks.DB_PATH
        tasks.DB_PATH = self.root / "tasks.sqlite3"
    def tearDown(self):
        g.DATA_DIR, g.DB_PATH = self.old_data, self.old_db
        tasks.DB_PATH = self.old_task_db
        self.tmp.cleanup()
    def test_password_and_session_revocation(self):
        g.create_user("tester", "A-strong-test-password-2026!")
        self.assertTrue(g.authenticate("tester", "A-strong-test-password-2026!"))
        self.assertFalse(g.authenticate("tester", "wrong-password-2026!"))
        token = g.issue_token("tester")
        payload = g.verify_token(token)
        self.assertEqual(payload["sub"], "tester")
        g.revoke_token(payload)
        self.assertIsNone(g.verify_token(token))
    def test_admin_password_update_preserves_account_and_data(self):
        g.create_user("admin", "Original-Strong-Password-2026!")
        self.assertTrue(g.update_user_password("admin", "New-Strong-Password-2026!!"))
        self.assertFalse(g.authenticate("admin", "Original-Strong-Password-2026!"))
        self.assertTrue(g.authenticate("admin", "New-Strong-Password-2026!!"))
        self.assertEqual(g.health()["users"], 1)

    def test_json_legacy_migration_and_encryption(self):
        path = self.root / "legacy.json"
        path.write_text('{"note":"private"}', encoding="utf-8")
        self.assertEqual(read_json(path, {}, "fixture/legacy.json"), {"note":"private"})
        self.assertTrue(path.read_text(encoding="utf-8").startswith(PREFIX))
        backup = path.with_suffix(".json.pre-encryption.bak")
        self.assertTrue(backup.read_text(encoding="utf-8").startswith(PREFIX))
        self.assertNotIn("private", backup.read_text(encoding="utf-8"))
    def test_json_round_trip(self):
        path = self.root / "state.json"
        write_json(path, {"x": [1, 2]}, "fixture/state.json")
        self.assertEqual(read_json(path, {}, "fixture/state.json"), {"x": [1, 2]})
    def test_task_request_and_plan_are_encrypted(self):
        result = tasks.planifier("Prepare a report and send an email")
        self.assertEqual(result["status"], "success")
        self.assertNotIn(b"Prepare a report", tasks.DB_PATH.read_bytes())
        self.assertEqual(tasks.lister(1)[0]["id"], result["plan"]["id"])
    def test_approval_does_not_execute_external_action(self):
        result = tasks.planifier("Envoyer un courriel")
        confirmed = tasks.confirmer(result["plan"]["id"], None, True)
        self.assertEqual(confirmed["plan"]["status"], "approved_not_executed")
        self.assertFalse(confirmed["plan"]["safety"]["external_actions_executed"])

if __name__ == "__main__":
    unittest.main()
