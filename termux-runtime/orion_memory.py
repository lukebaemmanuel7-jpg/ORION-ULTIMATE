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
    normalized = re.sub(r"[ \\t\\n\\x0b\\f\\r]+", " ", normalized).strip()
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