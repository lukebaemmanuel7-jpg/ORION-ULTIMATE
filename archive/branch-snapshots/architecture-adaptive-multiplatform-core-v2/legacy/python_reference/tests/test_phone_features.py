import sys
import unittest
from pathlib import Path
from datetime import datetime, timedelta, timezone
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

class PhoneFeaturesTests(unittest.TestCase):
    def test_task_create_complete(self):
        from modules.taches import creer, terminer, lister
        task = creer('Test ORION phone feature', 'temporary test')
        self.assertTrue(any(t['id'] == task['id'] for t in lister()))
        self.assertTrue(terminer(task['id']))
        self.assertFalse(any(t['id'] == task['id'] for t in lister()))

    def test_task_rejects_naive_datetime(self):
        from modules.taches import creer
        with self.assertRaises(ValueError):
            creer('Invalid date', echeance='2026-11-06T09:00:00')

    def test_android_adapter_is_allowlisted(self):
        from modules.appareils_android import information
        with self.assertRaises(ValueError):
            information('rm -rf /')

    def test_book_upload_route_has_size_limit(self):
        source = (ROOT / 'server.py').read_text(encoding='utf-8')
        self.assertIn('28_000_000 if route == "/api/books/import"', source)

if __name__ == '__main__': unittest.main()
