"""Read-only, fail-closed diagnostics for federation startup.

This module never creates directories, provisions trust, loads private keys,
or activates handlers. It reports filesystem facts and the runtime's
verification record; it is not itself a cryptographic verifier.
"""
from __future__ import annotations

import hashlib
import os
import stat
from pathlib import Path
from typing import Any

MAX_MANIFEST_BYTES = 64 * 1024


def _inspect_private_directory(path: Path) -> str:
    try:
        metadata = path.lstat()
    except FileNotFoundError:
        return "MISSING"
    if stat.S_ISLNK(metadata.st_mode) or not stat.S_ISDIR(metadata.st_mode):
        return "INVALID"
    if hasattr(os, "getuid") and metadata.st_uid != os.getuid():
        return "BLOCKED"
    if metadata.st_mode & 0o077:
        return "BLOCKED"
    return "VALID"


def _inspect_private_file(path: Path) -> str:
    try:
        metadata = path.lstat()
    except FileNotFoundError:
        return "MISSING"
    if stat.S_ISLNK(metadata.st_mode) or not stat.S_ISREG(metadata.st_mode):
        return "INVALID"
    if hasattr(os, "getuid") and metadata.st_uid != os.getuid():
        return "BLOCKED"
    if metadata.st_mode & 0o077:
        return "BLOCKED"
    if not 1 <= metadata.st_size <= MAX_MANIFEST_BYTES:
        return "INVALID"
    return "PRESENT_UNVERIFIED"


def _read_private_manifest_digest(path: Path) -> str | None:
    flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_CLOEXEC", 0)
    try:
        descriptor = os.open(path, flags)
    except FileNotFoundError:
        return None
    except OSError:
        return "INVALID"
    try:
        metadata = os.fstat(descriptor)
        if (not stat.S_ISREG(metadata.st_mode)
                or (hasattr(os, "getuid") and metadata.st_uid != os.getuid())
                or metadata.st_mode & 0o077
                or not 1 <= metadata.st_size <= MAX_MANIFEST_BYTES):
            return "INVALID"
        digest = hashlib.sha256()
        remaining = MAX_MANIFEST_BYTES + 1
        while remaining:
            chunk = os.read(descriptor, min(8192, remaining))
            if not chunk:
                break
            digest.update(chunk)
            remaining -= len(chunk)
        if remaining == 0 or os.fstat(descriptor).st_size != metadata.st_size:
            return "INVALID"
        return digest.hexdigest()
    finally:
        os.close(descriptor)


def federation_startup_snapshot(
    data_root: str | Path,
    *,
    handler_configured: bool,
    verified_manifest_version: int | None,
    verified_manifest_sha256: str | None = None,
) -> dict[str, Any]:
    """Return conservative diagnostics without touching or creating storage.

    ACTIVE_POLICY_VERIFIED requires both the runtime's successful verification
    record and the continued presence of private manifest/root-key files.
    The expected digest binds the persisted bytes to the manifest verified at
    configuration time. This still does not re-verify the signature or prove
    the in-memory handler's dependencies remain healthy.
    """
    root = Path(data_root).expanduser()
    directories = (
        root,
        root / "data",
        root / "data" / "security",
        root / "data" / "security" / "federation",
    )
    directory_states = [_inspect_private_directory(item) for item in directories]
    if "INVALID" in directory_states:
        storage_state = "STORAGE_INVALID"
    elif "BLOCKED" in directory_states:
        storage_state = "STORAGE_BLOCKED"
    elif "MISSING" in directory_states:
        storage_state = "NOT_PROVISIONED"
    else:
        manifest_state = _inspect_private_file(
            directories[-1] / "authority-manifest.json"
        )
        if manifest_state == "INVALID":
            storage_state = "STORAGE_INVALID"
        elif manifest_state == "BLOCKED":
            storage_state = "STORAGE_BLOCKED"
        elif manifest_state == "MISSING":
            storage_state = "NOT_PROVISIONED"
        else:
            storage_state = "PRESENT_UNVERIFIED"

    root_key_state = "MISSING"
    if storage_state == "PRESENT_UNVERIFIED":
        root_key_state = _inspect_private_file(
            directories[-1] / "authority-root-public.pem"
        )
        if root_key_state == "INVALID":
            storage_state = "STORAGE_INVALID"
        elif root_key_state == "BLOCKED":
            storage_state = "STORAGE_BLOCKED"

    manifest_digest_state = "NOT_CHECKED"
    if storage_state == "PRESENT_UNVERIFIED" and verified_manifest_sha256 is not None:
        current_digest = _read_private_manifest_digest(
            directories[-1] / "authority-manifest.json"
        )
        if current_digest == "INVALID":
            storage_state = "STORAGE_INVALID"
            manifest_digest_state = "INVALID"
        elif current_digest is None:
            storage_state = "NOT_PROVISIONED"
            manifest_digest_state = "MISSING"
        elif current_digest != verified_manifest_sha256:
            manifest_digest_state = "CHANGED_SINCE_VERIFICATION"
        else:
            manifest_digest_state = "MATCHES_VERIFIED_BYTES"

    verified_version = (
        verified_manifest_version
        if type(verified_manifest_version) is int and verified_manifest_version > 0
        else None
    )
    if storage_state in {"STORAGE_INVALID", "STORAGE_BLOCKED", "NOT_PROVISIONED"}:
        state = storage_state
    elif root_key_state == "MISSING":
        state = "ROOT_KEY_NOT_PINNED"
    elif handler_configured and verified_version is not None and (
        verified_manifest_sha256 is None or manifest_digest_state == "MATCHES_VERIFIED_BYTES"
    ):
        state = "ACTIVE_POLICY_VERIFIED"
    elif handler_configured and verified_version is not None:
        state = "MANIFEST_CHANGED_SINCE_VERIFICATION"
    elif handler_configured:
        state = "HANDLER_CONFIGURED_UNVERIFIED"
    else:
        state = "MANIFEST_PRESENT_HANDLER_DISABLED"

    return {
        "state": state,
        "manifest_storage": storage_state,
        "manifest_present": storage_state == "PRESENT_UNVERIFIED",
        "root_key_storage": root_key_state,
        "handler_configured": bool(handler_configured),
        "verified_manifest_version": verified_version,
        "manifest_digest_state": manifest_digest_state,
        "activation_requires": [
            "independent_root_fingerprint",
            "verified_signed_manifest",
            "federation_registry",
            "peer_signature_verifier",
            "bridge_authenticator",
        ] if state != "ACTIVE_POLICY_VERIFIED" else [],
        "network_activation": "localhost_only",
        "diagnostic_only": True,
        "signature_rechecked_by_diagnostic": False,
    }
