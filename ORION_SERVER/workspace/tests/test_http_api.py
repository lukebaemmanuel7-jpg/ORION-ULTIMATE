import base64, http.client, json, socket, threading, unittest
from http.server import ThreadingHTTPServer
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from api.http import MAX_BODY, MAX_DOCUMENT_BODY, make_handler
from core.orchestrator import OrionServerCore


class FakeCapabilities:
    def calculate(self, text):
        return {"expression": "2+2", "result": "4", "verified": True} if text == "2+2" else None

    def knowledge_status(self):
        return {"available": True, "knowledge_files": 0}

    def plan_web_research(self, text):
        return None

    def parse_document(self, file_name, data, mime_type=None):
        return {"status": "extracted", "file_name": file_name,
                "text": data.decode("utf-8"), "mime_type": mime_type, "persisted": False}

    def describe(self, model_available):
        return [
            {"id": "calculator.simple", "status": "ready"},
            {"id": "web_research", "status": "ready"},
        ]


class FakeBridgeAuthenticator:
    def authenticate_token(self, supplied):
        return supplied == "bridge-token"

    def challenge(self, nonce):
        if not nonce:
            raise ValueError("nonce required")
        return {"protocol": "ORION-BRIDGE-IDENTITY-V1", "nonce": nonce, "runtime_id": "a" * 32}


class FakeModel:
    available = False

    def generate(self, text):
        raise RuntimeError("not configured")


class ApiTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.token = "test-token-that-is-long-enough-for-tests"
        cls.core = OrionServerCore(FakeCapabilities(), FakeModel())
        cls.bridge = FakeBridgeAuthenticator()
        cls.server = ThreadingHTTPServer(
            ("127.0.0.1", 0), make_handler(cls.core, cls.token, cls.bridge)
        )
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()
        cls.port = cls.server.server_address[1]

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(1)

    def request(self, method, path, body=None, token=None, extra_headers=None):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=2)
        headers = dict(extra_headers or {})
        data = None
        if body is not None:
            data = json.dumps(body)
            headers["Content-Type"] = "application/json"
        if token:
            headers["Authorization"] = "Bearer " + token
        conn.request(method, path, body=data, headers=headers)
        response = conn.getresponse()
        raw = response.read()
        status = response.status
        conn.close()
        return status, json.loads(raw) if raw else {}

    def raw_request(self, raw):
        conn = socket.create_connection(("127.0.0.1", self.port), timeout=3)
        conn.sendall(raw)
        conn.shutdown(socket.SHUT_WR)
        response = bytearray()
        while True:
            chunk = conn.recv(4096)
            if not chunk:
                break
            response.extend(chunk)
        conn.close()
        head, _, body = bytes(response).partition(b"\r\n\r\n")
        lines = head.split(b"\r\n")
        status = int(lines[0].split()[1])
        headers = {}
        for line in lines[1:]:
            if b":" in line:
                key, value = line.split(b":", 1)
                headers[key.decode("ascii").lower()] = value.decode("latin-1").strip()
        return status, json.loads(body) if body else {}, headers

    def _raw_post(self, extra_headers=b"", body=b'{"input":"2+2"}'):
        return (
            b"POST /v1/tasks HTTP/1.1\r\nHost: 127.0.0.1\r\n"
            + f"Authorization: Bearer {self.token}\r\n".encode()
            + b"Content-Type: application/json\r\n"
            + extra_headers
            + b"Connection: close\r\n\r\n"
            + body
        )

    def request_raw(self, method, path, token=None):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=2)
        headers = {"Authorization": "Bearer " + token} if token else {}
        conn.request(method, path, headers=headers)
        response = conn.getresponse()
        result = (response.status, dict(response.getheaders()), response.read())
        conn.close()
        return result

    def test_local_web_console_is_served_without_exposing_api_data(self):
        status, headers, body = self.request_raw("GET", "/")
        self.assertEqual(status, 200)
        self.assertIn("text/html", headers["Content-Type"])
        self.assertIn("ORION", body.decode("utf-8"))
        self.assertIn("Content-Security-Policy", headers)
        self.assertIn("script-src 'self'", headers["Content-Security-Policy"])

    def test_web_assets_are_allowlisted_and_same_origin(self):
        for path, expected in (("/app.js", "v1/tasks"), ("/style.css", "--accent")):
            status, headers, body = self.request_raw("GET", path)
            self.assertEqual(status, 200)
            self.assertIn(expected, body.decode("utf-8"))
            self.assertEqual(headers["X-Frame-Options"], "DENY")
        status, _, _ = self.request_raw("GET", "/../secrets/api.token", self.token)
        self.assertEqual(status, 404)

    def test_health_is_local_liveness(self):
        status, payload = self.request("GET", "/health")
        self.assertEqual(status, 200)
        self.assertEqual(payload["status"], "ok")

    def test_private_routes_require_token(self):
        status, _ = self.request("GET", "/v1/status")
        self.assertEqual(status, 401)

    def test_authenticated_status(self):
        status, payload = self.request("GET", "/v1/status", token=self.token)
        self.assertEqual(status, 200)
        self.assertEqual(payload["authority"], "ORION_SERVER_CORE")

    def test_authenticated_handshake_advertises_stable_client_contract(self):
        status, payload = self.request(
            "GET", "/v1/handshake", token=self.token,
            extra_headers={"X-ORION-Client": "android-apk"},
        )
        self.assertEqual(status, 200)
        self.assertEqual(payload["protocol"], "orion.server.v1")
        self.assertEqual(payload["client"], "android-apk")
        self.assertIn("web", payload["supported_clients"])
        self.assertEqual(payload["authentication"], "bearer")
        self.assertIn("tasks", payload["endpoints"])
        self.assertIn("document_parse", payload["endpoints"])

    def test_bridge_pairing_token_authenticates_private_server_api(self):
        status, payload = self.request("GET", "/v1/handshake", token="bridge-token")
        self.assertEqual(status, 200)
        self.assertEqual(payload["protocol"], "orion.server.v1")

    def test_bridge_identity_challenge_is_available_without_disclosing_token(self):
        status, payload = self.request("GET", "/v1/auth/challenge?nonce=client_nonce_1234567890")
        self.assertEqual(status, 200)
        self.assertEqual(payload["protocol"], "ORION-BRIDGE-IDENTITY-V1")
        self.assertEqual(payload["nonce"], "client_nonce_1234567890")
        self.assertNotIn("token", payload)


    def test_bridge_challenge_rejects_duplicate_or_extra_query_parameters(self):
        status, payload = self.request(
            "GET", "/v1/auth/challenge?nonce=client_nonce_1234567890&nonce=client_nonce_0987654321"
        )
        self.assertEqual(status, 400)
        self.assertEqual(payload, {"error": "INVALID_CHALLENGE"})
        status, payload = self.request(
            "GET", "/v1/auth/challenge?nonce=client_nonce_1234567890&other=value"
        )
        self.assertEqual(status, 400)
        self.assertEqual(payload, {"error": "INVALID_CHALLENGE"})

    def test_content_length_with_excessive_digits_is_rejected_before_integer_conversion(self):
        raw = (
            b"POST /v1/tasks HTTP/1.1\r\n"
            b"Host: 127.0.0.1\r\n"
            b"Authorization: Bearer " + self.token.encode() + b"\r\n"
            b"Content-Length: 99999999999\r\n"
            b"Content-Type: application/json\r\n"
            b"Connection: close\r\n\r\n"
        )
        status, payload, _ = self.raw_request(raw)
        self.assertEqual(status, 400)
        self.assertEqual(payload, {"error": "INVALID_CONTENT_LENGTH"})

    def test_bridge_identity_challenge_rejects_missing_nonce(self):
        status, payload = self.request("GET", "/v1/auth/challenge")
        self.assertEqual(status, 400)
        self.assertEqual(payload, {"error": "INVALID_CHALLENGE"})

    def test_handshake_rejects_unknown_client_identifier(self):
        status, payload = self.request(
            "GET", "/v1/handshake", token=self.token,
            extra_headers={"X-ORION-Client": "unknown-client"},
        )
        self.assertEqual(status, 400)
        self.assertEqual(payload, {"error": "UNSUPPORTED_CLIENT"})

    def test_resources_endpoint_returns_coarse_execution_profile(self):
        status, payload = self.request("GET", "/v1/resources", token=self.token)
        self.assertEqual(status, 200)
        self.assertIn(payload["resources"]["execution_profile"],
                      {"minimal", "constrained", "balanced", "high_capacity", "unknown"})
        self.assertEqual(payload["resources"]["sampling"], "read_only_host_probe")

    def test_capability_manifest_includes_protocol_and_profile(self):
        status, payload = self.request("GET", "/v1/capabilities", token=self.token)
        self.assertEqual(status, 200)
        self.assertEqual(payload["protocol"], "orion.server.v1")
        self.assertIn(payload["execution_profile"],
                      {"minimal", "constrained", "balanced", "high_capacity", "unknown"})
        ids = {item["id"] for item in payload["capabilities"]}
        self.assertIn("calculator.simple", ids)
        self.assertIn("web_research", ids)

    def test_task_uses_core_and_deterministic_calculator(self):
        status, payload = self.request("POST", "/v1/tasks", {"input": "2+2"}, self.token)
        self.assertEqual(status, 200)
        self.assertEqual(payload["result"]["result"], "4")

    def test_task_accepts_separate_bounded_context(self):
        status, payload = self.request(
            "POST", "/v1/tasks",
            body={"input": "2+2", "context": {"memories": [{"title": "x", "content": "y"}]}},
            token=self.token,
        )
        self.assertEqual(status, 200)
        self.assertEqual(payload["result"]["result"], "4")

    def test_task_rejects_non_object_context(self):
        status, payload = self.request(
            "POST", "/v1/tasks", body={"input": "2+2", "context": []}, token=self.token
        )
        self.assertEqual(status, 400)
        self.assertEqual(payload, {"error": "INVALID_CONTEXT"})

    def test_rejects_extra_request_fields(self):
        status, _ = self.request("POST", "/v1/tasks", {"input": "2+2", "shell": "whoami"}, self.token)
        self.assertEqual(status, 400)


    def test_authenticated_document_parse_endpoint_routes_through_core(self):
        body = {
            "file_name": "notes.txt",
            "mime_type": "text/plain",
            "data_base64": base64.b64encode("Bonjour ORION".encode("utf-8")).decode("ascii"),
        }
        status, payload = self.request("POST", "/v1/documents/parse", body, self.token)
        self.assertEqual(status, 200)
        self.assertEqual(payload["capability"], "documents.parse")
        self.assertEqual(payload["result"]["text"], "Bonjour ORION")
        self.assertFalse(payload["result"]["persisted"])

    def test_document_parse_requires_authentication(self):
        body = {"file_name": "notes.txt", "data_base64": base64.b64encode(b"hello").decode("ascii")}
        status, payload = self.request("POST", "/v1/documents/parse", body)
        self.assertEqual(status, 401)
        self.assertEqual(payload, {"error": "UNAUTHORIZED"})

    def test_document_parse_rejects_invalid_base64_and_extra_fields(self):
        invalid = {"file_name": "notes.txt", "data_base64": "%%%"}
        status, payload = self.request("POST", "/v1/documents/parse", invalid, self.token)
        self.assertEqual(status, 400)
        self.assertEqual(payload, {"error": "INVALID_REQUEST"})
        extra = {"file_name": "notes.txt", "data_base64": base64.b64encode(b"x").decode("ascii"), "path": "/etc/passwd"}
        status, payload = self.request("POST", "/v1/documents/parse", extra, self.token)
        self.assertEqual(status, 400)
        self.assertEqual(payload, {"error": "INVALID_REQUEST"})

    def test_document_parse_rejects_oversized_body(self):
        headers = (
            b"POST /v1/documents/parse HTTP/1.1\r\nHost: 127.0.0.1\r\n"
            + f"Authorization: Bearer {self.token}\r\n".encode()
            + f"Content-Length: {MAX_DOCUMENT_BODY + 1}\r\n".encode()
            + b"Content-Type: application/json\r\nConnection: close\r\n\r\n"
        )
        status, payload, _ = self.raw_request(headers + b"x")
        self.assertEqual(status, 413)
        self.assertEqual(payload, {"error": "REQUEST_TOO_LARGE"})


    def test_expect_continue_is_rejected_before_request_body_upload(self):
        raw = (
            b"POST /v1/documents/parse HTTP/1.1\r\n"
            b"Host: 127.0.0.1\r\n"
            b"Expect: 100-continue\r\n"
            b"Content-Length: 1000\r\n"
            b"Content-Type: application/json\r\n"
            b"Connection: close\r\n\r\n"
        )
        status, _, _ = self.raw_request(raw)
        self.assertEqual(status, 417)

    def test_unsupported_methods_return_json_405_and_allow_header(self):
        for method in ("PUT", "PATCH", "DELETE", "OPTIONS"):
            status, payload = self.request(method, "/v1/status", token=self.token)
            self.assertEqual(status, 405)
            self.assertEqual(payload, {"error": "METHOD_NOT_ALLOWED"})
        raw = (
            b"PUT /v1/status HTTP/1.1\r\nHost: 127.0.0.1\r\n"
            b"Connection: close\r\n\r\n"
        )
        status, _, headers = self.raw_request(raw)
        self.assertEqual(status, 405)
        self.assertEqual(headers.get("allow"), "GET, POST")

    def test_internal_errors_do_not_leak_exception_type(self):
        original = self.core.execute

        def fail(_):
            raise RuntimeError("private internal detail")

        self.core.execute = fail
        try:
            status, payload = self.request("POST", "/v1/tasks", {"input": "test"}, self.token)
        finally:
            self.core.execute = original
        self.assertEqual(status, 500)
        self.assertEqual(payload, {"error": "INTERNAL_ERROR"})

    def test_missing_content_length_returns_411(self):
        status, payload, _ = self.raw_request(self._raw_post())
        self.assertEqual(status, 411)
        self.assertEqual(payload, {"error": "CONTENT_LENGTH_REQUIRED"})

    def test_duplicate_content_length_is_rejected(self):
        body = b'{"input":"2+2"}'
        headers = (
            f"Content-Length: {len(body)}\r\nContent-Length: {len(body)}\r\n".encode()
        )
        status, payload, _ = self.raw_request(self._raw_post(headers, body))
        self.assertEqual(status, 400)
        self.assertEqual(payload, {"error": "INVALID_CONTENT_LENGTH"})

    def test_transfer_encoding_is_rejected(self):
        headers = b"Transfer-Encoding: chunked\r\nContent-Length: 1\r\n"
        status, payload, _ = self.raw_request(self._raw_post(headers, b"0"))
        self.assertEqual(status, 400)
        self.assertEqual(payload, {"error": "INVALID_TRANSFER_ENCODING"})

    def test_oversized_request_is_rejected_before_read(self):
        headers = f"Content-Length: {MAX_BODY + 1}\r\n".encode()
        status, payload, _ = self.raw_request(self._raw_post(headers, b"x"))
        self.assertEqual(status, 413)
        self.assertEqual(payload, {"error": "REQUEST_TOO_LARGE"})


if __name__ == "__main__":
    unittest.main()
