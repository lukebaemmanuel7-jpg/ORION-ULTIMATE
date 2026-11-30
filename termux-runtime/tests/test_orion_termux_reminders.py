import tempfile
import threading
import time
from concurrent.futures import ThreadPoolExecutor
import unittest
from pathlib import Path

from orion_termux_reminders import TermuxReminderStore


class TermuxReminderTests(unittest.TestCase):
    def test_create_list_due_and_cancel(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = TermuxReminderStore(tmp)
            first = store.create("Réviser les cours", 15, now_ms=1_000_000)
            second = store.create("Lire un chapitre", 30, now_ms=1_000_000)
            self.assertEqual(2, len(store.list_active()))
            self.assertEqual([first.reminder_id], [r.reminder_id for r in store.due(1_900_000)])
            self.assertTrue(store.cancel(first.reminder_id))
            self.assertFalse(store.cancel(first.reminder_id))
            self.assertEqual([second.reminder_id], [r.reminder_id for r in store.list_active()])

    def test_title_and_delay_are_bounded(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = TermuxReminderStore(tmp)
            with self.assertRaises(ValueError):
                store.create(" ", 10)
            with self.assertRaises(ValueError):
                store.create("Titre", 0)
            with self.assertRaises(ValueError):
                store.create("Titre", 525601)

    def test_notification_delivery_is_idempotent(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = TermuxReminderStore(tmp)
            reminder = store.create("Boire de l'eau", 1, now_ms=1_000_000)
            calls = []
            def runner(command, **kwargs):
                calls.append(command)
            delivered = store.deliver_due(1_100_000, executable_finder=lambda _: "/fake/termux-notification",
                                          command_runner=runner)
            self.assertEqual([reminder.reminder_id], [r.reminder_id for r in delivered])
            self.assertEqual(1, len(calls))
            self.assertEqual((), store.deliver_due(1_100_000, executable_finder=lambda _: "/fake/termux-notification",
                                                   command_runner=runner))

    def test_concurrent_status_polls_do_not_duplicate_notifications(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = TermuxReminderStore(tmp)
            store.create("Rappel unique", 1, now_ms=1_000_000)
            calls = []
            guard = threading.Lock()
            def runner(command, **kwargs):
                time.sleep(0.05)
                with guard:
                    calls.append(command)
            with ThreadPoolExecutor(max_workers=2) as pool:
                results = list(pool.map(
                    lambda _: store.deliver_due(1_100_000,
                        executable_finder=lambda __: "/fake/termux-notification",
                        command_runner=runner), range(2)
                ))
            self.assertEqual(1, len(calls))
            self.assertEqual(1, sum(len(result) for result in results))

    def test_missing_notification_api_keeps_due_reminder_visible(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = TermuxReminderStore(tmp)
            reminder = store.create("Rappel local", 1, now_ms=1_000_000)
            self.assertEqual((), store.deliver_due(1_100_000, executable_finder=lambda _: None))
            self.assertEqual([reminder.reminder_id], [r.reminder_id for r in store.due(1_100_000)])

    def test_database_and_directory_permissions_are_private(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = TermuxReminderStore(tmp)
            self.assertEqual(0o700, store.directory.stat().st_mode & 0o777)
            self.assertEqual(0o600, store.database.stat().st_mode & 0o777)

    def test_symlink_database_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            directory = root / "reminders"
            directory.mkdir()
            outside = root / "outside.db"
            outside.write_bytes(b"")
            (directory / "orion_reminders.sqlite3").symlink_to(outside)
            with self.assertRaises(ValueError):
                TermuxReminderStore(root)


if __name__ == "__main__":
    unittest.main()
