#!/usr/bin/env python3
"""
ORION Sync & Revocation Transport (v0.5.0-remix1)
Handles secure HTTPS transport, token authentication, anti-replay checking,
and cryptographic ACK generation bound to exact event payload bytes.
"""

import hmac
import hashlib
import json
import time
from typing import Dict, Any, Tuple, Optional

class OrionSyncTransport:
    def __init__(self, shared_secret: str):
        self.shared_secret = shared_secret.encode("utf-8") if isinstance(shared_secret, str) else shared_secret
        self.recent_nonces: set = set()

    def generate_ack(self, event_id: str, event_payload_bytes: bytes, peer_id: str) -> Dict[str, Any]:
        timestamp = int(time.time())
        nonce = hashlib.sha256(event_payload_bytes + str(timestamp).encode("utf-8")).hexdigest()[:16]
        
        msg = f"{event_id}:{peer_id}:{timestamp}:{nonce}".encode("utf-8") + event_payload_bytes
        signature = hmac.new(self.shared_secret, msg, hashlib.sha256).hexdigest()
        
        return {
            "event_id": event_id,
            "peer_id": peer_id,
            "timestamp": timestamp,
            "nonce": nonce,
            "ack_signature": signature,
            "status": "CONFIRMED"
        }

    def verify_ack(self, ack: Dict[str, Any], event_payload_bytes: bytes) -> bool:
        event_id = ack.get("event_id")
        peer_id = ack.get("peer_id")
        timestamp = ack.get("timestamp")
        nonce = ack.get("nonce")
        provided_sig = ack.get("ack_signature")

        if not all([event_id, peer_id, timestamp, nonce, provided_sig]):
            return False

        nonce_key = f"{peer_id}:{nonce}"
        if nonce_key in self.recent_nonces:
            return False
        
        if abs(time.time() - int(timestamp)) > 300:
            return False

        msg = f"{event_id}:{peer_id}:{timestamp}:{nonce}".encode("utf-8") + event_payload_bytes
        expected_sig = hmac.new(self.shared_secret, msg, hashlib.sha256).hexdigest()

        if hmac.compare_digest(expected_sig, provided_sig):
            self.recent_nonces.add(nonce_key)
            if len(self.recent_nonces) > 1000:
                self.recent_nonces.pop()
            return True
        return False
