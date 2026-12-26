"""Bounded, read-only document parsing adapter over preserved ORION primitives."""
from __future__ import annotations

from typing import Callable


class DocumentService:
    """Parses user-supplied bytes in memory; never extracts archives or persists content."""

    MAX_INPUT_BYTES = 12 * 1024 * 1024
    MAX_OUTPUT_CHARACTERS = 500_000

    def __init__(self, module_loader: Callable[[str], object]):
        if not callable(module_loader):
            raise ValueError("Chargeur de modules ORION invalide.")
        # The registry supplies its pinned-origin loader. Do not import preserved
        # runtime modules directly: sys.modules can shadow even a pinned sys.path.
        self._module_loader = module_loader
        self._processor = None

    def _load_processor(self):
        if self._processor is None:
            DocumentProcessor = self._module_loader("orion_documents").DocumentProcessor
            pdf_extractor = None
            try:
                adapters_module = self._module_loader("orion_termux_document_adapters")
                adapters = adapters_module.TermuxDocumentAdapters(max_pages=8, timeout_seconds=30)
                pdf_extractor = adapters.available_pdf_extractor()
            except (ImportError, OSError, ValueError):
                # Text/Office formats remain available without optional PDF tooling.
                pass
            self._processor = DocumentProcessor(
                pdf_extractor=pdf_extractor,
                ocr_extractor=None,
                max_input_bytes=self.MAX_INPUT_BYTES,
                max_characters=self.MAX_OUTPUT_CHARACTERS,
                chunk_characters=2400,
                chunk_overlap=180,
            )
        return self._processor

    def parse(self, file_name: str, data: bytes, mime_type: str | None = None) -> dict:
        if not isinstance(file_name, str) or not file_name.strip() or len(file_name) > 120:
            raise ValueError("Nom de document invalide.")
        if not isinstance(data, bytes) or not data or len(data) > self.MAX_INPUT_BYTES:
            raise ValueError("Document vide ou supérieur à 12 Mio.")
        if mime_type is not None and (not isinstance(mime_type, str) or len(mime_type) > 120):
            raise ValueError("Type MIME invalide.")
        result = self._load_processor().process(file_name, data, mime_type, allow_ocr=False)
        chunks = []
        for chunk in result.chunks:
            chunks.append({
                "id": chunk.id,
                "index": chunk.index,
                "text": chunk.text,
                "fingerprint": chunk.fingerprint,
            })
        return {
            "status": result.status.value,
            "file_name": result.file_name,
            "format": result.format,
            "language": result.language.value,
            "text": result.text,
            "chunks": chunks,
            "warnings": list(result.warnings),
            "persisted": False,
            "execution": "in_memory_read_only",
        }
