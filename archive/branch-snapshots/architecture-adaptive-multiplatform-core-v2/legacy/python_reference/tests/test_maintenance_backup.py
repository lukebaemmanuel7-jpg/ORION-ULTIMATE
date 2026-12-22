import json
import sqlite3
import tempfile
import unittest
import zipfile
from pathlib import Path

from modules.maintenance import create_backup, verify_backup


class MaintenanceBackupTests(unittest.TestCase):
    def test_backup_snapshots_sqlite_and_project_register(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp) / "orion"
            (base / "data").mkdir(parents=True)
            db_path = base / "data" / "sample.db"
            with sqlite3.connect(db_path) as db:
                db.execute("CREATE TABLE notes(value TEXT)")
                db.execute("INSERT INTO notes VALUES('preserved')")
            (base / "data" / "projets_en_attente.json").write_text(
                json.dumps({"projects": ["orion"]}), encoding="utf-8"
            )
            result = create_backup(base)
            checked = verify_backup(result["archive"])
            self.assertTrue(checked["valid"])
            self.assertEqual(checked["files"], 2)
            with zipfile.ZipFile(result["archive"]) as archive:
                with tempfile.NamedTemporaryFile(suffix=".db") as extracted:
                    extracted.write(archive.read("data/sample.db"))
                    extracted.flush()
                    with sqlite3.connect(extracted.name) as db:
                        self.assertEqual(db.execute("SELECT value FROM notes").fetchone()[0], "preserved")

    def test_corrupted_manifest_content_is_detected(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp) / "orion"
            (base / "data").mkdir(parents=True)
            with sqlite3.connect(base / "data" / "sample.db") as db:
                db.execute("CREATE TABLE t(x)")
            result = create_backup(base)
            archive_path = Path(result["archive"])
            tampered = archive_path.with_name("tampered.zip")
            with zipfile.ZipFile(archive_path) as src, zipfile.ZipFile(tampered, "w") as dst:
                for item in src.infolist():
                    payload = src.read(item.filename)
                    if item.filename == "data/sample.db":
                        payload += b"tamper"
                    dst.writestr(item, payload)
            with self.assertRaises(RuntimeError):
                verify_backup(tampered)


if __name__ == "__main__":
    unittest.main()
