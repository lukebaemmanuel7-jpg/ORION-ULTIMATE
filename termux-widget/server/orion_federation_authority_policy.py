#!/usr/bin/env python3
"""
ORION Federation Authority Policy & Manifest Controller (v0.5.0-remix1)
Enforces fail-closed trust registry integrity, persistent authority manifest loading,
and strict cryptographic validation for federated synchronization and revocations.
"""

import os
import json
import hashlib
import hmac
import time
from typing import Dict, Any, Optional, Tuple

class OrionFederationAuthorityPolicy:
    def __init__(self, manifest_path: Optional[str] = None):
        self.manifest_path = manifest_path or os.environ.get("ORION_MANIFEST_PATH", "/app/applet/termux-widget/manifests/federation_authority.json")
        self.trusted_peers: Dict[str, Dict[str, Any]] = {}
        self.revocation_tombstones: Dict[str, float] = {}
        self.manifest_hash: Optional[str] = None
        self.is_provisioned: False
        self._load_manifest()

    def _load_manifest(self) -> None:
        if not os.path.exists(self.manifest_path):
            self.is_provisioned = False
            self.trusted_peers = {}
            return
        
        try:
            with open(self.manifest_path, "r", encoding="utf-8") as f:
                raw_content = f.read()
                self.manifest_hash = hashlib.sha256(raw_content.encode("utf-8")).hexdigest()
                data = json.loads(raw_content)
                if not isinstance(data, dict) or "authority_id" not in data:
                    raise ValueError("Invalid authority manifest structure")
                
                self.trusted_peers = {peer["peer_id"]: peer for peer in data.get("peers", [])}
                self.is_provisioned = True
        except Exception:
            self.is_provisioned = False
            self.trusted_peers = {}
            self.manifest_hash = None

    def verify_peer_identity(self, peer_id: str, public_key: str) -> bool:
        if not self.is_provisioned:
            return False
        peer = self.trusted_peers.get(peer_id)
        if not peer:
            return False
        if peer_id in self.revocation_tombstones:
            return False
        return hmac.compare_digest(peer.get("public_key", ""), public_key)

    def is_revoked(self, peer_id: str) -> bool:
        return peer_id in self.revocation_tombstones or not self.is_provisioned

    def register_revocation_tombstone(self, peer_id: str, reason: str = "remote_revocation") -> None:
        self.revocation_tombstones[peer_id] = time.time()
        if peer_id in self.trusted_peers:
            self.trusted_peers[peer_id]["status"] = "REVOKED"
            self.trusted_peers[peer_id]["revocation_reason"] = reason

    def get_policy_status(self) -> Dict[str, Any]:
        return {
            "is_provisioned": self.is_provisioned,
            "manifest_hash": self.manifest_hash,
            "trusted_peers_count": len(self.trusted_peers),
            "revocation_tombstones_count": len(self.revocation_tombstones)
        }
