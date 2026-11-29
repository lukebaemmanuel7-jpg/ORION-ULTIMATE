"""Bounded, offline-first web research and knowledge acquisition primitives.

Provider results are untrusted. This module does not fetch arbitrary result URLs.
"""
from __future__ import annotations

import hashlib
import ipaddress
import re
import socket
import time
import unicodedata
from dataclasses import dataclass
from typing import Callable, Protocol
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit


@dataclass(frozen=True)
class SearchHit:
    url: str
    title: str
    snippet: str
    provider_id: str
    published_at: str | None = None


@dataclass(frozen=True)
class ResearchResult:
    canonical_url: str
    original_url: str
    title: str
    snippet: str
    provider_id: str
    relevance: float
    fingerprint: str
    collected_at: float
    published_at: str | None = None


@dataclass(frozen=True)
class ResearchResponse:
    query: str
    results: tuple[ResearchResult, ...]
    from_cache: bool = False
    warning: str | None = None


class SearchProvider(Protocol):
    provider_id: str

    def search(self, query: str, limit: int) -> list[SearchHit]: ...


_PREFIXES = (
    "cherche sur internet", "recherche sur internet", "cherche sur le web",
    "recherche sur le web", "search the web", "look up online", "find online",
)
_TRACKING = {"fbclid", "gclid", "mc_cid", "mc_eid", "ref", "source"}
_BLOCKED_HOSTS = {"localhost", "localhost.localdomain", "metadata.google.internal"}


def plan_query(raw: str) -> str | None:
    clean = re.sub(r"(?i)\bPrécision utilisateur\s*:\s*", " ", str(raw))
    clean = re.sub(r"\s+", " ", clean.strip())[:1000]
    lowered = clean.casefold()
    for prefix in _PREFIXES:
        if lowered.startswith(prefix):
            clean = clean[len(prefix):].lstrip(" :-")
            break
    if not 2 <= len(clean) <= 240 or any(ord(ch) < 32 for ch in clean):
        return None
    return clean


def canonicalize_url(raw: str, resolved_addresses: list[str] | None = None) -> str | None:
    try:
        parts = urlsplit(str(raw).strip())
        if parts.scheme.lower() != "https" or not parts.hostname:
            return None
        if parts.username is not None or parts.password is not None:
            return None
        if parts.port not in (None, 443):
            return None
        host = parts.hostname.encode("idna").decode("ascii").lower().rstrip(".")
        if not host or len(host) > 253 or host in _BLOCKED_HOSTS:
            return None
        if host.endswith((".localhost", ".local")):
            return None
        try:
            ipaddress.ip_address(host)
            return None
        except ValueError:
            pass
        if any(not label or len(label) > 63 or label.startswith("-") or label.endswith("-") for label in host.split(".")):
            return None
        if resolved_addresses is not None:
            if not resolved_addresses:
                return None
            for value in resolved_addresses:
                address = ipaddress.ip_address(value)
                if not address.is_global:
                    return None
        query = []
        for key, value in parse_qsl(parts.query, keep_blank_values=True):
            lowered = key.lower()
            if lowered.startswith("utm_") or lowered in _TRACKING:
                continue
            query.append((key, value))
        query.sort()
        path = parts.path or "/"
        return urlunsplit(("https", host, path, urlencode(query, doseq=True), ""))
    except (ValueError, UnicodeError):
        return None


def resolve_public_host(host: str, resolver: Callable = socket.getaddrinfo) -> bool:
    """Preflight helper for a future fetcher; it does not itself open a connection."""
    try:
        answers = resolver(host, 443, type=socket.SOCK_STREAM)
        addresses = {answer[4][0] for answer in answers}
        return bool(addresses) and all(ipaddress.ip_address(item).is_global for item in addresses)
    except (OSError, ValueError):
        return False


def _clean(value: str, limit: int) -> str:
    value = "".join(" " if unicodedata.category(ch) == "Cc" else ch for ch in str(value))
    return re.sub(r"\s+", " ", value).strip()[:limit]


def _tokens(value: str) -> set[str]:
    normalized = unicodedata.normalize("NFKC", value).casefold()
    return {token for token in re.findall(r"[^\W_]+", normalized, flags=re.UNICODE) if len(token) >= 3}


def _score(query: str, title: str, snippet: str) -> float:
    terms = _tokens(query)
    if not terms:
        return 0.0
    title_terms, body_terms = _tokens(title), _tokens(title + " " + snippet)
    return min(1.0, 0.7 * len(terms & body_terms) / len(terms) +
               0.3 * len(terms & title_terms) / len(terms))


class WebResearchService:
    def __init__(self, provider: SearchProvider, max_results: int = 8,
                 cache_ttl_seconds: int = 300, clock: Callable[[], float] = time.monotonic):
        if not 1 <= max_results <= 20 or not 10 <= cache_ttl_seconds <= 86400:
            raise ValueError("Invalid research service bounds.")
        self.provider = provider
        self.max_results = max_results
        self.cache_ttl_seconds = cache_ttl_seconds
        self.clock = clock
        self._cache: dict[str, tuple[float, ResearchResponse]] = {}

    def search(self, raw_query: str) -> ResearchResponse:
        query = plan_query(raw_query)
        if query is None:
            return ResearchResponse(str(raw_query)[:240], (), warning="Requête absente ou trop longue.")
        key, now = query.casefold(), self.clock()
        cached = self._cache.get(key)
        if cached and 0 <= now - cached[0] <= self.cache_ttl_seconds:
            response = cached[1]
            return ResearchResponse(response.query, response.results, True, response.warning)
        self._cache.pop(key, None)
        try:
            hits = self.provider.search(query, self.max_results)[:self.max_results * 3]
        except Exception:
            return ResearchResponse(query, (), warning="Le fournisseur de recherche est indisponible.")
        seen_urls: set[str] = set()
        seen_content: set[str] = set()
        results: list[ResearchResult] = []
        for hit in hits:
            canonical = canonicalize_url(hit.url)
            title, snippet = _clean(hit.title, 240), _clean(hit.snippet, 1200)
            if not canonical or not title or not snippet:
                continue
            fingerprint = hashlib.sha256((title.casefold() + "\n" + snippet.casefold()).encode("utf-8")).hexdigest()
            if canonical in seen_urls or fingerprint in seen_content:
                continue
            seen_urls.add(canonical)
            seen_content.add(fingerprint)
            results.append(ResearchResult(
                canonical_url=canonical, original_url=str(hit.url)[:2000],
                title=title, snippet=snippet, provider_id=str(hit.provider_id)[:80],
                relevance=_score(query, title, snippet), fingerprint=fingerprint,
                collected_at=now, published_at=hit.published_at
            ))
        results.sort(key=lambda item: item.relevance, reverse=True)
        response = ResearchResponse(query, tuple(results[:self.max_results]),
                                    warning=None if results else "Aucun résultat exploitable et sûr n'a été retourné.")
        self._cache[key] = (now, response)
        while len(self._cache) > 64:
            self._cache.pop(next(iter(self._cache)))
        return response


def may_save_knowledge(relevance: float, explicitly_selected: bool,
                       auto_save_enabled: bool) -> bool:
    return 0.25 <= relevance <= 1.0 and (explicitly_selected or auto_save_enabled)
