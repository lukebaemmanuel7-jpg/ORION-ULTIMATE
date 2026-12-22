import sys
import unittest
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from modules.securite_serveur import host_is_loopback, origin_is_same_local, public_filename, RateLimiter

class ServerSecurityTests(unittest.TestCase):
    def test_host_allowlist(self):
        self.assertTrue(host_is_loopback('127.0.0.1:8001', 8001))
        self.assertTrue(host_is_loopback('localhost:8001', 8001))
        for value in ('example.com:8001', '127.0.0.1.evil:8001', 'localhost.evil:8001', '127.0.0.1:8002', '127.0.0.1', 'user@localhost:8001'):
            self.assertFalse(host_is_loopback(value, 8001), value)

    def test_origin_allowlist(self):
        self.assertTrue(origin_is_same_local(None, 8001))
        self.assertTrue(origin_is_same_local('http://127.0.0.1:8001', 8001))
        self.assertTrue(origin_is_same_local('http://localhost:8001', 8001))
        self.assertFalse(origin_is_same_local('https://localhost:8001', 8001))
        self.assertFalse(origin_is_same_local('http://localhost.evil:8001', 8001))
        self.assertFalse(origin_is_same_local('http://localhost:8002', 8001))

    def test_static_allowlist_blocks_source_and_traversal(self):
        self.assertEqual(public_filename('/'), 'index.html')
        self.assertEqual(public_filename('/app.js'), 'app.js')
        for value in ('/server.py', '/brain.py', '/data/memory.json', '/../server.py', '/%2e%2e/server.py', '/backups/brain.py'):
            self.assertIsNone(public_filename(value), value)

    def test_rate_limiter(self):
        limiter = RateLimiter(limit=2, window_seconds=60)
        self.assertTrue(limiter.allow('local'))
        self.assertTrue(limiter.allow('local'))
        self.assertFalse(limiter.allow('local'))
        self.assertTrue(limiter.allow('other'))

if __name__ == '__main__':
    unittest.main()
