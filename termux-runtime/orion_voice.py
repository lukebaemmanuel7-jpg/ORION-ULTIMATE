"""Explicit voice-command parsing and privacy policy; no microphone access."""
from dataclasses import dataclass
from enum import Enum
import re
import unicodedata

class VoiceEvent(str, Enum):
    NONE="none"
    WAKE="wake"
    SLEEP="sleep"

class VoiceState(str, Enum):
    STANDBY="standby"
    ACTIVE="active"

@dataclass(frozen=True)
class VoiceResult:
    event: VoiceEvent
    state: VoiceState
    command: str = ""

class VoicePrivacyPolicy:
    def __init__(self):
        self.microphone_enabled=False
        self._pending_action=None
    def enable_microphone(self, explicit_consent: bool) -> bool:
        self.microphone_enabled=bool(explicit_consent)
        return self.microphone_enabled
    def request_action(self, description: str) -> None:
        self._pending_action=str(description).strip() or None
    def confirm_action(self, confirmed: bool):
        pending=self._pending_action
        self._pending_action=None
        return pending if confirmed else None

def _normalize(text: str) -> str:
    text=unicodedata.normalize("NFKD",str(text).casefold())
    text="".join(ch for ch in text if not unicodedata.combining(ch))
    return re.sub(r"[^a-z0-9 ]+"," ",text).strip()

def evaluate(text: str, state: VoiceState=VoiceState.STANDBY) -> VoiceResult:
    normalized=_normalize(text)
    if state==VoiceState.ACTIVE and re.search(r"\b(?:orion\s+)?(?:mets toi en veille|va dormir|endors toi|veille)\b",normalized):
        return VoiceResult(VoiceEvent.SLEEP,VoiceState.STANDBY)
    patterns=(r"\borion\s+(?:reveille toi|reveille|bonjour|demarre|ecoute|active toi)\b",
              r"\b(?:reveille toi|reveille)\b",
              r"\b(?:bonjour|demarre|ecoute|active toi)\s+orion\b")
    for pattern in patterns:
        match=re.search(pattern,normalized)
        if match:
            suffix=normalized[match.end():].strip()
            return VoiceResult(VoiceEvent.WAKE,VoiceState.ACTIVE,suffix)
    return VoiceResult(VoiceEvent.NONE,state,"")
