"""Optional bounded PDF text/OCR adapters for Termux.

Dependencies are optional. No shell is used, PDF pages are capped, rendered
pages are size-limited, and OCR runs only when the caller explicitly enables it.
"""
from __future__ import annotations

import io
import re
import shutil
import subprocess
import tempfile
from pathlib import Path
from typing import Callable


class PdfText(str):
    def __new__(cls, value: str, *, truncated: bool = False, ocr_languages: str | None = None):
        instance = super().__new__(cls, value)
        instance.truncated = bool(truncated)
        instance.ocr_languages = ocr_languages
        return instance


class TermuxDocumentAdapters:
    def __init__(self, *, executable_finder: Callable[[str], str | None] = shutil.which,
                 command_runner: Callable = subprocess.run, max_pages: int = 8,
                 timeout_seconds: int = 30):
        if not 1 <= max_pages <= 20 or not 5 <= timeout_seconds <= 90:
            raise ValueError("Limites PDF/OCR invalides.")
        self.find = executable_finder
        self.run = command_runner
        self.max_pages = max_pages
        self.timeout = timeout_seconds

    @staticmethod
    def _validate_input(data: bytes, max_characters: int) -> None:
        if not isinstance(data, bytes) or not data or len(data) > 12 * 1024 * 1024:
            raise ValueError("Document PDF vide ou supérieur à 12 Mio.")
        if not isinstance(max_characters, int) or isinstance(max_characters, bool) or not 1 <= max_characters <= 500_000:
            raise ValueError("Limite de texte PDF invalide.")

    def extract_pdf_text(self, data: bytes, max_characters: int) -> str:
        self._validate_input(data, max_characters)
        try:
            from pypdf import PdfReader
        except ImportError as exc:
            raise ImportError("pypdf absent; extraction PDF indisponible.") from exc
        reader = PdfReader(io.BytesIO(data), strict=False)
        if reader.is_encrypted:
            raise ValueError("PDF chiffré non pris en charge.")
        if len(reader.pages) > 500:
            raise ValueError("PDF dépassant la limite de 500 pages.")
        parts = []
        used = 0
        pages = reader.pages
        truncated = len(pages) > self.max_pages
        for page in pages[:self.max_pages]:
            remaining = max_characters - used
            if remaining <= 0:
                break
            text = page.extract_text() or ""
            text = text[:remaining]
            if text:
                parts.append(text)
                used += len(text)
        return PdfText("\n".join(parts), truncated=truncated)

    def extract_pdf_ocr(self, file_name: str, mime_type: str | None,
                        data: bytes, max_characters: int) -> str:
        self._validate_input(data, max_characters)
        pdftoppm = self.find("pdftoppm")
        tesseract = self.find("tesseract")
        if not pdftoppm or not tesseract:
            raise FileNotFoundError("OCR PDF requiert poppler (pdftoppm) et tesseract.")
        languages_result = self.run(
            [tesseract, "--list-langs"], stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL, timeout=self.timeout, check=True,
        )
        raw_languages = getattr(languages_result, "stdout", b"")
        if isinstance(raw_languages, bytes):
            raw_languages = raw_languages.decode("utf-8", errors="replace")
        available = {
            line.strip() for line in str(raw_languages).splitlines()
            if re.fullmatch(r"[a-z]{3}", line.strip())
        }
        if {"fra", "eng"}.issubset(available):
            ocr_languages = "fra+eng"
        elif "fra" in available:
            ocr_languages = "fra"
        elif "eng" in available:
            ocr_languages = "eng"
        else:
            raise RuntimeError("Aucune donnée OCR utilisable (fra ou eng) n'est installée.")

        parts = []
        used = 0
        with tempfile.TemporaryDirectory(prefix="orion-ocr-") as directory:
            prefix = str(Path(directory) / "page")
            self.run(
                [pdftoppm, "-f", "1", "-l", str(self.max_pages + 1), "-scale-to", "1600",
                 "-png", "-", prefix],
                input=data, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                timeout=self.timeout, check=True,
            )
            images = sorted(Path(directory).glob("page-*.png"), key=lambda item: int(item.stem.rsplit("-", 1)[1]))
            if not images:
                raise RuntimeError("Aucune page PDF rendue pour OCR.")
            truncated = len(images) > self.max_pages
            for image in images[:self.max_pages]:
                if image.is_symlink() or not image.is_file() or image.stat().st_size > 8 * 1024 * 1024:
                    raise ValueError("Image de page OCR invalide ou trop volumineuse.")
                remaining = max_characters - used
                if remaining <= 0:
                    break
                output_prefix = Path(directory) / ("ocr-" + str(len(parts)))
                self.run(
                    [tesseract, str(image), str(output_prefix), "-l", ocr_languages, "--psm", "3"],
                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                    timeout=self.timeout, check=True,
                )
                output_file = output_prefix.with_suffix(".txt")
                if output_file.is_symlink() or not output_file.is_file():
                    raise ValueError("Fichier de sortie OCR invalide.")
                if output_file.stat().st_size > min(2 * 1024 * 1024, remaining * 4):
                    raise ValueError("Sortie OCR dépassant la limite autorisée.")
                text = output_file.read_text(encoding="utf-8", errors="replace")[:remaining]
                if text:
                    parts.append(text)
                    used += len(text)
        return PdfText("\n".join(parts), truncated=truncated, ocr_languages=ocr_languages)

    def available_pdf_extractor(self):
        try:
            import pypdf  # noqa: F401
        except ImportError:
            return None
        return self.extract_pdf_text

    def available_ocr_extractor(self):
        if not self.find("pdftoppm") or not self.find("tesseract"):
            return None
        return self.extract_pdf_ocr
