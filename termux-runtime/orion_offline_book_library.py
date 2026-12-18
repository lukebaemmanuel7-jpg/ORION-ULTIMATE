"""Offline book-library coverage and explicit, integrity-checked acquisition for ORION."""
from __future__ import annotations

import hashlib
import http.client
import ipaddress
import json
import os
import re
import socket
import ssl
import tempfile
from pathlib import Path
from urllib.parse import urlsplit

from orion_knowledge_library import MAX_KNOWLEDGE_FILE_BYTES, OrionKnowledgeLibrary

# Coverage targets: one complete, locally usable reference book per discipline.
REQUIRED_DISCIPLINES = {
    "mathematiques": "Sciences exactes",
    "physique": "Sciences exactes",
    "chimie": "Sciences exactes",
    "biologie": "Sciences du vivant",
    "anatomie_physiologie": "Sciences du vivant",
    "ecologie": "Sciences du vivant",
    "astronomie": "Sciences de la Terre et de l'Univers",
    "geologie": "Sciences de la Terre et de l'Univers",
    "meteorologie_climatologie": "Sciences de la Terre et de l'Univers",
    "geographie": "Sciences humaines",
    "histoire": "Sciences humaines",
    "philosophie": "Sciences humaines",
    "sociologie": "Sciences humaines",
    "psychologie": "Sciences humaines",
    "economie": "Sciences humaines",
    "droit_education_civique": "Sciences humaines",
    "informatique": "Technologies",
    "algorithmique_programmation": "Technologies",
    "intelligence_artificielle": "Technologies",
    "electronique": "Ingenierie",
    "telecommunications": "Ingenierie",
    "genie_electrique": "Ingenierie",
    "genie_mecanique": "Ingenierie",
    "genie_civil": "Ingenierie",
    "francais": "Langues et litterature",
    "anglais": "Langues et litterature",
    "litterature": "Langues et litterature",
    "linguistique": "Langues et litterature",
    "arts_musique": "Arts",
    "education_physique": "Education",
}

MAX_BOOK_BYTES = MAX_KNOWLEDGE_FILE_BYTES
ALLOWED_BOOK_FORMATS = {".pdf", ".epub"}


class _PinnedHTTPSConnection(http.client.HTTPSConnection):
    """HTTPS connection pinned to a previously validated public IP.

    TLS certificate validation and SNI still use the original hostname; only
    TCP destination resolution is pinned, preventing a second DNS lookup.
    """

    def __init__(self, hostname: str, address: str, timeout: int):
        super().__init__(hostname, port=443, timeout=timeout, context=ssl.create_default_context())
        self._pinned_address = address

    def connect(self):
        sock = socket.create_connection((self._pinned_address, self.port), self.timeout)
        try:
            self.sock = self._context.wrap_socket(sock, server_hostname=self.host)
        except BaseException:
            sock.close()
            raise


class OrionOfflineBookLibrary:
    """Maintains a subject coverage register and acquires books only after consent."""

    def __init__(self, library: OrionKnowledgeLibrary):
        self.library = library
        self.books_dir = library._category_dir("books")
        self.manifest_path = self.books_dir / "catalog.json"
        self._ensure_manifest()
        self._read_manifest()

    def _ensure_manifest(self):
        if self.manifest_path.is_symlink():
            raise ValueError("Catalogue de livres non sûr.")
        if not self.manifest_path.exists():
            self._write_manifest({"schema": "ORION-OFFLINE-BOOKS-V1", "books": []})

    def _read_manifest(self):
        if self.manifest_path.is_symlink() or not self.manifest_path.is_file():
            raise ValueError("Catalogue de livres non régulier.")
        raw = self.library._read_regular_file(self.manifest_path, 16 * 1024 * 1024)
        data = json.loads(raw.decode("utf-8"))
        if not isinstance(data, dict):
            raise ValueError("Catalogue de livres invalide.")
        books = data.get("books")
        if (data.get("schema") != "ORION-OFFLINE-BOOKS-V1"
                or not isinstance(books, list) or len(books) > 20_000):
            raise ValueError("Catalogue de livres invalide.")
        for item in books:
            if (not isinstance(item, dict)
                    or not isinstance(item.get("subject"), str)
                    or item.get("subject") not in REQUIRED_DISCIPLINES
                    or not isinstance(item.get("sha256"), str)
                    or not re.fullmatch(r"[a-f0-9]{64}", item["sha256"])
                    or not isinstance(item.get("local_path"), str)
                    or type(item.get("size_bytes")) is not int
                    or not 0 <= item["size_bytes"] <= MAX_BOOK_BYTES):
                raise ValueError("Entrée de catalogue de livres invalide.")
        return data

    def _write_manifest(self, data):
        encoded = (json.dumps(data, ensure_ascii=False, sort_keys=True, indent=2) + "\n").encode()
        if len(encoded) > 16 * 1024 * 1024:
            raise ValueError("Catalogue de livres supérieur à 16 Mio.")
        fd, tmp = tempfile.mkstemp(prefix=".orion-books-", dir=self.books_dir)
        try:
            os.fchmod(fd, 0o600)
            with os.fdopen(fd, "wb") as stream:
                stream.write(encoded)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(tmp, self.manifest_path)
            os.chmod(self.manifest_path, 0o600)
        finally:
            if os.path.exists(tmp):
                os.unlink(tmp)

    @staticmethod
    def _validate_book(raw: bytes, filename: str):
        suffix = Path(filename).suffix.casefold()
        if suffix not in ALLOWED_BOOK_FORMATS:
            raise ValueError("Seuls les livres PDF et EPUB complets sont acceptés.")
        if not raw or len(raw) > MAX_BOOK_BYTES:
            raise ValueError("Livre vide ou taille maximale dépassée.")
        if suffix == ".pdf" and not raw.startswith(b"%PDF-"):
            raise ValueError("Signature PDF invalide.")
        if suffix == ".epub" and b"mimetype" not in raw[:4096]:
            raise ValueError("Conteneur EPUB invalide.")
        return suffix

    @staticmethod
    def _validate_public_https_url(url: str, allowed_domains: tuple[str, ...]):
        parsed = urlsplit(str(url))
        host = (parsed.hostname or "").casefold().rstrip(".")
        if (parsed.scheme != "https" or not host or parsed.username or parsed.password
                or parsed.port not in (None, 443) or parsed.fragment):
            raise ValueError("La ressource doit utiliser une URL HTTPS publique valide.")
        allowed = tuple(str(d).casefold().lstrip(".").rstrip(".") for d in allowed_domains)
        if not allowed or not any(host == d or host.endswith("." + d) for d in allowed):
            raise PermissionError("Le domaine de téléchargement n'est pas dans la liste approuvée.")
        try:
            addresses = {item[4][0] for item in socket.getaddrinfo(host, 443, type=socket.SOCK_STREAM)}
            if not addresses or any(not ipaddress.ip_address(addr).is_global for addr in addresses):
                raise PermissionError("Adresse réseau non publique refusée.")
        except PermissionError:
            raise
        except OSError:
            raise OSError("Le domaine de la ressource est inaccessible.") from None
        return host, tuple(sorted(addresses))

    def coverage(self, *, verify_hashes: bool = True):
        manifest = self._read_manifest()
        counts = {key: 0 for key in REQUIRED_DISCIPLINES}
        books_root = self.books_dir.resolve(strict=True)
        for item in manifest["books"]:
            if not isinstance(item, dict):
                continue
            subject = item.get("subject")
            digest = item.get("sha256")
            declared_size = item.get("size_bytes")
            local_path = item.get("local_path")
            if (subject not in counts or item.get("verified") is not True
                    or not isinstance(digest, str)
                    or not re.fullmatch(r"[a-f0-9]{64}", digest)
                    or not isinstance(local_path, str) or not local_path
                    or type(declared_size) is not int or not 0 <= declared_size <= MAX_BOOK_BYTES):
                continue
            local = Path(local_path)
            try:
                if local.is_symlink() or not local.is_file():
                    continue
                resolved = local.resolve(strict=True)
                if not resolved.is_relative_to(books_root):
                    continue
                if resolved.stat().st_size != declared_size:
                    continue
                if verify_hashes:
                    raw = self.library._read_regular_file(resolved, MAX_BOOK_BYTES)
                    if len(raw) != declared_size or hashlib.sha256(raw).hexdigest() != digest:
                        continue
            except (OSError, ValueError, RuntimeError):
                continue
            counts[subject] += 1
        gaps = [key for key, count in counts.items() if count < 1]
        return {
            "target_per_discipline": 1,
            "required_disciplines": len(counts),
            "covered_disciplines": len(counts) - len(gaps),
            "missing_disciplines": gaps,
            "complete": verify_hashes and not gaps,
            "integrity_verified": bool(verify_hashes),
            "verification_scope": "sha256" if verify_hashes else "catalogue_and_file_metadata_only",
            "books_registered": len(manifest["books"]),
        }

    def import_book(self, filename: str, raw: bytes, *, subject: str, title: str,
                    author: str, source_url: str, license_name: str,
                    user_approved: bool = False):
        if not user_approved:
            raise PermissionError("Autorisation explicite requise avant l'import du livre.")
        if subject not in REQUIRED_DISCIPLINES:
            raise ValueError("Discipline absente du référentiel de couverture.")
        if not all(str(value).strip() for value in (title, author, source_url, license_name)):
            raise ValueError("Titre, auteur, source et licence sont obligatoires.")
        self._validate_book(raw, filename)
        digest = hashlib.sha256(raw).hexdigest()
        manifest = self._read_manifest()
        manifest_before = self.library._read_regular_file(
            self.manifest_path, 16 * 1024 * 1024
        )
        sidecar = self.library.metadata / f"{digest}.json"
        sidecar_existed = sidecar.exists()
        imported = self.library.import_knowledge_bytes(
            filename, raw, category="books", provenance="user_approved_offline_book"
        )
        entry = {
            "title": str(title)[:240], "author": str(author)[:160],
            "subject": subject, "discipline_group": REQUIRED_DISCIPLINES[subject],
            "source_url": str(source_url)[:2048], "license": str(license_name)[:160],
            "sha256": digest, "size_bytes": len(raw),
            "local_path": imported["path"], "format": Path(filename).suffix[1:].lower(),
            "verified": True, "offline_available": True,
        }
        manifest["books"] = [
            item for item in manifest["books"] if item.get("sha256") != digest
        ] + [entry]
        try:
            self._write_manifest(manifest)
        except Exception as failure:
            rollback_errors = []
            try:
                self.library._atomic_write(self.manifest_path, manifest_before)
            except Exception as rollback_error:
                rollback_errors.append(type(rollback_error).__name__)
            if not imported.get("duplicate", False):
                document = Path(imported["path"])
                try:
                    if (document.is_file() and not document.is_symlink()
                            and document.resolve(strict=True).is_relative_to(self.books_dir.resolve())):
                        document.unlink()
                except Exception as rollback_error:
                    rollback_errors.append(type(rollback_error).__name__)
            if not sidecar_existed:
                try:
                    if sidecar.is_file() and not sidecar.is_symlink():
                        sidecar.unlink()
                except Exception as rollback_error:
                    rollback_errors.append(type(rollback_error).__name__)
            if rollback_errors:
                raise RuntimeError(
                    "Import de livre échoué et rollback incomplet : "
                    + ", ".join(rollback_errors[:8])
                ) from failure
            raise
        return {**imported, "subject": subject, "verified": True, "offline_available": True}

    def download_book(self, *, url: str, allowed_domains: tuple[str, ...],
                      expected_sha256: str, filename: str, subject: str,
                      title: str, author: str, license_name: str,
                      user_approved: bool = False, timeout: int = 20):
        if not user_approved:
            raise PermissionError("ORION doit présenter la ressource et obtenir ton accord avant tout téléchargement.")
        if not re.fullmatch(r"[a-f0-9]{64}", str(expected_sha256)):
            raise ValueError("Une empreinte SHA-256 publiée et vérifiable est obligatoire.")
        host, addresses = self._validate_public_https_url(url, allowed_domains)
        if not 1 <= int(timeout) <= 60:
            raise ValueError("Délai de téléchargement hors limites.")
        parsed = urlsplit(url)
        target = parsed.path or "/"
        if parsed.query:
            target += "?" + parsed.query
        # Use the exact address validated above. Never let urllib perform a
        # second DNS resolution after the public-address check.
        connection = _PinnedHTTPSConnection(host, addresses[0], int(timeout))
        try:
            connection.request(
                "GET", target,
                headers={"User-Agent": "ORION-Offline-Library/1.0", "Connection": "close"},
            )
            response = connection.getresponse()
            if response.status != 200:
                raise OSError("Téléchargement refusé par le serveur.")
            declared = response.getheader("Content-Length")
            if declared and (not declared.isdigit() or int(declared) > MAX_BOOK_BYTES):
                raise ValueError("Taille annoncée supérieure à la limite autorisée.")
            chunks, total = [], 0
            while True:
                part = response.read(min(1024 * 1024, MAX_BOOK_BYTES + 1 - total))
                if not part:
                    break
                chunks.append(part)
                total += len(part)
                if total > MAX_BOOK_BYTES:
                    raise ValueError("Livre supérieur à la limite de stockage.")
        finally:
            connection.close()
        raw = b"".join(chunks)
        if hashlib.sha256(raw).hexdigest() != expected_sha256:
            raise ValueError("Empreinte SHA-256 incorrecte : livre rejeté.")
        return self.import_book(
            filename, raw, subject=subject, title=title, author=author,
            source_url=url, license_name=license_name, user_approved=True,
        )
