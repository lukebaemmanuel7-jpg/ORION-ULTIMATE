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
        message = str(text).strip()
        if not message:
            return False
        executable = self._find("termux-tts-speak")
        if not executable:
            raise FileNotFoundError("termux-tts-speak unavailable; install/configure Termux:API")
        self._runner(
            [executable, "-l", "fr", message[:1200]],
            capture_output=True, text=True,
            timeout=self._timeout, check=True
        )
        return True
