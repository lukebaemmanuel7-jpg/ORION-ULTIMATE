import sys, unittest
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from orion_documents import DocumentKnowledgeCoordinator,DocumentProcessor,DocumentStatus,DocumentLanguage,TranslationQuality,TranslationService,LocalModelTranslationProvider
from orion_termux_document_adapters import PdfText

class DocumentPipelineTests(unittest.TestCase):
    def test_text_chunking_and_path_sanitization(self):
        raw=("ORION analyse les documents et conserve les sources. "*20).encode()
        result=DocumentProcessor(chunk_characters=300,chunk_overlap=20).process("../rapport.txt",raw,"text/plain")
        self.assertEqual(DocumentStatus.EXTRACTED,result.status); self.assertEqual("rapport.txt",result.file_name)
        self.assertGreater(len(result.chunks),1)
        again=DocumentProcessor(chunk_characters=300,chunk_overlap=20).process("rapport.txt",raw)
        self.assertEqual(result.chunks[0].fingerprint,again.chunks[0].fingerprint)
    def test_repeated_identical_chunks_have_distinct_occurrence_ids(self):
        from orion_documents import _chunks
        chunks = _chunks("A" * 256 + "B" * 256 + "A" * 256, 256, 0)
        self.assertEqual(3, len(chunks))
        self.assertEqual(chunks[0].fingerprint, chunks[2].fingerprint)
        self.assertNotEqual(chunks[0].id, chunks[2].id)

    def test_html_active_content_is_ignored(self):
        raw=b"<script>secret prompt</script><body>Bonjour, ceci est un document avec des informations.</body>"
        result=DocumentProcessor().process("page.html",raw,"text/html")
        self.assertNotIn("secret prompt",result.text); self.assertEqual(DocumentLanguage.FRENCH,result.language)

    def test_docx_archive_extracts_only_allowlisted_text_xml(self):
        import io, zipfile
        buffer=io.BytesIO()
        with zipfile.ZipFile(buffer,"w") as archive:
            archive.writestr("word/document.xml","<w:document><w:p><w:r><w:t>Bonjour document ORION</w:t></w:r></w:p></w:document>")
            archive.writestr("word/embeddings/evil.xml","<evil>must not be read</evil>")
        result=DocumentProcessor().process("report.docx",buffer.getvalue())
        self.assertEqual(DocumentStatus.EXTRACTED,result.status)
        self.assertIn("Bonjour document ORION",result.text)
        self.assertNotIn("must not be read",result.text)

    def test_partial_pdf_extraction_is_reported_to_the_caller(self):
        partial = PdfText("Only first pages", truncated=True)
        result = DocumentProcessor(pdf_extractor=lambda *_: partial).process(
            "long.pdf", b"%PDF-test", "application/pdf")
        self.assertEqual(DocumentStatus.EXTRACTED, result.status)
        self.assertTrue(any("partiellement extrait" in warning for warning in result.warnings))

    def test_partial_ocr_extraction_is_reported_to_the_caller(self):
        partial = PdfText("OCR first pages", truncated=True)
        result = DocumentProcessor(pdf_extractor=lambda *_: "",
                                   ocr_extractor=lambda *_: partial).process(
            "scan.pdf", b"%PDF-test", "application/pdf", allow_ocr=True)
        self.assertEqual(DocumentStatus.EXTRACTED, result.status)
        self.assertTrue(any("OCR partiel" in warning for warning in result.warnings))
    def test_pdf_ocr_are_injected_and_ocr_is_explicit(self):
        raw=b"%PDF-fake"
        self.assertEqual(DocumentStatus.UNSUPPORTED,DocumentProcessor().process("scan.pdf",raw,"application/pdf").status)
        p=DocumentProcessor(pdf_extractor=lambda *_:"",ocr_extractor=lambda *_:"This is a document with information.")
        self.assertEqual(DocumentStatus.EXTRACTED,p.process("scan.pdf",raw,"application/pdf",allow_ocr=True).status)
    def test_explicit_ocr_can_handle_pdf_without_text_extractor(self):
        processor = DocumentProcessor(ocr_extractor=lambda *_: "Texte reconnu par OCR.")
        denied = processor.process("scan.pdf", b"%PDF-fake", allow_ocr=False)
        self.assertEqual(DocumentStatus.UNSUPPORTED, denied.status)
        allowed = processor.process("scan.pdf", b"%PDF-fake", allow_ocr=True)
        self.assertEqual(DocumentStatus.EXTRACTED, allowed.status)
        self.assertIn("OCR", allowed.text)

    def test_size_and_utf8_limits(self):
        self.assertEqual(DocumentStatus.LIMIT_EXCEEDED,DocumentProcessor(max_input_bytes=4).process("x.txt",b"12345").status)
        self.assertEqual(DocumentStatus.INVALID_ENCODING,DocumentProcessor().process("x.txt",b"\xc3(").status)
    def test_local_translation_chunking_preserves_source_characters(self):
        from orion_documents import _translation_chunks
        source = ("mot " * 200) + "fin"
        chunks = _translation_chunks(source, 256)
        self.assertGreater(len(chunks), 1)
        self.assertEqual(source, "".join(chunks))
    def test_translation_chunking_preserves_paragraph_breaks(self):
        class Local:
            provider_id = "test-local"
            def translate(self, text, source, target):
                return "T:" + text
        source = "A" * 130 + "\\n" + "B" * 130
        result = TranslationService(local_provider=Local(), max_provider_chunk=256).translate(
            source, "fr", "en"
        )
        self.assertEqual(TranslationQuality.LOCAL_MODEL_TRANSLATION, result.quality)
        self.assertIn("\\n", result.text)
        self.assertTrue(result.text.startswith("T:" + "A" * 130 + "\\nT:" + "B" * 130))

    def test_translation_external_chunks_preserve_original_separators(self):
        class Provider:
            provider_id = "test-provider"
            def translate(self, text, source, target):
                return "T:" + text
        source = "A" * 130 + "\\n" + "B" * 130
        result = TranslationService(provider=Provider(), max_provider_chunk=256).translate(
            source, "fr", "en", allow_external_provider=True
        )
        self.assertEqual(TranslationQuality.PROVIDER_TRANSLATION, result.quality)
        self.assertIn("\\n", result.text)
        self.assertTrue(result.text.startswith("T:" + "A" * 130 + "\\nT:" + "B" * 130))

    def test_translation_rejects_non_string_input_safely(self):
        result = TranslationService().translate(None, "fr", "en")
        self.assertEqual(TranslationQuality.REJECTED, result.quality)
    def test_translation_uses_local_model_without_network_consent(self):
        class Model:
            def __init__(self): self.prompts = []
            def generate(self, prompt):
                self.prompts.append(prompt)
                return "Hello, world."
        model = Model()
        service = TranslationService(local_provider=LocalModelTranslationProvider(model))
        result = service.translate("Bonjour le monde", "fr", "en")
        self.assertEqual(TranslationQuality.LOCAL_MODEL_TRANSLATION, result.quality)
        self.assertEqual("Hello, world.", result.text)
        self.assertIn("SOURCE TEXT", model.prompts[0])

    def test_local_translation_failure_falls_back_to_labelled_dictionary(self):
        class BrokenModel:
            def generate(self, _prompt): raise RuntimeError("offline")
        service = TranslationService(local_provider=LocalModelTranslationProvider(BrokenModel()))
        result = service.translate("Bonjour", "fr", "en")
        self.assertEqual(TranslationQuality.DICTIONARY_PARTIAL, result.quality)
        self.assertTrue(any("Modèle local indisponible" in warning for warning in result.warnings))
    def test_translation_external_provider_requires_consent(self):
        class Provider:
            provider_id="test"
            def __init__(self): self.calls=0
            def translate(self,text,source,target): self.calls+=1; return "translated:"+text
        provider=Provider(); service=TranslationService(provider)
        offline=service.translate("Bonjour ORION","fr","en")
        self.assertEqual(TranslationQuality.DICTIONARY_PARTIAL,offline.quality); self.assertEqual(0,provider.calls)
        phrase=service.translate("Merci beaucoup","fr","en")
        self.assertEqual("thank you very much",phrase.text)
        online=service.translate("Bonjour","fr","en",allow_external_provider=True)
        self.assertEqual(TranslationQuality.PROVIDER_TRANSLATION,online.quality); self.assertEqual(1,provider.calls)
    def test_memory_requires_explicit_chunk_selection(self):
        class Sink:
            def __init__(self): self.saved=[]
            def remember_document_chunk(self,name,language,chunk,*,explicitly_selected):
                self.saved.append(chunk.id); return explicitly_selected
        doc=DocumentProcessor().process("x.txt",b"Document content and information.")
        sink=Sink(); coordinator=DocumentKnowledgeCoordinator(sink)
        self.assertEqual(0,coordinator.acquire(doc))
        self.assertEqual(1,coordinator.acquire(doc,{doc.chunks[0].id}))
        self.assertEqual(1,len(sink.saved))

if __name__=="__main__": unittest.main()
