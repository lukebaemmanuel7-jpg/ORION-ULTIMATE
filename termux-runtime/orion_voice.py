"""Voice activation policy for Termux adapters.

This module only processes text already transcribed by an explicit audio adapter.
It does not open a microphone, record audio, or execute device actions.
"""
from __future__ import annotations
import re
import unicodedata
from dataclasses import dataclass
from enum import Enum


class VoiceState(str, Enum):
    STANDBY = "standby"
    ACTIVE = "active"


class VoiceEvent(str, Enum):
    NONE = "none"
    WAKE = "wake"
    SLEEP = "sleep"


@dataclass(frozen=True)
class VoiceDecision:
    event: VoiceEvent
    state: VoiceState
    command: str = ""


def normalize(text: str) -> str:
    value = unicodedata.normalize("NFD", str(text).lower())
    value = "".join(c for c in value if unicodedata.category(c) != "Mn")
    value = value.replace("’", " ").replace("'", " ")
    return " ".join(re.sub(r"[^a-z0-9 ]+", " ", value).split())


_WAKE = sorted((
    "orion reveille toi", "reveille toi", "orion reveille", "reveille orion",
    "orion demarre", "demarre orion", "orion ecoute", "ecoute orion",
    "orion active toi", "active toi orion", "bonjour orion", "salut orion",
), key=len, reverse=True)
_SLEEP = sorted((
    "orion mets toi en veille", "mets toi en veille", "orion passe en veille",
    "passe en veille", "orion endors toi", "endors toi", "orion bonne nuit",
    "orion veille", "veille orion",
), key=len, reverse=True)


def _prefix(value: str, phrases: tuple[str, ...] | list[str]) -> str | None:
    return next((p for p in phrases if value == p or value.startswith(p + " ")), None)


def evaluate(text: str, state: VoiceState = VoiceState.STANDBY) -> VoiceDecision:
    value = normalize(text)
    if not value:
        return VoiceDecision(VoiceEvent.NONE, state)
    sleep = _prefix(value, _SLEEP)
    if sleep and state == VoiceState.ACTIVE:
        return VoiceDecision(VoiceEvent.SLEEP, VoiceState.STANDBY)
    if state == VoiceState.STANDBY:
        wake = _prefix(value, _WAKE)
        if wake:
            return VoiceDecision(VoiceEvent.WAKE, VoiceState.ACTIVE, value[len(wake):].strip())
    return VoiceDecision(VoiceEvent.NONE, state)


class VoicePrivacyPolicy:
    """Explicit consent and confirmation gate for future Termux audio/action adapters."""
    def __init__(self) -> None:
        self.microphone_enabled = False
        self.pending_action: str | None = None

    def enable_microphone(self, explicitly_requested: bool) -> bool:
        self.microphone_enabled = bool(explicitly_requested)
        return self.microphone_enabled

    def request_action(self, description: str) -> str:
        self.pending_action = str(description).strip()[:500] or None
        return self.pending_action or ""

    def confirm_action(self, confirmed: bool) -> str | None:
        pending = self.pending_action
        self.pending_action = None
        return pending if confirmed else None
