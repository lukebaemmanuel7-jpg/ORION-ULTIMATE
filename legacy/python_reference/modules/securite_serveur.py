"""Contrôles de sécurité réseau pour le serveur local ORION.

Ce module réduit la surface d'attaque ; il ne remplace ni l'isolation Android,
ni les mises à jour, ni un audit de sécurité indépendant.
"""
from __future__ import annotations

from collections import defaultdict, deque
from threading import Lock
from time import monotonic
from urllib.parse import urlsplit, unquote

PUBLIC_FILES = {
    "index.html", "app.js", "styles.css", "manifest.webmanifest", "sw.js",
}


def host_is_loopback(host_header: str, port: int) -> bool:
    """N'accepte que localhost/127.0.0.1 sur le port ORION attendu."""
    if not host_header or len(host_header) > 255 or any(c in host_header for c in "\\/@?#"):
        return False
    try:
        parsed = urlsplit("//" + host_header)
        hostname = (parsed.hostname or "").lower().rstrip(".")
        actual_port = parsed.port
    except ValueError:
        return False
    return hostname in {"127.0.0.1", "localhost"} and actual_port == port


def origin_is_same_local(origin: str | None, port: int) -> bool:
    """Valide strictement l'origine navigateur si elle est fournie."""
    if origin is None:
        return True  # clients locaux non-navigateurs ; Host reste contrôlé
    if len(origin) > 512:
        return False
    try:
        parsed = urlsplit(origin)
        return (
            parsed.scheme == "http"
            and parsed.hostname in {"127.0.0.1", "localhost"}
            and parsed.port == port
            and not parsed.username and not parsed.password
            and parsed.path in {"", "/"}
            and not parsed.query and not parsed.fragment
        )
    except ValueError:
        return False


def public_filename(request_path: str) -> str | None:
    """Résout uniquement les cinq ressources statiques publiques autorisées."""
    try:
        path = unquote(urlsplit(request_path).path, errors="strict")
    except (UnicodeError, ValueError):
        return None
    if path in {"", "/"}:
        return "index.html"
    if not path.startswith("/") or path.count("/") != 1 or ".." in path or "\\" in path:
        return None
    name = path[1:]
    return name if name in PUBLIC_FILES else None


class RateLimiter:
    """Limiteur simple en mémoire, adapté au serveur mono-appareil local."""
    def __init__(self, limit: int = 60, window_seconds: int = 60):
        self.limit = limit
        self.window = window_seconds
        self.events = defaultdict(deque)
        self.lock = Lock()

    def allow(self, key: str) -> bool:
        now = monotonic()
        with self.lock:
            queue = self.events[key]
            while queue and now - queue[0] > self.window:
                queue.popleft()
            if len(queue) >= self.limit:
                return False
            queue.append(now)
            return True
