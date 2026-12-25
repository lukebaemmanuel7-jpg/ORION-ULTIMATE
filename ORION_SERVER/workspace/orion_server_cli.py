"""Small authenticated terminal client for ORION SERVER; no shell execution."""
from __future__ import annotations

import json
import os
from pathlib import Path
import re
import sys
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener


class _NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def normalize_base_url(value: str) -> str:
    try:
        parsed = urlsplit(value)
        port = parsed.port
    except ValueError:
        raise ValueError("ORION_SERVER_URL invalide.") from None
    if (parsed.scheme != "http" or parsed.hostname not in {"127.0.0.1", "localhost", "::1"}
        or parsed.username or parsed.password or parsed.query or parsed.fragment
        or parsed.path not in {"", "/"} or (port is not None and not 1 <= port <= 65535)):
        raise ValueError("Le client Termux reste limité à un serveur HTTP localhost.")
    return value.rstrip("/")


def load_api_token(home: Path) -> str:
    path = home / "secrets" / "api.token"
    if path.is_symlink() or not path.is_file():
        raise FileNotFoundError("Jeton API local absent; vérifiez ORION_HOME.")
    if os.name != "nt" and path.stat().st_mode & 0o077:
        raise PermissionError("Permissions du jeton API trop ouvertes.")
    token = path.read_text(encoding="ascii").strip()
    if not re.fullmatch(r"[A-Za-z0-9_-]{40,128}", token):
        raise ValueError("Jeton API local invalide.")
    return token


class OrionServerTerminalClient:
    def __init__(self, base_url: str, token: str, timeout: float = 30.0):
        self.base_url = normalize_base_url(base_url)
        self.token = token
        self.timeout = timeout
        self._opener = build_opener(_NoRedirect())

    def request(self, method: str, path: str, payload=None) -> dict:
        raw = None if payload is None else json.dumps(
            payload, ensure_ascii=False, separators=(",", ":")
        ).encode("utf-8")
        headers = {"Authorization": "Bearer " + self.token, "Accept": "application/json"}
        if raw is not None:
            headers["Content-Type"] = "application/json"
        request = Request(self.base_url + path, data=raw, headers=headers, method=method)
        try:
            with self._opener.open(request, timeout=self.timeout) as response:
                if response.status != 200:
                    raise RuntimeError("Statut HTTP inattendu.")
                body = response.read(16 * 1024 + 1)
            if len(body) > 16 * 1024:
                raise RuntimeError("Réponse serveur trop volumineuse.")
            result = json.loads(body.decode("utf-8"))
            if not isinstance(result, dict):
                raise RuntimeError("Réponse serveur invalide.")
            return result
        except Exception as exc:
            raise RuntimeError(f"ORION SERVER indisponible ({type(exc).__name__}).") from None

    def connect(self) -> dict:
        result = self.request("GET", "/v1/handshake")
        if result.get("protocol") != "orion.server.v1":
            raise RuntimeError("Contrat API ORION SERVER incompatible.")
        return result


def _render_task(result: dict) -> str:
    if result.get("status") == "COMPLETED":
        if isinstance(result.get("answer"), str):
            return result["answer"]
        value = result.get("result", result)
        return json.dumps(value, ensure_ascii=False, indent=2)
    return str(result.get("message") or result.get("error") or "Capacité indisponible.")


def main() -> int:
    home = Path(os.environ.get("ORION_HOME", str(Path.home() / ".orion-server"))).expanduser()
    base_url = os.environ.get("ORION_SERVER_URL", "http://127.0.0.1:8004")
    try:
        token = load_api_token(home)
        client = OrionServerTerminalClient(base_url, token)
        handshake = client.connect()
    except Exception as exc:
        print(str(exc), file=sys.stderr)
        return 78

    print(f"ORION SERVER connecté · API {handshake.get('version', '?')}")
    print("Commandes locales : /status · /resources · /capabilities · /quit")
    while True:
        try:
            line = input("Vous > ").strip()
        except (EOFError, KeyboardInterrupt):
            print()
            return 0
        if not line:
            continue
        if line in {"/quit", "/exit"}:
            return 0
        try:
            if line == "/status":
                result = client.request("GET", "/v1/status")
                output = json.dumps(result, ensure_ascii=False, indent=2)
            elif line == "/resources":
                result = client.request("GET", "/v1/resources")
                output = json.dumps(result, ensure_ascii=False, indent=2)
            elif line == "/capabilities":
                result = client.request("GET", "/v1/capabilities")
                output = json.dumps(result, ensure_ascii=False, indent=2)
            else:
                output = _render_task(client.request("POST", "/v1/tasks", {"input": line}))
            print("ORION > " + output)
        except Exception as exc:
            print("ORION > " + str(exc), file=sys.stderr)


if __name__ == "__main__":
    raise SystemExit(main())
