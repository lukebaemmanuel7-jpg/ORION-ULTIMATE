"""Typed, consent-gated ORION skills for the Termux runtime.

No arbitrary shell commands, dynamic imports, eval, or user-supplied scripts are supported.
Concrete platform adapters must implement the allow-listed capability themselves.
"""
from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from typing import Callable, Mapping
import uuid
import re
from threading import RLock

from orion_voice import normalize, VoicePrivacyPolicy


class SkillRisk(str, Enum):
    READ_ONLY = "read_only"
    LOCAL_CHANGE = "local_change"
    EXTERNAL_EFFECT = "external_effect"
    SENSITIVE = "sensitive"


class SkillCapability(str, Enum):
    MEMORY_SEARCH = "memory_search"
    WEB_SEARCH = "web_search"
    DOCUMENT_READ_SELECTED = "document_read_selected"
    REMINDER_CREATE = "reminder_create"
    REMINDER_CANCEL = "reminder_cancel"
    MEMORY_SAVE_EXPLICIT = "memory_save_explicit"
    MODEL_STATUS = "model_status"
    DEVICE_STATUS = "device_status"
    SPEAK_TEXT = "speak_text"
    OPEN_APP = "open_app"


@dataclass(frozen=True)
class SkillDefinition:
    skill_id: str
    name: str
    triggers: tuple[str, ...]
    capability: SkillCapability
    risk: SkillRisk
    enabled: bool = True

    def __post_init__(self) -> None:
        if not isinstance(self.capability, SkillCapability) or not isinstance(self.risk, SkillRisk):
            raise ValueError("Invalid skill capability or risk")
        if not re.fullmatch(r"[a-z][a-z0-9_.-]{1,63}", self.skill_id):
            raise ValueError("Invalid skill id")
        if not self.name.strip() or len(self.name) > 80:
            raise ValueError("Invalid skill name")
        if not self.triggers or len(self.triggers) > 24:
            raise ValueError("Invalid skill triggers")
        if any(not normalize(t) or len(t) > 100 for t in self.triggers):
            raise ValueError("Invalid trigger")
        minimum_risk = {
            SkillCapability.REMINDER_CREATE: SkillRisk.LOCAL_CHANGE,
            SkillCapability.REMINDER_CANCEL: SkillRisk.LOCAL_CHANGE,
            SkillCapability.MEMORY_SAVE_EXPLICIT: SkillRisk.LOCAL_CHANGE,
            SkillCapability.OPEN_APP: SkillRisk.LOCAL_CHANGE,
        }.get(self.capability, SkillRisk.READ_ONLY)
        risk_order = {
            SkillRisk.READ_ONLY: 0, SkillRisk.LOCAL_CHANGE: 1,
            SkillRisk.EXTERNAL_EFFECT: 2, SkillRisk.SENSITIVE: 3,
        }
        if risk_order[self.risk] < risk_order[minimum_risk]:
            raise ValueError("Skill risk is lower than the capability minimum")


class SkillRegistry:
    def __init__(self, definitions: tuple[SkillDefinition, ...] | list[SkillDefinition]):
        if len(definitions) > 256:
            raise ValueError("Too many skills")
        ids = [item.skill_id for item in definitions]
        if len(ids) != len(set(ids)):
            raise ValueError("Duplicate skill id")
        self._skills = {item.skill_id: item for item in definitions}

    def get(self, skill_id: str) -> SkillDefinition | None:
        item = self._skills.get(skill_id)
        return item if item and item.enabled else None

    def match(self, phrase: str) -> tuple[SkillDefinition, ...]:
        wanted = normalize(phrase)
        if not wanted:
            return ()
        return tuple(sorted(
            (item for item in self._skills.values()
             if item.enabled and any(normalize(trigger) == wanted for trigger in item.triggers)),
            key=lambda item: item.skill_id,
        ))


@dataclass(frozen=True)
class SkillResult:
    status: str
    message: str
    action_id: str | None = None


class SkillExecutionGate:
    """Coordinates explicit grants, one-shot confirmation and typed executors."""

    def __init__(
        self,
        registry: SkillRegistry,
        executor: Callable[[SkillDefinition, Mapping[str, str]], str],
        permission_check: Callable[[SkillCapability], bool],
        privacy_policy: VoicePrivacyPolicy | None = None,
    ):
        self.registry = registry
        self.executor = executor
        self.permission_check = permission_check
        self.privacy = privacy_policy or VoicePrivacyPolicy()
        self._pending: dict[str, tuple[str, dict[str, str], str]] = {}
        self._completed: set[str] = set()
        self._lock = RLock()

    def dispatch_phrase(
        self, phrase: str, arguments: Mapping[str, str] | None = None,
        request_id: str | None = None
    ) -> SkillResult:
        matches = self.registry.match(phrase)
        if not matches:
            return SkillResult("not_matched", "NO_SKILL_MATCH")
        if len(matches) != 1:
            return SkillResult("ambiguous", "CLARIFICATION_REQUIRED")
        return self.request(matches[0].skill_id, arguments, request_id=request_id)

    def request(
        self, skill_id: str, arguments: Mapping[str, str] | None = None,
        *, request_id: str | None = None
    ) -> SkillResult:
        with self._lock:
            return self._request_locked(skill_id, arguments, request_id)

    def _request_locked(
        self, skill_id: str, arguments: Mapping[str, str] | None,
        request_id: str | None
    ) -> SkillResult:
        skill = self.registry.get(skill_id)
        if skill is None:
            return SkillResult("rejected", "SKILL_UNAVAILABLE")
        args = dict(arguments or {})
        if len(args) > 16 or any(
            not isinstance(k, str) or not re.fullmatch(r"[a-z][a-z0-9_]{0,39}", k)
            or not isinstance(v, str) or len(v) > 1200 for k, v in args.items()
        ):
            return SkillResult("rejected", "INVALID_ARGUMENTS")
        rid = request_id or str(uuid.uuid4())
        if not re.fullmatch(r"[A-Za-z0-9_.:-]{8,100}", rid):
            return SkillResult("rejected", "INVALID_REQUEST_ID")
        if rid in self._completed or any(item[2] == rid for item in self._pending.values()):
            return SkillResult("rejected", "DUPLICATE_REQUEST")
        if not self._has_permission(skill.capability):
            return SkillResult("rejected", "PERMISSION_REQUIRED")
        if skill.risk == SkillRisk.READ_ONLY:
            return self._execute(skill, args, rid)
        action_id = str(uuid.uuid4())
        description = f"Autoriser « {skill.name} » ?"
        self.privacy.request_action(action_id, description)
        self._pending = {action_id: (skill.skill_id, args, rid)}
        return SkillResult("confirmation_required", description, action_id)

    def confirm(self, phrase: str) -> SkillResult:
        with self._lock:
            return self._confirm_locked(phrase)

    def _confirm_locked(self, phrase: str) -> SkillResult:
        approved = self.privacy.confirm_action(phrase)
        if approved is None:
            if self.privacy.pending_action is None:
                self._pending.clear()
            return SkillResult("rejected", "CONFIRMATION_NOT_GRANTED")
        action_id, _description = approved
        pending = self._pending.pop(action_id, None)
        if pending is None:
            return SkillResult("rejected", "PENDING_ACTION_NOT_FOUND")
        skill_id, args, request_id = pending
        skill = self.registry.get(skill_id)
        if skill is None:
            return SkillResult("rejected", "SKILL_UNAVAILABLE")
        if not self._has_permission(skill.capability):
            return SkillResult("rejected", "PERMISSION_REVOKED")
        return self._execute(skill, args, request_id)

    def cancel(self) -> None:
        with self._lock:
            self._pending.clear()
            self.privacy.cancel_pending()

    def _has_permission(self, capability: SkillCapability) -> bool:
        try:
            return self.permission_check(capability) is True
        except Exception:
            return False

    def _execute(self, skill: SkillDefinition, args: Mapping[str, str], request_id: str) -> SkillResult:
        if request_id in self._completed:
            return SkillResult("rejected", "DUPLICATE_REQUEST")
        try:
            message = str(self.executor(skill, args))[:1200]
        except Exception:
            message = "L'action n'a pas pu être exécutée."
            status = "failed"
        else:
            status = "completed"
        self._completed.add(request_id)
        if len(self._completed) > 512:
            self._completed.pop()
        return SkillResult(status, message)

 
def builtin_skills() -> SkillRegistry:
    """Conservative catalogue matching the shared Kotlin definitions."""
    return SkillRegistry([
        SkillDefinition("memory.search", "Consulter la mémoire",
                        ("cherche dans ma mémoire", "que sais-tu de mes notes"),
                        SkillCapability.MEMORY_SEARCH, SkillRisk.READ_ONLY),
        SkillDefinition("web.search", "Rechercher sur le Web",
                        ("recherche sur le web", "cherche sur internet"),
                        SkillCapability.WEB_SEARCH, SkillRisk.READ_ONLY),
        SkillDefinition("document.read_selected", "Lire un document sélectionné",
                        ("lis le document sélectionné", "résume le document choisi"),
                        SkillCapability.DOCUMENT_READ_SELECTED, SkillRisk.READ_ONLY),
        SkillDefinition("reminder.create", "Créer un rappel",
                        ("crée un rappel", "rappelle-moi"),
                        SkillCapability.REMINDER_CREATE, SkillRisk.LOCAL_CHANGE),
        SkillDefinition("reminder.cancel", "Annuler un rappel",
                        ("annule mon rappel", "supprime ce rappel"),
                        SkillCapability.REMINDER_CANCEL, SkillRisk.LOCAL_CHANGE),
        SkillDefinition("memory.save_explicit", "Enregistrer en mémoire",
                        ("enregistre ceci en mémoire", "mémorise cette information"),
                        SkillCapability.MEMORY_SAVE_EXPLICIT, SkillRisk.LOCAL_CHANGE),
        SkillDefinition("model.status", "État du moteur IA",
                        ("état du moteur ia", "quel modèle est chargé"),
                        SkillCapability.MODEL_STATUS, SkillRisk.READ_ONLY),
        SkillDefinition("device.status", "État de l'appareil",
                        ("état de l'appareil", "informations système"),
                        SkillCapability.DEVICE_STATUS, SkillRisk.READ_ONLY),
        SkillDefinition("voice.speak", "Lire un texte à voix haute",
                        ("lis ceci à voix haute", "prononce ce texte"),
                        SkillCapability.SPEAK_TEXT, SkillRisk.READ_ONLY),
        SkillDefinition("app.open", "Ouvrir une application",
                        ("ouvre une application",),
                        SkillCapability.OPEN_APP, SkillRisk.LOCAL_CHANGE),
    ])
