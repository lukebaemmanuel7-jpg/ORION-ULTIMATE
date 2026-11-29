"""Evidence quality and freshness heuristics for ORION web research.

These signals do not establish truth; they help the UI communicate uncertainty.
"""
from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from urllib.parse import urlsplit\nfrom datetime import datetime, timezone\nfrom email.utils import parsedate_to_datetime


class EvidenceLevel(str, Enum):
    INSUFFICIENT = "insufficient"
    SINGLE_DOMAIN = "single_domain"
    MULTIPLE_DOMAINS = "multiple_domains"


class Freshness(str, Enum):
    CURRENT_ENOUGH = "current_enough"
    STALE = "stale"
    UNDATED = "undated"
    MIXED = "mixed"\n    UNKNOWN = "unknown"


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
    dated_count = 0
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
        parsed = _parse_publication_time(published)
        if parsed is not None:
            dates.append(parsed)
            dated_count += 1
    newest = max(dates) if dates else None
    future = any(value > now_epoch_seconds + 300 for value in dates)
    stale_count = sum(now_epoch_seconds - value > age_limit for value in dates)
    current_count = len(dates) - stale_count
    if not bounded:
        freshness = Freshness.UNKNOWN
    elif future:
        freshness = Freshness.UNKNOWN
    elif not dates:
        freshness = Freshness.UNDATED
    elif dated_count < len(bounded) or (stale_count and current_count):
        freshness = Freshness.MIXED
    elif stale_count == len(dates):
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
    elif freshness == Freshness.MIXED:
        warnings.append("Les sources ont des dates de fraîcheur mélangées ou certaines dates sont absentes.")
    elif freshness == Freshness.UNKNOWN:
        warnings.append("La fraîcheur des sources ne peut pas être déterminée.")
    return EvidenceAssessment(level, len(hosts), len(providers), len(bounded),
                              freshness, newest, tuple(warnings))



def _parse_publication_time(value) -> float | None:
    """Accept epoch seconds/milliseconds and common ISO/RFC publication dates."""
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, (int, float)):
        if value < 0:
            return None
        return float(value / 1000 if value > 100_000_000_000 else value)
    if not isinstance(value, str):
        return None
    candidate = value.strip()
    if not candidate or len(candidate) > 100:
        return None
    try:
        parsed = datetime.fromisoformat(candidate.replace("Z", "+00:00"))
    except ValueError:
        try:
            parsed = parsedate_to_datetime(candidate)
        except (TypeError, ValueError, OverflowError):
            return None
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=timezone.utc)
    return parsed.timestamp()
