"""Optional explicit one-shot voice adapter for Termux:API."""
from __future__ import annotations

import re
import shutil
import subprocess
from typing import Callable, Any


VOICE_PROFILES = {
            "orion": (1.00, 1.00), "core-01": (0.98, 1.00),
            "mind-01": (0.94, 1.02), "mission-01": (1.02, 0.98),
            "sentinel-01": (0.96, 0.96), "nexus-01": (1.00, 1.04),
            "federation-01": (0.97, 0.99), "connect-01": (1.04, 1.01),
            "android-01": (1.01, 1.05), "infra-01": (0.99, 0.95),
            "qa-01": (0.92, 1.00),
        }

class TermuxVoiceAdapter:
    """Microphone access is opt-in; recognition locale is never silently misreported."""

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
        self._language_option_cache: bool | None = None

    @property
    def microphone_enabled(self) -> bool:
        return self._microphone_enabled

    def set_microphone_enabled(self, explicitly_requested: bool) -> None:
        if type(explicitly_requested) is not bool:
            raise TypeError("L'activation du microphone exige un booléen explicite.")
        self._microphone_enabled = explicitly_requested

    def supports_recognition_language(self) -> bool:
        """Detect whether the installed CLI advertises -l; older releases do not."""
        if self._language_option_cache is not None:
            return self._language_option_cache
        executable = self._find("termux-speech-to-text")
        if not executable:
            return False
        try:
            result = self._runner(
                [executable, "-h"], capture_output=True, text=True,
                timeout=min(self._timeout, 5.0), check=False,
            )
            help_text = str(getattr(result, "stdout", "") or "") + "\n" + str(
                getattr(result, "stderr", "") or ""
            )
            self._language_option_cache = bool(
                re.search(r"(?:^|[\s\[])-l(?:\s|,|$)", help_text)
                and "language" in help_text.lower()
            )
        except Exception:
            self._language_option_cache = False
        return self._language_option_cache

    def listen_once(self, *, language: str = "auto") -> str:
        if not self._microphone_enabled:
            raise PermissionError("Microphone disabled: explicit consent is required")
        if language not in {"auto", "fr", "en"}:
            raise ValueError("Unsupported recognition language")
        executable = self._find("termux-speech-to-text")
        if not executable:
            raise FileNotFoundError("termux-speech-to-text unavailable; install/configure Termux:API")
        command = [executable]
        if language != "auto":
            if not self.supports_recognition_language():
                raise RuntimeError(
                    "La version installée de termux-speech-to-text ne permet pas de choisir la langue; "
                    "utilisez auto ou configurez la langue de reconnaissance dans Android."
                )
            command.extend(["-l", language])
        result = self._runner(
            command, capture_output=True, text=True,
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
        profiles = VOICE_PROFILES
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
