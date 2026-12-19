"""Safe OPDS discovery and resumable, checksum-verified Kiwix ZIM acquisition.

This module deliberately separates catalogue discovery from acquisition:
catalogue reads are bounded and read-only; downloads require explicit user
approval, an approved Kiwix host, a published SHA-256 digest and a size cap.
"""
from __future__ import annotations

import hashlib
import ipaddress
import json
import os
import re
import shutil
import socket
import subprocess
import tempfile
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path
from urllib.parse import urljoin, urlsplit
from urllib.request import HTTPRedirectHandler

from orion_knowledge_library import OrionKnowledgeLibrary

ATOM = "{http://www.w3.org/2005/Atom}"
DC = "{http://purl.org/dc/terms/}"
OPDS_ACQUISITION = "http://opds-spec.org/acquisition"
MAX_FEED_BYTES = 8 * 1024 * 1024
MAX_KIWIX_BYTES = 8 * 1024 * 1024 * 1024
LARGE_DOWNLOAD_CONFIRM_BYTES = 256 * 1024 * 1024
AUTO_KIWIX_STORAGE_BYTES = 2 * 1024 * 1024 * 1024
AUTO_KIWIX_MAX_ITEMS = 6
RESTRICTED_KIWIX_TERMS = (
    "firearm", "firearms", "weapon", "weapons", "explosive", "explosives",
    "bomb-making", "gunpowder", "poison", "toxin", "drug synthesis",
    "narcotic", "pornography", "adult explicit", "self-harm",
    "arme à feu", "armes à feu", "explosif", "explosifs", "poison",
    "synthèse de drogues", "pornographie", "automutilation",
)
DEFAULT_CATALOG_URL = "https://library.kiwix.org/catalog/v2/entries?count=50"
KIWIX_HOSTS = ("library.kiwix.org", "download.kiwix.org")


class KiwixConfirmationRequired(PermissionError):
    def __init__(self, size_bytes: int):
        self.size_bytes = int(size_bytes)
        super().__init__(f"Confirmation supplémentaire requise pour une archive de {self.size_bytes} octets.")


class _SafeKiwixRedirect(HTTPRedirectHandler):
    def __init__(self, validate_url):
        super().__init__()
        self.validate_url = validate_url

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        self.validate_url(newurl)
        return super().redirect_request(req, fp, code, msg, headers, newurl)


class OrionKiwixCatalog:
    """Bounded OPDS catalogue reader and resumable ZIM downloader."""

    def __init__(self, library: OrionKnowledgeLibrary, *, allowed_hosts=KIWIX_HOSTS):
        self.library = library
        self.books_dir = library._category_dir("books") / "kiwix"
        self.books_dir.mkdir(parents=True, exist_ok=True, mode=0o700)
        if self.books_dir.is_symlink():
            raise ValueError("Répertoire Kiwix non sûr.")
        os.chmod(self.books_dir, 0o700)
        self.manifest_path = self.books_dir / "catalog.json"
        self._reader_process = None
        self._reader_port = None
        self._reader_sha256 = None
        self.allowed_hosts = tuple(
            str(host).casefold().strip(".") for host in allowed_hosts
            if str(host).strip()
        )
        if not self.allowed_hosts:
            raise ValueError("Liste des hôtes Kiwix approuvés vide.")
        if self.manifest_path.is_symlink():
            raise ValueError("Catalogue Kiwix non sûr.")
        if not self.manifest_path.exists():
            self._write_manifest({"schema": "ORION-KIWIX-V1", "books": []})

    def _validate_url(self, url: str) -> str:
        parsed = urlsplit(str(url))
        host = (parsed.hostname or "").casefold().rstrip(".")
        if (parsed.scheme != "https" or not host or parsed.username or parsed.password
                or parsed.port not in (None, 443) or parsed.fragment):
            raise ValueError("La ressource OPDS doit utiliser une URL HTTPS valide.")
        if not any(host == item or host.endswith("." + item) for item in self.allowed_hosts):
            raise PermissionError("Hôte non autorisé pour le catalogue ou le téléchargement Kiwix.")
        try:
            addresses = {item[4][0] for item in socket.getaddrinfo(host, 443, type=socket.SOCK_STREAM)}
            if not addresses or any(not ipaddress.ip_address(addr).is_global for addr in addresses):
                raise PermissionError("Adresse réseau non publique refusée.")
        except OSError:
            raise OSError("Hôte Kiwix inaccessible.") from None
        return host

    @staticmethod
    def _local_name(tag: str) -> str:
        return tag.rsplit("}", 1)[-1].casefold()

    @classmethod
    def _text(cls, entry, names):
        wanted = {name.casefold() for name in names}
        for node in entry.iter():
            if cls._local_name(node.tag) in wanted and node.text and node.text.strip():
                return node.text.strip()
        return ""

    @staticmethod
    def _size(entry, link) -> int | None:
        raw = link.get("length") or ""
        if not raw:
            for node in entry.iter():
                if node.tag.rsplit("}", 1)[-1].casefold() in {"extent", "size", "filesize", "zimsize"}:
                    raw = (node.text or "").strip()
                    if raw:
                        break
        match = re.search(r"\d+", raw)
        return int(match.group()) if match else None

    @staticmethod
    def _sha256(entry, link) -> str | None:
        candidates = [link.get("hash", ""), link.get("checksum", "")]
        for node in entry.iter():
            local = node.tag.rsplit("}", 1)[-1].casefold()
            if local in {"hash", "checksum", "sha256", "zimdigest"}:
                kind = str(node.get("type", "")).casefold().replace("-", "")
                if not kind or kind == "sha256":
                    candidates.append((node.text or "").strip())
        for candidate in candidates:
            match = re.search(r"(?:sha-?256[:=])?([a-fA-F0-9]{64})", candidate)
            if match:
                return match.group(1).lower()
        return None

    def catalogue(self, feed_url: str = DEFAULT_CATALOG_URL, *, query: str = "",
                  limit: int = 50) -> dict:
        self._validate_url(feed_url)
        if not 1 <= int(limit) <= 100:
            raise ValueError("Limite du catalogue hors bornes.")
        request = urllib.request.Request(
            feed_url, headers={"User-Agent": "ORION-Kiwix-Catalog/1.0", "Accept": "application/atom+xml, application/xml"}
        )
        opener = urllib.request.build_opener(_SafeKiwixRedirect(self._validate_url))
        with opener.open(request, timeout=20) as response:
            if response.status != 200:
                raise OSError("Catalogue OPDS indisponible.")
            raw = response.read(MAX_FEED_BYTES + 1)
        if len(raw) > MAX_FEED_BYTES:
            raise ValueError("Flux OPDS supérieur à la limite autorisée.")
        try:
            root = ET.fromstring(raw)
        except ET.ParseError as exc:
            raise ValueError("Flux OPDS XML invalide.") from exc
        needle = str(query).strip().casefold()
        entries = []
        for entry in root.findall(f"{ATOM}entry"):
            links = []
            for link in entry.findall(f"{ATOM}link"):
                href = link.get("href", "").strip()
                rel = link.get("rel", "").casefold()
                media = link.get("type", "").casefold()
                is_zim = media in {"application/x-zim", "application/vnd.kiwix.zim"} or href.casefold().endswith(".zim")
                if not href or not is_zim:
                    continue
                absolute = urljoin(feed_url, href)
                try:
                    self._validate_url(absolute)
                except (ValueError, PermissionError):
                    continue
                links.append((link, absolute))
            if not links:
                continue
            link, download_url = links[0]
            title = self._text(entry, {"title"})[:240]
            language = self._text(entry, {"language"})[:32]
            author = self._text(entry, {"name", "creator"})[:160]
            summary = self._text(entry, {"summary", "description", "abstract"})[:2000]
            item = {
                "id": self._text(entry, {"id"})[:512],
                "title": title,
                "author": author,
                "language": language,
                "description": summary,
                "size_bytes": self._size(entry, link),
                "format": "zim",
                "download_url": download_url,
                "sha256": self._sha256(entry, link),
                "catalogue_url": feed_url,
            }
            searchable = " ".join((title, author, language, summary)).casefold()
            if any(term in searchable for term in RESTRICTED_KIWIX_TERMS):
                continue
            if not needle or needle in searchable:
                entries.append(item)
            if len(entries) >= int(limit):
                break
        next_link = root.find(f"{ATOM}link[@rel='next']")
        next_url = urljoin(feed_url, next_link.get("href", "")) if next_link is not None else None
        if next_url:
            try:
                self._validate_url(next_url)
            except (ValueError, PermissionError):
                next_url = None
        return {"source": feed_url, "count": len(entries), "entries": entries, "next": next_url}

    def _read_manifest(self):
        data = json.loads(self.manifest_path.read_text(encoding="utf-8"))
        if data.get("schema") != "ORION-KIWIX-V1" or not isinstance(data.get("books"), list):
            raise ValueError("Manifeste Kiwix invalide.")
        return data

    def _write_manifest(self, data):
        encoded = (json.dumps(data, ensure_ascii=False, sort_keys=True, indent=2) + "\n").encode()
        fd, temporary = tempfile.mkstemp(prefix=".kiwix-manifest-", dir=self.books_dir)
        try:
            os.fchmod(fd, 0o600)
            with os.fdopen(fd, "wb") as stream:
                stream.write(encoded)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temporary, self.manifest_path)
            os.chmod(self.manifest_path, 0o600)
        finally:
            if os.path.exists(temporary):
                os.unlink(temporary)

    @staticmethod
    def _file_sha256(path: Path) -> str:
        digest = hashlib.sha256()
        with path.open("rb") as stream:
            for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(chunk)
        return digest.hexdigest()

    def _fetch_checksum_metadata(self, url: str, *, timeout: int) -> dict:
        """Read official Kiwix SHA-256 sidecars without following untrusted redirects."""
        metadata = {}
        for suffix in (".sha256", ".meta4"):
            sidecar_url = url + suffix
            self._validate_url(sidecar_url)
            request = urllib.request.Request(
                sidecar_url, headers={"User-Agent": "ORION-Kiwix-Checksum/1.0"}
            )
            try:
                with urllib.request.build_opener(_SafeKiwixRedirect(self._validate_url)).open(request, timeout=timeout) as response:
                    raw = response.read(512 * 1024 + 1)
            except (urllib.error.HTTPError, urllib.error.URLError, OSError):
                continue
            if len(raw) > 512 * 1024:
                continue
            if suffix == ".sha256":
                match = re.search(rb"(?<![a-fA-F0-9])([a-fA-F0-9]{64})(?![a-fA-F0-9])", raw)
                if match:
                    metadata["sha256"] = match.group(1).decode("ascii").lower()
            else:
                try:
                    root = ET.fromstring(raw)
                except ET.ParseError:
                    continue
                for node in root.iter():
                    local = self._local_name(node.tag)
                    if local == "hash" and str(node.get("type", "")).casefold().replace("-", "") == "sha256":
                        value = (node.text or "").strip()
                        if re.fullmatch(r"[a-fA-F0-9]{64}", value):
                            metadata["sha256"] = value.lower()
                    elif local == "size":
                        value = (node.text or "").strip()
                        if value.isdigit():
                            metadata["size_bytes"] = int(value)
        if metadata.get("sha256"):
            return metadata
        raise ValueError("Aucun SHA-256 officiel exploitable n'a été trouvé dans les métadonnées Kiwix.")

    def download(self, entry: dict, *, user_approved: bool = False,
                 policy_approved: bool = False,
                 confirmed_size_bytes: int | None = None,
                 max_bytes: int = MAX_KIWIX_BYTES, timeout: int = 60,
                 storage_budget_bytes: int | None = None,
                 selected_subjects=()) -> dict:
        if not user_approved and not policy_approved:
            raise PermissionError("Une autorisation explicite ou une politique d'acquisition préapprouvée est requise.")
        if not isinstance(entry, dict):
            raise ValueError("Entrée Kiwix invalide.")
        restricted_text = " ".join(
            str(entry.get(key) or "") for key in ("title", "description", "author")
        ).casefold()
        if any(term in restricted_text for term in RESTRICTED_KIWIX_TERMS):
            raise PermissionError("Cette ressource est exclue par la politique de sécurité de la bibliothèque ORION.")
        url = str(entry.get("download_url", ""))
        self._validate_url(url)
        expected = str(entry.get("sha256") or "").lower()
        if not 1 <= int(max_bytes) <= MAX_KIWIX_BYTES or not 1 <= int(timeout) <= 120:
            raise ValueError("Limite de téléchargement hors bornes.")
        declared_size = entry.get("size_bytes")
        if not re.fullmatch(r"[a-f0-9]{64}", expected) or declared_size is None:
            try:
                metadata = self._fetch_checksum_metadata(url, timeout=int(timeout))
            except ValueError:
                if not re.fullmatch(r"[a-f0-9]{64}", expected):
                    raise
                metadata = {}
            if not re.fullmatch(r"[a-f0-9]{64}", expected):
                expected = str(metadata.get("sha256") or "").lower()
            if declared_size is None:
                declared_size = metadata.get("size_bytes")
        if not re.fullmatch(r"[a-f0-9]{64}", expected):
            raise ValueError("Aucune empreinte SHA-256 officielle exploitable : téléchargement refusé.")
        if declared_size is None:
            raise ValueError("Taille exacte indisponible : acquisition refusée pour respecter le plafond de stockage.")
        declared_size = int(declared_size)
        if declared_size <= 0 or declared_size > int(max_bytes):
            raise ValueError("La taille annoncée dépasse la limite ou est invalide.")
        if declared_size > LARGE_DOWNLOAD_CONFIRM_BYTES and confirmed_size_bytes != declared_size and not policy_approved:
            raise KiwixConfirmationRequired(declared_size)
        budget = AUTO_KIWIX_STORAGE_BYTES
        if policy_approved and storage_budget_bytes is not None:
            budget = int(storage_budget_bytes)
        if budget < 1 or budget > AUTO_KIWIX_STORAGE_BYTES:
            raise ValueError("Le plafond cumulatif Kiwix ne peut pas dépasser 2 Gio.")
        current = self._read_manifest()
        occupied = sum(
            int(item.get("size_bytes", 0) or 0)
            for item in current["books"]
            if item.get("verified") is True and item.get("sha256") != expected
        )
        already_stored = any(
            item.get("verified") is True and item.get("sha256") == expected
            and not Path(item.get("local_path", "")).is_symlink()
            and Path(item.get("local_path", "")).is_file()
            and self.books_dir.resolve() in Path(item.get("local_path", "")).resolve().parents
            for item in current["books"]
        )
        if occupied + declared_size > budget:
            raise ValueError("Plafond cumulatif de stockage Kiwix de 2 Gio atteint.")
        if not already_stored and shutil.disk_usage(self.books_dir).free < declared_size + 32 * 1024 * 1024:
            raise OSError("Espace libre insuffisant pour télécharger et vérifier cette archive.")
        max_bytes = min(int(max_bytes), budget - occupied)
        title = str(entry.get("title") or "Livre Kiwix")[:180]
        safe_stem = re.sub(r"[^A-Za-z0-9._-]+", "-", title).strip(".-")[:80] or "kiwix-book"
        final_path = self.books_dir / f"{safe_stem}-{expected[:12]}.zim"
        part_path = self.books_dir / f"{safe_stem}-{expected[:12]}.zim.part"
        meta_path = self.books_dir / f"{safe_stem}-{expected[:12]}.resume.json"
        for path in (final_path, part_path, meta_path):
            if path.is_symlink():
                raise ValueError("Fichier de téléchargement Kiwix non sûr.")
        if final_path.is_file() and self._file_sha256(final_path) == expected:
            recovered = {
                "title": title, "author": str(entry.get("author") or "")[:160],
                "language": str(entry.get("language") or "")[:32],
                "description": str(entry.get("description") or "")[:1000],
                "source_url": url, "catalogue_url": str(entry.get("catalogue_url") or "")[:2048],
                "sha256": expected, "size_bytes": final_path.stat().st_size,
                "local_path": str(final_path), "format": "zim",
                "subjects": sorted({str(item) for item in selected_subjects if isinstance(item, str)})[:12],
                "selection_reason": "CORE_KIWIX_COVERAGE_SELECTOR" if policy_approved else "explicit_user_selection",
                "verified": True, "offline_available": True,
            }
            recovered_manifest = self._read_manifest()
            recovered_manifest["books"] = [
                item for item in recovered_manifest["books"] if item.get("sha256") != expected
            ]
            recovered_manifest["books"].append(recovered)
            self._write_manifest(recovered_manifest)
            return {**recovered, "path": str(final_path), "resumed": False}
        previous = {}
        if meta_path.is_file():
            try:
                previous = json.loads(meta_path.read_text(encoding="utf-8"))
            except (OSError, ValueError):
                previous = {}
        offset = part_path.stat().st_size if (
            part_path.is_file()
            and previous.get("url") == url
            and previous.get("expected_sha256") == expected
        ) else 0
        if offset > int(max_bytes):
            part_path.unlink(missing_ok=True)
            offset = 0
        headers = {"User-Agent": "ORION-Kiwix-Library/1.0"}
        if offset:
            headers["Range"] = f"bytes={offset}-"
            if previous.get("etag"):
                headers["If-Range"] = previous["etag"]
        request = urllib.request.Request(url, headers=headers)
        opener = urllib.request.build_opener(_SafeKiwixRedirect(self._validate_url))
        with opener.open(request, timeout=int(timeout)) as response:
            status = response.status
            append = offset > 0 and status == 206
            if append:
                content_range = response.headers.get("Content-Range", "")
                if not content_range.startswith(f"bytes {offset}-"):
                    raise OSError("Réponse Range incohérente : reprise refusée.")
            elif status == 200:
                offset = 0
            else:
                raise OSError(f"Réponse HTTP inattendue pour le téléchargement : {status}.")
            etag = response.headers.get("ETag", "")
            meta = {"url": url, "etag": etag, "expected_sha256": expected}
            meta_path.write_text(json.dumps(meta), encoding="utf-8")
            os.chmod(meta_path, 0o600)
            mode = "ab" if append else "wb"
            flags = os.O_WRONLY | os.O_CREAT | (os.O_APPEND if append else os.O_TRUNC)
            flags |= getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_CLOEXEC", 0)
            fd = os.open(part_path, flags, 0o600)
            total = offset
            try:
                with os.fdopen(fd, mode) as output:
                    while True:
                        chunk = response.read(min(1024 * 1024, int(max_bytes) + 1 - total))
                        if not chunk:
                            break
                        output.write(chunk)
                        total += len(chunk)
                        if total > int(max_bytes):
                            raise ValueError("Téléchargement supérieur à la limite approuvée.")
                    output.flush()
                    os.fsync(output.fileno())
            except Exception:
                raise
        actual_size = part_path.stat().st_size
        if actual_size > int(max_bytes) or (declared_size is not None and actual_size != int(declared_size)):
            raise ValueError("Taille finale différente de la taille annoncée ou limite dépassée.")
        digest = self._file_sha256(part_path)
        if digest != expected:
            raise ValueError("Empreinte SHA-256 incorrecte : fichier conservé en .part pour diagnostic/reprise.")
        with part_path.open("rb") as stream:
            if stream.read(4) != b"ZIM\x04":
                raise ValueError("Signature ZIM invalide : fichier rejeté.")
        os.replace(part_path, final_path)
        meta_path.unlink(missing_ok=True)
        manifest = self._read_manifest()
        record = {
            "title": title, "author": str(entry.get("author") or "")[:160],
            "language": str(entry.get("language") or "")[:32],
            "description": str(entry.get("description") or "")[:1000],
            "source_url": url, "catalogue_url": str(entry.get("catalogue_url") or "")[:2048],
            "sha256": expected, "size_bytes": final_path.stat().st_size,
            "local_path": str(final_path), "format": "zim",
            "subjects": sorted({str(item) for item in selected_subjects if isinstance(item, str)})[:12],
            "selection_reason": "CORE_KIWIX_COVERAGE_SELECTOR" if policy_approved else "explicit_user_selection",
            "verified": True, "offline_available": True,
        }
        manifest["books"] = [item for item in manifest["books"] if item.get("sha256") != expected]
        manifest["books"].append(record)
        self._write_manifest(manifest)
        return {**record, "resumed": bool(offset)}
    

    def auto_acquire(self, coverage: dict, *, query: str = "",
                     preferred_languages=("fra", "fre", "fr", "eng", "en"),
                     max_items: int = AUTO_KIWIX_MAX_ITEMS) -> dict:
        """Select and acquire a bounded sequential set under the preapproved 2-GiB ceiling."""
        if not isinstance(coverage, dict) or not 1 <= int(max_items) <= AUTO_KIWIX_MAX_ITEMS:
            raise ValueError("Paramètres du sélecteur documentaire invalides.")
        manifest = self._read_manifest()
        existing = manifest["books"]
        used = sum(int(item.get("size_bytes", 0) or 0) for item in existing if item.get("verified") is True)
        remaining = AUTO_KIWIX_STORAGE_BYTES - used
        if remaining <= 0:
            return {"selected": [], "downloaded": [], "skipped": ["Plafond cumulatif de 2 Gio atteint."],
                    "used_bytes": used, "budget_bytes": AUTO_KIWIX_STORAGE_BYTES}
        covered = {subject for item in existing if item.get("verified") is True
                   for subject in item.get("subjects", []) if isinstance(subject, str)}
        missing = [str(x) for x in coverage.get("missing_disciplines", []) if str(x) not in covered]
        terms = {
            "mathematiques": ("math", "algèbre", "algebra", "calculus"),
            "physique": ("physics", "physique", "mechanics", "mécanique"),
            "chimie": ("chemistry", "chimie"),
            "biologie": ("biology", "biologie"),
            "anatomie_physiologie": ("anatomy", "anatomie", "physiology", "physiologie"),
            "ecologie": ("ecology", "écologie", "environment", "environnement"),
            "astronomie": ("astronomy", "astronomie", "space", "espace"),
            "geologie": ("geology", "géologie", "geologie"),
            "meteorologie_climatologie": ("meteorology", "météorologie", "climatology", "climat"),
            "geographie": ("geography", "géographie"),
            "histoire": ("history", "histoire"),
            "philosophie": ("philosophy", "philosophie"),
            "sociologie": ("sociology", "sociologie"),
            "psychologie": ("psychology", "psychologie"),
            "economie": ("economics", "économie", "economie"),
            "droit_education_civique": ("law", "droit", "civics"),
            "informatique": ("computer science", "informatique", "computing"),
            "algorithmique_programmation": ("algorithm", "algorithme", "programming", "programmation"),
            "intelligence_artificielle": ("artificial intelligence", "intelligence artificielle", "machine learning"),
            "electronique": ("electronics", "électronique", "electronique"),
            "telecommunications": ("telecommunication", "télécommunication", "network", "réseau"),
            "genie_electrique": ("electrical engineering", "génie électrique", "electricity"),
            "genie_mecanique": ("mechanical engineering", "génie mécanique"),
            "genie_civil": ("civil engineering", "génie civil"),
            "francais": ("french language", "français", "francais"),
            "anglais": ("english language", "anglais", "english grammar"),
            "litterature": ("literature", "littérature", "litterature"),
            "linguistique": ("linguistics", "linguistique"),
            "arts_musique": ("arts", "music", "musique"),
            "education_physique": ("physical education", "sport", "éducation physique"),
        }
        known_hashes = {str(item.get("sha256")) for item in existing if item.get("sha256")}
        known_titles = {re.sub(r"[^a-z0-9]+", " ", str(item.get("title", "")).casefold()).strip()
                        for item in existing}
        catalogue = self.catalogue(query=query, limit=100)
        candidates, skipped = [], []
        lang_score = {str(lang).casefold(): len(preferred_languages) - i
                      for i, lang in enumerate(preferred_languages)}
        for entry in catalogue.get("entries", []):
            title = str(entry.get("title") or "")
            title_key = re.sub(r"[^a-z0-9]+", " ", title.casefold()).strip()
            digest = str(entry.get("sha256") or "").casefold()
            if (digest and digest in known_hashes) or (title_key and title_key in known_titles):
                skipped.append("Doublon : " + title[:100])
                continue
            language = str(entry.get("language") or "").casefold()
            if language not in lang_score:
                continue
            if not re.fullmatch(r"[a-f0-9]{64}", digest) or entry.get("size_bytes") is None:
                try:
                    meta = self._fetch_checksum_metadata(str(entry.get("download_url", "")), timeout=20)
                    digest = digest or str(meta.get("sha256") or "").casefold()
                    entry["sha256"] = digest
                    if entry.get("size_bytes") is None:
                        entry["size_bytes"] = meta.get("size_bytes")
                except Exception:
                    skipped.append("Métadonnées SHA/taille absentes : " + title[:100])
                    continue
            try:
                size = int(entry.get("size_bytes"))
            except (TypeError, ValueError):
                continue
            if size <= 0 or size > remaining or not re.fullmatch(r"[a-f0-9]{64}", digest):
                continue
            searchable = " ".join((title, str(entry.get("description", "")),
                                   str(entry.get("author", "")))).casefold()
            subjects = [subject for subject in missing
                        if any(term.casefold() in searchable for term in terms.get(subject, (subject,)))]
            if not subjects:
                continue
            description = str(entry.get("description") or "").strip()
            author = str(entry.get("author") or "").strip()
            score = 100 * len(subjects) + 5 * lang_score.get(language, 0)
            score += 12 if size <= 128 * 1024 * 1024 else (6 if size <= 512 * 1024 * 1024 else 0)
            score += 8 if len(description) >= 120 else (3 if description else 0)
            score += 4 if author else 0
            score += 2 if len(title.split()) >= 3 else 0
            candidates.append((score, size, entry, subjects))
        candidates.sort(key=lambda row: (-row[0], row[1], str(row[2].get("title", "")).casefold()))
        selected, covered_now = [], set(covered)
        for _score, size, entry, subjects in candidates:
            useful = [subject for subject in subjects if subject not in covered_now]
            if not useful or len(selected) >= int(max_items) or size > remaining:
                continue
            selected.append({"entry": entry, "subjects": useful})
            covered_now.update(useful)
            remaining -= size
        downloaded = []
        for choice in selected:
            entry = choice["entry"]
            try:
                result = self.download(
                    entry, policy_approved=True,
                    max_bytes=AUTO_KIWIX_STORAGE_BYTES,
                    storage_budget_bytes=AUTO_KIWIX_STORAGE_BYTES,
                    selected_subjects=choice["subjects"],
                )
                downloaded.append({**result, "selected_subjects": choice["subjects"]})
            except Exception as exc:
                skipped.append(str(entry.get("title", "Ressource"))[:100] + " : " + type(exc).__name__)
        refreshed = self._read_manifest()
        final_used = sum(int(item.get("size_bytes", 0) or 0)
                         for item in refreshed["books"] if item.get("verified") is True)
        return {
            "selected": [{"title": row["entry"].get("title", ""), "subjects": row["subjects"],
                          "size_bytes": row["entry"].get("size_bytes")} for row in selected],
            "downloaded": downloaded, "skipped": skipped[:40],
            "used_bytes": final_used, "budget_bytes": AUTO_KIWIX_STORAGE_BYTES,
            "sequential": True, "automatic_selection": True,
        }

    def open_book(self, sha256: str) -> dict:
        """Deprecated compatibility stub: acquisition catalogues never launch a Kiwix server."""
        raise RuntimeError(
            "La lecture est désormais assurée par OrionKiwixNativeLibrary (libzim), "
            "sans kiwix-serve."
        )

    def close_reader(self) -> None:
        process = self._reader_process
        self._reader_process = None
        self._reader_port = None
        self._reader_sha256 = None
        if process is None or process.poll() is not None:
            return
        process.terminate()
        try:
            process.wait(timeout=2)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait(timeout=2)

    def reader_status(self) -> dict:
        return {
            "binary_available": False,
            "running": False,
            "url": None,
            "sha256": None,
            "requires_kiwix_server": False,
            "reader": "native-libzim",
        }

    def status(self) -> dict:
        try:
            manifest = self._read_manifest()
            books = []
            for item in manifest["books"]:
                path = Path(item.get("local_path", ""))
                available = path.is_file() and not path.is_symlink()
                books.append({**item, "offline_available": available})
            used_bytes = sum(
                int(item.get("size_bytes", 0) or 0)
                for item in books if item.get("verified") is True
            )
            subjects_covered = sorted({
                subject for item in books if item.get("verified") is True and item.get("offline_available") is True
                for subject in item.get("subjects", []) if isinstance(subject, str)
            })
            return {
                "available": True, "registered": len(books),
                "verified": sum(1 for item in books if item.get("verified")),
                "used_bytes": used_bytes,
                "automatic_storage_budget_bytes": AUTO_KIWIX_STORAGE_BYTES,
                "automatic_storage_remaining_bytes": max(0, AUTO_KIWIX_STORAGE_BYTES - used_bytes),
                "subjects_covered": subjects_covered,
                "books": books, "reader": self.reader_status(),
            }
        except Exception:
            return {
                "available": False, "registered": 0, "verified": 0,
                "books": [], "reader": self.reader_status(),
                "error": "kiwix_manifest_unavailable",
            }


class UnavailableKiwixCatalog:
    """Non-fatal fallback: an unavailable optional Kiwix store never blocks CORE."""

    def __init__(self, reason: str = "kiwix_storage_unavailable"):
        self.reason = str(reason)[:80]

    def catalogue(self, *args, **kwargs):
        raise RuntimeError("Catalogue Kiwix indisponible.")

    def download(self, *args, **kwargs):
        raise RuntimeError("Bibliothèque Kiwix indisponible.")

    def open_book(self, *args, **kwargs):
        raise RuntimeError("Lecteur Kiwix indisponible.")

    def close_reader(self):
        return None

    def reader_status(self):
        return {"binary_available": False, "running": False, "url": None, "sha256": None, "requires_kiwix_server": False}

    def status(self):
        return {
            "available": False, "registered": 0, "verified": 0, "used_bytes": 0,
            "automatic_storage_budget_bytes": AUTO_KIWIX_STORAGE_BYTES,
            "automatic_storage_remaining_bytes": AUTO_KIWIX_STORAGE_BYTES,
            "subjects_covered": [], "books": [], "reader": self.reader_status(), "error": self.reason,
        }
