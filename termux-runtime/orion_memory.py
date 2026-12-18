"""Portable ORION memory repository for Termux/Python.

Implements the byte-compatible ORION-MEMORY v1 .ormem format used by
PortableFileUniversalMemoryRepository. Files are checksummed, bounded and
atomically replaced. Encryption is optional at repository construction; without
both authenticated encrypt/decrypt callbacks, records remain plaintext.
"""
from __future__ import annotations

import fcntl
import hashlib
import hmac
import unicodedata
import os
import re
import struct
import tempfile
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Optional

MAGIC = b"ORION-MEMORY"
VERSION = 1
MAX_RECORD_BYTES = 64 * 1024
MAX_STORAGE_RECORD_BYTES = MAX_RECORD_BYTES + 64
ID_RE = re.compile(r"^[a-f0-9]{32}$")
HASH_RE = re.compile(r"^[a-f0-9]{64}$")
DOMAINS = {
    "PERSONAL": ("memory", "personal"),
    "KNOWLEDGE": ("knowledge", "knowledge"),
    "CONVERSATION": ("conversations", "conversation"),
    "DOCUMENT": ("documents", "document"),
    "TASK": ("tasks", "task"),
    "SYSTEM": ("security", "system"),
}


@dataclass(frozen=True)
class MemoryRecord:
    id: str
    domain: str
    category: str
    subject: str
    content: str
    source: str
    tags: tuple[str, ...]
    created_at_ms: int
    updated_at_ms: int
    importance: int
    fingerprint: str


def _utf16_units(value: str) -> int:
    return len(value.encode("utf-16-be", errors="surrogatepass")) // 2


def _pack_string(value: str, max_chars: int) -> bytes:
    if not isinstance(value, str) or _utf16_units(value) > max_chars:
        raise ValueError("invalid string length")
    raw = value.encode("utf-8", errors="strict")
    if len(raw) > max_chars * 4:
        raise ValueError("invalid UTF-8 byte length")
    return struct.pack(">I", len(raw)) + raw


def _read_string(data: memoryview, offset: int, max_chars: int) -> tuple[str, int]:
    if offset + 4 > len(data):
        raise ValueError("truncated string length")
    size = struct.unpack_from(">I", data, offset)[0]
    offset += 4
    if size > max_chars * 4 or offset + size > len(data):
        raise ValueError("invalid string size")
    value = bytes(data[offset:offset + size]).decode("utf-8", errors="strict")
    if _utf16_units(value) > max_chars:
        raise ValueError("invalid character count")
    return value, offset + size


def _identity_valid(record: MemoryRecord) -> bool:
    """Verify semantic identity at repository trust boundaries.

    The v1 codec remains shape-compatible with historical exchange fixtures;
    durable repositories, however, must reject forged IDs/fingerprints.
    """
    if record.domain not in DOMAINS:
        return False
    normalized = unicodedata.normalize(
        "NFD", (record.category + "|" + record.subject + "|" + record.content).lower()
    )
    normalized = "".join(ch for ch in normalized if unicodedata.category(ch) != "Mn")
    normalized = re.sub(r"\\s+", " ", normalized).strip()
    expected_fingerprint = hashlib.sha256(normalized.encode("utf-8")).hexdigest()
    expected_id = hashlib.sha256(
        (record.domain + "|" + expected_fingerprint).encode("utf-8")
    ).hexdigest()[:32]
    return hmac.compare_digest(record.fingerprint, expected_fingerprint) and hmac.compare_digest(
        record.id, expected_id
    )


def _valid(record: MemoryRecord) -> bool:
    return (
        bool(ID_RE.fullmatch(record.id))
        and record.domain in DOMAINS
        and bool(HASH_RE.fullmatch(record.fingerprint))
        and 1 <= _utf16_units(record.category) <= 50
        and 1 <= _utf16_units(record.subject) <= 300
        and 1 <= _utf16_units(record.content) <= 10_000
        and _utf16_units(record.source) <= 1_000
        and len(record.tags) <= 32
        and all(isinstance(t, str) and 1 <= _utf16_units(t) <= 48 for t in record.tags)
        and len(set(record.tags)) == len(record.tags)
        and record.created_at_ms >= 0
        and record.updated_at_ms >= record.created_at_ms
        and 0 <= record.importance <= 100
    )


def make_record(domain: str, category: str, subject: str, content: str, *,
                source: str = "", tags: Iterable[str] = (), importance: int = 50,
                now_epoch_ms: int) -> MemoryRecord:
    """Create the same normalized fingerprint and domain-scoped ID as Kotlin."""
    if domain not in DOMAINS:
        raise ValueError("unknown memory domain")
    clean_category = category.strip().lower()
    clean_subject = subject.strip()
    clean_content = content.strip()
    normalized = unicodedata.normalize(
        "NFD", (clean_category + "|" + clean_subject + "|" + clean_content).lower()
    )
    normalized = "".join(ch for ch in normalized if unicodedata.category(ch) != "Mn")
    normalized = re.sub(r"[ \t\n\x0b\f\r]+", " ", normalized).strip()
    fingerprint = hashlib.sha256(normalized.encode("utf-8")).hexdigest()
    record_id = hashlib.sha256((domain + "|" + fingerprint).encode("utf-8")).hexdigest()[:32]
    normalized_tags = tuple(sorted(
        {tag.strip().lower() for tag in tags},
        key=lambda item: item.encode("utf-16-be", errors="surrogatepass")
    ))
    record = MemoryRecord(
        id=record_id, domain=domain, category=clean_category, subject=clean_subject,
        content=clean_content, source=source.strip(), tags=normalized_tags,
        created_at_ms=now_epoch_ms, updated_at_ms=now_epoch_ms,
        importance=importance, fingerprint=fingerprint
    )
    if not _valid(record):
        raise ValueError("invalid ORION memory record")
    return record


def encode_record(record: MemoryRecord) -> bytes:
    if not _valid(record):
        raise ValueError("invalid ORION memory record")
    body = bytearray(MAGIC)
    body += struct.pack(">I", VERSION)
    body += _pack_string(record.id, 64)
    body += _pack_string(record.domain, 16)
    body += _pack_string(record.category, 50)
    body += _pack_string(record.subject, 300)
    body += _pack_string(record.content, 10_000)
    body += _pack_string(record.source, 1_000)
    # Kotlin String.compareTo compares UTF-16 code units; mirror it for portable ordering.
    ordered_tags = sorted(record.tags, key=lambda item: item.encode("utf-16-be", errors="surrogatepass"))
    body += struct.pack(">I", len(ordered_tags))
    for tag in ordered_tags:
        body += _pack_string(tag, 48)
    body += struct.pack(">qqi", record.created_at_ms, record.updated_at_ms, record.importance)
    body += _pack_string(record.fingerprint, 64)
    result = bytes(body) + hashlib.sha256(body).digest()
    if len(result) > MAX_RECORD_BYTES:
        raise ValueError("memory record exceeds quota")
    return result


def decode_record(raw: bytes) -> MemoryRecord:
    if not isinstance(raw, bytes) or not (len(MAGIC) + 4 + 32 <= len(raw) <= MAX_RECORD_BYTES):
        raise ValueError("invalid record size")
    body, checksum = raw[:-32], raw[-32:]
    if not hmac.compare_digest(hashlib.sha256(body).digest(), checksum):
        raise ValueError("record checksum mismatch")
    data = memoryview(body)
    if bytes(data[:len(MAGIC)]) != MAGIC:
        raise ValueError("invalid ORION memory magic")
    offset = len(MAGIC)
    if offset + 4 > len(data) or struct.unpack_from(">I", data, offset)[0] != VERSION:
        raise ValueError("unsupported ORION memory version")
    offset += 4
    fields = []
    for limit in (64, 16, 50, 300, 10_000, 1_000):
        value, offset = _read_string(data, offset, limit)
        fields.append(value)
    record_id, domain, category, subject, content, source = fields
    if offset + 4 > len(data):
        raise ValueError("missing tag count")
    tag_count = struct.unpack_from(">I", data, offset)[0]
    offset += 4
    if tag_count > 32:
        raise ValueError("too many tags")
    tags = []
    for _ in range(tag_count):
        tag, offset = _read_string(data, offset, 48)
        tags.append(tag)
    if len(set(tags)) != len(tags):
        raise ValueError("duplicate tags")
    if offset + 20 > len(data):
        raise ValueError("truncated timestamps")
    created, updated, importance = struct.unpack_from(">qqi", data, offset)
    offset += 20
    fingerprint, offset = _read_string(data, offset, 64)
    if offset != len(data):
        raise ValueError("trailing bytes")
    record = MemoryRecord(record_id, domain, category, subject, content, source,
                          tuple(tags), created, updated, importance, fingerprint)
    if not _valid(record):
        raise ValueError("invalid record metadata")
    if tags != sorted(tags, key=lambda item: item.encode("utf-16-be", errors="surrogatepass")):
        raise ValueError("non-canonical tag order")
    return record


class PortableMemoryRepository:
    """Termux repository interoperable with the JVM .ormem adapter."""

    def __init__(self, root: os.PathLike[str] | str, *,
                 encrypt_record=None, decrypt_record=None):
        if (encrypt_record is None) != (decrypt_record is None):
            raise ValueError("Encryption and decryption callbacks must be configured together")
        self._encrypt_record = encrypt_record
        self._decrypt_record = decrypt_record
        supplied = Path(root)
        if supplied.exists() and supplied.is_symlink():
            raise ValueError("ORION root cannot be a symbolic link")
        supplied.mkdir(parents=True, exist_ok=True, mode=0o700)
        if supplied.is_symlink() or not supplied.is_dir():
            raise ValueError("ORION root must be a real directory")
        os.chmod(supplied, 0o700)
        self.root = supplied.resolve(strict=True)
        self.data = self.root / "data"
        self.staging = self.root / ".orion-staging"
        self._safe_dir(self.data)
        self._safe_dir(self.staging)
        # Materialize the complete portable layout at initialization so every
        # client sees the same stable directory contract before first use.