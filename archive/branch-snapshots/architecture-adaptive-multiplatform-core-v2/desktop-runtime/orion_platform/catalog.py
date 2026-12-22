from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
import math
import re
from urllib.parse import urlsplit
from typing import Iterable

from .capabilities import CapabilityProfile
from .policy import ModelLoadDecision, assess_model_load


class ModelTask(str, Enum):
    GENERAL_CHAT = "general_chat"
    REASONING = "reasoning"
    CODING = "coding"
    TRANSLATION = "translation"
    SUMMARIZATION = "summarization"
    VISION = "vision"
    AUDIO = "audio"
    EMBEDDINGS = "embeddings"


class ModelIntegrity(str, Enum):
    UNVERIFIED = "unverified"
    HEADER_VALIDATED = "header_validated"
    CHECKSUM_VERIFIED = "checksum_verified"


@dataclass(frozen=True)
class ModelCatalogEntry:
    model_id: str
    display_name: str
    family: str
    parameter_count_billions: float
    quantization: str
    file_name: str
    file_bytes: int
    max_context_tokens: int
    recommended_min_ram_bytes: int
    supported_platforms: frozenset[str]
    supported_architectures: frozenset[str]
    runtime_backend: str
    tasks: frozenset[ModelTask]
    quality_rank: int
    license_id: str
    source_uri: str
    installed: bool
    integrity: ModelIntegrity
    sha256: str | None = None

    def __post_init__(self) -> None:
        if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{1,79}", self.model_id):
            raise ValueError("Identifiant de modèle invalide.")
        if not self.display_name.strip() or not self.family.strip():
            raise ValueError("Nom et famille du modèle obligatoires.")
        if not math.isfinite(self.parameter_count_billions) or self.parameter_count_billions <= 0:
            raise ValueError("Nombre de paramètres invalide.")
        if not self.quantization.strip():
            raise ValueError("Quantification inconnue.")
        if (
            not self.file_name.strip()
            or self.file_name in {".", ".."}
            or "/" in self.file_name
            or "\\" in self.file_name
        ):
            raise ValueError("Le nom du fichier doit être un nom simple, sans chemin.")
        if self.file_bytes < 8:
            raise ValueError("Taille de modèle invalide.")
        if not 256 <= self.max_context_tokens <= 131072:
            raise ValueError("Contexte maximal hors limites.")
        if self.recommended_min_ram_bytes < 0:
            raise ValueError("RAM recommandée invalide.")
        if not self.supported_platforms or not self.supported_architectures:
            raise ValueError("Plateformes et architectures obligatoires.")
        if not self.runtime_backend.strip() or not self.tasks:
            raise ValueError("Backend et spécialités obligatoires.")
        parsed = urlsplit(self.source_uri)
        if not self.license_id.strip() or parsed.scheme != "https" or not parsed.netloc:
            raise ValueError("Licence et provenance HTTPS obligatoires.")
        if self.sha256 is not None and not re.fullmatch(r"[a-fA-F0-9]{64}", self.sha256):
            raise ValueError("Empreinte SHA-256 invalide.")
        if self.integrity is ModelIntegrity.CHECKSUM_VERIFIED and self.sha256 is None:
            raise ValueError("Une validation par checksum exige une empreinte SHA-256.")


@dataclass(frozen=True)
class ModelCatalogSelection:
    entry: ModelCatalogEntry | None
    assessment: ModelLoadDecision | None
    reason: str


class ModelCatalog:
    """Catalogue sans téléchargement, installation, suppression ou accès réseau."""

    def __init__(self, entries: Iterable[ModelCatalogEntry] = ()) -> None:
        materialized = tuple(entries)
        ids = [entry.model_id for entry in materialized]
        if len(ids) != len(set(ids)):
            raise ValueError("Identifiants de modèles dupliqués.")
        self._entries = {entry.model_id: entry for entry in materialized}

    def all(self) -> tuple[ModelCatalogEntry, ...]:
        return tuple(self._entries[key] for key in sorted(self._entries))

    def find(self, model_id: str) -> ModelCatalogEntry | None:
        return self._entries.get(model_id)

    def select(
        self,
        profile: CapabilityProfile,
        task: ModelTask,
        context_tokens: int,
        runtime_backend: str,
    ) -> ModelCatalogSelection:
        if not 256 <= context_tokens <= 131072:
            raise ValueError("Contexte demandé hors limites.")
        if not runtime_backend.strip():
            raise ValueError("Backend d'exécution obligatoire.")

        platform = profile.os_name.strip().lower()
        architecture = profile.machine.strip().lower()
        backend = runtime_backend.strip().lower()
        eligible = [
            entry for entry in self._entries.values()
            if entry.installed
            and entry.integrity is not ModelIntegrity.UNVERIFIED
            and task in entry.tasks
            and context_tokens <= entry.max_context_tokens
            and entry.runtime_backend.lower() == backend
            and any(value.lower() in {platform, "any"} for value in entry.supported_platforms)
            and any(value.lower() in {architecture, "any"} for value in entry.supported_architectures)
            and (
                entry.recommended_min_ram_bytes == 0
                or (
                    profile.total_memory_bytes > 0
                    and profile.total_memory_bytes >= entry.recommended_min_ram_bytes
                )
            )
        ]
        if not eligible:
            return ModelCatalogSelection(
                None, None,
                "Aucun modèle installé, validé et compatible avec la tâche, la plateforme, l'architecture et le backend.",
            )

        assessed = [
            (entry, assess_model_load(profile, entry.file_bytes, context_tokens))
            for entry in eligible
        ]
        viable = [(entry, decision) for entry, decision in assessed if decision.allowed]
        if not viable:
            best_failure = max(assessed, key=lambda pair: pair[0].quality_rank)[1]
            return ModelCatalogSelection(None, best_failure, best_failure.reason)

        selected, decision = sorted(
            viable,
            key=lambda pair: (-pair[0].quality_rank, pair[1].estimated_required_bytes),
        )[0]
        return ModelCatalogSelection(
            selected, decision,
            "Modèle sélectionné selon la spécialité, la compatibilité et le budget de ressources.",
        )
