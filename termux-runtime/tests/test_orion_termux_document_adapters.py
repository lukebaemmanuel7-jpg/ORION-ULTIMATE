import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_termux_document_adapters import TermuxDocumentAdapters


class TermuxDocumentAdapterTests(unittest.TestCase):
    def test_pdf_text_extraction_is_page_and_character_bounded(self):
        class Page:
            def extract_text(self):
                return "PDF text " * 20
        class Reader:
            is_encrypted = False
            pages = [Page(), Page(), Page()]
        fake = types.SimpleNamespace(PdfReader=lambda *_args, **_kwargs: Reader())
        with patch.dict(sys.modules, {"pypdf": fake}):
            adapter = TermuxDocumentAdapters(max_pages=2)
            result = adapter.extract_pdf_text(b"%PDF", 35)
        self.assertEqual(35, len(result))
        self.assertIn("PDF text", result)
        self.assertTrue(result.truncated)

    def test_encrypted_pdf_is_rejected(self):
        class Reader:
            is_encrypted = True
            pages = []
        fake = types.SimpleNamespace(PdfReader=lambda *_args, **_kwargs: Reader())
        with patch.dict(sys.modules, {"pypdf": fake}):
            with self.assertRaises(ValueError):
                TermuxDocumentAdapters().extract_pdf_text(b"%PDF", 1000)

    def test_ocr_requires_both_system_binaries(self):
        adapter = TermuxDocumentAdapters(executable_finder=lambda name: "/usr/bin/tesseract" if name == "tesseract" else None)
        self.assertIsNone(adapter.available_ocr_extractor())

    def test_pdf_missing_dependency_is_reported_as_import_error(self):
        adapter = TermuxDocumentAdapters()
        with patch.dict(sys.modules, {"pypdf": None}):
            with self.assertRaises(ImportError):
                adapter.extract_pdf_text(b"%PDF", 100)

    def test_ocr_output_file_is_bounded(self):
        def runner(command, **kwargs):
            if command[-1] == "--list-langs":
                return types.SimpleNamespace(stdout=b"List of available languages (2):\neng\nfra\n", stderr=b"")
            if command[0].endswith("pdftoppm"):
                prefix = Path(command[-1])
                (prefix.parent / "page-1.png").write_bytes(b"fake-image")
            else:
                Path(command[1] + ".txt").write_text("X" * 5000, encoding="utf-8")
            return types.SimpleNamespace(stdout=b"", stderr=b"")
        adapter = TermuxDocumentAdapters(
            executable_finder=lambda name: "/usr/bin/" + name,
            command_runner=runner, max_pages=1,
        )
        with self.assertRaises(ValueError):
            adapter.extract_pdf_ocr("scan.pdf", "application/pdf", b"%PDF", 100)
    def test_ocr_page_order_is_numeric_and_partial_result_is_marked(self):
        def runner(command, **kwargs):
            if command[-1] == "--list-langs":
                return types.SimpleNamespace(stdout=b"List of available languages (1):\neng\n", stderr=b"")
            if command[0].endswith("pdftoppm"):
                prefix = Path(command[-1])
                for number in range(1, 14):
                    (prefix.parent / f"page-{number}.png").write_bytes(b"image")
            else:
                page_number = Path(command[1]).stem.rsplit("-", 1)[1]
                Path(command[2] + ".txt").write_text("page" + page_number, encoding="utf-8")
            return types.SimpleNamespace(stdout=b"", stderr=b"")
        adapter = TermuxDocumentAdapters(
            executable_finder=lambda name: "/usr/bin/" + name,
            command_runner=runner, max_pages=12,
        )
        result = adapter.extract_pdf_ocr("long.pdf", "application/pdf", b"%PDF", 500)
        self.assertTrue(result.truncated)
        self.assertEqual("eng", result.ocr_languages)
        self.assertTrue(result.startswith("page1\npage2"))
        self.assertNotIn("page13", result)
    def test_ocr_uses_french_when_english_pack_is_absent(self):
        calls = []
        def runner(command, **kwargs):
            calls.append(command)
            if command[-1] == "--list-langs":
                return types.SimpleNamespace(stdout=b"List of available languages (1):\nfra\n", stderr=b"")
            if command[0].endswith("pdftoppm"):
                prefix = Path(command[-1])
                (prefix.parent / "page-1.png").write_bytes(b"image")
            else:
                Path(command[2] + ".txt").write_text("Texte français", encoding="utf-8")
            return types.SimpleNamespace(stdout=b"", stderr=b"")
        adapter = TermuxDocumentAdapters(
            executable_finder=lambda name: "/usr/bin/" + name,
            command_runner=runner, max_pages=1,
        )
        result = adapter.extract_pdf_ocr("scan.pdf", "application/pdf", b"%PDF", 100)
        self.assertEqual("fra", result.ocr_languages)
        self.assertIn("fra", calls[2])

    def test_ocr_rejects_when_no_language_data_is_installed(self):
        calls = []
        def runner(command, **kwargs):
            calls.append(command)
            return types.SimpleNamespace(stdout=b"List of available languages (0):\n", stderr=b"")
        adapter = TermuxDocumentAdapters(
            executable_finder=lambda name: "/usr/bin/" + name,
            command_runner=runner,
        )
        with self.assertRaisesRegex(RuntimeError, "Aucune donnée OCR"):
            adapter.extract_pdf_ocr("scan.pdf", "application/pdf", b"%PDF", 100)
        self.assertEqual(1, len(calls))

    def test_ocr_installer_accepts_french_only_language_data(self):
        installer = Path(__file__).resolve().parents[1] / "install_orion_termux.sh"
        source = installer.read_text(encoding="utf-8")
        self.assertIn("grep -Eq '^(eng|fra)        calls = []
        def runner(command, **kwargs):
            calls.append(command)
            if command[-1] == "--list-langs":
                return types.SimpleNamespace(stdout=b"List of available languages (2):\neng\nfra\n", stderr=b"")
            if command[0] == "/usr/bin/pdftoppm":
                prefix = Path(command[-1])
                (prefix.parent / "page-1.png").write_bytes(b"fake-image")
                return types.SimpleNamespace(stdout="", stderr=b"")
            Path(command[1] + ".txt").write_text("Texte OCR français", encoding="utf-8")
            return types.SimpleNamespace(stdout=b"", stderr=b"")
        adapter = TermuxDocumentAdapters(
            executable_finder=lambda name: "/usr/bin/" + name,
            command_runner=runner, max_pages=2,
        )
        result = adapter.extract_pdf_ocr("scan.pdf", "application/pdf", b"%PDF", 200)
        self.assertEqual("Texte OCR français", result)
        self.assertEqual("fra+eng", result.ocr_languages)
        self.assertEqual("tesseract", Path(calls[2][0]).name)
        self.assertEqual("fra+eng", calls[2][calls[2].index("-l") + 1])
        self.assertIn("fra+eng", calls[2])


if __name__ == "__main__":
    unittest.main()
", source)
        self.assertIn('grep -qx "fra" <<< "$OCR_LANGUAGES"', source)

    def test_pdf_ocr_uses_bounded_page_render_and_tesseract(self):
        calls = []
        def runner(command, **kwargs):
            calls.append(command)
            if command[-1] == "--list-langs":
                return types.SimpleNamespace(stdout=b"List of available languages (2):\neng\nfra\n", stderr=b"")
            if command[0] == "/usr/bin/pdftoppm":
                prefix = Path(command[-1])
                (prefix.parent / "page-1.png").write_bytes(b"fake-image")
                return types.SimpleNamespace(stdout="", stderr=b"")
            Path(command[1] + ".txt").write_text("Texte OCR français", encoding="utf-8")
            return types.SimpleNamespace(stdout=b"", stderr=b"")
        adapter = TermuxDocumentAdapters(
            executable_finder=lambda name: "/usr/bin/" + name,
            command_runner=runner, max_pages=2,
        )
        result = adapter.extract_pdf_ocr("scan.pdf", "application/pdf", b"%PDF", 200)
        self.assertEqual("Texte OCR français", result)
        self.assertEqual("fra+eng", result.ocr_languages)
        self.assertEqual("tesseract", Path(calls[2][0]).name)
        self.assertEqual("fra+eng", calls[2][calls[2].index("-l") + 1])
        self.assertIn("fra+eng", calls[2])


if __name__ == "__main__":
    unittest.main()
