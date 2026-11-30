"""Bounded, optional PDF text extraction for ORION.

The pypdf dependency is loaded lazily. No files are written and no external
process is started. Scanned PDFs still require a separately configured OCR
adapter and explicit user consent.
"""
from __future__ import annotations

import io
from typing import Callable


class PdfTextExtractor:
    def __init__(self, reader_factory: Callable | None = None, *, max_pages: int = 200):
        if not 1 <= max_pages <= 1000:
            raise ValueError("Invalid PDF page limit.")
        self.reader_factory = reader_factory
        self.max_pages = max_pages

    def _reader(self, stream):
        if self.reader_factory is not None:
            return self.reader_factory(stream)
        try:
            from pypdf import PdfReader
        except ImportError as exc:
            raise ImportError("Install pypdf to enable PDF text extraction.") from exc
        return PdfReader(stream, strict=True)

    def __call__(self, data: bytes, max_characters: int) -> str:
        if not isinstance(data, bytes) or not data or not 1 <= int(max_characters) <= 2_000_000:
            raise ValueError("Invalid PDF input bounds.")
        reader = self._reader(io.BytesIO(data))
        if bool(getattr(reader, "is_encrypted", False)):
            raise ValueError("Encrypted PDFs are not supported.")
        pages = reader.pages
        if len(pages) > self.max_pages:
            raise ValueError("PDF page limit exceeded.")
        output = []
        total = 0
        for page in pages:
            text = page.extract_text() or ""
            if not isinstance(text, str):
                raise ValueError("Invalid PDF text extraction result.")
            remaining = max_characters - total
            if remaining <= 0:
                break
            cleaned = text[:remaining]
            if cleaned:
                output.append(cleaned)
                total += len(cleaned)
        return "\n".join(output)[:max_characters]
