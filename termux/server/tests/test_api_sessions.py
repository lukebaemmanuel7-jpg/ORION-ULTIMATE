import unittest
from unittest.mock import patch

import api


class ChatSessionEvictionTests(unittest.TestCase):
    def test_evicts_oldest_session_that_actually_has_history(self):
        with patch.dict(api.CHAT_HISTORY, {
            "session-old": [{"role": "user", "content": "old"}],
            "session-new": [{"role": "user", "content": "new"}],
        }, clear=True), patch.dict(api.CHAT_EXPIRY, {
            "orphan-expiry": 1,
            "session-old": 10,
            "session-new": 20,
        }, clear=True):
            api._evict_chat_session_locked()
            self.assertNotIn("session-old", api.CHAT_HISTORY)
            self.assertIn("session-new", api.CHAT_HISTORY)
            self.assertNotIn("session-old", api.CHAT_EXPIRY)
            # Une entrée d'expiration orpheline ne doit pas provoquer
            # l'éviction d'une session inexistante.
            self.assertIn("orphan-expiry", api.CHAT_EXPIRY)

    def test_evicts_existing_session_when_expiry_index_is_empty(self):
        with patch.dict(api.CHAT_HISTORY, {
            "session-only": [{"role": "user", "content": "message"}],
        }, clear=True), patch.dict(api.CHAT_EXPIRY, {}, clear=True):
            api._evict_chat_session_locked()
            self.assertEqual(api.CHAT_HISTORY, {})
            self.assertEqual(api.CHAT_EXPIRY, {})

    def test_empty_history_is_safe(self):
        with patch.dict(api.CHAT_HISTORY, {}, clear=True), patch.dict(api.CHAT_EXPIRY, {
            "orphan-expiry": 1,
        }, clear=True):
            api._evict_chat_session_locked()
            self.assertEqual(api.CHAT_HISTORY, {})
            self.assertEqual(api.CHAT_EXPIRY, {"orphan-expiry": 1})


if __name__ == "__main__":
    unittest.main()
