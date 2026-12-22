#!/usr/bin/env python3
"""ORION-ULTIMATE — Passerelle locale Termux / Termux:Widget (stdlib Python 3).

Respecte strictement l'architecture canonique :
- ORION est l'identité unique.
- CORE (Web/Termux) reste la seule autorité centrale.
- Qwen (llama-server local optionnel) est uniquement un moteur linguistique.
- Exécution séquentielle stricte : un seul verrou d'inférence lourde actif à la fois.

Sécurité :
- Écoute strictement sur loopback (127.0.0.1 / ::1) par défaut.
- Authentification Bearer à temps constant (hmac.compare_digest) sur les endpoints API.
- Zéro CORS wildcard (*) : seuls les origines loopback explicitement autorisées passent.
- Confinement des fichiers statiques via os.path.realpath() contre toute traversée de chemin.
- Aucune journalisation de jeton d'appairage.
"""

from __future__ import annotations

import argparse
import base64
import binascii
import glob
import hmac
import http.server
import ipaddress
import json
import mimetypes
import os
import re
import shutil
import subprocess
import tempfile
import signal
import sys
import threading
import urllib.error
import urllib.request
from typing import Any, Dict, Optional, Tuple
from urllib.parse import unquote, urlparse

MAX_BODY_BYTES = 262_144  # 256 Kio max pour les requêtes de chat
MAX_LLM_RESPONSE_BYTES = 1_048_576  # 1 Mio max depuis llama-server
DEFAULT_HOST = "127.0.0.1"
DEFAULT_PORT = 8080
DEFAULT_LLM_HOST = "127.0.0.1"
DEFAULT_LLM_PORT = 8081
CORE_AUTHORITY = "ORION-CORE"
TOKEN_RE = re.compile(r"^[A-Za-z0-9_-]{43}$")


def is_loopback_host(host: str) -> bool:
    normalized = host.strip().lower().strip("[]")
    if normalized == "localhost":
        return True
    try:
        return ipaddress.ip_address(normalized).is_loopback
    except ValueError:
        return False


def is_loopback_url(raw_url: str) -> bool:
    try:
        parsed = urlparse(raw_url.strip())
    except ValueError:
        return False
    if parsed.scheme not in ("http", "https"):
        return False
    if not parsed.hostname:
        return False
    return is_loopback_host(parsed.hostname)


ALLOWED_ROLES = {"system", "user", "assistant"}
MAX_MESSAGES_COUNT = 64
MAX_OUTPUT_TOKENS = 2048


def sanitize_chat_payload(payload: Any) -> Tuple[Optional[Dict[str, Any]], Optional[str]]:
    if not isinstance(payload, dict):
        return None, "Le corps JSON doit être un objet."
    raw_messages = payload.get("messages")
    if not isinstance(raw_messages, list) or len(raw_messages) == 0:
        return None, "Champ 'messages' (liste non vide) requis."
    if len(raw_messages) > MAX_MESSAGES_COUNT:
        return None, f"Trop de messages (max {MAX_MESSAGES_COUNT})."

    sanitized_messages: list[Dict[str, str]] = []
    for idx, msg in enumerate(raw_messages):
        if not isinstance(msg, dict):
            return None, "Chaque message doit être un objet."
        role = msg.get("role")
        content = msg.get("content")
        if not isinstance(role, str) or role not in ALLOWED_ROLES:
            return None, "Rôle de message invalide."
        if role == "system" and idx != 0:
            return None, "Le rôle 'system' n'est autorisé qu'en première position."
        if not isinstance(content, str):
            return None, "Le contenu de chaque message doit être une chaîne."
        sanitized_messages.append({"role": role, "content": content})

    raw_model = payload.get("model", "qwen-local")
    model = raw_model.strip()[:128] if isinstance(raw_model, str) and raw_model.strip() else "qwen-local"

    raw_max_tokens = payload.get("max_tokens", 1024)
    if isinstance(raw_max_tokens, bool) or not isinstance(raw_max_tokens, (int, float)):
        max_tokens = 1024
    else:
        max_tokens = max(1, min(MAX_OUTPUT_TOKENS, int(raw_max_tokens)))

    return {
        "model": model,
        "messages": sanitized_messages,
        "max_tokens": max_tokens,
    }, None


def read_memory_mb() -> Dict[str, Optional[int]]:
    total_mb: Optional[int] = None
    available_mb: Optional[int] = None
    meminfo = "/proc/meminfo"
    if os.path.isfile(meminfo):
        try:
            free_kb = 0
            cached_kb = 0
            with open(meminfo, "r", encoding="utf-8", errors="ignore") as fh:
                for line in fh:
                    if line.startswith("MemTotal:"):
                        total_mb = int(line.split()[1]) // 1024
                    elif line.startswith("MemAvailable:"):
                        available_mb = int(line.split()[1]) // 1024
                    elif line.startswith("MemFree:"):
                        free_kb = int(line.split()[1])
                    elif line.startswith("Cached:"):
                        cached_kb = int(line.split()[1])
            if available_mb is None and (free_kb or cached_kb):
                available_mb = (free_kb + cached_kb) // 1024
        except (OSError, ValueError, IndexError):
            pass
    return {"totalMb": total_mb, "availableMb": available_mb}


def read_disk_mb(path: str) -> Dict[str, Optional[int]]:
    target = path if os.path.isdir(path) else os.path.expanduser("~")
    try:
        usage = shutil.disk_usage(target)
        return {
            "totalMb": usage.total // (1024 * 1024),
            "freeMb": usage.free // (1024 * 1024),
        }
    except OSError:
        return {"totalMb": None, "freeMb": None}


def read_termux_battery() -> Dict[str, Any]:
    executable = shutil.which("termux-battery-status")
    if not executable:
        return {"available": False, "reason": "termux-api-absent"}
    try:
        result = subprocess.run([executable], capture_output=True, text=True, timeout=2, check=False)
        if result.returncode != 0:
            return {"available": False, "reason": "termux-api-error"}
        payload = json.loads(result.stdout)
        if not isinstance(payload, dict):
            return {"available": False, "reason": "invalid-response"}
        try:
            temperature = float(payload.get("temperature")) if payload.get("temperature") is not None else None
        except (TypeError, ValueError):
            temperature = None
        try:
            percentage = int(payload.get("percentage")) if payload.get("percentage") is not None else None
        except (TypeError, ValueError):
            percentage = None
        return {
            "available": True,
            "percentage": percentage if percentage is None or 0 <= percentage <= 100 else None,
            "status": str(payload.get("status", ""))[:40] or None,
            "health": str(payload.get("health", ""))[:40] or None,
            "plugged": str(payload.get("plugged", ""))[:40] or None,
            "temperatureCelsius": temperature if temperature is None or -40 <= temperature <= 120 else None,
        }
    except (OSError, subprocess.TimeoutExpired, ValueError, json.JSONDecodeError):
        return {"available": False, "reason": "read-failed"}


def read_thermal_zones() -> Dict[str, Any]:
    zones = []
    for temperature_path in sorted(glob.glob("/sys/class/thermal/thermal_zone*/temp"))[:16]:
        zone_dir = os.path.dirname(temperature_path)
        try:
            with open(temperature_path, "r", encoding="ascii") as stream:
                raw = int(stream.read().strip())
            celsius = raw / 1000.0 if abs(raw) >= 1000 else float(raw)
            if not -40 <= celsius <= 150:
                continue
            try:
                with open(os.path.join(zone_dir, "type"), "r", encoding="utf-8") as stream:
                    name = stream.read().strip()[:80]
            except OSError:
                name = os.path.basename(zone_dir)
            zones.append({"zone": name, "temperatureCelsius": round(celsius, 1)})
        except (OSError, ValueError):
            continue
    return {"available": bool(zones), "zones": zones, "source": "sysfs-read-only"}


def read_android_properties() -> Dict[str, Any]:
    result: Dict[str, Any] = {"model": None, "androidVersion": None, "abi": None}
    executable = shutil.which("getprop")
    if not executable:
        return result
    for key, prop in (
        ("model", "ro.product.model"),
        ("androidVersion", "ro.build.version.release"),
        ("abi", "ro.product.cpu.abi"),
    ):
        try:
            value = subprocess.run(
                [executable, prop], capture_output=True, text=True, timeout=1, check=False
            ).stdout.strip()
            result[key] = value[:100] or None
        except (OSError, subprocess.TimeoutExpired):
            continue
    return result


def check_llm_reachable(llm_url: str, timeout: float = 0.8, token_file: Optional[str] = None) -> bool:
    headers = {}
    if token_file:
        path = os.path.expanduser(token_file)
        try:
            if os.path.islink(path) or not os.path.isfile(path):
                return False
            info = os.stat(path)
            if info.st_mode & 0o077:
                return False
            with open(path, "r", encoding="ascii") as handle:
                token = handle.read().strip()
            if not TOKEN_RE.fullmatch(token):
                return False
            headers["Authorization"] = "Bearer " + token
        except (OSError, UnicodeError):
            return False
    opener = urllib.request.build_opener(_NoRedirect())
    for probe_path in ("/v1/models",):
        req = urllib.request.Request(f"{llm_url.rstrip('/')}{probe_path}", headers=headers, method="GET")
        try:
            with opener.open(req, timeout=timeout) as resp:
                if 200 <= resp.status < 300:
                    return True
        except Exception:
            continue
    return False


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class BridgeConfig:
    def __init__(
        self,
        *,
        host: str,
        port: int,
        token: str,
        runtime_id: str,
        web_dir: Optional[str],
        llm_base_url: str,
        orion_home: str,
        embeddings_base_url: str = "http://127.0.0.1:8083",
        llm_timeout_s: float = 60.0,
        llm_token_file: Optional[str] = None,
    ) -> None:
        self.host = host
        self.port = port
        self.token = token.strip()
        self.runtime_id = runtime_id.strip() or "termux-local"
        self.web_dir = os.path.realpath(web_dir) if web_dir else None
        self.llm_base_url = llm_base_url.rstrip("/")
        self.embeddings_base_url = embeddings_base_url.rstrip("/")
        self.orion_home = orion_home
        self.llm_timeout_s = llm_timeout_s
        self.llm_token_file = llm_token_file
        self.inference_lock = threading.Lock()
        self.allowed_origins = {
            f"http://127.0.0.1:{port}",
            f"http://localhost:{port}",
            f"http://[::1]:{port}",
        }

    def is_origin_allowed(self, origin: Optional[str]) -> bool:
        if not origin:
            return True
        return origin.rstrip("/") in self.allowed_origins

    def is_authorized(self, auth_header: Optional[str]) -> bool:
        if not self.token:
            return False
        if not auth_header:
            return False
        parts = auth_header.split(" ", 1)
        if len(parts) != 2 or parts[0].lower() != "bearer":
            return False
        provided = parts[1].strip()
        if not provided:
            return False
        return hmac.compare_digest(provided.encode("utf-8"), self.token.encode("utf-8"))


def create_handler(config: BridgeConfig) -> type[http.server.BaseHTTPRequestHandler]:
    extensions_instance = None
    extensions_error = None
    extensions_lock = threading.Lock()

    def get_extensions():
        nonlocal extensions_instance, extensions_error
        with extensions_lock:
            if extensions_instance is not None:
                return extensions_instance
            if extensions_error is not None:
                raise RuntimeError("Extensions Kiwix/recherche indisponibles.") from extensions_error
            try:
                from orion_termux_extensions import OrionTermuxExtensions
                extensions_instance = OrionTermuxExtensions(config.orion_home)
                return extensions_instance
            except Exception as exc:
                extensions_error = exc
                raise RuntimeError("Extensions Kiwix/recherche indisponibles.") from exc

    class OrionBridgeHandler(http.server.BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"
        server_version = "ORION-TermuxBridge/0.4"

        def log_message(self, fmt: str, *args: Any) -> None:
            # Ne jamais journaliser les en-têtes Authorization ou les corps de requêtes.
            sys.stderr.write(f"[ORION-BRIDGE] {self.address_string()} - {fmt % args}\n")

        def _apply_common_headers(self, origin: Optional[str] = None) -> None:
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Referrer-Policy", "no-referrer")
            self.send_header("X-Frame-Options", "DENY")
            self.send_header("Cache-Control", "no-store")
            if origin and config.is_origin_allowed(origin):
                self.send_header("Access-Control-Allow-Origin", origin.rstrip("/"))
                self.send_header("Vary", "Origin")
                self.send_header("Access-Control-Allow-Headers", "Authorization, Content-Type")
                self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")

        def _send_json(self, status: int, payload: Dict[str, Any], origin: Optional[str] = None) -> None:
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self._apply_common_headers(origin)
            self.end_headers()
            self.wfile.write(body)

        def _send_bytes(
            self,
            status: int,
            data: bytes,
            content_type: str,
            *,
            cache_control: str = "no-cache",
        ) -> None:
            self.send_response(status)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(data)))
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Referrer-Policy", "no-referrer")
            self.send_header("X-Frame-Options", "DENY")
            self.send_header("Cache-Control", cache_control)
            self.end_headers()
            self.wfile.write(data)

        def _check_origin_or_reject(self, origin: Optional[str]) -> bool:
            if origin and not config.is_origin_allowed(origin):
                self._send_json(
                    403,
                    {"error": "FORBIDDEN_ORIGIN", "message": "Origine HTTP non autorisée."},
                )
                return False
            return True

        def _require_auth(self, origin: Optional[str]) -> bool:
            if not config.is_authorized(self.headers.get("Authorization")):
                self._send_json(
                    401,
                    {
                        "error": "UNAUTHORIZED",
                        "message": "Jeton d'appairage Bearer manquant ou invalide.",
                    },
                    origin,
                )
                return False
            return True

        def _parse_path(self) -> str:
            return urlparse(self.path).path

        def do_OPTIONS(self) -> None:
            origin = self.headers.get("Origin")
            if not self._check_origin_or_reject(origin):
                return
            self.send_response(204)
            self._apply_common_headers(origin)
            self.send_header("Content-Length", "0")
            self.end_headers()

        def do_GET(self) -> None:
            path = self._parse_path()
            origin = self.headers.get("Origin")

            if path == "/v1/device":
                if not self._check_origin_or_reject(origin):
                    return
                if not self._require_auth(origin):
                    return
                self._send_json(200, {
                    "android": read_android_properties(),
                    "battery": read_termux_battery(),
                    "thermal": read_thermal_zones(),
                    "memory": read_memory_mb(),
                    "storage": read_disk_mb(config.orion_home),
                    "cpuCores": os.cpu_count() or 1,
                }, origin)
                return

            if path == "/v1/kiwix/status":
                if not self._check_origin_or_reject(origin):
                    return
                if not self._require_auth(origin):
                    return
                try:
                    self._send_json(200, get_extensions().kiwix_status(), origin)
                except Exception:
                    self._send_json(503, {"error": "KIWIX_UNAVAILABLE", "message": "Bibliothèque Kiwix indisponible."}, origin)
                return

            if path in ("/health", "/v1/status"):
                if not self._check_origin_or_reject(origin):
                    return
                if not self._require_auth(origin):
                    return
                model_ready = check_llm_reachable(config.llm_base_url, token_file=config.llm_token_file)
                if path == "/health":
                    self._send_json(
                        200,
                        {
                            "status": "ok",
                            "modelReady": model_ready,
                            "runtimeId": config.runtime_id,
                            "coreAuthority": CORE_AUTHORITY,
                            "sequentialLock": True,
                            "mode": "qwen-local" if model_ready else "core-autonomous",
                        },
                        origin,
                    )
                    return

                self._send_json(
                    200,
                    {
                        "status": "ok",
                        "runtimeId": config.runtime_id,
                        "coreAuthority": CORE_AUTHORITY,
                        "modelReady": model_ready,
                        "sequentialLock": True,
                        "sequentialBusy": config.inference_lock.locked(),
                        "memory": read_memory_mb(),
                        "storage": read_disk_mb(config.orion_home),
                        "cpuCores": os.cpu_count() or 1,
                    },
                    origin,
                )
                return

            if path.startswith("/v1/"):
                self._send_json(404, {"error": "NOT_FOUND", "message": "Endpoint API inconnu."}, origin)
                return

            self._serve_static(path)

        def do_POST(self) -> None:
            path = self._parse_path()
            origin = self.headers.get("Origin")

            if path == "/v1/ocr":
                self._handle_ocr(origin)
                return

            extension_paths = {
                "/v1/kiwix/catalogue", "/v1/kiwix/download",
                "/v1/kiwix/search", "/v1/kiwix/article", "/v1/research",
            }
            if path in extension_paths:
                if not self._check_origin_or_reject(origin):
                    return
                if not self._require_auth(origin):
                    return
                try:
                    content_length = int(self.headers.get("Content-Length", "0"))
                except ValueError:
                    self._send_json(400, {"error": "BAD_LENGTH"}, origin)
                    return
                if content_length < 1 or content_length > 65536:
                    self._send_json(413, {"error": "PAYLOAD_TOO_LARGE"}, origin)
                    return
                try:
                    payload = json.loads(self.rfile.read(content_length).decode("utf-8"))
                except (UnicodeDecodeError, json.JSONDecodeError):
                    self._send_json(400, {"error": "INVALID_JSON"}, origin)
                    return
                if not isinstance(payload, dict):
                    self._send_json(400, {"error": "INVALID_CONTRACT"}, origin)
                    return
                try:
                    service = get_extensions()
                    if path == "/v1/kiwix/catalogue":
                        query = payload.get("query", "")
                        limit = payload.get("limit", 30)
                        if not isinstance(query, str) or len(query) > 160:
                            raise ValueError("Requête catalogue invalide.")
                        if isinstance(limit, bool) or not isinstance(limit, int) or not 1 <= limit <= 50:
                            raise ValueError("Limite catalogue invalide.")
                        data = service.search_catalogue(query, limit)
                        self._send_json(200, {"entries": data}, origin)
                    elif path == "/v1/kiwix/download":
                        entry = payload.get("entry")
                        confirmed = payload.get("confirmed_size_bytes")
                        if not isinstance(entry, dict):
                            raise ValueError("Entrée Kiwix invalide.")
                        if confirmed is not None and (
                            isinstance(confirmed, bool) or not isinstance(confirmed, int) or confirmed < 1
                        ):
                            raise ValueError("Confirmation de taille invalide.")
                        result = service.download(entry, confirmed)
                        self._send_json(200, result, origin)
                    elif path == "/v1/kiwix/search":
                        query = payload.get("query", "")
                        digest = payload.get("sha256")
                        limit = payload.get("limit", 20)
                        if not isinstance(query, str) or len(query) > 160:
                            raise ValueError("Recherche Kiwix invalide.")
                        if digest is not None and not isinstance(digest, str):
                            raise ValueError("Empreinte Kiwix invalide.")
                        if isinstance(limit, bool) or not isinstance(limit, int) or not 1 <= limit <= 30:
                            raise ValueError("Limite de recherche invalide.")
                        self._send_json(200, {"results": service.search_local(query, digest, limit)}, origin)
                    elif path == "/v1/kiwix/article":
                        digest, article_path = payload.get("sha256"), payload.get("path")
                        if not isinstance(digest, str) or not isinstance(article_path, str):
                            raise ValueError("Référence d'article invalide.")
                        self._send_json(200, service.read_article(digest, article_path), origin)
                    else:
                        query = payload.get("query", "")
                        if not isinstance(query, str) or len(query) > 240:
                            raise ValueError("Requête de recherche Web invalide.")
                        self._send_json(200, service.search_web(query), origin)
                except Exception as err:
                    if err.__class__.__name__ == "KiwixConfirmationRequired" and hasattr(err, "size_bytes"):
                        self._send_json(409, {"error": "CONFIRMATION_REQUIRED", "size_bytes": int(err.size_bytes)}, origin)
                    elif isinstance(err, PermissionError):
                        self._send_json(403, {"error": "POLICY_BLOCKED", "message": str(err)[:240]}, origin)
                    elif isinstance(err, ValueError):
                        self._send_json(400, {"error": "INVALID_REQUEST", "message": str(err)[:240]}, origin)
                    elif isinstance(err, FileNotFoundError):
                        self._send_json(503, {"error": "READER_UNAVAILABLE", "message": "Lecteur local Kiwix indisponible."}, origin)
                    else:
                        self._send_json(503, {"error": "EXTENSION_UNAVAILABLE", "message": "Service Kiwix/recherche indisponible."}, origin)
                return

            if path == "/v1/embeddings":
                if not self._check_origin_or_reject(origin):
                    return
                if not self._require_auth(origin):
                    return
                try:
                    content_length = int(self.headers.get("Content-Length", "0"))
                except ValueError:
                    self._send_json(400, {"error": "BAD_LENGTH", "message": "Content-Length invalide."}, origin)
                    return
                if content_length < 1 or content_length > 262144:
                    self._send_json(413, {"error": "PAYLOAD_TOO_LARGE", "message": "Requête embeddings trop volumineuse."}, origin)
                    return
                try:
                    payload = json.loads(self.rfile.read(content_length).decode("utf-8"))
                except (UnicodeDecodeError, json.JSONDecodeError):
                    self._send_json(400, {"error": "INVALID_JSON", "message": "Corps JSON invalide."}, origin)
                    return
                inputs = payload.get("input") if isinstance(payload, dict) else None
                if not isinstance(inputs, list) or not 1 <= len(inputs) <= 16 or any(
                    not isinstance(item, str) or not item.strip() or len(item) > 8192 for item in inputs
                ):
                    self._send_json(400, {"error": "INVALID_CONTRACT", "message": "Entrée embeddings invalide."}, origin)
                    return
                if not config.inference_lock.acquire(blocking=False):
                    self._send_json(429, {"error": "SEQUENTIAL_BUSY", "message": "Une inférence locale est déjà en cours."}, origin)
                    return
                try:
                    upstream = urllib.request.Request(
                        f"{config.embeddings_base_url}/v1/embeddings",
                        data=json.dumps({"model": "orion-embeddings", "input": inputs}).encode("utf-8"),
                        headers={"Content-Type": "application/json"},
                        method="POST",
                    )
                    opener = urllib.request.build_opener(_NoRedirect)
                    try:
                        with opener.open(upstream, timeout=config.llm_timeout_s) as resp:
                            data = resp.read(MAX_LLM_RESPONSE_BYTES + 1)
                            if len(data) > MAX_LLM_RESPONSE_BYTES:
                                self._send_json(502, {"error": "UPSTREAM_TOO_LARGE", "message": "Réponse embeddings trop grande."}, origin)
                                return
                            parsed = json.loads(data.decode("utf-8"))
                            vectors = parsed.get("data") if isinstance(parsed, dict) else None
                            if not isinstance(vectors, list) or len(vectors) != len(inputs):
                                self._send_json(502, {"error": "UPSTREAM_INVALID", "message": "Réponse embeddings invalide."}, origin)
                                return
                            self._send_json(200, parsed, origin)
                    except urllib.error.HTTPError as err:
                        self._send_json(503, {"error": "EMBEDDINGS_UNAVAILABLE", "message": f"Moteur embeddings indisponible (HTTP {err.code})."}, origin)
                    except Exception:
                        self._send_json(503, {"error": "EMBEDDINGS_UNAVAILABLE", "message": "Moteur embeddings absent ou inaccessible."}, origin)
                finally:
                    config.inference_lock.release()
                return

            if path != "/v1/chat/completions":
                self._send_json(404, {"error": "NOT_FOUND", "message": "Endpoint API inconnu."}, origin)
                return

            if not self._check_origin_or_reject(origin):
                return
            if not self._require_auth(origin):
                return

            raw_length = self.headers.get("Content-Length", "0")
            try:
                content_length = int(raw_length)
            except ValueError:
                self._send_json(400, {"error": "BAD_LENGTH", "message": "Content-Length invalide."}, origin)
                return
            if content_length < 0 or content_length > MAX_BODY_BYTES:
                self.close_connection = True
                # Drain a small bounded amount if feasible to prevent Linux TCP RST on close
                if 0 < content_length <= MAX_BODY_BYTES * 2:
                    remaining = content_length
                    while remaining > 0:
                        chunk = self.rfile.read(min(65536, remaining))
                        if not chunk:
                            break
                        remaining -= len(chunk)
                body = json.dumps(
                    {"error": "PAYLOAD_TOO_LARGE", "message": "Requête trop volumineuse (max 256 Kio)."},
                    ensure_ascii=False,
                ).encode("utf-8")
                self.send_response(413)
                self.send_header("Content-Type", "application/json; charset=utf-8")
                self.send_header("Content-Length", str(len(body)))
                self.send_header("Connection", "close")
                self._apply_common_headers(origin)
                self.end_headers()
                self.wfile.write(body)
                self.wfile.flush()
                return

            raw_body = self.rfile.read(content_length)
            try:
                payload = json.loads(raw_body.decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError):
                self._send_json(400, {"error": "INVALID_JSON", "message": "Corps JSON invalide."}, origin)
                return

            sanitized_payload, validation_error = sanitize_chat_payload(payload)
            if sanitized_payload is None:
                self._send_json(
                    400,
                    {"error": "INVALID_CONTRACT", "message": validation_error or "Contrat JSON invalide."},
                    origin,
                )
                return

            # Exécution séquentielle stricte : refuse une seconde inférence simultanée.
            acquired = config.inference_lock.acquire(blocking=False)
            if not acquired:
                self._send_json(
                    429,
                    {
                        "error": "SEQUENTIAL_BUSY",
                        "message": "Une inférence locale Qwen est déjà en cours. Réessayez après sa fin.",
                    },
                    origin,
                )
                return

            try:
                upstream_url = f"{config.llm_base_url}/v1/chat/completions"
                upstream_headers = {"Content-Type": "application/json"}
                if config.llm_token_file:
                    token_path = os.path.expanduser(config.llm_token_file)
                    if os.path.islink(token_path) or not os.path.isfile(token_path):
                        self._send_json(503, {"error": "LLM_AUTH_CONFIG_UNAVAILABLE"}, origin)
                        return
                    token_stat = os.stat(token_path)
                    if token_stat.st_mode & 0o077:
                        self._send_json(503, {"error": "LLM_AUTH_CONFIG_UNSAFE"}, origin)
                        return
                    with open(token_path, "r", encoding="ascii") as token_handle:
                        upstream_token = token_handle.read().strip()
                    if not TOKEN_RE.fullmatch(upstream_token):
                        self._send_json(503, {"error": "LLM_AUTH_TOKEN_INVALID"}, origin)
                        return
                    upstream_headers["Authorization"] = "Bearer " + upstream_token
                req = urllib.request.Request(
                    upstream_url,
                    data=json.dumps(sanitized_payload).encode("utf-8"),
                    headers=upstream_headers,
                    method="POST",
                )
                try:
                    # Refuse redirects so the private Qwen gateway token is never
                    # relayed to a redirected endpoint, even on the local network.
                    llm_opener = urllib.request.build_opener(_NoRedirect())
                    with llm_opener.open(req, timeout=config.llm_timeout_s) as resp:
                        upstream_data = resp.read(MAX_LLM_RESPONSE_BYTES + 1)
                        if len(upstream_data) > MAX_LLM_RESPONSE_BYTES:
                            self._send_json(
                                502,
                                {"error": "UPSTREAM_TOO_LARGE", "message": "Réponse du moteur local trop grande."},
                                origin,
                            )
                            return
                        parsed = json.loads(upstream_data.decode("utf-8"))
                        if not isinstance(parsed, dict):
                            self._send_json(
                                502,
                                {"error": "UPSTREAM_INVALID", "message": "Réponse du moteur local invalide."},
                                origin,
                            )
                            return
                        self._send_json(200, parsed, origin)
                except urllib.error.HTTPError as err:
                    self._send_json(
                        502 if err.code >= 500 else err.code,
                        {
                            "error": "LLM_UPSTREAM_ERROR",
                            "message": f"Moteur local Qwen en erreur (HTTP {err.code}).",
                        },
                        origin,
                    )
                except Exception:
                    self._send_json(
                        503,
                        {
                            "error": "LLM_UNAVAILABLE",
                            "message": "Moteur local Qwen indisponible. CORE ORION autonome actif.",
                        },
                        origin,
                    )
            finally:
                config.inference_lock.release()

        def _handle_ocr(self, origin: Optional[str]) -> None:
            if not self._check_origin_or_reject(origin):
                return
            if not self._require_auth(origin):
                return
            try:
                content_length = int(self.headers.get("Content-Length", "0"))
            except ValueError:
                self._send_json(400, {"error": "BAD_LENGTH"}, origin)
                return
            if content_length < 1 or content_length > 7 * 1024 * 1024:
                self._send_json(413, {"error": "PAYLOAD_TOO_LARGE"}, origin)
                return
            try:
                payload = json.loads(self.rfile.read(content_length).decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError):
                self._send_json(400, {"error": "INVALID_JSON"}, origin)
                return
            if not isinstance(payload, dict) or payload.get("user_approved") is not True:
                self._send_json(403, {"error": "USER_APPROVAL_REQUIRED"}, origin)
                return
            mime = payload.get("mime_type")
            encoded = payload.get("data")
            if mime not in {"image/png", "image/jpeg"} or not isinstance(encoded, str):
                self._send_json(415, {"error": "UNSUPPORTED_IMAGE"}, origin)
                return
            if len(encoded) > 7 * 1024 * 1024:
                self._send_json(413, {"error": "PAYLOAD_TOO_LARGE"}, origin)
                return
            try:
                image_bytes = base64.b64decode(encoded, validate=True)
            except (ValueError, binascii.Error):
                self._send_json(400, {"error": "INVALID_BASE64"}, origin)
                return
            if not image_bytes or len(image_bytes) > 5 * 1024 * 1024:
                self._send_json(413, {"error": "IMAGE_SIZE_OUT_OF_RANGE"}, origin)
                return
            if (mime == "image/png" and not image_bytes.startswith(b"\x89PNG\r\n\x1a\n")) or (
                mime == "image/jpeg" and not image_bytes.startswith(b"\xff\xd8\xff")
            ):
                self._send_json(415, {"error": "IMAGE_SIGNATURE_MISMATCH"}, origin)
                return
            tesseract = shutil.which("tesseract")
            if not tesseract:
                self._send_json(503, {"error": "OCR_ENGINE_ABSENT", "message": "Tesseract absent ; aucune image conservée."}, origin)
                return
            temp_path = None
            try:
                orion_home = os.path.expanduser(config.orion_home)
                if os.path.islink(orion_home) or not os.path.isdir(orion_home):
                    raise OSError("Racine ORION non sûre.")
                temp_root = os.path.join(orion_home, "tmp")
                if os.path.lexists(temp_root) and (os.path.islink(temp_root) or not os.path.isdir(temp_root)):
                    raise OSError("Répertoire temporaire OCR non sûr.")
                os.makedirs(temp_root, mode=0o700, exist_ok=True)
                os.chmod(temp_root, 0o700)
                fd, temp_path = tempfile.mkstemp(
                    prefix=".orion-ocr-",
                    suffix=".png" if mime == "image/png" else ".jpg",
                    dir=temp_root,
                )
                os.fchmod(fd, 0o600)
                with os.fdopen(fd, "wb") as stream:
                    stream.write(image_bytes)
                    stream.flush()
                    os.fsync(stream.fileno())
                languages_result = subprocess.run(
                    [tesseract, "--list-langs"], capture_output=True, text=True, timeout=5, check=False
                )
                languages = set((languages_result.stdout or "").splitlines()[1:])
                if "fra" in languages and "eng" in languages:
                    language = "fra+eng"
                elif "fra" in languages:
                    language = "fra"
                elif "eng" in languages:
                    language = "eng"
                else:
                    self._send_json(503, {"error": "OCR_LANGUAGE_ABSENT"}, origin)
                    return
                result = subprocess.run(
                    [tesseract, temp_path, "stdout", "-l", language, "--psm", "6"],
                    capture_output=True, text=True, timeout=45, check=False,
                )
                if result.returncode != 0:
                    self._send_json(503, {"error": "OCR_FAILED"}, origin)
                    return
                extracted = (result.stdout or "").strip()
                if not extracted:
                    self._send_json(422, {"error": "OCR_NO_TEXT"}, origin)
                    return
                # Delete the temporary source before reporting successful completion.
                os.unlink(temp_path)
                temp_path = None
                self._send_json(200, {
                    "text": extracted[:64000],
                    "characters": min(len(extracted), 64000),
                    "truncated": len(extracted) > 64000,
                    "engine": "tesseract-termux",
                    "language": language,
                    "temporary_image_deleted": True,
                }, origin)
            except subprocess.TimeoutExpired:
                self._send_json(504, {"error": "OCR_TIMEOUT"}, origin)
            except Exception:
                self._send_json(503, {"error": "OCR_UNAVAILABLE"}, origin)
            finally:
                if temp_path:
                    try:
                        os.unlink(temp_path)
                    except OSError:
                        pass

        def _serve_static(self, raw_path: str) -> None:
            if not config.web_dir or not os.path.isdir(config.web_dir):
                self._send_json(
                    404,
                    {
                        "error": "WEB_DIST_MISSING",
                        "message": "Interface Web (dist/) absente. Exécutez npm run build puis copiez dist/.",
                    },
                )
                return

            if "\x00" in raw_path or "\\" in raw_path:
                self._send_json(403, {"error": "FORBIDDEN_PATH", "message": "Chemin interdit."})
                return

            decoded = unquote(raw_path)
            if "\x00" in decoded or "\\" in decoded:
                self._send_json(403, {"error": "FORBIDDEN_PATH", "message": "Chemin interdit."})
                return

            rel = decoded.lstrip("/")
            if rel == "":
                rel = "index.html"

            root = config.web_dir
            candidate = os.path.realpath(os.path.join(root, rel))
            if candidate != root and not candidate.startswith(root + os.sep):
                self._send_json(403, {"error": "PATH_TRAVERSAL_BLOCKED", "message": "Accès hors répertoire interdit."})
                return

            if not os.path.isfile(candidate):
                # Repli SPA uniquement pour les routes sans extension explicite
                if "." not in os.path.basename(rel):
                    fallback = os.path.realpath(os.path.join(root, "index.html"))
                    if fallback.startswith(root + os.sep) and os.path.isfile(fallback):
                        candidate = fallback
                    else:
                        self._send_json(404, {"error": "NOT_FOUND", "message": "Ressource introuvable."})
                        return
                else:
                    self._send_json(404, {"error": "NOT_FOUND", "message": "Ressource introuvable."})
                    return

            try:
                with open(candidate, "rb") as fh:
                    content = fh.read()
            except OSError:
                self._send_json(500, {"error": "READ_ERROR", "message": "Impossible de lire la ressource."})
                return

            mime_type, _ = mimetypes.guess_type(candidate)
            if candidate.endswith(".webmanifest"):
                mime_type = "application/manifest+json"
            content_type = mime_type or "application/octet-stream"
            if content_type.startswith("text/") or content_type in ("application/javascript", "application/json"):
                content_type = f"{content_type}; charset=utf-8"

            cache = "public, max-age=3600" if "/assets/" in raw_path else "no-cache"
            self._send_bytes(200, content, content_type, cache_control=cache)

    return OrionBridgeHandler


def build_server(config: BridgeConfig, allow_non_loopback: bool = False) -> Tuple[http.server.ThreadingHTTPServer, str]:
    if not allow_non_loopback and not is_loopback_host(config.host):
        raise ValueError(
            f"Hôte non-loopback refusé par sécurité ({config.host}). Utilisez 127.0.0.1, localhost ou ::1."
        )
    if not allow_non_loopback and not is_loopback_url(config.llm_base_url):
        raise ValueError(
            f"URL moteur local non-loopback refusée par sécurité ({config.llm_base_url})."
        )
    if not allow_non_loopback and not is_loopback_url(config.embeddings_base_url):
        raise ValueError(
            f"URL embeddings non-loopback refusée par sécurité ({config.embeddings_base_url})."
        )
    handler_cls = create_handler(config)
    server = http.server.ThreadingHTTPServer((config.host, config.port), handler_cls)
    server.daemon_threads = True
    return server, f"http://{config.host}:{config.port}"


def _read_text_file(path: Optional[str]) -> str:
    if not path:
        return ""
    try:
        with open(path, "r", encoding="utf-8") as fh:
            return fh.read().strip()
    except OSError:
        return ""


def parse_args(argv: Optional[list[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Passerelle locale ORION-ULTIMATE pour Termux:Widget")
    parser.add_argument("--host", default=os.environ.get("ORION_HOST", DEFAULT_HOST))
    parser.add_argument("--port", type=int, default=int(os.environ.get("ORION_PORT", DEFAULT_PORT)))
    parser.add_argument("--token-file", default=os.environ.get("ORION_TOKEN_FILE"))
    parser.add_argument("--runtime-id-file", default=os.environ.get("ORION_RUNTIME_ID_FILE"))
    parser.add_argument("--web-dir", default=os.environ.get("ORION_WEB_DIR"))
    parser.add_argument("--llm-token-file", default=os.environ.get("ORION_LLM_TOKEN_FILE"))
    parser.add_argument(
        "--llm-url",
        default=os.environ.get(
            "ORION_LLM_URL",
            f"http://{os.environ.get('ORION_LLM_HOST', DEFAULT_LLM_HOST)}:{os.environ.get('ORION_LLM_PORT', DEFAULT_LLM_PORT)}",
        ),
    )
    parser.add_argument("--orion-home", default=os.environ.get("ORION_HOME", os.path.expanduser("~/.orion")))
    parser.add_argument("--embeddings-url", default=os.environ.get("ORION_EMBEDDINGS_URL", "http://127.0.0.1:8083"))
    parser.add_argument("--allow-non-loopback", action="store_true")
    return parser.parse_args(argv)


def main(argv: Optional[list[str]] = None) -> int:
    args = parse_args(argv)
    token = os.environ.get("ORION_BRIDGE_TOKEN", "").strip() or _read_text_file(args.token_file)
    if not TOKEN_RE.match(token):
        sys.stderr.write(
            "[ORION-BRIDGE] ERREUR : jeton d'appairage absent ou invalide (attendu : 43 caractères base64url).\n"
        )
        return 2

    runtime_id = _read_text_file(args.runtime_id_file) or os.environ.get("ORION_RUNTIME_ID", "termux-local")
    config = BridgeConfig(
        host=args.host,
        port=args.port,
        token=token,
        runtime_id=runtime_id,
        web_dir=args.web_dir,
        llm_base_url=args.llm_url,
        orion_home=args.orion_home,
        embeddings_base_url=args.embeddings_url,
        llm_token_file=args.llm_token_file,
    )

    try:
        server, bind_url = build_server(config, allow_non_loopback=args.allow_non_loopback)
    except ValueError as err:
        sys.stderr.write(f"[ORION-BRIDGE] ERREUR : {err}\n")
        return 2
    except OSError as err:
        sys.stderr.write(f"[ORION-BRIDGE] ERREUR de liaison réseau ({args.host}:{args.port}) : {err}\n")
        return 3

    stop_event = threading.Event()

    def _handle_signal(_signum: int, _frame: Any) -> None:
        if not stop_event.is_set():
            stop_event.set()
            threading.Thread(target=server.shutdown, daemon=True).start()

    signal.signal(signal.SIGTERM, _handle_signal)
    signal.signal(signal.SIGINT, _handle_signal)

    sys.stderr.write(f"[ORION-BRIDGE] Prêt sur {bind_url} (CORE={CORE_AUTHORITY}, verrou séquentiel actif).\n")
    try:
        server.serve_forever()
    finally:
        server.server_close()
        sys.stderr.write("[ORION-BRIDGE] Arrêt propre effectué.\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
