"""ORION cross-platform runtime primitives for Windows, Linux and Termux."""

from .capabilities import CapabilityProfile, collect_profile
from .policy import (
    ExecutionMode,
    ExecutionPlan,
    NodeCandidate,
    assess_model_load,
    choose_execution_target,
    recommend_mode,
)

__all__ = [
    "CapabilityProfile", "collect_profile", "ExecutionMode", "ExecutionPlan",
    "NodeCandidate", "assess_model_load", "choose_execution_target", "recommend_mode",
]
