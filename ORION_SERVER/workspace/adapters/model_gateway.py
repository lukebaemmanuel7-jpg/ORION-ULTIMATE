"""Optional localhost-only OpenAI-compatible Qwen gateway."""
from __future__ import annotations
import json
import os
import re
import stat
from pathlib import Path
from urllib.parse import urlsplit
from urllib.request import Request, build_opener, HTTPRedirectHandler

class _NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

class ModelUnavailable(RuntimeError):
    pass

class LocalModelGateway:
    def __init__(self, base_url: str | None, timeout: float = 45.0,
                 api_key_file: Path | str | None = None):
        self.base_url = None
        self.timeout = timeout
        self.api_key_file = Path(api_key_file).expanduser() if api_key_file else None
        if not base_url:
            return
        try:
            parsed = urlsplit(base_url)
            port = parsed.port
        except ValueError:
            raise ValueError("ORION_MODEL_URL invalide.") from None
        if (parsed.scheme != "http" or parsed.hostname != "127.0.0.1"
            or parsed.username or parsed.password or parsed.query or parsed.fragment
            or parsed.path not in {"", "/"} or (port is not None and not 1 <= port <= 65535)):
            raise ValueError("Le moteur linguistique doit être hébergé sur localhost.")
        self.base_url = base_url.rstrip("/")
    def _auth_headers(self) -> dict[str, str]:
        if self.api_key_file is None:
            return {}
        path = self.api_key_file
        try:
            if path.is_symlink() or not path.is_file():
                raise ModelUnavailable("Fichier de clé Qwen absent ou non sûr.")
            metadata = path.stat()
            if not stat.S_ISREG(metadata.st_mode) or metadata.st_mode & 0o077:
                raise ModelUnavailable("Le fichier de clé Qwen doit être privé (0600).")
            if hasattr(os, "getuid") and metadata.st_uid != os.getuid():
                raise ModelUnavailable("Le fichier de clé Qwen appartient à un autre utilisateur.")
            key = path.read_text(encoding="ascii").strip()
        except ModelUnavailable:
            raise
        except Exception:
            raise ModelUnavailable("Impossible de lire le fichier de clé Qwen.") from None
        if not re.fullmatch(r"[A-Za-z0-9_-]{40,128}", key):
            raise ModelUnavailable("Clé API Qwen invalide.")
        return {"Authorization": "Bearer " + key}

    @property
    def available(self) -> bool:
        return self.base_url is not None
    def status(self) -> dict:
        if not self.available:
            return {"configured": False, "healthy": False, "status": "not_configured"}
        try:
            request = Request(
                self.base_url + "/health",
                headers={"Accept": "application/json", **self._auth_headers()},
                method="GET",
            )
            with build_opener(_NoRedirect()).open(request, timeout=min(self.timeout, 1.5)) as response:
                healthy = response.status == 200
            return {"configured": True, "healthy": healthy,
                    "status": "healthy" if healthy else "unavailable"}
        except Exception:
            return {"configured": True, "healthy": False, "status": "unavailable"}

    def generate(self, prompt: str) -> str:
        if not self.base_url:
            raise ModelUnavailable("Aucun moteur linguistique local n'est configuré.")
        body = json.dumps({
            "model": "local-model",
            "messages": [{"role": "system", "content": "Tu es le moteur linguistique subordonné d'ORION. CORE garde l'autorité. Réponds en français sauf demande contraire."},
                         {"role": "user", "content": prompt[:12000]}],
            "temperature": 0.2, "max_tokens": 1200, "stream": False,
        }).encode("utf-8")
        headers = {"Content-Type": "application/json", "Accept": "application/json"}
        headers.update(self._auth_headers())
        request = Request(self.base_url + "/v1/chat/completions", data=body,
                          headers=headers, method="POST")
        try:
            with build_opener(_NoRedirect()).open(request, timeout=self.timeout) as response:
                if response.status != 200:
                    raise ModelUnavailable("Le moteur local a retourné un statut inattendu.")
                raw = response.read(256 * 1024 + 1)
            if len(raw) > 256 * 1024:
                raise ModelUnavailable("Réponse du moteur local trop volumineuse.")
            payload = json.loads(raw.decode("utf-8"))
            text = payload["choices"][0]["message"]["content"]
            if not isinstance(text, str) or not text.strip() or len(text) > 24000:
                raise ModelUnavailable("Réponse du moteur local invalide.")
            return text.strip()
        except ModelUnavailable:
            raise
        except Exception as exc:
            raise ModelUnavailable(f"Moteur local indisponible ({type(exc).__name__}).") from None
