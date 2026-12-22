from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from typing import Iterable

from .capabilities import CapabilityProfile


MIB = 1024 * 1024
GIB = 1024 * MIB


class ExecutionMode(str, Enum):
    ECO = "eco"
    BALANCED = "balanced"
    PERFORMANCE = "performance"
    MAXIMUM = "maximum"


@dataclass(frozen=True)
class ModelLoadDecision:
    allowed: bool
    estimated_required_bytes: int
    safe_budget_bytes: int
    reason: str


@dataclass(frozen=True)
class NodeCandidate:
    node_id: str
    profile: CapabilityProfile
    reachable: bool
    paired: bool


@dataclass(frozen=True)
class ExecutionPlan:
    target: str
    node_id: str | None
    requires_user_approval: bool
    reason: str


def recommend_mode(profile: CapabilityProfile) -> ExecutionMode:
    if (
        profile.low_memory
        or profile.available_memory_bytes < 768 * MIB
        or profile.power_save_mode is True
        or (profile.thermal_celsius is not None and profile.thermal_celsius >= 80.0)
        or (profile.battery_percent is not None and profile.battery_percent < 18 and profile.charging is not True)
    ):
        return ExecutionMode.ECO
    if (
        profile.total_memory_bytes >= 8 * GIB
        and profile.available_memory_bytes >= 2 * GIB
        and profile.logical_cpus >= 6
        and (profile.thermal_celsius is None or profile.thermal_celsius < 75.0)
    ):
        return ExecutionMode.PERFORMANCE
    return ExecutionMode.BALANCED


def assess_model_load(profile: CapabilityProfile, model_bytes: int, context_tokens: int = 640) -> ModelLoadDecision:
    if model_bytes < 8:
        return ModelLoadDecision(False, 0, 0, "Fichier modèle absent ou incomplet.")
    if not profile.has_known_ram or profile.low_memory:
        return ModelLoadDecision(False, 0, 0, "Pression mémoire élevée ou RAM disponible inconnue.")
    if not 256 <= context_tokens <= 8192:
        return ModelLoadDecision(False, 0, 0, "Contexte hors limites de sécurité (256 à 8192 tokens).")
    if profile.thermal_celsius is not None and profile.thermal_celsius >= 80.0:
        return ModelLoadDecision(False, 0, 0, "Température élevée ou sévère : chargement suspendu.")

    available = min(profile.available_memory_bytes, profile.total_memory_bytes)
    reserve = max(384 * MIB, profile.total_memory_bytes * 12 // 100)
    safe_budget = max(0, available - reserve)
    context_blocks = (context_tokens + 127) // 128
    estimated = model_bytes + model_bytes // 5 + 96 * MIB + context_blocks * 4 * MIB
    allowed = estimated <= safe_budget
    if allowed:
        reason = f"Budget acceptable : estimation {estimated // MIB} MiB, budget ORION {safe_budget // MIB} MiB."
    else:
        reason = f"Chargement refusé : estimation {estimated // MIB} MiB, budget ORION {safe_budget // MIB} MiB après réserve système."
    return ModelLoadDecision(allowed, estimated, safe_budget, reason)


def choose_execution_target(
    local_profile: CapabilityProfile,
    model_bytes: int,
    context_tokens: int = 640,
    remote_nodes: Iterable[NodeCandidate] = (),
) -> ExecutionPlan:
    """Plan only. It never connects to a node or transfers user data."""
    local = assess_model_load(local_profile, model_bytes, context_tokens)
    if local.allowed:
        return ExecutionPlan("local", None, False, "Le nœud local dispose d'un budget suffisant.")

    candidates: list[tuple[int, NodeCandidate, ModelLoadDecision]] = []
    for node in remote_nodes:
        if not node.reachable or not node.paired:
            continue
        decision = assess_model_load(node.profile, model_bytes, context_tokens)
        if decision.allowed:
            candidates.append((node.profile.available_memory_bytes, node, decision))

    if candidates:
        _, selected, _ = max(candidates, key=lambda item: item[0])
        return ExecutionPlan(
            "remote_pending_approval",
            selected.node_id,
            True,
            "Un nœud appairé semble compatible. Une approbation explicite est requise avant tout transfert de données.",
        )
    return ExecutionPlan("unavailable", None, False, local.reason + " Aucun nœud distant compatible et autorisé n'est disponible.")
