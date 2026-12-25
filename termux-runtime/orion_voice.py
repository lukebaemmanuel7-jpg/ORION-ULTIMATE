"""Voice activation policy for Termux adapters.

This module only processes text already transcribed by an explicit audio adapter.
It does not open a microphone, record audio, or execute device actions.
"""
from __future__ import annotations
import re
import unicodedata
from dataclasses import dataclass
from enum import Enum
import time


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


def evaluate(
    text: str,
    state: VoiceState = VoiceState.STANDBY,
    additional_wake_phrases: tuple[str, ...] | list[str] = (),
) -> VoiceDecision:
    value = normalize(text)
    if not value:
        return VoiceDecision(VoiceEvent.NONE, state)
    sleep = _prefix(value, _SLEEP)
    if sleep and state == VoiceState.ACTIVE:
        return VoiceDecision(VoiceEvent.SLEEP, VoiceState.STANDBY)
    if state == VoiceState.STANDBY:
        custom = sorted({
            phrase for phrase in (normalize(item) for item in list(additional_wake_phrases)[:32])
            if 3 <= len(phrase) <= 64 and len(phrase.split()) <= 8
        }, key=len, reverse=True)
        wake = _prefix(value, sorted(set(_WAKE + custom), key=len, reverse=True))
        if wake:
            return VoiceDecision(VoiceEvent.WAKE, VoiceState.ACTIVE, value[len(wake):].strip())
    return VoiceDecision(VoiceEvent.NONE, state)


class VoicePrivacyPolicy:
    """Explicit microphone consent and expiring one-shot voice confirmation."""
    AFFIRMATIVE = {"oui", "confirme", "oui confirme", "je confirme", "valide", "oui valide"}
    NEGATIVE = {"non", "non annule", "annule", "annuler", "je refuse", "ne confirme pas", "pas maintenant"}

    def __init__(self, clock=time.monotonic) -> None:
        self.microphone_enabled = False
        self.pending_action: tuple[str, str, float] | None = None
        self._clock = clock

    def enable_microphone(self, explicitly_requested: bool) -> bool:
        self.microphone_enabled = bool(explicitly_requested)
        if not self.microphone_enabled:
            self.pending_action = None
        return self.microphone_enabled

    def request_action(self, action_id: str, description: str, timeout_seconds: float = 30.0) -> str:
        action_id = str(action_id).strip()
        description = str(description).strip()
        if not action_id or len(action_id) > 128 or not description or len(description) > 240:
            raise ValueError("Invalid action metadata")
        if not 1.0 <= timeout_seconds <= 120.0:
            raise ValueError("Invalid confirmation timeout")
        self.pending_action = (action_id, description, self._clock() + timeout_seconds)
        return description

    def confirm_action(self, spoken_confirmation: str) -> tuple[str, str] | None:
        # A voice confirmation is meaningful only while microphone use is
        # explicitly enabled; disabling it also invalidates pending actions.
        if not self.microphone_enabled:
            self.pending_action = None
            return None
        pending = self.pending_action
        if pending is None:
            return None
        action_id, description, expires_at = pending
        if self._clock() >= expires_at:
            self.pending_action = None
            return None
        phrase = normalize(spoken_confirmation)
        if phrase in self.AFFIRMATIVE:
            self.pending_action = None
            return action_id, description
        if phrase in self.NEGATIVE:
            self.pending_action = None
        return None

    def cancel_pending(self) -> None:
        self.pending_action = None
