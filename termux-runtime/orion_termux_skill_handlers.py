"""Concrete, typed and bounded built-in handlers for safe Termux skills."""
from __future__ import annotations

import os
import platform
from datetime import datetime
import shutil
import subprocess
import time
from pathlib import Path

from orion_skills import SkillCapability


def _android_am() -> str | None:
    found = shutil.which("am")
    if found:
        return found
    candidate = Path("/system/bin/am")
    return str(candidate) if candidate.is_file() else None


def build_default_skill_handlers(runtime) -> dict:
    def memory_search(args):
        records = runtime.memory.search_context(
            args["query"], limit=5,
            allowed_domains=("KNOWLEDGE", "DOCUMENT", "TASK", "CONVERSATION"),
        )
        if not records:
            return "Aucun élément pertinent dans la mémoire ORION."
        return "\n".join(
            f"{item.subject}: {item.content[:180]}" for item in records
        )[:1_100]

    def web_search(args):
        execution = runtime.search_web(args["query"])
        response = getattr(execution, "response", None)
        results = getattr(response, "results", ())
        if not results:
            return "Aucun résultat Web exploitable. Aucune donnée n'a été enregistrée."
        return "\n".join(
            f"{item.title}: {item.snippet[:180]} ({item.canonical_url})"
            for item in results[:4]
        )[:1_100]

    def read_selected_document(_args):
        document = runtime._last_document
        if document is None or getattr(document.status, "value", "") != "extracted":
            return "Aucun document sélectionné et extrait dans cette session."
        return (document.text[:1_100] or "Le document sélectionné ne contient pas de texte exploitable.")

    def model_status(_args):
        # /health only confirms that the HTTP endpoint responds. It does not
        # prove that Qwen can complete an inference; use the CORE's last
        # observed inference state and report an unverified endpoint honestly.
        try:
            endpoint_reachable = bool(runtime.model.health())
        except Exception:
            endpoint_reachable = False
        inference_state = getattr(runtime, "_model_inference_state", "unverified")
        if not endpoint_reachable:
            return "Moteur IA local indisponible : le point de santé ne répond pas."
        if inference_state == "failed":
            return "Moteur IA local joignable, mais la dernière inférence a échoué."
        if inference_state == "ok":
            return "Moteur IA local opérationnel : une inférence a été confirmée."
        return "Moteur IA local joignable; capacité d'inférence pas encore vérifiée."

    def device_status(_args):
        try:
            memory_total = int(os.sysconf("SC_PAGE_SIZE") * os.sysconf("SC_PHYS_PAGES"))
            memory_free = int(os.sysconf("SC_PAGE_SIZE") * os.sysconf("SC_AVPHYS_PAGES"))
        except (ValueError, OSError, AttributeError):
            memory_total = memory_free = 0
        try:
            disk = shutil.disk_usage(runtime.data_root)
            disk_free = disk.free
        except OSError:
            disk_free = 0
        return (
            f"Système: {platform.system()} {platform.release()} | "
            f"Architecture: {platform.machine()} | CPU: {os.cpu_count() or 'inconnu'} | "
            f"RAM totale: {memory_total // (1024 * 1024)} Mio | "
            f"RAM disponible: {memory_free // (1024 * 1024)} Mio | "
            f"Espace libre ORION: {disk_free // (1024 * 1024)} Mio"
        )[:1_100]

    def create_reminder(args):
        reminder = runtime.reminders.create(args["title"], int(args["delay_minutes"]))
        return f"Rappel #{reminder.reminder_id} créé : {reminder.title}. Il sera signalé lorsque ORION sera actif à l'échéance."

    def cancel_reminder(args):
        cancelled = runtime.reminders.cancel(int(args["reminder_id"]))
        return "Rappel annulé." if cancelled else "Aucun rappel actif ne correspond à cet identifiant."

    def list_reminders(_args):
        reminders = runtime.reminders.list_active(20)
        if not reminders:
            return "Aucun rappel actif."
        lines = []
        now_ms = int(time.time() * 1000)
        for item in reminders:
            due = datetime.fromtimestamp(item.due_at_ms / 1000).astimezone().strftime("%d/%m %H:%M")
            state = "À traiter" if item.due_at_ms <= now_ms else "Programmé"
            lines.append(f"#{item.reminder_id} · {due} · {state} · {item.title}")
        return "\n".join(lines)[:1_100]

    def save_explicit_memory(args):
        if not runtime.memory.personal_memory_enabled:
            raise PermissionError(
                "La mémoire personnelle est désactivée; aucun enregistrement effectué."
            )
        saved = runtime.memory.remember_explicit_personal(
            f"{args['subject']}: {args['content']}", explicitly_requested=True
        )
        if not saved:
            raise RuntimeError("La mémoire personnelle a refusé l'enregistrement.")
        return "Information enregistrée dans la mémoire personnelle."

    def speak_text(args):
        return "Lecture vocale démarrée." if runtime.speak(args["text"]) else "Synthèse vocale indisponible."

    def open_app(args):
        executable = _android_am()
        if not executable:
            raise FileNotFoundError("Commande Android am indisponible.")
        result = subprocess.run(
            [executable, "start", "-a", "android.intent.action.MAIN",
             "-c", "android.intent.category.LAUNCHER", "-p", args["package_name"]],
            capture_output=True, text=True, timeout=12, check=False,
        )
        if result.returncode != 0:
            raise RuntimeError("Android n'a pas pu ouvrir ce paquet.")
        return "Demande d'ouverture envoyée à Android."

    return {
        SkillCapability.MEMORY_SEARCH: memory_search,
        SkillCapability.WEB_SEARCH: web_search,
        SkillCapability.DOCUMENT_READ_SELECTED: read_selected_document,
        SkillCapability.MODEL_STATUS: model_status,
        SkillCapability.DEVICE_STATUS: device_status,
        SkillCapability.REMINDER_CREATE: create_reminder,
        SkillCapability.REMINDER_CANCEL: cancel_reminder,
        SkillCapability.REMINDER_LIST: list_reminders,
        SkillCapability.MEMORY_SAVE_EXPLICIT: save_explicit_memory,
        SkillCapability.SPEAK_TEXT: speak_text,
        SkillCapability.OPEN_APP: open_app,
    }


def default_skill_permission(runtime, capability: SkillCapability) -> bool:
    if capability in {
        SkillCapability.MEMORY_SEARCH, SkillCapability.WEB_SEARCH,
        SkillCapability.DOCUMENT_READ_SELECTED, SkillCapability.MODEL_STATUS,
        SkillCapability.DEVICE_STATUS,
    }:
        return True
    if capability in {SkillCapability.REMINDER_CREATE, SkillCapability.REMINDER_CANCEL, SkillCapability.REMINDER_LIST}:
        return True
    if capability == SkillCapability.MEMORY_SAVE_EXPLICIT:
        return bool(runtime.memory.personal_memory_enabled)
    if capability == SkillCapability.SPEAK_TEXT:
        return shutil.which("termux-tts-speak") is not None
    if capability == SkillCapability.OPEN_APP:
        return _android_am() is not None
    return False
