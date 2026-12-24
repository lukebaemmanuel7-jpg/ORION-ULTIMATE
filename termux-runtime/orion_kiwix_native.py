"""Native, Kiwix-server-independent reader for ORION-owned ZIM archives.

The ZIM remains inside ORION's KNOWLEDGE/Books/Kiwix directory. libzim is used
as a local format reader and search engine; no Kiwix application, daemon or
loopback web server is required.
"""
from __future__ import annotations

import hashlib
import re
from html.parser import HTMLParser
from pathlib import Path


MAX_ARTICLE_BYTES = 4 * 1024 * 1024
MAX_ARTICLE_TEXT = 24_000
MAX_SEARCH_RESULTS = 30


class _TextExtractor(HTMLParser):
    _HIDDEN = {"script", "style", "noscript", "svg"}

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.parts = []
        self.hidden_depth = 0

    def handle_starttag(self, tag, attrs):
        if tag.casefold() in self._HIDDEN:
            self.hidden_depth += 1
        elif not self.hidden_depth and tag.casefold() in {"p", "br", "div", "li", "h1", "h2", "h3", "tr"}:
            self.parts.append("\n")

    def handle_endtag(self, tag):
        if tag.casefold() in self._HIDDEN and self.hidden_depth:
            self.hidden_depth -= 1
        elif not self.hidden_depth and tag.casefold() in {"p", "div", "li", "h1", "h2", "h3", "tr"}:
            self.parts.append("\n")

    def handle_data(self, data):
        if not self.hidden_depth and data.strip():
            self.parts.append(data.strip())

    def text(self):
        return re.sub(r"\n{3,}", "\n\n", " ".join(self.parts)).strip()


class OrionKiwixNativeLibrary:
    """Search and read locally verified ZIM archives using python-libzim."""

    def __init__(self, catalog):
        self.catalog = catalog
        self._verified_cache = {}
        try:
            from libzim.reader import Archive
            from libzim.search import Query, Searcher
            self._archive_type = Archive
            self._query_type = Query
            self._searcher_type = Searcher
            self.available = True
            self.error = None
        except Exception as exc:
            self._archive_type = self._query_type = self._searcher_type = None
            self.available = False
            self.error = type(exc).__name__

    def status(self):
        catalog_status = self.catalog.status()
        catalog_storage_available = bool(catalog_status.get("available", False))
        download_service_available = (
            catalog_storage_available
            and callable(getattr(self.catalog, "download", None))
        )
        reader_available = bool(self.available)
        return {
            # Keep storage/acquisition and native reading as separate capabilities.
            "available": reader_available,
            "state": "ready" if reader_available else "unavailable",
            "catalog_storage_available": catalog_storage_available,
            "opds_catalogue_supported": callable(getattr(self.catalog, "catalogue", None)),
            "download_service_available": download_service_available,
            "native_reader_available": reader_available,
            "open_available": reader_available,
            "search_available": reader_available,
            "article_available": reader_available,
            "engine": "python-libzim" if reader_available else None,
            "requires_kiwix_server": False,
            "error": self.error,
            "stored_archives": int(catalog_status.get("verified", 0)),
            "search": "index ZIM intégré lorsque l'archive en possède un",
        }

    def _verified_archive_path(self, sha256: str) -> Path:
        digest = str(sha256 or "").casefold()
        if not re.fullmatch(r"[a-f0-9]{64}", digest):
            raise ValueError("Identifiant SHA-256 Kiwix invalide.")
        manifest = self.catalog._read_manifest()
        record = next((item for item in manifest["books"] if item.get("sha256") == digest), None)
        if not record or record.get("verified") is not True:
            raise PermissionError("Archive absente du catalogue ORION ou non vérifiée.")
        path = Path(record.get("local_path", ""))
        if path.is_symlink() or not path.is_file():
            raise FileNotFoundError("Archive ZIM absente de la bibliothèque ORION.")
        resolved = path.resolve()
        if self.catalog.books_dir.resolve() not in resolved.parents:
            raise PermissionError("Archive située hors de la bibliothèque ORION.")
        stat_result = resolved.stat()
        fingerprint = (stat_result.st_size, stat_result.st_mtime_ns, stat_result.st_ino)
        if self._verified_cache.get(digest) != fingerprint:
            digest_actual = hashlib.sha256()
            with resolved.open("rb") as stream:
                for block in iter(lambda: stream.read(1024 * 1024), b""):
                    digest_actual.update(block)
            if digest_actual.hexdigest() != digest:
                self._verified_cache.pop(digest, None)
                raise ValueError("L'archive locale ne correspond plus à son empreinte SHA-256.")
            self._verified_cache[digest] = fingerprint
        return resolved

    def open_book(self, sha256: str) -> dict:
        if not self.available:
            raise FileNotFoundError(
                "Le lecteur natif libzim n'est pas installé. Installez python-libzim pour activer la lecture hors ligne."
            )
        path = self._verified_archive_path(sha256)
        with self._archive_type(str(path)) as archive:
            return {
                "sha256": str(sha256).lower(),
                "native_reader": True,
                "requires_kiwix_server": False,
                "article_count": int(archive.article_count),
                "media_count": int(archive.media_count),
                "title": str(archive.get_metadata("Title"))[:240] if "Title" in archive.metadata_keys else path.stem,
            }

    def search(self, query: str, *, sha256: str | None = None, limit: int = 20) -> dict:
        text = str(query or "").strip()
        if not text or len(text) > 160:
            raise ValueError("La recherche doit contenir entre 1 et 160 caractères.")
        if not self.available:
            raise FileNotFoundError("Le moteur de lecture natif libzim n'est pas installé.")
        if not 1 <= int(limit) <= MAX_SEARCH_RESULTS:
            raise ValueError("Limite de résultats hors bornes.")
        manifest = self.catalog._read_manifest()
        books = manifest["books"]
        if sha256:
            books = [item for item in books if item.get("sha256") == str(sha256).lower()]
        results = []
        for record in books:
            if record.get("verified") is not True:
                continue
            digest = str(record.get("sha256", ""))
            path = self._verified_archive_path(digest)
            try:
                with self._archive_type(str(path)) as archive:
                    searcher = self._searcher_type(archive)
                    query_obj = self._query_type().set_query(text)
                    matches = searcher.search(query_obj)
                    count = min(int(matches.get_estimated_matches()), int(limit) - len(results))
                    for match in matches.get_results(0, count):
                        results.append({
                            "sha256": digest,
                            "book_title": str(record.get("title") or path.stem)[:240],
                            "path": str(match.path)[:512],
                            "title": str(match.title)[:240],
                            "snippet": str(getattr(match, "snippet", "") or "")[:600],
                        })
                        if len(results) >= int(limit):
                            break
            except Exception:
                continue
            if len(results) >= int(limit):
                break
        return {"query": text, "count": len(results), "results": results, "engine": "libzim"}

    def read_article(self, sha256: str, article_path: str) -> dict:
        path_value = str(article_path or "")
        if not path_value or len(path_value) > 512 or any(ord(char) < 32 for char in path_value):
            raise ValueError("Chemin d'article invalide.")
        if not self.available:
            raise FileNotFoundError("Le moteur de lecture natif libzim n'est pas installé.")
        path = self._verified_archive_path(sha256)
        with self._archive_type(str(path)) as archive:
            entry = archive.get_entry_by_path(path_value)
            item = entry.get_item()
            size = int(getattr(item, "size", 0))
            if size < 1 or size > MAX_ARTICLE_BYTES:
                raise ValueError("Article vide ou supérieur à la limite de lecture.")
            raw = bytes(item.content)
            if len(raw) != size or len(raw) > MAX_ARTICLE_BYTES:
                raise ValueError("Taille d'article incohérente.")
            mime = str(getattr(item, "mimetype", "") or "").casefold()
            if "html" not in mime and "xhtml" not in mime:
                decoded = raw.decode("utf-8", errors="replace")
            else:
                parser = _TextExtractor()
                parser.feed(raw.decode("utf-8", errors="replace"))
                decoded = parser.text()
            return {
                "sha256": str(sha256).lower(),
                "path": path_value,
                "title": str(getattr(entry, "title", "") or path_value)[:240],
                "text": decoded[:MAX_ARTICLE_TEXT],
                "truncated": len(decoded) > MAX_ARTICLE_TEXT,
                "format": mime or "text/plain",
            }
