import os, stat, tempfile, unittest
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
            if os.name != "nt":
                self.assertEqual(stat.S_IMODE((home/"secrets"/"api.token").stat().st_mode),0o600)
    def test_symlink_token_is_rejected(self):
        if not hasattr(os, "symlink"): self.skipTest("symlinks unavailable")
        with tempfile.TemporaryDirectory() as d:
            home=Path(d); directory=home/"secrets"; directory.mkdir()
            target=home/"outside"; target.write_text("x"*40)
            try: (directory/"api.token").symlink_to(target)
            except OSError: self.skipTest("symlink creation not permitted")
            with self.assertRaises(PermissionError): load_or_create_token(home)
    def test_bearer_validation(self):
        self.assertTrue(valid_bearer("Bearer abc", "abc"))
        self.assertFalse(valid_bearer("Basic abc", "abc"))
        self.assertFalse(valid_bearer("Bearer wrong", "abc"))

if __name__ == "__main__": unittest.main()
