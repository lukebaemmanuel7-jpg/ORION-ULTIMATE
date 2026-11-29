"""High-level Termux skills facade; concrete adapters are injected by the host runtime."""
from __future__ import annotations

from typing import Callable, Mapping
from pathlib import Path

from orion_skills import (
    SkillCapability, SkillDefinition, SkillExecutionGate, SkillRegistry,
    SkillResult, builtin_skills,
)
from orion_automation import AutomationRun, TermuxAutomationStore


SkillHandler = Callable[[Mapping[str, str]], str]
PermissionCheck = Callable[[SkillCapability], bool]


class OrionTermuxSkillsRuntime:
    """One registry, one confirmation gate and one persistent automation store."""

    def __init__(
        self,
        data_root: str | Path,
        handlers: Mapping[SkillCapability, SkillHandler],
        permission_check: PermissionCheck,
        registry: SkillRegistry | None = None,
    ):
        self.registry = registry or builtin_skills()
        self.handlers = dict(handlers)
        self.permission_check = permission_check
        if any(not isinstance(key, SkillCapability) or not callable(value)
               for key, value in self.handlers.items()):
            raise ValueError("Invalid typed skill handler map")
        self.gate = SkillExecutionGate(
            self.registry,
            self._execute,
            self._permission_granted,
        )
        self.automation = TermuxAutomationStore(data_root)

    def _permission_granted(self, capability: SkillCapability) -> bool:
        try:
            return self.permission_check(capability) is True
        except Exception:
            return False

    def _execute(self, skill: SkillDefinition, arguments: Mapping[str, str]) -> str:
        handler = self.handlers.get(skill.capability)
        if handler is None:
            raise PermissionError("No adapter is registered for this capability")
        # The adapter receives only a validated mapping and must implement its own
        # capability-specific validation; no shell or arbitrary command is exposed.
        return str(handler(dict(arguments)))[:1200]

    def handle_phrase(
        self, phrase: str, arguments: Mapping[str, str] | None = None,
        request_id: str | None = None
    ) -> SkillResult:
        return self.gate.dispatch_phrase(phrase, arguments, request_id)

    def request(
        self, skill_id: str, arguments: Mapping[str, str] | None = None,
        request_id: str | None = None
    ) -> SkillResult:
        return self.gate.request(skill_id, arguments, request_id=request_id)

    def confirm(self, phrase: str) -> SkillResult:
        return self.gate.confirm(phrase)

    def cancel(self) -> None:
        self.gate.cancel()

    def run_due_automations(self, now_ms: int | None = None) -> tuple[AutomationRun, ...]:
        return self.automation.run_due(
            registry=self.registry,
            executor=self._execute,
            permission_check=self._permission_granted,
            now_ms=now_ms,
        )
