"""Safe high-level integration for ORION's portable Termux memory repository.

This module intentionally does not modify the historical SQLite database or
reference/termux_3.0.1/brain.py. A runtime can opt into this service and migrate
records later through an explicit, reviewed import plan.
"""
from __future__ import annotations

import re
import hashlib
import hmac
import math
import unicodedata
import time
import uuid
from pathlib import Path
from typing import Iterable

from orion_memory import MemoryRecord, PortableMemoryRepository, make_record


class OrionMemoryService:
    def __init__(self, root: str | Path, *, personal_memory_enabled: bool = False,
                 conversation_memory_enabled: bool = False,
                 knowledge_auto_save_enabled: bool = False, memory_cipher=None):
        self.memory_cipher = memory_cipher
        # Never fall back to a plaintext repository when encryption is absent.
        self._repository: PortableMemoryRepository | None = (
            memory_cipher.repository(root) if memory_cipher is not None else None
        )
        self.personal_memory_enabled = bool(personal_memory_enabled)
        self.conversation_memory_enabled = bool(conversation_memory_enabled)
        self.knowledge_auto_save_enabled = bool(knowledge_auto_save_enabled)

    def _storage_ready(self) -> bool:
        if self.memory_cipher is None or self._repository is None:
            return False
        try:
            return self.memory_cipher.encryption_report(self._repository).get("fully_encrypted") is True
        except Exception:
            return False

    @staticmethod
    def _tokens(value: str) -> set[str]:
        normalized = unicodedata.normalize("NFD", value.lower())
        normalized = "".join(ch for ch in normalized if unicodedata.category(ch) != "Mn")
        return {token for token in re.split(r"[^a-z0-9]+", normalized) if len(token) >= 2}

    def remember_explicit_personal(self, fact: str, *, explicitly_requested: bool) -> bool:
        """Personal data is rejected unless both explicit intent and setting are true."""
        if not explicitly_requested or not self.personal_memory_enabled or not self._storage_ready():
            return False
        clean = fact.strip()
        if not clean:
            return False
        record = make_record(
            "PERSONAL", "user_fact", clean[:300], clean[:10_000],
            source="orion://explicit-user-request",
            tags=("explicit", "personal", "user"), importance=85,
            now_epoch_ms=max(0, int(time.time() * 1000))
        )
        return self._repository.upsert(record)

    def remember_web_research(self, result, *, explicitly_selected: bool) -> bool:
        """Save a provenance-bound result only after selection or explicit auto-save opt-in."""
        from orion_web_research import _clean, canonicalize_url, may_save_knowledge

        if not self._storage_ready():
            return False
        relevance = getattr(result, "relevance", 0.0)
        if isinstance(relevance, bool) or not isinstance(relevance, (int, float)) or not math.isfinite(relevance):
            return False
        if not may_save_knowledge(relevance, explicitly_selected, self.knowledge_auto_save_enabled):
            return False
        canonical = canonicalize_url(getattr(result, "canonical_url", ""))
        title = _clean(getattr(result, "title", ""), 240)
        snippet = _clean(getattr(result, "snippet", ""), 1200)
        provider = _clean(getattr(result, "provider_id", ""), 48)
        fingerprint = str(getattr(result, "fingerprint", ""))
        collected_at = getattr(result, "collected_at", None)
        if (not canonical or len(canonical) > 1_000 or not title or not snippet or not provider or
                not re.fullmatch(r"[a-f0-9]{64}", fingerprint) or
                not isinstance(collected_at, (int, float)) or
                not math.isfinite(collected_at) or collected_at < 0):
            return False
        expected = hashlib.sha256((title.casefold() + "\n" + snippet.casefold()).encode("utf-8")).hexdigest()
        if not hmac.compare_digest(expected, fingerprint):
            return False
        published = _clean(getattr(result, "published_at", "") or "", 100)
        content = (
            snippet + "\n\nSource : " + canonical +
            "\nFournisseur : " + provider +
            "\nEmpreinte : " + fingerprint +
            "\nCollecté (epoch) : " + str(int(collected_at)) +
            ("\nPublié le : " + published if published else "")
        )[:10_000]
        record = make_record(
            "KNOWLEDGE", "web_research", title, content,
            source=canonical, tags=("web", "research", provider),
            importance=max(35, min(85, int(35 + 50 * float(relevance)))),
            now_epoch_ms=max(0, int(time.time() * 1000))
        )
        return self._repository.upsert(record)


    def remember_document_chunk(self, file_name: str, language: str, chunk, *,
                                explicitly_selected: bool) -> bool:
        """Store one selected document chunk with a verifiable content fingerprint."""
        if not explicitly_selected or not self._storage_ready():
            return False
        name = re.sub(r"[^\w. -]", "_", Path(str(file_name).replace(chr(92), "/")).name)[:120].strip()
        text = str(getattr(chunk, "text", "")).strip()
        fingerprint = str(getattr(chunk, "fingerprint", ""))
        chunk_id = str(getattr(chunk, "id", ""))
        chunk_index = getattr(chunk, "index", None)
        if (not name or not text or len(text) > 8_000 or
                not isinstance(chunk_index, int) or isinstance(chunk_index, bool) or chunk_index < 0 or
                not re.fullmatch(r"[a-f0-9]{64}", fingerprint) or
                not hmac.compare_digest(hashlib.sha256(text.encode("utf-8")).hexdigest(), fingerprint) or
                chunk_id != hashlib.sha256(f"{chunk_index}:{fingerprint}".encode("utf-8")).hexdigest()[:32] or
                language not in {"fr", "en", "mixed", "unknown"}):
            return False
        record = make_record(
            "DOCUMENT", "document_chunk", f"{name} — extrait {int(getattr(chunk, 'index', 0)) + 1}",
            text, source="orion://document/" + fingerprint,
            tags=("document", "imported", language), importance=60,
            now_epoch_ms=max(0, int(time.time() * 1000))
        )
        return self._repository.upsert(record)

    def remember_knowledge_note(self, title: str, content: str, *, source: str,
                                category: str = "conversation_knowledge",
                                explicitly_approved: bool = False) -> bool:
        """Save a selected knowledge item, never an unreviewed raw conversation."""
        if not explicitly_approved or not self._storage_ready():
            return False
        clean_title = str(title).strip()[:300]
        clean_content = str(content).strip()[:10_000]
        clean_source = str(source).strip()[:1_000]
        clean_category = re.sub(r"[^a-z0-9_.-]", "_", str(category).casefold())[:50]
        if not clean_title or not clean_content or not clean_source or not clean_category:
            return False
        record = make_record(
            "KNOWLEDGE", clean_category, clean_title, clean_content,
            source=clean_source, tags=("knowledge", "approved", "conversation"),
            importance=70, now_epoch_ms=max(0, int(time.time() * 1000)),
        )
        return self._repository.upsert(record)

    def remember_calculation(
        self, expression: str, result: str, *, method: str = "local_deterministic",
        explicitly_approved: bool = False,
    ) -> bool:
        """Persist only after explicit approval or a separate knowledge auto-save opt-in."""
        if not self._storage_ready() or not (explicitly_approved or self.knowledge_auto_save_enabled):
            return False
        clean_expression = str(expression).strip()[:300]
        clean_result = str(result).strip()[:300]
        clean_method = re.sub(r"[^a-z0-9_.-]", "_", str(method).casefold())[:48]
        if not clean_expression or not clean_result or not clean_method:
            return False
        content = (
            "Expression : " + clean_expression + "\nRésultat : " + clean_result
            + "\nMéthode : " + clean_method
            + "\nStatut : calcul déterministe local"
        )
        record = make_record(
            "KNOWLEDGE", "calculation", clean_expression, content,
            source="orion://calculator/" + clean_method,
            tags=("calculation", "deterministic", "local"), importance=75,
            now_epoch_ms=max(0, int(time.time() * 1000)),
        )
        return self._repository.upsert(record)

    def save_conversation_turn(
        self, role: str, content: str, *, explicitly_requested: bool = False,
        now_epoch_ms: int | None = None,
    ) -> bool:
        if (not self.conversation_memory_enabled or not explicitly_requested or
                not self._storage_ready()):
            return False
        if role not in {"user", "assistant"}:
            return False
        clean = content.strip()
        if not clean or len(clean.encode("utf-16-be", errors="strict")) // 2 > 10_000:
            return False
        # A unique subject prevents identical repeated turns from overwriting
        # earlier history (the portable record ID is content-derived).
        turn_id = uuid.uuid4().hex
        record = make_record(
            "CONVERSATION", "conversation_turn", f"{role}:{turn_id}", clean,
            source="orion://conversation", tags=("conversation", role),
            importance=55 if role == "user" else 45,
            now_epoch_ms=max(0, now_epoch_ms if now_epoch_ms is not None else int(time.time() * 1000))
        )
        return self._repository.upsert(record)

    def recent_conversations(self, limit: int = 50) -> list[MemoryRecord]:
        if not self.conversation_memory_enabled or not self._storage_ready() or not 1 <= limit <= 200:
            return []
        records = self._repository.search(domains={"CONVERSATION"}, limit=10_000)
        # If both halves of a turn share the same millisecond timestamp,
        # keep the user's message before the assistant's response.
        records.sort(key=lambda item: (
            item.created_at_ms,
            1 if "assistant" in item.tags else 0,
            item.id,
        ))
        return records[-limit:]

    def search_context(
        self, query: str, *, limit: int = 5,
        allowed_domains: Iterable[str] = ("KNOWLEDGE", "DOCUMENT", "TASK"),
        include_personal: bool = False
    ) -> list[MemoryRecord]:
        if not self._storage_ready() or not 1 <= limit <= 20:
            return []
        domains = set(allowed_domains)
        if "PERSONAL" in domains and not (include_personal and self.personal_memory_enabled):
            domains.discard("PERSONAL")
        if "CONVERSATION" in domains and not self.conversation_memory_enabled:
            domains.discard("CONVERSATION")
        if include_personal and self.personal_memory_enabled:
            domains.add("PERSONAL")
        if not domains or not domains.issubset({"PERSONAL", "KNOWLEDGE", "CONVERSATION", "DOCUMENT", "TASK", "SYSTEM"}):
            return []
        query_tokens = self._tokens(query)
        if not query_tokens:
            return []
        # The repository is authoritative. This bounded scan is deliberately
        # independent of the optional search index, which can always be rebuilt.
        candidates = self._repository.search(domains=domains, limit=10_000)
        ranked = []
        for record in candidates:
            subject = self._tokens(record.subject)
            body = self._tokens(record.content)
            tags = self._tokens(" ".join(record.tags))
            score = sum((8 if t in subject else 0) + (5 if t in tags else 0) + (2 if t in body else 0)
                        for t in query_tokens)
            if score:
                ranked.append((score, record.importance, record.updated_at_ms, record))
        ranked.sort(key=lambda row: (-row[0], -row[1], -row[2], row[3].id))
        return [row[3] for row in ranked[:limit]]

    def backup_memory(self, *, explicitly_requested: bool = False) -> dict:
        if not explicitly_requested or not self._storage_ready():
            raise RuntimeError("Demande explicite, chiffrement et intégrité mémoire vérifiés requis avant sauvegarde.")
        return self.memory_cipher.create_backup(self._repository)

    def restore_memory_backup(
        self, backup_directory: str | Path, *, explicitly_requested: bool = False
    ) -> dict:
        if (not explicitly_requested or self.memory_cipher is None or self._repository is None or
                not self.memory_cipher.unlocked):
            raise RuntimeError("Demande explicite et coffre déverrouillé requis avant restauration.")
        result = self.memory_cipher.restore_backup(self._repository, backup_directory)
        if not self._storage_ready():
            raise RuntimeError("La restauration n'a pas passé la vérification d'intégrité chiffrée.")
        return result

    def integrity_report(self) -> dict:
        if self.memory_cipher is None or self._repository is None:
            return {"available": False, "fully_encrypted": False}
        report = self.memory_cipher.encryption_report(self._repository)
        report["repository"] = self._repository.inspect_integrity()
        report["available"] = True
        return report

    def recover_corrupt_records(self, *, explicitly_requested: bool = False) -> dict:
        if (not explicitly_requested or self.memory_cipher is None or self._repository is None or
                not self.memory_cipher.unlocked):
            return {"recovered": 0, "blocked": True}
        return self._repository.recover_corrupt_records()

    def count(self, domain: str | None = None) -> int:
        if not self._storage_ready() or self._repository is None:
            return 0
        if domain == "PERSONAL" and not self.personal_memory_enabled:
            return 0
        if domain == "CONVERSATION" and not self.conversation_memory_enabled:
            return 0
        if domain is not None:
            return self._repository.count(domain)
        visible = {"KNOWLEDGE", "DOCUMENT", "TASK", "SYSTEM"}
        if self.personal_memory_enabled:
            visible.add("PERSONAL")
        if self.conversation_memory_enabled:
            visible.add("CONVERSATION")
        return sum(self._repository.count(item) for item in visible)
