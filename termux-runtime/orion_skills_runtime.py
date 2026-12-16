"""High-level Termux skills facade; concrete adapters are injected by the host runtime."""
from __future__ import annotations

from typing import Callable, Mapping
from pathlib import Path
from threading import RLock

from orion_skills import (
    SkillArgumentCollector, SkillCapability, SkillDefinition, SkillExecutionGate, SkillRegistry,
    SkillResult, builtin_skills,
)
from orion_automation import AutomationRun, TermuxAutomationStore
from orion_skill_config import SkillConfigurationStore, SkillAuditEvent
from time import monotonic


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
        self.configuration = SkillConfigurationStore(data_root)
        self.registry = registry or self.configuration.registry()
        self.handlers = dict(handlers)
        self.permission_check = permission_check
        if any(not isinstance(key, SkillCapability) or not callable(value)
               for key, value in self.handlers.items()):
            raise ValueError("Invalid typed skill handler map")
        self.arguments = SkillArgumentCollector()
        self._lock = RLock()
        self._pending_request_id: str | None = None
        self._pending_confirmation_skill: str | None = None
        self.gate = SkillExecutionGate(
            self.registry,
            self._execute,
            self._permission_granted,
        )
        self.automation = TermuxAutomationStore(data_root)

    def _permission_granted(self, capability: SkillCapability) -> bool:
        try:
            platform_granted = self.permission_check(capability) is True
            configured = any(skill.capability == capability and self.configuration.is_granted(skill.skill_id)
                             for skill in self.registry._skills.values())
            return platform_granted and configured
        except Exception:
            return False

    def refresh_registry(self) -> None:
        with self._lock:
            self.gate.cancel()
            self.arguments.cancel()
            self._pending_request_id = None
            self._pending_confirmation_skill = None
            self.registry = self.configuration.registry()
            self.gate.registry = self.registry

    def set_skill_enabled(self, skill_id: str, enabled: bool) -> None:
        self.configuration.set_enabled(skill_id, enabled)
        self.refresh_registry()

    def set_skill_triggers(self, skill_id: str, triggers: list[str]) -> None:
        self.configuration.set_triggers(skill_id, triggers)
        self.refresh_registry()

    def grant_skill(self, skill_id: str) -> None:
        skill = builtin_skills().get(skill_id)
        if skill is None or skill.capability not in self.handlers:
            raise PermissionError("Skill adapter is unavailable")
        # Personal-memory opt-in is enforced at execution time, not at grant
        # time: users may configure the skill while the feature remains disabled.
        # The runtime permission gate still rejects every execution until opt-in.
        if skill.capability != SkillCapability.MEMORY_SAVE_EXPLICIT:
            try:
                available = self.permission_check(skill.capability) is True
            except Exception:
                available = False
            if not available:
                raise PermissionError("Platform permission is unavailable")
        self.configuration.grant(skill_id)

    def revoke_skill(self, skill_id: str) -> None:
        with self._lock:
            self.configuration.revoke(skill_id)
            if self._pending_confirmation_skill == skill_id or self.arguments.pending_skill_id == skill_id:
                self.gate.cancel()
                self.arguments.cancel()
                self._pending_request_id = None
                self._pending_confirmation_skill = None
                self._audit(skill_id, "cancelled")

    def skill_settings(self) -> dict:
        return self.configuration.settings()

    def export_skill_configuration(self, passphrase: str) -> str:
        return self.configuration.export_signed(passphrase)

    def import_skill_configuration(self, bundle: str, passphrase: str) -> None:
        self.configuration.import_signed(bundle, passphrase)
        self.refresh_registry()

    def skill_history(self, limit: int = 100) -> tuple[SkillAuditEvent, ...]:
        return self.configuration.history(limit)

    def export_skill_history(self, limit: int = 500) -> str:
        return self.configuration.export_history_jsonl(limit)

    def _audit(self, skill_id: str, status: str, duration_ms: int = 0, arguments=None) -> None:
        skill = self.registry._skills.get(skill_id)
        if skill is not None:
            self.configuration.record(skill, status, duration_ms, arguments)

    def _execute(self, skill: SkillDefinition, arguments: Mapping[str, str]) -> str:
        # Revalidate at the execution boundary as well as at request/confirmation.
        # This closes the gap for revocation or platform-permission changes between
        # dispatch and handler invocation, and protects automation executions too.
        current_skill = self.registry.get(skill.skill_id)
        if (current_skill is None or not current_skill.enabled or
                not self.configuration.is_granted(skill.skill_id) or
                not self._permission_granted(skill.capability)):
            self._audit(skill.skill_id, "rejected", arguments=arguments)
            raise PermissionError("Skill is disabled or its permission is no longer granted")
        handler = self.handlers.get(skill.capability)
        if handler is None:
            raise PermissionError("No adapter is registered for this capability")
        started = monotonic()
        try:
            result = str(handler(dict(arguments)))[:1200]
        except Exception:
            self._audit(skill.skill_id, "failed", int((monotonic() - started) * 1000), arguments)
            raise
        self._audit(skill.skill_id, "completed", int((monotonic() - started) * 1000), arguments)
        return result

    def handle_phrase(
        self, phrase: str, arguments: Mapping[str, str] | None = None,
        request_id: str | None = None
    ) -> SkillResult:
        matches = self.registry.match(phrase)
        if not matches or len(matches) != 1:
            return self.gate.dispatch_phrase(phrase, arguments, request_id)
        return self._collect(matches[0].skill_id, arguments, request_id)

    def request(
        self, skill_id: str, arguments: Mapping[str, str] | None = None,
        request_id: str | None = None
    ) -> SkillResult:
        return self._collect(skill_id, arguments, request_id)

    def confirm(self, phrase: str) -> SkillResult:
        with self._lock:
            skill_id = self._pending_confirmation_skill
            if skill_id and not self.configuration.is_granted(skill_id):
                self.gate.cancel()
                self._pending_confirmation_skill = None
                self._audit(skill_id, "rejected")
                return SkillResult("rejected", "SKILL_PERMISSION_REVOKED")
            result = self.gate.confirm(phrase)
            # An ambiguous answer leaves the privacy gate pending; preserve the skill id
            # so the next answer is still checked against the same persistent grant.
            still_pending = self.gate.privacy.pending_action is not None
            if not still_pending:
                self._pending_confirmation_skill = None
                if skill_id and result.status in {"failed", "rejected", "cancelled", "expired"}:
                    self._audit(skill_id, result.status)
            return result

    def continue_arguments(self, answer: str) -> SkillResult:
        with self._lock:
            result = self.arguments.accept(answer)
            if result.status == "ready" and result.skill_id:
                request_id = self._pending_request_id
                self._pending_request_id = None
                return self._dispatch_collected(result.skill_id, result.arguments or {}, request_id)
            if result.status in {"cancelled", "expired", "rejected"}:
                self._pending_request_id = None
            return SkillResult(result.status, result.message)

    def _collect(
        self, skill_id: str, arguments: Mapping[str, str] | None,
        request_id: str | None
    ) -> SkillResult:
        with self._lock:
            result = self.arguments.begin(skill_id, arguments)
            self._pending_request_id = request_id if result.status == "need_input" else None
            if result.status == "ready" and result.skill_id:
                return self._dispatch_collected(result.skill_id, result.arguments or {}, request_id)
            return SkillResult(result.status, result.message)

    def _dispatch_collected(self, skill_id: str, arguments: Mapping[str, str], request_id: str | None) -> SkillResult:
        if not self.configuration.is_granted(skill_id):
            self._audit(skill_id, "rejected", arguments=arguments)
            return SkillResult("rejected", "SKILL_PERMISSION_REQUIRED")
        response = self.gate.request(skill_id, arguments, request_id=request_id)
        self._pending_confirmation_skill = skill_id if response.status == "confirmation_required" else None
        if response.status in {"rejected", "confirmation_required"}:
            self._audit(skill_id, response.status, arguments=arguments)
        return response

    def cancel(self) -> None:
        with self._lock:
            skill_id = self._pending_confirmation_skill
            self.arguments.cancel()
            self._pending_request_id = None
            self._pending_confirmation_skill = None
            self.gate.cancel()
            if skill_id:
                self._audit(skill_id, "cancelled")

    def automation_history(self, limit: int = 100):
        return self.automation.history(limit)

    def export_automation_history(self, limit: int = 500) -> str:
        return self.automation.export_history_jsonl(limit)

    def run_due_automations(self, now_ms: int | None = None) -> tuple[AutomationRun, ...]:
        return self.automation.run_due(
            registry=self.registry,
            executor=self._execute,
            permission_check=self._permission_granted,
            now_ms=now_ms,
        )
