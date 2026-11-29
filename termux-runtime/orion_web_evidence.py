"""Evidence quality and freshness heuristics for ORION web research.

These signals do not establish truth; they help the UI communicate uncertainty.
"""
from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from urllib.parse import urlsplit


class EvidenceLevel(str, Enum):
    INSUFFICIENT = "insufficient"
    SINGLE_DOMAIN = "single_domain"
    MULTIPLE_DOMAINS = "multiple_domains"


class Freshness(str, Enum):
    CURRENT_ENOUGH = "current_enough"
    STALE = "stale"
    UNDATED = "undated"
    UNKNOWN = "unknown"


@dataclass(frozen=True)
class EvidenceAssessment:
    level: EvidenceLevel
    distinct_hosts: int
    distinct_providers: int
    result_count: int
    freshness: Freshness
    newest_publication: float | None
    warnings: tuple[str, ...]


def max_age_for(query: str) -> float:
    tokens = set(query.casefold().replace("'", " ").split())
    if tokens & {"today", "aujourd", "breaking", "urgent", "cours", "prix", "weather", "meteo", "météo"}:
        return 24 * 60 * 60
    if tokens & {"latest", "dernier", "derniere", "recent", "actualité", "actualites", "news", "version"}:
        return 7 * 24 * 60 * 60
    return 365 * 24 * 60 * 60


def assess_evidence(query: str, results, now_epoch_seconds: float,
                    max_age_seconds: float | None = None) -> EvidenceAssessment:
    if now_epoch_seconds < 0:
        raise ValueError("Invalid current time.")
    age_limit = max_age_for(query) if max_age_seconds is None else max_age_seconds
    if age_limit <= 0:
        raise ValueError("Invalid freshness window.")
    bounded = list(results)[:20]
    hosts = set()
    providers = set()
    dates = []
    for result in bounded:
        try:
            host = (urlsplit(result.canonical_url).hostname or "").casefold()
            if host:
                hosts.add(host)
        except (ValueError, AttributeError):
            pass
        provider = str(getattr(result, "provider_id", "")).strip().casefold()
        if provider:
            providers.add(provider)
        published = getattr(result, "published_at", None)
        if isinstance(published, (int, float)) and published >= 0:
            dates.append(float(published))
    newest = max(dates) if dates else None
    if not bounded:
        freshness = Freshness.UNKNOWN
    elif newest is None:
        freshness = Freshness.UNDATED
    elif newest > now_epoch_seconds + 300:
        freshness = Freshness.UNKNOWN
    elif now_epoch_seconds - newest > age_limit:
        freshness = Freshness.STALE
    else:
        freshness = Freshness.CURRENT_ENOUGH
    level = (EvidenceLevel.MULTIPLE_DOMAINS if len(hosts) >= 2 else
             EvidenceLevel.SINGLE_DOMAIN if hosts else EvidenceLevel.INSUFFICIENT)
    warnings = []
    if not bounded:
        warnings.append("Aucune source exploitable.")
    if bounded and len(hosts) < 2:
        warnings.append("Une seule origine de domaine : corroboration insuffisante.")
    if bounded and len(providers) < 2:
        warnings.append("Les résultats ne proviennent pas de plusieurs fournisseurs indépendants.")
    if freshness == Freshness.UNDATED:
        warnings.append("Date de publication non disponible : fraîcheur non vérifiable.")
    elif freshness == Freshness.STALE:
        warnings.append("Les publications disponibles dépassent la fenêtre de fraîcheur demandée.")
    elif freshness == Freshness.UNKNOWN:
        warnings.append("La fraîcheur des sources ne peut pas être déterminée.")
    return EvidenceAssessment(level, len(hosts), len(providers), len(bounded),
                              freshness, newest, tuple(warnings))
