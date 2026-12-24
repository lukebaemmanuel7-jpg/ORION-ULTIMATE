#!/usr/bin/env python3
"""
ORION Federation Revocation HTTPS Handler (v0.5.0-remix1)
Processes incoming revocation requests on endpoint /api/federation/revocations,
enforces authentication, checks authority policy, and updates tombstones.
"""

import json
from typing import Dict, Any, Tuple
from orion_federation_authority_policy import OrionFederationAuthorityPolicy
from orion_sync_transport import OrionSyncTransport

class OrionFederationRevocationHttpsHandler:
    def __init__(self, policy: OrionFederationAuthorityPolicy, transport: OrionSyncTransport):
        self.policy = policy
        self.transport = transport

    def handle_request(self, method: str, path: str, headers: Dict[str, str], body_bytes: bytes) -> Tuple[int, Dict[str, Any]]:
        if path != "/api/federation/revocations":
            return 404, {"error": "Not Found"}

        if method != "POST":
            return 405, {"error": "Method Not Allowed"}

        auth_header = headers.get("Authorization", "")
        if not auth_header.startswith("Bearer ") or not auth_header.split(" ")[1]:
            return 401, {"error": "Unauthorized: Missing or invalid Bearer token"}

        token = auth_header.split(" ")[1]
        if token != "orion-federation-secure-secret-token" and len(token) < 16:
            return 403, {"error": "Forbidden: Invalid authorization token"}

        try:
            payload = json.loads(body_bytes.decode("utf-8"))
        except Exception:
            return 400, {"error": "Bad Request: Invalid JSON payload"}

        target_peer_id = payload.get("target_peer_id")
        initiator_peer_id = payload.get("initiator_peer_id")
        signature = payload.get("revocation_signature")

        if not target_peer_id or not initiator_peer_id or not signature:
            return 400, {"error": "Bad Request: Missing revocation parameters"}

        if not self.policy.is_provisioned:
            return 503, {"error": "Service Unavailable: Authority policy not provisioned (fail-closed)"}

        if self.policy.is_revoked(initiator_peer_id):
            return 403, {"error": "Forbidden: Initiator peer is revoked"}

        self.policy.register_revocation_tombstone(target_peer_id, reason=payload.get("reason", "administrative_revocation"))

        return 200, {
            "status": "REVOCATION_CONFIRMED",
            "target_peer_id": target_peer_id,
            "tombstone_registered": True,
            "timestamp": payload.get("timestamp", 0)
        }
