"""Optional explicit one-shot voice adapter for Termux:API."""
from __future__ import annotations

import shutil
import subprocess
from typing import Callable, Any


class TermuxVoiceAdapter:
    """Does not listen until explicitly enabled by the caller."""

    def __init__(
        self,
        command_runner: Callable[..., Any] = subprocess.run,
        executable_finder: Callable[[str], str | None] = shutil.which,
        timeout_seconds: float = 30.0,
    ) -> None:
        self._runner = command_runner
        self._find = executable_finder
        self._timeout = max(5.0, min(float(timeout_seconds), 60.0))
        self._microphone_enabled = False

    @property
    def microphone_enabled(self) -> bool:
        return self._microphone_enabled

    def set_microphone_enabled(self, explicitly_requested: bool) -> None:
        self._microphone_enabled = bool(explicitly_requested)

    def listen_once(self) -> str:
        if not self._microphone_enabled:
            raise PermissionError("Microphone disabled: explicit consent is required")
        executable = self._find("termux-speech-to-text")
        if not executable:
            raise FileNotFoundError("termux-speech-to-text unavailable; install/configure Termux:API")
        result = self._runner(
            [executable], capture_output=True, text=True,
            timeout=self._timeout, check=True
        )
        return str(result.stdout or "").strip()[:4000]

    def speak(self, text: str) -> bool:
        return self.speak_as("orion", text, language="fr")

    def speak_as(self, agent_id: str, text: str, *, language: str = "fr") -> bool:
        """Speak through the installed TTS engine with a stable per-team delivery profile.

        Android/Termux may expose only one installed voice. Profiles alter pace and
        pitch only; they never claim to create separate neural voices.
        """
        message = str(text).strip()
        if not message:
            return False
        if language not in {"fr", "en"}:
            raise ValueError("Unsupported speech language")
        profiles = {
            "orion": (1.00, 1.00), "core-01": (0.98, 1.00),
            "mind-01": (0.94, 1.02), "mission-01": (1.02, 0.98),
            "sentinel-01": (0.96, 0.96), "nexus-01": (1.00, 1.04),
            "federation-01": (0.97, 0.99), "connect-01": (1.04, 1.01),
            "android-01": (1.01, 1.05), "infra-01": (0.99, 0.95),
            "qa-01": (0.92, 1.00),
        }
        team = agent_id if agent_id in profiles else agent_id.split(".", 1)[0] + "-01"
        rate, pitch = profiles.get(team, profiles["orion"])
        executable = self._find("termux-tts-speak")
        if not executable:
            raise FileNotFoundError("termux-tts-speak unavailable; install/configure Termux:API")
        self._runner(
            [executable, "-l", "fr" if language == "fr" else "en",
             "-r", f"{rate:.2f}", "-p", f"{pitch:.2f}", message[:1200]],
            capture_output=True, text=True,
            timeout=self._timeout, check=True
        )
        return True
