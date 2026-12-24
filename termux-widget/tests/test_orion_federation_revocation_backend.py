#!/usr/bin/env python3
"""
Unit tests for ORION Federation Revocation & Sync Backend (v0.5.0-remix1)
Covers authority policy, manifest validation, HTTPS revocation handler, and sync ACKs.
"""

import unittest
import os
import json
import tempfile
import sys

# Add server to path
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), '../server')))

from orion_federation_authority_policy import OrionFederationAuthorityPolicy
from orion_sync_transport import OrionSyncTransport
from orion_federation_revocation_https_handler import OrionFederationRevocationHttpsHandler

class TestOrionFederationRevocationBackend(unittest.TestCase):
    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.manifest_path = os.path.join(self.temp_dir.name, "federation_authority.json")
        
        manifest_data = {
            "authority_id": "orion-authority-master",
            "peers": [
                {"peer_id": "peer-beta", "public_key": "pub-key-beta-123", "status": "ACTIVE"}
            ]
        }
        with open(self.manifest_path, "w", encoding="utf-8") as f:
            json.dump(manifest_data, f)

        self.policy = OrionFederationAuthorityPolicy(self.manifest_path)
        self.transport = OrionSyncTransport("test-secret-key-123456")
        self.handler = OrionFederationRevocationHttpsHandler(self.policy, self.transport)

    def tearDown(self):
        self.temp_dir.cleanup()

    def test_policy_provisioning_and_peer_verification(self):
        self.assertTrue(self.policy.is_provisioned)
        self.assertTrue(self.policy.verify_peer_identity("peer-beta", "pub-key-beta-123"))
        self.assertFalse(self.policy.verify_peer_identity("peer-beta", "wrong-key"))
        self.assertFalse(self.policy.verify_peer_identity("non-existent", "pub-key"))

    def test_revocation_tombstone_and_fail_closed(self):
        self.assertFalse(self.policy.is_revoked("peer-beta"))
        self.policy.register_revocation_tombstone("peer-beta", "security_audit")
        self.assertTrue(self.policy.is_revoked("peer-beta"))
        self.assertFalse(self.policy.verify_peer_identity("peer-beta", "pub-key-beta-123"))

    def test_revocation_https_handler(self):
        headers = {
            "Authorization": "Bearer orion-federation-secure-secret-token"
        }
        body = json.dumps({
            "target_peer_id": "peer-beta",
            "initiator_peer_id": "orion-authority-master",
            "revocation_signature": "sig-abc-123",
            "timestamp": 1735000000,
            "reason": "compromise_detected"
        }).encode("utf-8")

        status, response = self.handler.handle_request("POST", "/api/federation/revocations", headers, body)
        self.assertEqual(status, 200)
        self.assertEqual(response["status"], "REVOCATION_CONFIRMED")
        self.assertTrue(self.policy.is_revoked("peer-beta"))

    def test_sync_transport_ack_and_anti_replay(self):
        event_bytes = b"encrypted-event-payload-stream"
        ack = self.transport.generate_ack("evt-999", event_bytes, "peer-beta")
        
        self.assertTrue(self.transport.verify_ack(ack, event_bytes))
        # Replay violation should fail
        self.assertFalse(self.transport.verify_ack(ack, event_bytes))

if __name__ == "__main__":
    unittest.main()
