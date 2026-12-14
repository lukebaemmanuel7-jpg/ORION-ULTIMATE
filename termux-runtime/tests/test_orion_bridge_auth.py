import tempfile
import unittest
from pathlib import Path

from orion_bridge_auth import OrionBridgeAuthenticator


class OrionBridgeAuthenticatorTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.auth = OrionBridgeAuthenticator(self.root)

    def tearDown(self):
        self.temp.cleanup()

    def test_token_authentication_and_private_storage(self):
        token = self.auth.pairing_token
        self.assertTrue(self.auth.authenticate_token(token))
        self.assertFalse(self.auth.authenticate_token("wrong-token"))
        self.assertEqual(0o700, (self.root / "data" / "security").stat().st_mode & 0o777)
        self.assertEqual(0o600, self.auth.path.stat().st_mode & 0o777)
        reopened = OrionBridgeAuthenticator(self.root)
        self.assertEqual(self.auth.runtime_id, reopened.runtime_id)
        self.assertTrue(reopened.authenticate_token(token))

    def test_challenge_proves_runtime_identity_and_is_nonce_bound(self):
        token = self.auth.pairing_token
        nonce = "abcdefghijklmnopqrstuvwx"
        response = self.auth.challenge(nonce, now=1_700_000_000)
        self.assertTrue(OrionBridgeAuthenticator.verify_challenge(
            response, token, nonce, pinned_runtime_id=self.auth.runtime_id,
            now=1_700_000_000
        ))
        self.assertFalse(OrionBridgeAuthenticator.verify_challenge(
            response, token, "differentnonceabcdefghijkl",
            pinned_runtime_id=self.auth.runtime_id, now=1_700_000_000
        ))
        self.assertFalse(OrionBridgeAuthenticator.verify_challenge(
            response, token, nonce, pinned_runtime_id="0" * 32,
            now=1_700_000_000
        ))

    def test_challenge_rejects_expired_and_tampered_proofs(self):
        token = self.auth.pairing_token
        nonce = "abcdefghijklmnopqrstuvwx"
        response = self.auth.challenge(nonce, now=1_700_000_000)
        self.assertFalse(OrionBridgeAuthenticator.verify_challenge(
            response, token, nonce, now=1_700_000_061
        ))
        altered = dict(response)
        altered["runtime_id"] = "0" * 32
        self.assertFalse(OrionBridgeAuthenticator.verify_challenge(
            altered, token, nonce, now=1_700_000_000
        ))

    def test_invalid_nonce_is_rejected(self):
        with self.assertRaises(ValueError):
            self.auth.challenge("short")

    def test_pairing_token_rotation_invalidates_previous_token_but_pins_same_runtime(self):
        previous = self.auth.pairing_token
        runtime_id = self.auth.runtime_id
        rotated = self.auth.rotate_pairing_token()
        self.assertNotEqual(previous, rotated)
        self.assertFalse(self.auth.authenticate_token(previous))
        self.assertTrue(self.auth.authenticate_token(rotated))
        self.assertEqual(runtime_id, OrionBridgeAuthenticator(self.root).runtime_id)

    def test_symlinked_bridge_auth_file_is_rejected(self):
        target = self.root / "external-auth.json"
        target.write_text("{}", encoding="utf-8")
        self.auth.path.unlink()
        self.auth.path.symlink_to(target)
        with self.assertRaises(ValueError):
            OrionBridgeAuthenticator(self.root)

    def test_symlinked_security_directory_is_rejected(self):
        security = self.root / "data" / "security"
        (security / "bridge-auth.json").unlink()
        security.rmdir()
        outside = self.root / "outside-security"
        outside.mkdir()
        security.symlink_to(outside, target_is_directory=True)
        with self.assertRaises(ValueError):
            OrionBridgeAuthenticator(self.root)

    def test_corrupted_bridge_metadata_fails_closed(self):
        self.auth.path.write_text('{"format":"ORION-TERMUX-BRIDGE-AUTH","version":1}', encoding="utf-8")
        with self.assertRaises((ValueError, KeyError)):
            OrionBridgeAuthenticator(self.root)

    def test_noncanonical_token_is_rejected(self):
        self.assertFalse(self.auth.authenticate_token(self.auth.pairing_token + "!"))


if __name__ == "__main__":
    unittest.main()
