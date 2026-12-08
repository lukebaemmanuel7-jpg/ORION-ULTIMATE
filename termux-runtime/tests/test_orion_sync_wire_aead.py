import unittest

from orion_sync_wire_aead import AesGcmSyncWireCipher, MAGIC, VERSION


class SyncWireAeadTests(unittest.TestCase):
    def setUp(self):
        self.keys = {
            ("device-peer-001", 1): b"A" * 32,
            ("device-sender-001", 1): b"A" * 32,
            ("device-peer-001", 2): b"B" * 32,
            ("device-sender-001", 2): b"B" * 32,
        }
        self.active = 1
        self.sender = "device-sender-001"
        self.recipient = "device-peer-001"
        self.session = "0123456789abcdef"
        self.cipher = AesGcmSyncWireCipher(
            active_key_version=lambda peer: self.active,
            key_resolver=lambda peer, version: self.keys[(peer, version)],
        )

    def encrypt(self):
        return self.cipher.encrypt(
            b"signed ORION wire message",
            sender_device_id=self.sender,
            recipient_device_id=self.recipient,
            session_id=self.session,
            sequence=7,
        )

    def test_round_trip_and_versioned_header(self):
        envelope = self.encrypt()
        self.assertTrue(envelope.startswith(MAGIC + bytes((VERSION,))))
        clear = self.cipher.decrypt(
            envelope, sender_device_id=self.sender,
            recipient_device_id=self.recipient,
            session_id=self.session, sequence=7,
        )
        self.assertEqual(b"signed ORION wire message", clear)

    def test_nonce_is_random_and_ciphertext_is_not_plaintext(self):
        first, second = self.encrypt(), self.encrypt()
        self.assertNotEqual(first, second)
        self.assertNotIn(b"signed ORION wire message", first)

    def test_tampering_and_context_substitution_fail(self):
        envelope = self.encrypt()
        tampered = envelope[:-1] + bytes((envelope[-1] ^ 1,))
        with self.assertRaises(PermissionError):
            self.cipher.decrypt(
                tampered, sender_device_id=self.sender,
                recipient_device_id=self.recipient,
                session_id=self.session, sequence=7,
            )
        for kwargs in (
            {"sequence": 8},
            {"session_id": "fedcba9876543210"},
            {"recipient_device_id": "device-other-001"},
            {"sender_device_id": "device-other-001"},
        ):
            context = dict(
                sender_device_id=self.sender,
                recipient_device_id=self.recipient,
                session_id=self.session,
                sequence=7,
            )
            context.update(kwargs)
            with self.assertRaises(PermissionError):
                self.cipher.decrypt(envelope, **context)

    def test_key_rotation_keeps_old_envelopes_readable(self):
        old = self.encrypt()
        self.active = 2
        new = self.encrypt()
        self.assertEqual(2, int.from_bytes(new[len(MAGIC) + 1:len(MAGIC) + 5], "big"))
        self.assertEqual(b"signed ORION wire message", self.cipher.decrypt(
            old, sender_device_id=self.sender, recipient_device_id=self.recipient,
            session_id=self.session, sequence=7,
        ))
        self.assertEqual(b"signed ORION wire message", self.cipher.decrypt(
            new, sender_device_id=self.sender, recipient_device_id=self.recipient,
            session_id=self.session, sequence=7,
        ))

    def test_wrong_key_resolver_fails_closed(self):
        bad = AesGcmSyncWireCipher(
            active_key_version=lambda _peer: 1,
            key_resolver=lambda _peer, _version: b"X" * 32,
        )
        with self.assertRaises(PermissionError):
            bad.decrypt(
                self.encrypt(), sender_device_id=self.sender,
                recipient_device_id=self.recipient,
                session_id=self.session, sequence=7,
            )

    def test_invalid_context_and_key_length_are_rejected(self):
        with self.assertRaises(ValueError):
            self.cipher.encrypt(
                b"x", sender_device_id=self.sender,
                recipient_device_id=self.sender,
                session_id=self.session, sequence=0,
            )
        bad = AesGcmSyncWireCipher(
            active_key_version=lambda _peer: 1,
            key_resolver=lambda _peer, _version: b"short",
        )
        with self.assertRaises(ValueError):
            bad.encrypt(
                b"x", sender_device_id=self.sender,
                recipient_device_id=self.recipient,
                session_id=self.session, sequence=0,
            )


if __name__ == "__main__":
    unittest.main()
