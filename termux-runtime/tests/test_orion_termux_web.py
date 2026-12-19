import json
import tempfile
import types
import unittest
from unittest.mock import patch
import threading
import socket
import time
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
from urllib.error import HTTPError
from urllib.request import Request, urlopen as _urlopen

from orion_termux_web import OrionWebConsole


_AUTH_CONTEXT = threading.local()

def urlopen(request, *args, **kwargs):
    """Inject the paired test token; tests of missing credentials use _urlopen."""
    console = getattr(_AUTH_CONTEXT, "console", None)
    if console is not None:
        authorization = "Bearer " + console.authenticator.pairing_token
        if isinstance(request, Request):
            request.add_header("Authorization", authorization)
        else:
            request = Request(request, headers={"Authorization": authorization})
    return _urlopen(request, *args, **kwargs)


class FakeKiwixCatalog:
    def status(self):
        return {"registered": 0, "verified": 0, "books": []}


class FakeLargeConfirmation(PermissionError):
    size_bytes = 300 * 1024 * 1024


class FakeCore:
    def __init__(self):
        self.calls = []

    def dispatch(self, route, *args, **kwargs):
        self.calls.append((route, args, kwargs))
        if route == "knowledge.kiwix.catalogue":
            return {"count": 1, "entries": [{
                "title": "Test ZIM", "language": "fra", "author": "ORION",
                "description": "Catalogue fixture", "size_bytes": 1024,
                "sha256": "a" * 64, "download_url": "https://download.kiwix.org/test.zim",
            }], "next": None}
        if route == "knowledge.kiwix.download":
            if kwargs.get("confirmed_size_bytes") != FakeLargeConfirmation.size_bytes:
                raise FakeLargeConfirmation("Exact archive size confirmation required.")
            return {"title": args[0]["title"], "verified": True, "sha256": args[0]["sha256"]}
        if route == "knowledge.kiwix.open":
            return {"url": "http://127.0.0.1:8088/", "sha256": args[0], "running": True}
        raise KeyError(route)


class FakeRuntime:
    def __init__(self):
        self._temp = tempfile.TemporaryDirectory()
        self.data_root = Path(self._temp.name)
        self.voice_enabled = False
        self.skill_granted = False
        self.skill_enabled = True
        self.skills = self
        self.automation = self
        self.rules = []
        self.runs = []
        self.kiwix_catalog = FakeKiwixCatalog()
        self.core = FakeCore()

    def all(self):
        return tuple(self.rules)

    def history(self, limit=20):
        return ()

    def create(self, skill_id, interval):
        if skill_id not in {"device.status", "model.status"} or not 15 <= interval <= 525600:
            raise ValueError("invalid automation")
        rule = types.SimpleNamespace(rule_id="b" * 32, skill_id=skill_id,
            interval_minutes=interval, enabled=True, last_run_ms=None, last_result="")
        self.rules.append(rule)
        return rule

    def set_enabled(self, rule_id, enabled):
        for rule in self.rules:
            if rule.rule_id == rule_id:
                rule.enabled = enabled
                return True
        return False

    def delete(self, rule_id):
        before = len(self.rules)
        self.rules = [rule for rule in self.rules if rule.rule_id != rule_id]
        return len(self.rules) != before

    def run_due_automations(self):
        return tuple(self.runs)

    def memory_integrity_report(self):
        return {"valid_records": 2, "corrupt_records": 0, "issues": []}

    def recover_memory(self):
        return {"quarantined": [], "skipped": []}

    def skill_catalog(self):
        return [{"id": "memory.search", "name": "Recherche mémoire", "risk": "read_only",
                 "enabled": self.skill_enabled, "granted": self.skill_granted, "available": True}]

    def grant_skill(self, skill_id):
        self.skill_granted = skill_id == "memory.search"

    def revoke_skill(self, skill_id):
        if skill_id == "memory.search":
            self.skill_granted = False

    def set_skill_enabled(self, skill_id, enabled):
        if skill_id == "memory.search":
            self.skill_enabled = enabled

    def status(self):
        return {"runtime": "ready", "model_local": True,
                "memory_records": 3, "voice_microphone_enabled": self.voice_enabled}

    def federation_authority_manifest_bundle(self):
        if getattr(self, "authority_bundle_missing", False):
            raise PermissionError("not provisioned")
        return {
            "protocol": "ORION-AUTHORITY-MANIFEST-BUNDLE-V1",
            "root_public_key_x509_base64": "AQID",
            "root_fingerprint_sha256": "a" * 64,
            "signed_manifest_base64": "BAUG",
        }


    def respond(self, message):
        return "Réponse : " + message

    def enable_microphone(self, enabled):
        self.voice_enabled = bool(enabled)

    def listen_once(self, *, language="auto"):
        if not self.voice_enabled:
            raise PermissionError("Microphone disabled")
        return "Transcription de test"

    def speak(self, text):
        return bool(text.strip())

    def speak_as_agent(self, agent_id, text, *, language="fr"):
        return self.speak(text)

    def import_document_bytes(self, name, data, allow_ocr=False):
        if "/" in name or chr(92) in name:
            raise ValueError("filename path rejected")
        self.document_call = (name, data, allow_ocr)
        self.last_document_token = "document-token-1234567890"
        self.saved_chunks = []
        chunk = types.SimpleNamespace(id="a" * 32, index=0, text=data.decode("utf-8"))
        return types.SimpleNamespace(status=types.SimpleNamespace(value="extracted"), file_name=name,
            format="text", language=types.SimpleNamespace(value="fr"), warnings=(), chunks=[chunk])

    @property
    def last_document_token(self):
        return getattr(self, "_last_document_token", None)

    @last_document_token.setter
    def last_document_token(self, value):
        self._last_document_token = value

    def save_document_chunks(self, ids, *, document_token=None):
        if document_token != self.last_document_token:
            return 0
        self.saved_chunks.extend(ids)
        return len(set(ids))

    def translate(self, text, source, target):
        return types.SimpleNamespace(text=f"{target}: {text}", quality=types.SimpleNamespace(value="local_model_translation"), coverage=1.0, warnings=("Vérification recommandée.",))

    def conversation_history(self, limit=50):
        return [{"role": "user", "text": "Bonjour", "created_at_ms": 1},
                {"role": "assistant", "text": "Bonjour à vous.", "created_at_ms": 2}][:limit]


class OrionWebConsoleTests(unittest.TestCase):
    def setUp(self):
        self.console = OrionWebConsole(FakeRuntime(), port=0)
        self.url = self.console.start(open_browser=False)
        _AUTH_CONTEXT.console = self.console

    def tearDown(self):
        self.console.stop()
        self.console.runtime._temp.cleanup()
        _AUTH_CONTEXT.console = None

    def open(self, request, *args, **kwargs):
        headers = {"Authorization": "Bearer " + self.console.authenticator.pairing_token}
        if isinstance(request, Request):
            request.add_header("Authorization", headers["Authorization"])
        else:
            request = Request(request, headers=headers)
        return urlopen(request, *args, **kwargs)

    def test_kiwix_catalogue_is_read_through_core_and_authenticated(self):
        with self.open(self.url + "/api/kiwix/catalogue?q=math") as response:
            payload = json.loads(response.read())
        self.assertEqual(payload["entries"][0]["title"], "Test ZIM")
        self.assertEqual(self.console.runtime.core.calls[-1][0], "knowledge.kiwix.catalogue")

    def test_kiwix_download_requires_explicit_confirmation_and_uses_core(self):
        request = Request(
            self.url + "/api/kiwix/download",
            data=json.dumps({"entry": {"title": "Test ZIM"}, "confirm": False}).encode(),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        with self.assertRaises(HTTPError) as error:
            self.open(request)
        self.assertEqual(error.exception.code, 400)
        self.assertEqual(self.console.runtime.core.calls, [])

        entry = {
            "title": "Test ZIM", "download_url": "https://download.kiwix.org/test.zim",
            "sha256": "a" * 64,
        }
        request = Request(
            self.url + "/api/kiwix/download",
            data=json.dumps({"entry": entry, "confirm": True}).encode(),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        with self.assertRaises(HTTPError) as size_error:
            self.open(request)
        self.assertEqual(size_error.exception.code, 409)
        size_payload = json.loads(size_error.exception.read())
        self.assertTrue(size_payload["confirmation_required"])

        request = Request(
            self.url + "/api/kiwix/download",
            data=json.dumps({
                "entry": entry, "confirm": True,
                "confirmed_size_bytes": FakeLargeConfirmation.size_bytes,
            }).encode(),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        with self.open(request) as response:
            payload = json.loads(response.read())
        self.assertTrue(payload["verified"])
        self.assertEqual(self.console.runtime.core.calls[-1][0], "knowledge.kiwix.download")
        self.assertTrue(self.console.runtime.core.calls[-1][2]["user_approved"])
        self.assertEqual(
            self.console.runtime.core.calls[-1][2]["confirmed_size_bytes"],
            FakeLargeConfirmation.size_bytes,
        )

    def test_kiwix_open_requires_confirmation_and_routes_through_core(self):
        entry = {"sha256": "a" * 64, "confirm": True}
        request = Request(
            self.url + "/api/kiwix/open",
            data=json.dumps(entry).encode(),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        with self.open(request) as response:
            payload = json.loads(response.read())
        self.assertTrue(payload["running"])
        self.assertEqual(payload["url"], "http://127.0.0.1:8088/")
        self.assertEqual(self.console.runtime.core.calls[-1][0], "knowledge.kiwix.open")

    def test_browser_open_failure_does_not_abort_console_start(self):
        runtime = FakeRuntime()
        console = OrionWebConsole(runtime, host="127.0.0.1", port=0)
        try:
            with patch("orion_termux_web.shutil.which", return_value=None), \
                 patch("orion_termux_web.webbrowser.open", side_effect=RuntimeError("browser unavailable")):
                url = console.start(open_browser=True)
            request = Request(url + "health", headers={
                "Authorization": "Bearer " + console.authenticator.pairing_token
            })
            with _urlopen(request, timeout=3) as response:
                self.assertEqual(200, response.status)
        finally:
            console.stop()
            runtime._temp.cleanup()

    def test_default_api_port_is_8002(self):
        console = OrionWebConsole(FakeRuntime())
        try:
            self.assertEqual(8002, console.port)
        finally:
            console.stop()
            console.runtime._temp.cleanup()

    def test_health_endpoint_requires_bridge_authentication(self):
        # /health is part of the protected runtime API, not a public liveness leak.
        with self.assertRaises(HTTPError) as denied:
            _urlopen(self.url + "health", timeout=3)
        self.addCleanup(denied.exception.close)
        self.assertEqual(401, denied.exception.code)
        with self.open(self.url + "health", timeout=3) as response:
            payload = json.loads(response.read())
        self.assertEqual("ok", payload["status"])
        self.assertEqual("orion-termux-runtime", payload["service"])

    def test_server_rejects_connections_when_handler_capacity_is_exhausted(self):
        # Hold the sole worker while it waits for a request line. A second
        # connection must be rejected immediately instead of spawning a thread.
        runtime = FakeRuntime()
        with patch("orion_termux_web.MAX_CONCURRENT_REQUESTS", 1):
            console = OrionWebConsole(runtime, port=0)
            first = None
            try:
                console.start(open_browser=False)
                first = socket.create_connection(("127.0.0.1", console.port), timeout=3)
                first.sendall(b"GET /")
                slots = console._server.request_slots
                # TCP connect/send may complete before the accept loop has
                # dispatched the first handler. Wait boundedly for its slot.
                deadline = time.monotonic() + 2.0
                occupied = False
                while time.monotonic() < deadline:
                    if not slots.acquire(blocking=False):
                        occupied = True
                        break
                    slots.release()
                    time.sleep(0.005)
                self.assertTrue(occupied, "Le premier handler n'a pas réservé son slot.")
                with socket.create_connection(("127.0.0.1", console.port), timeout=3) as second:
                    second.sendall(
                        f"GET /health HTTP/1.1\r\nHost: 127.0.0.1:{console.port}\r\n\r\n".encode()
                    )
                    response = second.recv(1024)
                    self.assertIn(b"503 Service Unavailable", response)
                first.close()
                first = None
                self.assertTrue(slots.acquire(timeout=2))
                slots.release()
            finally:
                if first is not None:
                    first.close()
                console.stop()
                runtime._temp.cleanup()

    def test_post_rejects_ambiguous_or_chunked_http_framing(self):
        token = self.console.authenticator.pairing_token
        requests = [
            (
                "Transfer-Encoding: chunked\r\n"
                "Content-Length: 0\r\n"
            ),
            (
                "Content-Length: 0\r\n"
                "Content-Length: 0\r\n"
            ),
        ]
        for framing_headers in requests:
            with self.subTest(framing=framing_headers):
                with socket.create_connection(("127.0.0.1", self.console.port), timeout=3) as client:
                    request = (
                        "POST /api/chat HTTP/1.1\r\n"
                        f"Host: 127.0.0.1:{self.console.port}\r\n"
                        f"Authorization: Bearer {token}\r\n"
                        "Content-Type: application/json\r\n"
                        + framing_headers +
                        "Connection: close\r\n\r\n"
                    )
                    client.sendall(request.encode("ascii"))
                    response = client.recv(4096).decode("iso-8859-1")
                    self.assertIn("400", response.split("\r\n", 1)[0])

    def test_bind_failure_leaves_console_restartable_after_port_is_released(self):
        occupied = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        occupied.bind(("127.0.0.1", 0))
        occupied.listen(1)
        port = occupied.getsockname()[1]
        runtime = FakeRuntime()
        console = OrionWebConsole(runtime, host="127.0.0.1", port=port)
        try:
            with self.assertRaises(OSError):
                console.start(open_browser=False)
            self.assertIsNone(console._server)
            self.assertIsNone(console._thread)
            occupied.close()
            url = console.start(open_browser=False)
            request = Request(url + "health", headers={
                "Authorization": "Bearer " + console.authenticator.pairing_token
            })
            with _urlopen(request, timeout=3) as response:
                self.assertEqual(200, response.status)
        finally:
            occupied.close()
            console.stop()
            runtime._temp.cleanup()

    def test_thread_start_failure_releases_listener_and_allows_retry(self):
        runtime = FakeRuntime()
        console = OrionWebConsole(runtime, host="127.0.0.1", port=0)
        original_start = threading.Thread.start

        def fail_only_console_thread(thread):
            if thread.name == "orion-web-console":
                raise RuntimeError("simulated thread startup failure")
            return original_start(thread)

        try:
            with patch.object(threading.Thread, "start", new=fail_only_console_thread):
                with self.assertRaisesRegex(RuntimeError, "simulated thread startup failure"):
                    console.start(open_browser=False)
            self.assertIsNone(console._server)
            self.assertIsNone(console._thread)

            url = console.start(open_browser=False)
            request = Request(url + "health", headers={
                "Authorization": "Bearer " + console.authenticator.pairing_token
            })
            with _urlopen(request, timeout=3) as response:
                self.assertEqual(200, response.status)
        finally:
            console.stop()
            runtime._temp.cleanup()

    def test_port_conflict_fails_closed_without_fallback(self):
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as occupied:
            occupied.bind(("127.0.0.1", 0))
            occupied.listen(1)
            port = occupied.getsockname()[1]
            console = OrionWebConsole(FakeRuntime(), host="127.0.0.1", port=port)
            with self.assertRaises(OSError):
                console.start(open_browser=False)
            console.stop()

    def test_dashboard_and_status(self):
        with urlopen(self.url, timeout=3) as response:
            self.assertEqual(200, response.status)
            self.assertIn("O.R.I.O.N.".encode(), response.read())
        with urlopen(self.url + "api/status", timeout=3) as response:
            data = json.loads(response.read())
        self.assertTrue(data["model_local"])
        self.assertEqual(3, data["memory_records"])

    def test_authority_manifest_bundle_requires_bridge_authentication(self):
        with self.assertRaises(HTTPError) as denied:
            _urlopen(self.url + "api/federation/authority-manifest", timeout=3)
        self.addCleanup(denied.exception.close)
        self.assertEqual(401, denied.exception.code)
        with self.open(self.url + "api/federation/authority-manifest", timeout=3) as response:
            payload = json.loads(response.read())
        self.assertEqual("ORION-AUTHORITY-MANIFEST-BUNDLE-V1", payload["protocol"])
        self.assertEqual("a" * 64, payload["root_fingerprint_sha256"])

    def test_authority_manifest_bundle_returns_not_found_when_unprovisioned(self):
        self.console.runtime.authority_bundle_missing = True
        with self.assertRaises(HTTPError) as caught:
            self.open(self.url + "api/federation/authority-manifest", timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(404, caught.exception.code)

    def test_history_endpoint_returns_bounded_messages(self):
        with urlopen(self.url + "api/history?limit=2", timeout=3) as response:
            payload = json.loads(response.read())
        self.assertEqual(2, len(payload["messages"]))
        self.assertEqual("assistant", payload["messages"][-1]["role"])

    def test_history_endpoint_rejects_invalid_limit(self):
        with self.assertRaises(HTTPError) as caught:
            urlopen(self.url + "api/history?limit=1000", timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(400, caught.exception.code)
    def test_skill_catalog_and_explicit_grant_revoke(self):
        with urlopen(self.url + "api/skills", timeout=3) as response:
            payload = json.loads(response.read())
        self.assertEqual("memory.search", payload["skills"][0]["id"])

        denied = Request(self.url + "api/skills/grant",
                         data=json.dumps({"skill_id": "memory.search"}).encode(),
                         headers={"Content-Type": "application/json"}, method="POST")
        with self.assertRaises(HTTPError) as caught:
            urlopen(denied, timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(400, caught.exception.code)

        grant = Request(self.url + "api/skills/grant",
                        data=json.dumps({"skill_id": "memory.search", "confirm": True}).encode(),
                        headers={"Content-Type": "application/json"}, method="POST")
        with urlopen(grant, timeout=3):
            pass
        self.assertTrue(self.console.runtime.skill_granted)

        revoke = Request(self.url + "api/skills/revoke",
                         data=json.dumps({"skill_id": "memory.search", "confirm": True}).encode(),
                         headers={"Content-Type": "application/json"}, method="POST")
        with urlopen(revoke, timeout=3):
            pass
        self.assertFalse(self.console.runtime.skill_granted)

    def test_skill_grant_refuses_unavailable_adapter(self):
        self.console.runtime.skill_catalog = lambda: [{
            "id": "memory.search", "name": "Recherche mémoire", "risk": "read_only",
            "enabled": True, "granted": False, "available": False
        }]
        request = Request(self.url + "api/skills/grant",
                          data=json.dumps({"skill_id": "memory.search", "confirm": True}).encode(),
                          headers={"Content-Type": "application/json"}, method="POST")
        with self.assertRaises(HTTPError) as caught:
            urlopen(request, timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(409, caught.exception.code)

    def test_browser_document_import_rejects_path_names(self):
        request = Request(self.url + "api/document/import", data=b"text",
                          headers={"Content-Type": "application/octet-stream",
                                   "X-ORION-File-Name": "../private.txt"}, method="POST")
        with self.assertRaises(HTTPError) as caught:
            urlopen(request, timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(400, caught.exception.code)

    def test_import_accepts_all_supported_browser_document_mime_types(self):
        samples = [
            ("notes.md", "text/markdown"),
            ("table.csv", "text/csv"),
            ("data.json", "application/json"),
            ("page.html", "text/html"),
            ("report.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            ("notes.odt", "application/vnd.oasis.opendocument.text"),
        ]
        for name, content_type in samples:
            request = Request(self.url + "api/document/import", data=b"content",
                              headers={"Content-Type": content_type, "X-ORION-File-Name": name},
                              method="POST")
            with self.subTest(name=name), urlopen(request, timeout=3) as response:
                self.assertEqual(200, response.status)
                payload = json.loads(response.read())
                self.assertEqual(name, payload["file_name"])

    def test_import_rejects_unsupported_document_mime_type(self):
        request = Request(self.url + "api/document/import", data=b"content",
                          headers={"Content-Type": "application/x-executable",
                                   "X-ORION-File-Name": "payload.bin"}, method="POST")
        with self.assertRaises(HTTPError) as caught:
            urlopen(request, timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(415, caught.exception.code)
    def test_document_excerpt_save_requires_explicit_confirmation(self):
        request = Request(self.url + "api/document/save",
                          data=json.dumps({"chunk_ids": ["a" * 32]}).encode(),
                          headers={"Content-Type": "application/json"}, method="POST")
        with self.assertRaises(HTTPError) as caught:
            urlopen(request, timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(400, caught.exception.code)
        self.console.runtime.import_document_bytes("notes.txt", b"notes", allow_ocr=False)
        confirmed = Request(self.url + "api/document/save",
                            data=json.dumps({"chunk_ids": ["a" * 32], "document_token": "document-token-1234567890", "confirm": True}).encode(),
                            headers={"Content-Type": "application/json"}, method="POST")
        with urlopen(confirmed, timeout=3) as response:
            payload = json.loads(response.read())
        self.assertEqual(1, payload["saved"])

    def test_chat_round_trip(self):
        request = Request(self.url + "api/chat",
                          data=json.dumps({"message": "Bonjour ORION"}).encode(),
                          headers={"Content-Type": "application/json"},
                          method="POST")
        with urlopen(request, timeout=3) as response:
            data = json.loads(response.read())
        self.assertEqual("Réponse : Bonjour ORION", data["reply"])

    def test_oversized_and_invalid_content_type_rejected(self):
        request = Request(self.url + "api/chat", data=b"x",
                          headers={"Content-Type": "text/plain"}, method="POST")
        with self.assertRaises(HTTPError) as caught:
            urlopen(request, timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(415, caught.exception.code)

    def test_document_import_and_explicit_save_are_bound_to_import_token(self):
        request = Request(self.url + "api/document/import?ocr=1", data=b"Bonjour",
                          headers={"Content-Type": "application/octet-stream", "X-ORION-File-Name": "test.txt"}, method="POST")
        with urlopen(request, timeout=3) as response:
            imported = json.loads(response.read())
        self.assertEqual("document-token-1234567890", imported["document_token"])
        self.assertEqual("a" * 32, imported["chunks"][0]["id"])
        self.assertEqual(("test.txt", b"Bonjour", True), self.console.runtime.document_call)
        save = Request(self.url + "api/document/save",
                       data=json.dumps({"chunk_ids": ["a" * 32], "document_token": imported["document_token"], "confirm": True}).encode(),
                       headers={"Content-Type": "application/json"}, method="POST")
        with urlopen(save, timeout=3) as response:
            self.assertEqual(1, json.loads(response.read())["saved"])
    def test_document_save_rejects_expired_import_token(self):
        request = Request(self.url + "api/document/save",
                          data=json.dumps({"chunk_ids": ["a" * 32], "document_token": "x" * 24, "confirm": True}).encode(),
                          headers={"Content-Type": "application/json"}, method="POST")
        with self.assertRaises(HTTPError) as caught:
            urlopen(request, timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(409, caught.exception.code)

    def test_translation_endpoint_returns_quality_and_warnings(self):
        request = Request(self.url + "api/translate",
                          data=json.dumps({"text": "Bonjour", "source": "fr", "target": "en"}).encode(),
                          headers={"Content-Type": "application/json"}, method="POST")
        with urlopen(request, timeout=3) as response:
            payload = json.loads(response.read())
        self.assertEqual("en: Bonjour", payload["text"])
        self.assertEqual("local_model_translation", payload["quality"])
        self.assertEqual(1.0, payload["coverage"])
        self.assertTrue(payload["warnings"])

    def test_translation_endpoint_rejects_unsupported_language_pair(self):
        request = Request(self.url + "api/translate",
                          data=json.dumps({"text": "Hola", "source": "es", "target": "en"}).encode(),
                          headers={"Content-Type": "application/json"}, method="POST")
        with self.assertRaises(HTTPError) as caught:
            urlopen(request, timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(400, caught.exception.code)
    def test_voice_listening_requires_explicit_enablement(self):
        request = Request(self.url + "api/voice/listen", data=b"{}",
                          headers={"Content-Type": "application/json"}, method="POST")
        with self.assertRaises(HTTPError) as caught:
            urlopen(request, timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(403, caught.exception.code)
        enable = Request(self.url + "api/voice/enable", data=json.dumps({"enabled": True}).encode(),
                         headers={"Content-Type": "application/json"}, method="POST")
        with urlopen(enable, timeout=3) as response:
            self.assertTrue(json.loads(response.read())["enabled"])
        listen = Request(self.url + "api/voice/listen", data=b"{}",
                         headers={"Content-Type": "application/json"}, method="POST")
        with urlopen(listen, timeout=3) as response:
            self.assertEqual("Transcription de test", json.loads(response.read())["transcript"])

    def test_voice_speak_has_bounded_text_contract(self):
        request = Request(self.url + "api/voice/speak", data=json.dumps({"text": "Bonjour"}).encode(),
                          headers={"Content-Type": "application/json"}, method="POST")
        with urlopen(request, timeout=3) as response:
            self.assertTrue(json.loads(response.read())["spoken"])
    def test_concurrent_chat_requests_are_serialized(self):
        class ConcurrentRuntime(FakeRuntime):
            def __init__(self):
                super().__init__()
                self.active = 0
                self.maximum_active = 0
                self.guard = threading.Lock()
            def respond(self, message):
                with self.guard:
                    self.active += 1
                    self.maximum_active = max(self.maximum_active, self.active)
                time.sleep(0.08)
                with self.guard:
                    self.active -= 1
                return "Réponse : " + message
        runtime = ConcurrentRuntime()
        console = OrionWebConsole(runtime, port=0)
        url = console.start(open_browser=False)
        def send(message):
            request = Request(url + "api/chat", data=json.dumps({"message": message}).encode(),
                              headers={
                                  "Content-Type": "application/json",
                                  "Authorization": "Bearer " + console.authenticator.pairing_token,
                              }, method="POST")
            with _urlopen(request, timeout=3) as response:
                return json.loads(response.read())["reply"]
        try:
            with ThreadPoolExecutor(max_workers=2) as pool:
                results = list(pool.map(send, ["premier", "second"]))
            self.assertEqual({"Réponse : premier", "Réponse : second"}, set(results))
            self.assertEqual(1, runtime.maximum_active)
        finally:
            console.stop()
    def test_nonlocal_host_and_origin_headers_are_rejected(self):
        hostile_headers = (
            {"Host": "evil.example"},
            {"Host": "127.0.0.1:1"},
            {"Host": "127.0.0.1"},
            {"Host": "127.0.0.1@evil.example"},
            {"Host": "127.0.0.1:8002/path"},
            {"Host": "127.0.0.1?unexpected=1"},
            {"Host": ""},
            {"Origin": "http://evil.example"},
            {"Origin": "http://127.0.0.1"},
            {"Origin": "http://127.0.0.1:8002/path"},
            {"Origin": "http://127.0.0.1:8002?unexpected=1"},
            {"Origin": "http://127.0.0.1:8002#fragment"},
            {"Origin": "http://127.0.0.1:invalid"},
            {"Origin": "https://127.0.0.1"},
            {"Origin": "http://127.0.0.1:1"},
            {"Origin": "http://user@127.0.0.1"},
        )
        for headers in hostile_headers:
            with self.subTest(headers=headers):
                request = Request(self.url + "health", headers=headers)
                with self.assertRaises(HTTPError) as caught:
                    urlopen(request, timeout=3)
                self.addCleanup(caught.exception.close)
                self.assertEqual(403, caught.exception.code)

    def test_non_loopback_bind_rejected(self):
        with self.assertRaises(ValueError):
            OrionWebConsole(FakeRuntime(), host="0.0.0.0", port=8788)



    def test_memory_health_endpoint_and_explicit_recovery(self):
        with urlopen(self.url + "api/memory/health", timeout=3) as response:
            report = json.loads(response.read())
        self.assertEqual(0, report["corrupt_records"])
        denied = Request(self.url + "api/memory/recover", data=b"{}",
                         headers={"Content-Type": "application/json"}, method="POST")
        with self.assertRaises(HTTPError) as caught:
            urlopen(denied, timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(400, caught.exception.code)
        approved = Request(self.url + "api/memory/recover",
            data=json.dumps({"confirm": True}).encode(),
            headers={"Content-Type": "application/json"}, method="POST")
        with urlopen(approved, timeout=3) as response:
            self.assertEqual([], json.loads(response.read())["quarantined"])

    def test_automation_api_matches_manual_cli_contract(self):
        with urlopen(self.url + "api/automations", timeout=3) as response:
            payload = json.loads(response.read())
        self.assertEqual("manual", payload["execution_mode"])
        self.assertFalse(payload["background_scheduler"])
        denied = Request(self.url + "api/automations/create",
            data=json.dumps({"skill_id": "device.status", "interval_minutes": 60}).encode(),
            headers={"Content-Type": "application/json"}, method="POST")
        with self.assertRaises(HTTPError) as caught:
            urlopen(denied, timeout=3)
        self.addCleanup(caught.exception.close)
        self.assertEqual(400, caught.exception.code)
        create = Request(self.url + "api/automations/create",
            data=json.dumps({"skill_id": "device.status", "interval_minutes": 60, "confirm": True}).encode(),
            headers={"Content-Type": "application/json"}, method="POST")
        with urlopen(create, timeout=3) as response:
            created = json.loads(response.read())
        self.assertEqual("device.status", created["skill_id"])
        self.assertEqual("manual", created["execution_mode"])
        run = Request(self.url + "api/automations/run",
            data=json.dumps({"confirm": True}).encode(),
            headers={"Content-Type": "application/json"}, method="POST")
        with urlopen(run, timeout=3) as response:
            self.assertEqual([], json.loads(response.read())["runs"])


    def test_web_console_stop_is_idempotent_and_restartable(self):
        console = OrionWebConsole(FakeRuntime(), port=0)
        first_url = console.start(open_browser=False)
        console.stop()
        console.stop()
        second_url = console.start(open_browser=False)
        try:
            request = Request(
                second_url + "health",
                headers={"Authorization": "Bearer " + console.authenticator.pairing_token}
            )
            with _urlopen(request, timeout=3) as response:
                self.assertEqual(200, response.status)
        finally:
            console.stop()


    def test_concurrent_start_calls_create_exactly_one_listener(self):
        console = OrionWebConsole(FakeRuntime(), port=0)
        barrier = threading.Barrier(3)
        outcomes = []
        outcomes_lock = threading.Lock()

        def start_console():
            barrier.wait()
            try:
                outcome = ("started", console.start(open_browser=False))
            except RuntimeError:
                outcome = ("rejected", None)
            with outcomes_lock:
                outcomes.append(outcome)

        workers = [threading.Thread(target=start_console) for _ in range(2)]
        for worker in workers:
            worker.start()
        barrier.wait()
        try:
            for worker in workers:
                worker.join(3)
                self.assertFalse(worker.is_alive())
            self.assertEqual(1, sum(kind == "started" for kind, _ in outcomes))
            self.assertEqual(1, sum(kind == "rejected" for kind, _ in outcomes))
            started_url = next(url for kind, url in outcomes if kind == "started")
            with urlopen(started_url, timeout=3) as response:
                self.assertEqual(200, response.status)
        finally:
            console.stop()

    def test_concurrent_stop_calls_are_idempotent(self):
        console = OrionWebConsole(FakeRuntime(), port=0)
        console.start(open_browser=False)
        barrier = threading.Barrier(3)
        failures = []

        def stop_console():
            barrier.wait()
            try:
                console.stop()
            except Exception as exc:
                failures.append(exc)

        workers = [threading.Thread(target=stop_console) for _ in range(2)]
        for worker in workers:
            worker.start()
        barrier.wait()
        for worker in workers:
            worker.join(3)
            self.assertFalse(worker.is_alive())
        self.assertEqual([], failures)
        self.assertIsNone(console._server)
        self.assertIsNone(console._thread)

    def test_console_shutdown_waits_for_inflight_request_to_finish(self):
        entered = threading.Event()
        class SlowRuntime(FakeRuntime):
            def respond(self, message):
                entered.set()
                time.sleep(0.15)
                return "terminé"
        console = OrionWebConsole(SlowRuntime(), port=0)
        url = console.start(open_browser=False)
        result = []
        def send():
            request = Request(url + "api/chat", data=json.dumps({"message": "attendre"}).encode(),
                headers={
                    "Content-Type": "application/json",
                    "Authorization": "Bearer " + console.authenticator.pairing_token,
                }, method="POST")
            with _urlopen(request, timeout=3) as response:
                result.append(json.loads(response.read())["reply"])
        worker = threading.Thread(target=send)
        worker.start()
        self.assertTrue(entered.wait(1))
        console.stop()
        worker.join(2)
        self.assertFalse(worker.is_alive())
        self.assertEqual(["terminé"], result)

    def test_shutdown_bounds_drain_when_inflight_request_is_stalled(self):
        entered = threading.Event()
        release = threading.Event()

        class StalledRuntime(FakeRuntime):
            def respond(self, message):
                entered.set()
                release.wait(2)
                return "terminé après reprise"

        runtime = StalledRuntime()
        console = OrionWebConsole(runtime, port=0)
        url = console.start(open_browser=False)
        result = []
        errors = []

        def send():
            request = Request(
                url + "api/chat",
                data=json.dumps({"message": "attendre"}).encode(),
                headers={
                    "Content-Type": "application/json",
                    "Authorization": "Bearer " + console.authenticator.pairing_token,
                },
                method="POST",
            )
            try:
                with _urlopen(request, timeout=3) as response:
                    result.append(json.loads(response.read())["reply"])
            except Exception as exc:
                errors.append(exc)

        worker = threading.Thread(target=send)
        worker.start()
        try:
            self.assertTrue(entered.wait(1))
            with patch("orion_termux_web.MAX_REQUEST_DRAIN_SECONDS", 0.05):
                started = time.monotonic()
                console.stop()
                elapsed = time.monotonic() - started
            self.assertLess(elapsed, 2)
            self.assertTrue(worker.is_alive())
            release.set()
            worker.join(2)
            self.assertFalse(worker.is_alive())
            self.assertEqual([], errors)
            self.assertEqual(["terminé après reprise"], result)
        finally:
            release.set()
            console.stop()
            worker.join(2)
            runtime._temp.cleanup()


    def test_api_rejects_missing_or_invalid_bearer_token(self):
        with self.assertRaises(HTTPError) as missing:
            _urlopen(self.url + "api/status", timeout=3)
        self.addCleanup(missing.exception.close)
        self.assertEqual(401, missing.exception.code)
        request = Request(self.url + "api/status", headers={"Authorization": "Bearer invalid"})
        with self.assertRaises(HTTPError) as invalid:
            _urlopen(request, timeout=3)
        self.addCleanup(invalid.exception.close)
        self.assertEqual(401, invalid.exception.code)

    def test_federation_revocation_route_is_mounted_only_when_adapter_is_injected(self):
        console = OrionWebConsole(FakeRuntime(), port=0)
        url = console.start(open_browser=False)
        _AUTH_CONTEXT.console = console
        try:
            request = Request(url + "api/federation/revocations", data=b"{}", headers={
                "Content-Type": "application/orion-federation-revocation+json"
            }, method="POST")
            with self.assertRaises(HTTPError) as unavailable:
                urlopen(request, timeout=3)
            self.addCleanup(unavailable.exception.close)
            self.assertEqual(503, unavailable.exception.code)
        finally:
            console.stop()
            console.runtime._temp.cleanup()

        class FakeRevocationAdapter:
            def __init__(self):
                self.received = None
            def handle(self, raw):
                self.received = raw
                return types.SimpleNamespace(
                    status_code=200,
                    content_type="application/orion-revocation-ack+json",
                    body=b'{"result":"APPLIED"}'
                )

        adapter = FakeRevocationAdapter()
        runtime = FakeRuntime()
        console = OrionWebConsole(runtime, port=0, revocation_handler=adapter)
        url = console.start(open_browser=False)
        _AUTH_CONTEXT.console = console
        try:
            request = Request(url + "api/federation/revocations", data=b'{"event":"test"}', headers={
                "Content-Type": "application/orion-federation-revocation+json"
            }, method="POST")
            with urlopen(request, timeout=3) as response:
                self.assertEqual(200, response.status)
                self.assertEqual("application/orion-revocation-ack+json",
                                 response.headers.get_content_type())
                self.assertEqual(b'{"result":"APPLIED"}', response.read())
            self.assertEqual(b'{"event":"test"}', adapter.received)
        finally:
            console.stop()
            runtime._temp.cleanup()

    def test_identity_challenge_is_nonce_bound_and_does_not_require_bearer(self):
        nonce = "abcdefghijklmnopqrstuvwx"
        with _urlopen(self.url + "api/auth/challenge?nonce=" + nonce, timeout=3) as response:
            payload = json.loads(response.read())
        self.assertEqual(nonce, payload["nonce"])
        self.assertEqual("ORION-BRIDGE-IDENTITY-V1", payload["protocol"])
        self.assertEqual(self.console.authenticator.runtime_id, payload["runtime_id"])

if __name__ == "__main__":
    unittest.main()
