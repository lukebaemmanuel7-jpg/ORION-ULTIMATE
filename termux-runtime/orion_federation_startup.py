"""Read-only, fail-closed diagnostics for federation startup.

This module never provisions trust, loads private keys, or activates handlers.
It reports only what the current runtime can prove locally.
"""
from __future__ import annotations

from pathlib import Path
from typing import Any


def federation_startup_snapshot(
    data_root: str | Path,
    *,
    handler_configured: bool,
    verified_manifest_version: int | None,
) -> dict[str, Any]:
    """Return a conservative diagnostic state without changing federation state."""
    manifest_path = (
        Path(data_root).expanduser()
        / "data" / "security" / "federation" / "authority-manifest.json"
    )
    manifest_present = False
    storage_state = "NOT_PROVISIONED"
    try:
        from orion_federation_authority_policy import OrionFederationAuthorityManifestStore

        raw = OrionFederationAuthorityManifestStore(manifest_path).read_raw()
        if raw is not None:
            manifest_present = True
            storage_state = "PRESENT_UNVERIFIED"
    except FileNotFoundError:
        storage_state = "NOT_PROVISIONED"
    except PermissionError:
        storage_state = "STORAGE_BLOCKED"
    except (OSError, ValueError):
        storage_state = "STORAGE_INVALID"

    if handler_configured and type(verified_manifest_version) is int:
        state = "ACTIVE_POLICY_VERIFIED"
    elif storage_state == "NOT_PROVISIONED":
        state = "NOT_PROVISIONED"
    elif storage_state in {"STORAGE_BLOCKED", "STORAGE_INVALID"}:
        state = storage_state
    else:
        state = "MANIFEST_PRESENT_HANDLER_DISABLED"

    return {
        "state": state,
        "manifest_storage": storage_state,
        "manifest_present": manifest_present,
        "handler_configured": bool(handler_configured),
        "verified_manifest_version": (
            verified_manifest_version
            if type(verified_manifest_version) is int else None
        ),
        "activation_requires": [
            "independent_root_fingerprint",
            "verified_signed_manifest",
            "federation_registry",
            "peer_signature_verifier",
            "bridge_authenticator",
        ] if state != "ACTIVE_POLICY_VERIFIED" else [],
        "network_activation": "localhost_only",
        "diagnostic_only": True,
    }
