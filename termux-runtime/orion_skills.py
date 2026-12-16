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
from time import monotonic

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
    REMINDER_LIST = "reminder_list"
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


@dataclass(frozen=True)
class SkillArgumentResult:
    status: str
    message: str
    skill_id: str | None = None
    arguments: Mapping[str, str] | None = None


class SkillArgumentCollector:
    """Bounded in-memory multi-turn argument collection; never executes a skill."""

    TIMEOUT_SECONDS = 120.0

    def __init__(self, clock: Callable[[], float] = monotonic):
        self._clock = clock
        self._pending: tuple[str, tuple[tuple[str, str, Callable[[str], bool]], ...], dict[str, str], float] | None = None

    @property
    def has_pending(self) -> bool:
        return self._pending is not None

    @property
    def pending_skill_id(self) -> str | None:
        return self._pending[0] if self._pending is not None else None

    def cancel(self) -> None:
        self._pending = None

    def begin(self, skill_id: str, supplied: Mapping[str, str] | None = None) -> SkillArgumentResult:
        self._pending = None
        args = dict(supplied or {})
        if len(args) > 16 or any(
            not isinstance(k, str) or not re.fullmatch(r"[a-z][a-z0-9_]{0,39}", k)
            or not isinstance(v, str) or len(v) > 1200 for k, v in args.items()
        ):
            return SkillArgumentResult("rejected", "INVALID_ARGUMENTS")
        def text_field(key: str, question: str, maximum: int):
            return (key, question, lambda value: bool(value.strip()) and len(value) <= maximum)
        def numeric(minimum: int, maximum: int):
            return lambda value: value.isascii() and value.isdigit() and minimum <= int(value) <= maximum
        def package(value: str):
            return len(value) <= 180 and re.fullmatch(r"[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+", value) is not None
        schemas = {
            "memory.search": (text_field("query", "Que dois-je rechercher dans la mémoire ?", 240),),
            "web.search": (text_field("query", "Que dois-je rechercher sur le Web ?", 240),),
            "reminder.create": (
                text_field("title", "Quel est le titre du rappel ?", 180),
                ("delay_minutes", "Dans combien de minutes ? (1 à 525600)", numeric(1, 525600)),
            ),
            "reminder.cancel": (("reminder_id", "Quel identifiant exact annuler ?", numeric(1, 2_147_483_647)),),
            "reminder.list": (),
            "memory.save_explicit": (
                text_field("subject", "Quel est le sujet à mémoriser ?", 300),
                text_field("content", "Quel contenu exact enregistrer ?", 10_000),
            ),
            "voice.speak": (text_field("text", "Quel texte lire à voix haute ?", 2500),),
            "app.open": (("package_name", "Quel est le nom de paquet exact ?", package),),
            "document.read_selected": (), "model.status": (), "device.status": (),
        }
        fields = schemas.get(skill_id)
        if fields is None:
            return SkillArgumentResult("rejected", "UNKNOWN_SKILL")
        collected: dict[str, str] = {}
        for key, value in args.items():
            spec = next((field for field in fields if field[0] == key), None)
            if spec is None or not spec[2](value.strip()):
                return SkillArgumentResult("rejected", f"INVALID_{key.upper()}")
            collected[key] = value.strip()
        self._pending = (skill_id, fields, collected, self._clock())
        return self._next()

    def accept(self, answer: str) -> SkillArgumentResult:
        if self._pending is None:
            return SkillArgumentResult("rejected", "NO_PENDING_ARGUMENTS")
        skill_id, fields, args, started = self._pending
        now = self._clock()
        if now < started or now - started > self.TIMEOUT_SECONDS:
            self._pending = None
            return SkillArgumentResult("expired", "ARGUMENT_COLLECTION_EXPIRED")
        if normalize(answer) in {"annule", "annuler", "non", "stop", "cancel"}:
            self._pending = None
            return SkillArgumentResult("cancelled", "ARGUMENT_COLLECTION_CANCELLED")
        field = next((item for item in fields if item[0] not in args), None)
        if field is None:
            self._pending = None
            return SkillArgumentResult("ready", "READY", skill_id, dict(args))
        value = answer.strip()[:1200]
        if not value or not field[2](value):
            return SkillArgumentResult("need_input", field[1], skill_id)
        args[field[0]] = value
        self._pending = (skill_id, fields, args, started)
        return self._next()

    def _next(self) -> SkillArgumentResult:
        assert self._pending is not None
        skill_id, fields, args, _started = self._pending
        field = next((item for item in fields if item[0] not in args), None)
        if field is not None:
            return SkillArgumentResult("need_input", field[1], skill_id)
        self._pending = None
        return SkillArgumentResult("ready", "READY", skill_id, dict(args))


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
        if not skill.enabled:
            return SkillResult("rejected", "SKILL_DISABLED")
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

    @property
    def has_pending_confirmation(self) -> bool:
        with self._lock:
            return bool(self._pending) and self.privacy.pending_action is not None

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
        if skill is None or not skill.enabled:
            return SkillResult("rejected", "SKILL_UNAVAILABLE" if skill is None else "SKILL_DISABLED")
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
        SkillDefinition("reminder.list", "Consulter les rappels",
                        ("liste mes rappels", "quels sont mes rappels"),
                        SkillCapability.REMINDER_LIST, SkillRisk.READ_ONLY),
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
