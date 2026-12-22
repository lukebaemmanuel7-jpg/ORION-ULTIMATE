"""Bounded, offline-first web research and knowledge acquisition primitives.

Provider results are untrusted. This module does not fetch arbitrary result URLs.
"""
from __future__ import annotations

import hashlib
import html
import json
import os
import urllib.request
import ipaddress
import math
import re
import socket
import time
import unicodedata
import xml.etree.ElementTree as ET
from threading import Lock, RLock
from html.parser import HTMLParser
from itertools import islice
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qs, urljoin
from urllib.request import HTTPRedirectHandler, Request, build_opener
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
    source_tier: str = "general"


@dataclass(frozen=True)
class ResearchResponse:
    query: str
    results: tuple[ResearchResult, ...]
    from_cache: bool = False
    warning: str | None = None
    evidence: object | None = None


class SearchProvider(Protocol):
    provider_id: str

    def search(self, query: str, limit: int) -> list[SearchHit]: ...


_PREFIXES = (
    "cherche sur internet", "recherche sur internet", "cherche sur le web",
    "recherche sur le web", "search the web", "look up online", "find online",
)
_TRACKING = {"fbclid", "gclid", "mc_cid", "mc_eid", "ref", "source"}
_BLOCKED_HOSTS = {
    "localhost", "localhost.localdomain", "metadata.google.internal",
    "duckduckgo.com", "html.duckduckgo.com", "lite.duckduckgo.com", "bing.com", "www.bing.com",
}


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
        raw = str(raw).strip()
        if len(raw) > 4096 or any(ord(ch) < 32 or ord(ch) == 127 for ch in raw):
            return None
        parts = urlsplit(raw)
        if len(parts.path) > 2048 or len(parts.query) > 1024:
            return None
        if parts.scheme.lower() != "https" or not parts.hostname:
            return None
        if parts.username is not None or parts.password is not None:
            return None
        if parts.port not in (None, 443):
            return None
        host = parts.hostname.encode("idna").decode("ascii").lower().rstrip(".")
        if not host or len(host) > 253 or host in _BLOCKED_HOSTS:
            return None
        if re.fullmatch(r"[0-9.]+", host) or host.startswith("0x"):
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


def source_tier(url: str) -> str:
    """Coarse provenance ranking; a signal, never a guarantee of truth."""
    host = (urlsplit(url).hostname or "").lower().rstrip(".")
    if (host.endswith((".gov", ".gov.uk", ".gc.ca", ".gouv.fr", ".edu", ".edu.au", ".int"))
            or host in {
                "who.int", "www.who.int", "un.org", "www.un.org", "itu.int",
                "www.itu.int", "nist.gov", "www.nist.gov", "nasa.gov",
                "www.nasa.gov", "ietf.org", "www.ietf.org", "w3.org",
                "www.w3.org", "developer.android.com", "support.google.com",
                "docs.python.org", "developer.mozilla.org", "learn.microsoft.com",
            }):
        return "institutional"
    if host == "wikipedia.org" or host.endswith(".wikipedia.org") or host in {"britannica.com", "www.britannica.com"}:
        return "reference"
    return "general"


class WebResearchService:
    def __init__(self, provider: SearchProvider, max_results: int = 5,
                 cache_ttl_seconds: int = 300, clock: Callable[[], float] = time.monotonic,
                 wall_clock: Callable[[], float] = time.time):
        if not 1 <= max_results <= 5 or not 10 <= cache_ttl_seconds <= 86400:
            raise ValueError("Invalid research service bounds.")
        self.provider = provider
        self.max_results = max_results
        self.cache_ttl_seconds = cache_ttl_seconds
        self.clock = clock
        self.wall_clock = wall_clock
        self._cache: dict[str, tuple[float, ResearchResponse]] = {}
        self._lock = RLock()

    def search(self, raw_query: str) -> ResearchResponse:
        with self._lock:
            return self._search_locked(raw_query)

    def _search_locked(self, raw_query: str) -> ResearchResponse:
        query = plan_query(raw_query)
        if query is None:
            return ResearchResponse(str(raw_query)[:240], (), warning="Requête absente ou trop longue.")
        key, now = query.casefold(), self.clock()
        cached = self._cache.get(key)
        if cached and 0 <= now - cached[0] <= self.cache_ttl_seconds:
            response = cached[1]
            return ResearchResponse(response.query, response.results, True, response.warning, response.evidence)
        self._cache.pop(key, None)
        try:
            hits = self.provider.search(query, self.max_results)[:self.max_results]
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
            provider_id = _clean(hit.provider_id, 80)
            if not provider_id:
                continue
            fingerprint = hashlib.sha256((title.casefold() + "\n" + snippet.casefold()).encode("utf-8")).hexdigest()
            if canonical in seen_urls or fingerprint in seen_content:
                continue
            seen_urls.add(canonical)
            seen_content.add(fingerprint)
            results.append(ResearchResult(
                canonical_url=canonical, original_url=str(hit.url)[:2000],
                title=title, snippet=snippet, provider_id=provider_id,
                relevance=_score(query, title, snippet), fingerprint=fingerprint,
                collected_at=self.wall_clock(), published_at=hit.published_at,
                source_tier=source_tier(canonical),
            ))
        trust_bonus = {"institutional": 0.12, "reference": 0.06, "general": 0.0}
        results.sort(
            key=lambda item: item.relevance + trust_bonus.get(item.source_tier, 0.0),
            reverse=True,
        )
        from orion_web_evidence import assess_evidence
        bounded_results = tuple(results[:self.max_results])
        evidence = assess_evidence(query, bounded_results, self.wall_clock())
        response = ResearchResponse(query, bounded_results,
                                    warning=None if results else "Aucun résultat exploitable et sûr n'a été retourné.",
                                    evidence=evidence)
        self._cache[key] = (now, response)
        while len(self._cache) > 64:
            self._cache.pop(next(iter(self._cache)))
        return response


def should_fallback_to_web(analysis, local_answer: str) -> bool:
    """Mirror the Kotlin fallback policy without overriding private or risky intents."""
    intent = getattr(getattr(analysis, "intent", None), "value", getattr(analysis, "intent", ""))
    risk = getattr(getattr(analysis, "risk", None), "value", getattr(analysis, "risk", ""))
    excluded = {
        "greeting", "identity", "help", "time", "date", "memory_recall",
        "memory_write", "memory_delete", "document_query", "translation", "summarization",
        "coding", "action_request", "status", "web_research",
    }
    if (intent in excluded or risk in {"sensitive", "external_side_effect", "destructive"}):
        return False

    def normalized(value: str) -> str:
        text = unicodedata.normalize("NFD", str(value).casefold())
        text = "".join(ch for ch in text if unicodedata.category(ch) != "Mn")
        return " ".join(re.sub(r"[^a-z0-9]+", " ", text).split())

    query = normalized(getattr(analysis, "normalized", getattr(analysis, "normalized_text", "")))
    if "de moi" in query or "sur moi" in query or "about me" in query:
        return False
    freshness = {"actuel", "actuellement", "aujourd", "dernier", "derniere", "recent",
                 "recemment", "prix", "meteo", "actualite", "actualites", "today",
                 "current", "latest", "news", "price", "weather"}
    if set(query.split()) & freshness:
        return True
    research_markers = (
        "recherche", "recherches", "research", "sources fiables", "sources officielles",
        "documentation officielle", "etude", "etudes", "statistiques", "references",
        "trouve des informations", "cherche des informations", "selon les sources",
        "official sources", "official documentation", "studies", "statistics",
        "references", "find information",
    )
    if any(marker in query for marker in research_markers):
        return True
    # Knowledge questions across academic and technical domains are online-first.
    # The deterministic calculator is dispatched by CORE before this router.
    if intent in {"explanation", "reasoning", "comparison"}:
        return True
    factual_question_markers = (
        "qui a", "qui est", "qu est ce que", "que signifie", "quelle est",
        "quel est", "quels sont", "quelles sont", "pourquoi", "comment fonctionne",
        "comment marche", "quand a", "ou se trouve", "combien de", "definis",
        "formule", "formula", "equation", "equation de", "theoreme", "theorem",
        "principe", "principle", "loi de", "definition", "property", "propriete",
        "define", "who is", "who invented", "who discovered", "what is", "what are",
        "what does", "what causes", "why is", "why does", "how does", "how are",
        "how can", "how to", "when did", "where is", "where did",
    )
    if intent in {"general", "follow_up"} and any(marker in query for marker in factual_question_markers):
        return True
    answer = normalized(local_answer)
    missing = (
        "je ne sais pas", "je n ai pas trouve", "aucune information fiable",
        "je ne dispose pas d information", "informations insuffisantes",
        "je manque d informations", "aucun modele ia conversationnel avance n est charge",
        "i do not know", "i don t know", "i couldn t find", "not enough information",
        "no reliable information", "i don t have information",
    )
    return any(marker in answer for marker in missing)


def may_save_knowledge(relevance: float, explicitly_selected: bool,
                       auto_save_enabled: bool) -> bool:
    return (not isinstance(relevance, bool) and isinstance(relevance, (int, float))
            and math.isfinite(relevance) and 0.25 <= relevance <= 1.0
            and (explicitly_selected or auto_save_enabled))


class KnowledgeAcquisitionCoordinator:
    """Persists only selected or explicitly auto-save-eligible results via a memory adapter."""

    def __init__(self, memory_service, max_items: int = 10):
        if not 1 <= max_items <= 20:
            raise ValueError("Invalid knowledge acquisition bound.")
        self.memory_service = memory_service
        self.max_items = max_items

    def acquire(self, results, selected_fingerprints=()) -> int:
        selected = {item for item in islice(selected_fingerprints, self.max_items * 2)
                    if isinstance(item, str) and re.fullmatch(r"[a-f0-9]{64}", item)}
        auto_save = bool(getattr(self.memory_service, "knowledge_auto_save_enabled", False))
        saved = 0
        seen = set()
        for result in islice(results, self.max_items * 2):
            if saved >= self.max_items:
                break
            fingerprint = getattr(result, "fingerprint", "")
            relevance = getattr(result, "relevance", 0.0)
            if not isinstance(fingerprint, str) or not re.fullmatch(r"[a-f0-9]{64}", fingerprint):
                continue
            explicitly_selected = fingerprint in selected
            if fingerprint in seen or not may_save_knowledge(relevance, explicitly_selected, auto_save):
                continue
            seen.add(fingerprint)
            try:
                if self.memory_service.remember_web_research(
                    result, explicitly_selected=explicitly_selected
                ):
                    saved += 1
            except Exception:
                # One malformed item must not prevent other selected results.
                continue
        return saved


@dataclass(frozen=True)
class ResearchExecution:
    response: ResearchResponse
    saved_count: int = 0


class WebResearchOrchestrator:
    """Reusable Termux facade for search, selective persistence and local-answer fallback."""

    def __init__(self, service: WebResearchService, memory_service=None):
        self.service = service
        self.memory_service = memory_service
        self.acquisition = (KnowledgeAcquisitionCoordinator(memory_service)
                            if memory_service is not None else None)

    def search(self, query: str, selected_fingerprints=()) -> ResearchExecution:
        response = self.service.search(query)
        saved = 0
        if self.acquisition is not None and response.results:
            saved = self.acquisition.acquire(response.results, selected_fingerprints)
        return ResearchExecution(response, saved)

    def fallback(self, analysis, local_answer: str) -> ResearchResponse | None:
        if not should_fallback_to_web(analysis, local_answer):
            return None
        return self.service.search(getattr(analysis, "resolved_text", ""))


class _DuckDuckGoResultParser(HTMLParser):
    """Small bounded parser for the search-result HTML only; never parses/fetches pages."""
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.results: list[dict[str, str]] = []
        self._capture: str | None = None
        self._buffer: list[str] = []
        self._target_index: int | None = None

    def handle_starttag(self, tag: str, attrs):
        values = dict(attrs)
        classes = set((values.get("class") or "").split())
        if tag == "a" and "result__a" in classes:
            href = values.get("href", "")
            parsed = urlsplit(urljoin("https://html.duckduckgo.com", href))
            target = parse_qs(parsed.query).get("uddg", [None])[0]
            if target is None and parsed.scheme == "https":
                target = parsed.geturl()
            self.results.append({"url": target or "", "title": "", "snippet": ""})
            self._target_index = len(self.results) - 1
            self._capture, self._buffer = "title", []
        elif "result__snippet" in classes and self.results:
            self._target_index = len(self.results) - 1
            self._capture, self._buffer = "snippet", []

    def handle_data(self, data: str):
        if self._capture:
            self._buffer.append(data)

    def handle_endtag(self, tag: str):
        if self._capture == "title" and tag == "a":
            if self._target_index is not None:
                self.results[self._target_index]["title"] = re.sub(r"\s+", " ", html.unescape("".join(self._buffer))).strip()
            self._capture, self._buffer = None, []
        elif self._capture == "snippet" and tag in {"div", "a"}:
            if self._target_index is not None:
                self.results[self._target_index]["snippet"] = re.sub(r"\s+", " ", html.unescape("".join(self._buffer))).strip()
            self._capture, self._buffer = None, []


class _NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class BingRssProvider:
    """Keyless, bounded Bing RSS search adapter; result URLs are never fetched here."""
    provider_id = "bing-rss"
    ENDPOINT = "https://www.bing.com/search"
    MAX_RESPONSE_BYTES = 1_048_576

    def __init__(self, timeout_seconds: float = 5.0, min_interval_seconds: float = 1.0,
                 opener=None, clock: Callable[[], float] = time.monotonic):
        if not 2 <= timeout_seconds <= 20 or not 1 <= min_interval_seconds <= 30:
            raise ValueError("Invalid Bing provider bounds.")
        self.timeout_seconds = timeout_seconds
        self.min_interval_seconds = min_interval_seconds
        self.opener = opener or build_opener(_NoRedirect())
        self.clock = clock
        self._last_request = float("-inf")
        self._lock = Lock()

    def search(self, query: str, limit: int) -> list[SearchHit]:
        with self._lock:
            if not 1 <= limit <= 20:
                raise ValueError("Invalid result limit.")
            now = self.clock()
            if now - self._last_request < self.min_interval_seconds:
                raise RuntimeError("Bing provider rate limit.")
            self._last_request = now
            url = self.ENDPOINT + "?" + urlencode({"format": "rss", "q": query})
            request = Request(url, headers={
                "User-Agent": "ORION-Research/1.0",
                "Accept": "application/rss+xml, application/xml, text/xml",
            })
            response = self.opener.open(request, timeout=self.timeout_seconds)
            try:
                status = getattr(response, "status", 200)
                content_type = response.headers.get("Content-Type", "").lower()
                if status != 200 or not ("xml" in content_type or "rss" in content_type):
                    raise RuntimeError("Unexpected Bing RSS response.")
                payload = response.read(self.MAX_RESPONSE_BYTES + 1)
                if len(payload) > self.MAX_RESPONSE_BYTES:
                    raise RuntimeError("Bing RSS response exceeds the size limit.")
            finally:
                response.close()
            try:
                root = ET.fromstring(payload)
            except ET.ParseError as exc:
                raise RuntimeError("Invalid Bing RSS document.") from exc
            hits = []
            for item in root.findall("./channel/item"):
                title = _clean(item.findtext("title", ""), 240)
                url_value = _clean(item.findtext("link", ""), 4096)
                snippet = _clean(item.findtext("description", ""), 1200)
                published = _clean(item.findtext("pubDate", ""), 100) or None
                if title and url_value and snippet:
                    hits.append(SearchHit(url_value, title, snippet, self.provider_id, published))
                if len(hits) >= limit:
                    break
            return hits


class CompositeSearchProvider:
    """Sequentially queries independent providers and interleaves their results."""

    def __init__(self, providers: list[SearchProvider]):
        self.providers = tuple(providers)
        if not self.providers:
            raise ValueError("At least one search provider is required.")

    def search(self, query: str, limit: int) -> list[SearchHit]:
        if not 1 <= limit <= 20:
            raise ValueError("Invalid result limit.")
        batches: list[list[SearchHit]] = []
        for provider in self.providers:
            try:
                batches.append(provider.search(query, limit))
            except Exception:
                continue
        merged: list[SearchHit] = []
        max_length = max((len(batch) for batch in batches), default=0)
        for index in range(max_length):
            for batch in batches:
                if index < len(batch):
                    merged.append(batch[index])
                if len(merged) >= limit:
                    return merged
        return merged


class GoogleCustomSearchProvider:
    """Google Programmable Search JSON adapter; requires explicit API credentials."""
    provider_id = "google-custom-search"
    ENDPOINT = "https://www.googleapis.com/customsearch/v1"
    MAX_RESPONSE_BYTES = 262_144

    def __init__(self, api_key: str, search_engine_id: str, timeout_seconds: float = 6.0,
                 min_interval_seconds: float = 1.5, opener=None,
                 clock: Callable[[], float] = time.monotonic):
        key, engine = str(api_key).strip(), str(search_engine_id).strip()
        if (not key or len(key) > 256 or not engine or len(engine) > 256
                or any(ord(ch) < 32 for ch in key + engine)):
            raise ValueError("Configuration Google Search invalide.")
        if not 2 <= timeout_seconds <= 15 or not 1 <= min_interval_seconds <= 30:
            raise ValueError("Délai Google Search invalide.")
        self._api_key = key
        self._search_engine_id = engine
        self.timeout_seconds = timeout_seconds
        self.min_interval_seconds = min_interval_seconds
        self.opener = opener or urllib.request.build_opener(_NoRedirect())
        self.clock = clock
        self._last_request = float("-inf")
        self._lock = Lock()

    @classmethod
    def from_environment(cls):
        key = os.environ.get("ORION_GOOGLE_CSE_API_KEY", "").strip()
        engine = os.environ.get("ORION_GOOGLE_CSE_ID", "").strip()
        if not key or not engine:
            return None
        return cls(key, engine)

    def search(self, query: str, limit: int) -> list[SearchHit]:
        if not 1 <= limit <= 5:
            raise ValueError("La recherche Google est limitée à cinq résultats.")
        with self._lock:
            now = self.clock()
            if now - self._last_request < self.min_interval_seconds:
                raise RuntimeError("Limite de fréquence Google Search atteinte.")
            self._last_request = now
            return self._search_locked(query, limit)

    def _search_locked(self, query: str, limit: int) -> list[SearchHit]:
        from urllib.parse import urlencode
        params = urlencode({
            "key": self._api_key, "cx": self._search_engine_id,
            "q": str(query)[:240], "num": limit, "safe": "active",
            "fields": "items(title,link,snippet)",
        })
        request = urllib.request.Request(
            self.ENDPOINT + "?" + params,
            headers={"Accept": "application/json", "User-Agent": "ORION-Research/1.0"},
            method="GET",
        )
        with self.opener.open(request, timeout=self.timeout_seconds) as response:
            if getattr(response, "status", 200) != 200:
                raise RuntimeError("Google Search a retourné un statut inattendu.")
            content_type = response.headers.get("Content-Type", "")
            if "application/json" not in content_type.lower():
                raise RuntimeError("Réponse Google Search non JSON.")
            payload = response.read(self.MAX_RESPONSE_BYTES + 1)
        if len(payload) > self.MAX_RESPONSE_BYTES:
            raise RuntimeError("Réponse Google Search trop volumineuse.")
        data = json.loads(payload.decode("utf-8"))
        items = data.get("items", []) if isinstance(data, dict) else []
        hits = []
        for item in items[:limit] if isinstance(items, list) else []:
            if not isinstance(item, dict):
                continue
            link, title, snippet = item.get("link"), item.get("title"), item.get("snippet")
            if isinstance(link, str) and isinstance(title, str) and isinstance(snippet, str):
                hits.append(SearchHit(link, title, snippet, self.provider_id))
        return hits


class DuckDuckGoHtmlProvider:
    """Optional keyless Termux search adapter; fixed HTTPS origin, bounded and rate-limited."""
    provider_id = "duckduckgo-html"
    ENDPOINT = "https://html.duckduckgo.com/html/"
    MAX_RESPONSE_BYTES = 1_048_576

    def __init__(self, timeout_seconds: float = 8.0, min_interval_seconds: float = 2.0,
                 opener=None, clock: Callable[[], float] = time.monotonic):
        if not 2 <= timeout_seconds <= 20 or not 1 <= min_interval_seconds <= 30:
            raise ValueError("Invalid provider bounds.")
        self.timeout_seconds = timeout_seconds
        self.min_interval_seconds = min_interval_seconds
        self.opener = opener or build_opener(_NoRedirect())
        self.clock = clock
        self._last_request = float("-inf")
        self._lock = Lock()

    def search(self, query: str, limit: int) -> list[SearchHit]:
        with self._lock:
            return self._search_locked(query, limit)

    def _search_locked(self, query: str, limit: int) -> list[SearchHit]:
        if not 1 <= limit <= 20:
            raise ValueError("Invalid result limit.")
        now = self.clock()
        if now - self._last_request < self.min_interval_seconds:
            raise RuntimeError("Search provider rate limit.")
        self._last_request = now
        from urllib.parse import urlencode
        url = self.ENDPOINT + "?" + urlencode({"q": query, "kl": "wt-wt"})
        request = Request(url, headers={
            "User-Agent": "ORION-Research/1.0",
            "Accept": "text/html",
        })
        response = self.opener.open(request, timeout=self.timeout_seconds)
        try:
            status = getattr(response, "status", 200)
            if status != 200:
                raise RuntimeError("Unexpected search provider status.")
            content_type = response.headers.get("Content-Type", "")
            if "text/html" not in content_type.lower():
                raise RuntimeError("Unexpected search provider content type.")
            payload = response.read(self.MAX_RESPONSE_BYTES + 1)
            if len(payload) > self.MAX_RESPONSE_BYTES:
                raise RuntimeError("Search response exceeds the size limit.")
        finally:
            response.close()
        parser = _DuckDuckGoResultParser()
        parser.feed(payload.decode("utf-8", errors="replace"))
        hits = []
        for item in parser.results:
            if item["url"] and item["title"] and item["snippet"]:
                hits.append(SearchHit(item["url"], item["title"], item["snippet"], self.provider_id))
            if len(hits) >= limit:
                break
        return hits
