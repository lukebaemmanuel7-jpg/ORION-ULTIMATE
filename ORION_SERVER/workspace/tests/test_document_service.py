import unittest
from types import SimpleNamespace

from services.document_service import DocumentService


class DocumentServiceTests(unittest.TestCase):
    def _service(self, *, adapter_available=True):
        calls = []
        chunk = SimpleNamespace(id="chunk-1", index=0, text="Bonjour", fingerprint="abc")
        result = SimpleNamespace(
            status=SimpleNamespace(value="extracted"),
            file_name="notes.txt",
            format="txt",
            language=SimpleNamespace(value="fr"),
            text="Bonjour",
            chunks=(chunk,),
            warnings=(),
        )

        class Processor:
            def __init__(self, **kwargs):
                calls.append(("processor_init", kwargs))

            def process(self, file_name, data, mime_type, *, allow_ocr):
                calls.append(("process", file_name, data, mime_type, allow_ocr))
                return result

        class Adapters:
            def __init__(self, **kwargs):
                calls.append(("adapter_init", kwargs))

            def available_pdf_extractor(self):
                return (lambda *_: "pdf") if adapter_available else None

        def loader(name):
            calls.append(("load", name))
            if name == "orion_documents":
                return SimpleNamespace(DocumentProcessor=Processor)
            if name == "orion_termux_document_adapters":
                return SimpleNamespace(TermuxDocumentAdapters=Adapters)
            raise ImportError(name)

        return DocumentService(module_loader=loader), calls

    def test_service_uses_injected_modules_and_never_enables_ocr(self):
        service, calls = self._service()
        result = service.parse("notes.txt", b"Bonjour", "text/plain")
        self.assertEqual("extracted", result["status"])
        self.assertEqual("in_memory_read_only", result["execution"])
        self.assertFalse(result["persisted"])
        self.assertEqual("chunk-1", result["chunks"][0]["id"])
        process_call = next(call for call in calls if call[0] == "process")
        self.assertFalse(process_call[4])
        self.assertEqual("orion_documents", calls[0][1])
        self.assertEqual("orion_termux_document_adapters", calls[1][1])

    def test_missing_optional_adapter_keeps_non_pdf_formats_available(self):
        service, calls = self._service(adapter_available=False)
        result = service.parse("notes.txt", b"Bonjour")
        init = next(call for call in calls if call[0] == "processor_init")
        self.assertIsNone(init[1]["pdf_extractor"])
        self.assertEqual("extracted", result["status"])

    def test_invalid_inputs_are_rejected_before_module_loading(self):
        service, calls = self._service()
        with self.assertRaises(ValueError):
            service.parse("../", b"content")
        with self.assertRaises(ValueError):
            service.parse("notes.txt", b"")
        with self.assertRaises(ValueError):
            service.parse("notes.txt", b"content", "x" * 121)
        self.assertFalse(calls)

    def test_untrusted_module_loader_failure_is_not_silently_ignored(self):
        def loader(name):
            raise RuntimeError("untrusted module origin")
        service = DocumentService(module_loader=loader)
        with self.assertRaisesRegex(RuntimeError, "untrusted module origin"):
            service.parse("notes.txt", b"Bonjour")


if __name__ == "__main__":
    unittest.main()
