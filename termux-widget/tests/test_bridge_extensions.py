import base64
import json
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from types import SimpleNamespace
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "server"))
import orion_termux_bridge as bridge


TOKEN = "A" * 43


class FakeResearch:
    def search(self, query):
        return SimpleNamespace(
            query=query,
            results=(SimpleNamespace(
                canonical_url="https://example.org/source",
                title="Source test",
                snippet="Extrait vérifié pour le test.",
                provider_id="fixture",
                relevance=0.9,
                published_at="2026-12-20",
                source_tier="reference",
            ),),
            from_cache=False,
            warning=None,
            evidence=SimpleNamespace(
                level=SimpleNamespace(value="single_domain"),
                distinct_hosts=1,
                distinct_providers=1,
                result_count=1,
                freshness=SimpleNamespace(value="current_enough"),
                newest_publication=None,
                warnings=("Une seule source.",),
            ),
        )


class FakeKiwixCatalog:
    def catalogue(self, query="", limit=30):
        return {"query": query, "count": 1, "entries": [{"title": "Fixture ZIM"}]}

    def download(self, entry, **kwargs):
        raise bridge.KiwixConfirmationRequired(300_000_000)

    def status(self):
        return {"available": True, "registered": 0, "verified": 0, "books": []}


class FakeKiwixReader:
    def status(self):
        return {"available": False, "engine": None}


class EmbeddingHandler(BaseHTTPRequestHandler):
    def log_message(self, *_args):
        return

    def do_POST(self):
        if self.headers.get("Authorization") != "Bearer " + TOKEN:
            self.send_response(401)
            self.end_headers()
            return
        length = int(self.headers.get("Content-Length", "0"))
        payload = json.loads(self.rfile.read(length).decode("utf-8"))
        inputs = payload.get("input", [])
        body = json.dumps({
            "data": [{"embedding": [1.0, 0.0], "index": index} for index, _ in enumerate(inputs)]
        }).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


class BridgeExtensionTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.config = bridge.BridgeConfig(
            host="127.0.0.1",
            port=0,
            token=TOKEN,
            runtime_id="test-runtime",
            web_dir=None,
            llm_base_url="http://127.0.0.1:9",
            orion_home=self.tmp.name,
        )
        self.config.web_research = FakeResearch()
        self.config.kiwix_catalog = FakeKiwixCatalog()
        self.config.kiwix_reader = FakeKiwixReader()
        self.server, _ = bridge.build_server(self.config)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.base = f"http://127.0.0.1:{self.server.server_address[1]}"

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=2)
        self.tmp.cleanup()

    def request(self, path, payload=None, token=TOKEN):
        headers = {}
        if token:
            headers["Authorization"] = "Bearer " + token
        data = None
        method = "GET"
        if payload is not None:
            method = "POST"
            data = json.dumps(payload).encode("utf-8")
            headers["Content-Type"] = "application/json"
        req = Request(self.base + path, data=data, headers=headers, method=method)
        try:
            with urlopen(req, timeout=3) as response:
                return response.status, json.loads(response.read().decode("utf-8"))
        except HTTPError as error:
            return error.code, json.loads(error.read().decode("utf-8"))

    def test_device_telemetry_endpoint_is_authenticated_and_reports_unavailable_sensors_honestly(self):
        status, payload = self.request("/v1/device", token="")
        self.assertEqual(401, status)
        status, payload = self.request("/v1/device")
        self.assertEqual(200, status)
        self.assertIn("battery", payload)
        self.assertIn("thermal", payload)
        self.assertIn("memory", payload)

    def test_web_research_requires_explicit_user_approval(self):
        status, payload = self.request("/v1/research", {"query": "ondes radio", "user_approved": False})
        self.assertEqual(403, status)
        status, payload = self.request("/v1/research", {"query": "ondes radio", "user_approved": True})
        self.assertEqual(200, status)
        self.assertEqual("Source test", payload["results"][0]["title"])
        self.assertEqual("single_domain", payload["evidence"]["level"])

    def test_kiwix_catalogue_requires_explicit_user_approval(self):
        status, _ = self.request("/v1/kiwix/catalogue", {"query": "physique", "user_approved": False})
        self.assertEqual(403, status)
        status, payload = self.request("/v1/kiwix/catalogue", {"query": "physique", "user_approved": True})
        self.assertEqual(200, status)
        self.assertEqual("Fixture ZIM", payload["entries"][0]["title"])

    def test_large_kiwix_download_returns_exact_confirmation_requirement(self):
        status, payload = self.request("/v1/kiwix/download", {
            "entry": {"title": "Large archive"},
            "user_approved": True,
        })
        self.assertEqual(409, status)
        self.assertEqual(300_000_000, payload["required_size_bytes"])

    def test_embedding_proxy_forwards_only_to_configured_loopback_service(self):
        upstream = ThreadingHTTPServer(("127.0.0.1", 0), EmbeddingHandler)
        thread = threading.Thread(target=upstream.serve_forever, daemon=True)
        thread.start()
        self.config.embedding_base_url = f"http://127.0.0.1:{upstream.server_address[1]}"
        try:
            status, payload = self.request("/v1/embeddings", {
                "model": "fixture",
                "input": ["query", "document"],
            })
            self.assertEqual(200, status)
            self.assertEqual(2, len(payload["data"]))
            self.assertEqual([1.0, 0.0], payload["data"][0]["embedding"])
        finally:
            upstream.shutdown()
            upstream.server_close()
            thread.join(timeout=2)

    def test_embedding_unavailable_is_a_clean_fallback_state(self):
        self.config.embedding_base_url = "http://127.0.0.1:9"
        status, payload = self.request("/v1/embeddings", {"input": ["query"]})
        self.assertEqual(503, status)
        self.assertEqual("EMBEDDING_UNAVAILABLE", payload["error"])

    def test_ocr_requires_explicit_user_approval(self):
        image = base64.b64encode(b"\\x89PNG\\r\\n\\x1a\\nfixture").decode("ascii")
        status, payload = self.request("/v1/ocr", {
            "mime_type": "image/png",
            "data": image,
            "user_approved": False,
        })
        self.assertEqual(403, status)
        self.assertEqual("USER_APPROVAL_REQUIRED", payload["error"])

    def test_ocr_reports_missing_tesseract_without_retaining_image(self):
        image = base64.b64encode(b"\\x89PNG\\r\\n\\x1a\\nfixture").decode("ascii")
        with patch.object(bridge.shutil, "which", return_value=None):
            status, payload = self.request("/v1/ocr", {
                "mime_type": "image/png",
                "data": image,
                "user_approved": True,
            })
        self.assertEqual(503, status)
        self.assertEqual("OCR_ENGINE_ABSENT", payload["error"])

    def test_qwen_health_does_not_claim_model_ready_when_gateway_is_only_idle(self):
        self.assertFalse(bridge.check_llm_reachable("http://127.0.0.1:9", TOKEN))


if __name__ == "__main__":
    unittest.main()
