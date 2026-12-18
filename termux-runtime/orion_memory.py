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
import threading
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

_ROOT_LOCKS: dict[str, threading.RLock] = {}
_ROOT_LOCKS_GUARD = threading.Lock()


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
    """Verify semantic identity at durable repository trust boundaries."""
    if record.domain not in DOMAINS:
        return False
    normalized = unicodedata.normalize(
        "NFD", (record.category + "|" + record.subject + "|" + record.content).lower()
    )
    normalized = "".join(ch for ch in normalized if unicodedata.category(ch) != "Mn")
    normalized = re.sub(r"[ \t\n\x0b\f\r]+", " ", normalized).strip()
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
        for area, subdir in DOMAINS.values():
            area_path = self.data / area
            self._safe_dir(area_path)
            self._safe_dir(area_path / subdir)
        self.lock_path = self.staging / ".root.lock"
        if self.lock_path.exists() and (self.lock_path.is_symlink() or not self.lock_path.is_file()):
            raise ValueError("unsafe ORION root lock")

    @staticmethod
    def _safe_dir(path: Path) -> None:
        if path.exists():
            if path.is_symlink() or not path.is_dir():
                raise ValueError("unsafe ORION directory")
        else:
            path.mkdir(mode=0o700)
        os.chmod(path, 0o700)

    def _locked(self):
        class Lease:
            def __init__(lease_self, owner):
                lease_self.owner = owner
                # POSIX record locks are process-scoped, so pair them with a
                # per-root thread lock. This mirrors the JVM adapter's
                # in-process semaphore plus FileChannel.lock() cross-process lock.
                root_key = str(owner.root)
                with _ROOT_LOCKS_GUARD:
                    lease_self.thread_lock = _ROOT_LOCKS.setdefault(root_key, threading.RLock())
                lease_self.thread_lock.acquire()
                lease_self.fd = None
                try:
                    lease_self.fd = os.open(
                        owner.lock_path,
                        os.O_CREAT | os.O_RDWR | getattr(os, "O_NOFOLLOW", 0),
                        0o600,
                    )
                    os.fchmod(lease_self.fd, 0o600)
                    fcntl.lockf(lease_self.fd, fcntl.LOCK_EX)
                except BaseException:
                    if lease_self.fd is not None:
                        os.close(lease_self.fd)
                    lease_self.thread_lock.release()
                    raise

            def __enter__(lease_self):
                return lease_self

            def __exit__(lease_self, exc_type, exc, tb):
                try:
                    fcntl.lockf(lease_self.fd, fcntl.LOCK_UN)
                finally:
                    try:
                        os.close(lease_self.fd)
                    finally:
                        lease_self.thread_lock.release()
        return Lease(self)

    def _directory(self, domain: str) -> Path:
        if domain not in DOMAINS:
            raise ValueError("unknown memory domain")
        area, subdir = DOMAINS[domain]
        area_path = self.data / area
        self._safe_dir(area_path)
        result = area_path / subdir
        self._safe_dir(result)
        return result

    def _path(self, domain: str, record_id: str) -> Path:
        if not ID_RE.fullmatch(record_id):
            raise ValueError("invalid memory id")
        return self._directory(domain) / (record_id + ".ormem")

    def _read(self, path: Path, domain: str, record_id: str) -> MemoryRecord:
        flags = os.O_RDONLY | getattr(os, "O_CLOEXEC", 0) | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_NONBLOCK", 0)
        try:
            fd = os.open(path, flags)
        except OSError as exc:
            raise ValueError("unsafe memory record") from exc
        try:
            metadata = os.fstat(fd)
            import stat
            if not stat.S_ISREG(metadata.st_mode) or metadata.st_size > MAX_STORAGE_RECORD_BYTES:
                raise ValueError("invalid memory record file")
            resolved = Path(os.readlink(f"/proc/self/fd/{fd}")) if Path("/proc/self/fd").exists() else path.resolve(strict=True)
            if not resolved.is_relative_to(self.data.resolve(strict=True)):
                raise ValueError("memory record escapes data/")
            chunks = []
            total = 0
            while True:
                block = os.read(fd, min(8192, MAX_STORAGE_RECORD_BYTES + 1 - total))
                if not block:
                    break
                chunks.append(block)
                total += len(block)
                if total > MAX_STORAGE_RECORD_BYTES:
                    raise ValueError("memory record exceeds quota")
            raw = b"".join(chunks)
            if len(raw) != metadata.st_size:
                raise ValueError("memory record changed during read")
        finally:
            os.close(fd)
        if self._decrypt_record is not None:
            raw = self._decrypt_record(raw)
        record = decode_record(raw)
        if record.domain != domain or record.id != record_id:
            raise ValueError("memory path and record identity differ")
        if not _identity_valid(record):
            raise ValueError("memory semantic identity mismatch")
        return record

    def upsert(self, record: MemoryRecord) -> bool:
        if not _valid(record) or not _identity_valid(record):
            return False
        with self._locked():
            try:
                # IDs are global in the repository; reject a collision in another domain.
                for domain in DOMAINS:
                    candidate = self._path(domain, record.id)
                    if candidate.exists():
                        existing = self._read(candidate, domain, record.id)
                        if domain != record.domain or existing.fingerprint != record.fingerprint:
                            return False
                        # A fingerprint identifies the normalized semantic record.
                        # Do not silently overwrite an existing record with different
                        # metadata or casing that normalizes to the same fingerprint.
                        # Exact re-submission remains idempotent and may safely pass
                        # through the atomic-write path.
                        if existing != record:
                            return False
                for existing in self._scan_domain(record.domain):
                    if existing.fingerprint == record.fingerprint and existing.id != record.id:
                        return False
                target = self._path(record.domain, record.id)
                encoded = encode_record(record)
                if self._encrypt_record is not None:
                    encoded = self._encrypt_record(encoded)
                if not isinstance(encoded, bytes) or len(encoded) > MAX_STORAGE_RECORD_BYTES:
                    raise ValueError("encrypted memory record exceeds quota")
                fd, temporary = tempfile.mkstemp(prefix=".orion-memory-", suffix=".tmp", dir=target.parent)
                try:
                    with os.fdopen(fd, "wb") as stream:
                        stream.write(encoded)
                        stream.flush()
                        os.fsync(stream.fileno())
                    os.replace(temporary, target)
                    dir_fd = os.open(target.parent, os.O_RDONLY)
                    try:
                        os.fsync(dir_fd)
                    finally:
                        os.close(dir_fd)
                finally:
                    if os.path.exists(temporary):
                        os.unlink(temporary)
                return True
            except (OSError, ValueError):
                return False

    def _scan_domain(self, domain: str) -> list[MemoryRecord]:
        directory = self._directory(domain)
        records = []
        for path in directory.iterdir():
            if path.name.endswith(".ormem"):
                record_id = path.name[:-6]
                if not ID_RE.fullmatch(record_id):
                    raise ValueError("non-canonical memory filename")
                records.append(self._read(path, domain, record_id))
        return records

    def get(self, record_id: str) -> Optional[MemoryRecord]:
        if not ID_RE.fullmatch(record_id):
            return None
        with self._locked():
            matches = []
            for domain in DOMAINS:
                path = self._path(domain, record_id)
                if path.exists():
                    matches.append(self._read(path, domain, record_id))
            if len(matches) > 1:
                raise ValueError("duplicate memory ID across domains")
            return matches[0] if matches else None

    def find_by_fingerprint(self, domain: str, fingerprint: str) -> Optional[MemoryRecord]:
        if domain not in DOMAINS or not HASH_RE.fullmatch(fingerprint):
            return None
        with self._locked():
            return next((r for r in self._scan_domain(domain) if r.fingerprint == fingerprint), None)

    def iter_records(self, domains: Iterable[str] = tuple(DOMAINS)):
        """Yield every valid record in selected domains with bounded memory use.

        The repository lock remains held for the lifetime of iteration, giving
        callers a consistent read window and preventing concurrent mutation
        while a long-running export enumerates the store.
        """
        selected = tuple(domains)
        if not selected or any(domain not in DOMAINS for domain in selected):
            raise ValueError("invalid memory search domains")
        with self._locked():
            for domain in selected:
                directory = self._directory(domain)
                for path in directory.iterdir():
                    if not path.name.endswith(".ormem"):
                        continue
                    record_id = path.name[:-6]
                    if not ID_RE.fullmatch(record_id):
                        raise ValueError("non-canonical memory filename")
                    yield self._read(path, domain, record_id)

    def search(self, domains: Iterable[str] = tuple(DOMAINS), limit: int = 10) -> list[MemoryRecord]:
        if not 1 <= limit <= 10_000:
            return []
        selected = tuple(domains)
        if not selected or any(d not in DOMAINS for d in selected):
            return []
        with self._locked():
            records = [r for domain in selected for r in self._scan_domain(domain)]
            return sorted(records, key=lambda r: (-r.updated_at_ms, r.id))[:limit]

    def count(self, domain: Optional[str] = None) -> int:
        with self._locked():
            domains = (domain,) if domain else tuple(DOMAINS)
            if any(d not in DOMAINS for d in domains):
                return 0
            return sum(len(self._scan_domain(d)) for d in domains)

    def inspect_integrity(self) -> dict:
        """Validate records independently so one damaged file does not hide others."""
        issues = []
        valid = 0
        with self._locked():
            for domain in DOMAINS:
                directory = self._directory(domain)
                for path in directory.iterdir():
                    if not path.name.endswith(".ormem"):
                        continue
                    record_id = path.name[:-6]
                    try:
                        if not ID_RE.fullmatch(record_id):
                            raise ValueError("non-canonical filename")
                        self._read(path, domain, record_id)
                        valid += 1
                    except (OSError, ValueError) as exc:
                        issues.append({
                            "domain": domain,
                            "file": path.name[:96],
                            "reason": type(exc).__name__,
                            "quarantinable": path.is_file() and not path.is_symlink(),
                        })
        return {"valid_records": valid, "corrupt_records": len(issues), "issues": issues}

    def recover_corrupt_records(self) -> dict:
        """Move damaged regular records to private quarantine; never discard their bytes."""
        import time
        quarantined = []
        skipped = []
        with self._locked():
            security = self.data / "security"
            self._safe_dir(security)
            quarantine = security / "quarantine"
            self._safe_dir(quarantine)
            for domain in DOMAINS:
                directory = self._directory(domain)
                for path in directory.iterdir():
                    if not path.name.endswith(".ormem"):
                        continue
                    record_id = path.name[:-6]
                    try:
                        if not ID_RE.fullmatch(record_id):
                            raise ValueError("non-canonical filename")
                        self._read(path, domain, record_id)
                        continue
                    except (OSError, ValueError):
                        pass
                    if path.is_symlink() or not path.is_file():
                        skipped.append({"domain": domain, "file": path.name[:96]})
                        continue
                    destination = quarantine / (
                        f"{int(time.time() * 1000)}-{domain.lower()}-{os.urandom(6).hex()}.corrupt"
                    )
                    try:
                        os.replace(path, destination)
                    except OSError:
                        skipped.append({"domain": domain, "file": path.name[:96]})
                        continue
                    quarantined.append({"domain": domain, "file": destination.name})
                    try:
                        os.chmod(destination, 0o600)
                    except OSError:
                        # The quarantine directory itself remains private (0700).
                        pass
                    # Directory fsync is best-effort on Android/filesystems that
                    # do not support it; a completed rename is still reported accurately.
                    for directory_path in (directory, quarantine):
                        try:
                            dir_fd = os.open(directory_path, os.O_RDONLY)
                            try:
                                os.fsync(dir_fd)
                            finally:
                                os.close(dir_fd)
                        except OSError:
                            pass
        return {"quarantined": quarantined, "skipped": skipped}

    def delete(self, record_id: str) -> bool:
        if not ID_RE.fullmatch(record_id):
            return False
        with self._locked():
            matches = [self._path(d, record_id) for d in DOMAINS if self._path(d, record_id).exists()]
            if len(matches) != 1:
                return False
            path = matches[0]
            if path.is_symlink() or not path.is_file():
                return False
            path.unlink()
            return True
