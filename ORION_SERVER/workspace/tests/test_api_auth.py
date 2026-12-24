import tempfile, unittest
from pathlib import Path
import sys
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from api.auth import load_or_create_token, valid_bearer

class AuthTests(unittest.TestCase):
    def test_token_is_persisted_and_not_regenerated(self):
        with tempfile.TemporaryDirectory() as d:
            home=Path(d)
            first=load_or_create_token(home)
            second=load_or_create_token(home)
            self.assertEqual(first,second)
            self.assertGreaterEqual(len(first),32)
    def test_bearer_validation(self):
        self.assertTrue(valid_bearer("Bearer abc", "abc"))
        self.assertFalse(valid_bearer("Basic abc", "abc"))
        self.assertFalse(valid_bearer("Bearer wrong", "abc"))

if __name__ == "__main__": unittest.main()
