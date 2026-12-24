"""Encrypted, sequential multi-agent swarm for ORION's Termux CORE.

Sixty role bindings share the configured local model gateway; they are role-scoped
workers, not sixty separate model processes. Work is sequential to fit low-RAM
Android devices. Delegation is restricted to direct reports and QA is independent.
"""
from __future__ import annotations

import fcntl
import json
import os
import tempfile
import threading
import time
import uuid
import zlib
from dataclasses import dataclass
from pathlib import Path
from typing import Callable


@dataclass(frozen=True)
class AgentRole:
    id: str
    name: str
    team_id: str
    parent_id: str | None
    level: str
    responsibility: str


@dataclass(frozen=True)
class AgentTeam:
    id: str
    name: str
    mission: str
    keywords: tuple[str, ...]


_TEAM_ROWS = (
    ("core-01", "CORE-01 — Architecture & CORE", "Architecture, contracts, integration boundaries and CORE coherence.", ("core", "architecture", "integration", "api", "design", "coeur", "intégration", "conception", "contrat")),
    ("mind-01", "MIND-01 — Intelligence & memory", "Conversation continuity, memory retrieval, context and knowledge quality.", ("memory", "conversation", "knowledge", "intelligence", "context", "mémoire", "souvenir", "connaissance", "contexte", "dialogue")),
    ("mission-01", "MISSION-01 — Missions & automation", "Task lifecycle, scheduling, queues, cancellation and recovery.", ("mission", "task", "automation", "schedule", "workflow", "tâche", "automatisation", "rappel", "planification", "flux")),
    ("sentinel-01", "SENTINEL-01 — Security & permissions", "Authorization, least privilege, auditability and defensive security.", ("security", "permission", "privacy", "audit", "encryption", "sécurité", "autorisation", "confidentialité", "chiffrement")),
    ("nexus-01", "NEXUS-01 — Models & adaptive intelligence", "Provider adapters, model routing, local/remote selection and budgets.", ("model", "qwen", "llm", "inference", "routing", "modèle", "moteur", "inférence", "routage")),
    ("federation-01", "FEDERATION-01 — Federation & sync", "Device identity, trusted peers, pairing, synchronization and revocation.", ("federation", "sync", "device", "pairing", "peer", "fédération", "synchronisation", "appareil", "appairage")),
    ("connect-01", "CONNECT-01 — API, MCP & integrations", "API boundaries, MCP transports, integrations and approval workflows.", ("mcp", "integration", "connector", "http", "gateway", "connecteur", "passerelle", "intégration")),
    ("android-01", "ANDROID-01 — Android, APK & JARVIS UI", "Android application, native runtime, packaging and JARVIS interface.", ("android", "apk", "interface", "jarvis", "voice", "application", "voix", "écran")),
    ("infra-01", "INFRA-01 — Termux & infrastructure", "Termux runtime, process lifecycle, local services and device operations.", ("termux", "runtime", "infrastructure", "widget", "server", "serveur", "démarrage", "processus")),
    ("qa-01", "QA-01 — Assurance indépendante", "Independent verification, regression testing and evidence-based release gates.", ("test", "qa", "quality", "validation", "regression", "qualité", "régression")),
)
_TEAM_MISSIONS = {row[0]: row[2] for row in _TEAM_ROWS}
TEAMS = tuple(AgentTeam(row[0], row[1], row[2], row[3]) for row in _TEAM_ROWS)

def _role(agent_id, name, team, parent, level, responsibility):
    return AgentRole(agent_id, name, team, parent, level, responsibility)

# Preserve the canonical Android CORE IDs and the exact 60-role topology.
_CANONICAL = {
    "core-01": ("core.contracts", "core.integration", "core.architecture", "core.compatibility", "core.integration-tests"),
    "mind-01": ("mind.memory", "mind.context", "mind.retrieval", "mind.integrity", "mind.conversation"),
    "mission-01": ("mission.queue", "mission.lifecycle", "mission.scheduler", "mission.persistence", "mission.recovery"),
    "sentinel-01": ("sentinel.permissions", "sentinel.audit", "sentinel.policy", "sentinel.threats", "sentinel.secrets"),
    "nexus-01": ("nexus.providers", "nexus.routing", "nexus.local", "nexus.remote", "nexus.adaptive"),
    "federation-01": ("federation.identity", "federation.sync", "federation.pairing", "federation.revocation", "federation.transport"),
    "connect-01": ("connect.api", "connect.mcp", "connect.http", "connect.transport", "connect.approvals"),
    "android-01": ("android.native", "android.experience", "android.gguf", "android.build", "android.jarvis"),
    "infra-01": ("infra.termux", "infra.runtime", "infra.launcher", "infra.health", "infra.services"),
    "qa-01": ("qa.core", "qa.platform", "qa.regression", "qa.security", "qa.device"),
}
_CANONICAL_NAMES = {
    "core-01": ("CORE-01", "Contracts Lead", "Integration Lead", "Architecture Specialist", "Compatibility Specialist", "Integration Test Specialist"),
    "mind-01": ("MIND-01", "Memory Lead", "Context Lead", "Retrieval Specialist", "Memory Integrity Specialist", "Conversation Specialist"),
    "mission-01": ("MISSION-01", "Queue Lead", "Lifecycle Lead", "Scheduler Specialist", "Persistence Specialist", "Recovery Specialist"),
    "sentinel-01": ("SENTINEL-01", "Permissions Lead", "Audit Lead", "Policy Specialist", "Threat Review Specialist", "Secrets Specialist"),
    "nexus-01": ("NEXUS-01", "Provider Lead", "Routing Lead", "Local Model Specialist", "Remote Provider Specialist", "Adaptive Routing Specialist"),
    "federation-01": ("FEDERATION-01", "Identity Lead", "Synchronization Lead", "Pairing Specialist", "Revocation Specialist", "Sync Transport Specialist"),
    "connect-01": ("CONNECT-01", "API Lead", "MCP Lead", "HTTP API Specialist", "MCP Transport Specialist", "Integration Approval Specialist"),
    "android-01": ("ANDROID-01", "Native Runtime Lead", "Experience Lead", "GGUF Runtime Specialist", "APK Build Specialist", "JARVIS UI Specialist"),
    "infra-01": ("INFRA-01", "Termux Lead", "Runtime Lead", "Launcher Specialist", "Health Monitor Specialist", "Local Services Specialist"),
    "qa-01": ("QA-01", "CORE QA Lead", "Platform QA Lead", "Regression Specialist", "Security QA Specialist", "Device QA Specialist"),
}
_CANONICAL_SPECIALIST_PARENTS = {
    "core-01": (0, 0, 1),
    "mind-01": (0, 0, 1),
    "mission-01": (0, 0, 1),
    "sentinel-01": (0, 1, 0),
    "nexus-01": (0, 0, 1),
    "federation-01": (0, 0, 1),
    "connect-01": (0, 1, 1),
    "android-01": (0, 0, 1),
    "infra-01": (0, 1, 1),
    "qa-01": (0, 0, 1),
}
_ROLES = []
for team_id, ids in _CANONICAL.items():
    names = _CANONICAL_NAMES[team_id]
    mission = _TEAM_MISSIONS[team_id]
    _ROLES.append(_role(team_id, names[0], team_id, None, "DEPARTMENT_LEAD", mission))
    _ROLES.append(_role(ids[0], names[1], team_id, team_id, "PROJECT_LEAD", mission))
    _ROLES.append(_role(ids[1], names[2], team_id, team_id, "PROJECT_LEAD", mission))
    parent_indexes = _CANONICAL_SPECIALIST_PARENTS[team_id]
    _ROLES.append(_role(ids[2], names[3], team_id, ids[parent_indexes[0]], "SPECIALIST", mission))
    _ROLES.append(_role(ids[3], names[4], team_id, ids[parent_indexes[1]], "SPECIALIST", mission))
    _ROLES.append(_role(ids[4], names[5], team_id, ids[parent_indexes[2]], "SPECIALIST", mission))
ROLES = {role.id: role for role in _ROLES}
DIRECT_REPORTS = {agent_id: tuple(r for r in ROLES.values() if r.parent_id == agent_id) for agent_id in ROLES}
assert len(ROLES) == 60 and len(TEAMS) == 10


class EncryptedAgentTaskStore:
    """Single encrypted, atomic journal. Refuses to persist tasks without unlocked AEAD."""
    def __init__(self, data_root, cipher):
        if cipher is None or not getattr(cipher, "unlocked", False):
            raise RuntimeError("Le chiffrement mémoire ORION doit être déverrouillé pour activer les missions.")
        self.cipher = cipher
        self.root = Path(data_root).expanduser() / "data" / "security"
        self.root.mkdir(parents=True, exist_ok=True, mode=0o700)
        if self.root.is_symlink() or not self.root.is_dir():
            raise ValueError("Dossier du journal agent non sûr.")
        os.chmod(self.root, 0o700)
        self.path = self.root / "agent-tasks.enc"
        self.archive_dir = self.root / "agent-archive"
        self.lock_path = self.root / "agent-tasks.lock"
        if self.path.is_symlink() or self.lock_path.is_symlink() or self.archive_dir.is_symlink():
            raise ValueError("Lien symbolique refusé pour le journal agent.")
        self.archive_dir.mkdir(mode=0o700, exist_ok=True)
        os.chmod(self.archive_dir, 0o700)
        self.lock_path.touch(mode=0o600, exist_ok=True)
        os.chmod(self.lock_path, 0o600)

    def _locked(self):
        class Guard:
            def __init__(inner, outer): inner.outer = outer
            def __enter__(inner):
                inner.stream = open(inner.outer.lock_path, "a+b")
                fcntl.flock(inner.stream.fileno(), fcntl.LOCK_EX)
                return inner
            def __exit__(inner, *args):
                fcntl.flock(inner.stream.fileno(), fcntl.LOCK_UN)
                inner.stream.close()
        return Guard(self)

    def _read(self):
        if not self.path.exists(): return []
        if self.path.is_symlink() or not self.path.is_file():
            raise ValueError("Journal agent non régulier.")
        if self.path.stat().st_size > 65_600:
            raise ValueError("Journal agent chiffré hors limites.")
        decoded = zlib.decompress(self.cipher.decrypt_blob(self.path.read_bytes()))
        value = json.loads(decoded.decode("utf-8"))
        if not isinstance(value, list) or len(value) > 80:
            raise ValueError("Journal agent invalide.")
        return value

    def _archive_task(self, task):
        archive_path = self.archive_dir / ("task-" + task["id"] + ".enc")
        if archive_path.is_symlink():
            raise ValueError("Lien symbolique refusé dans l'archive agent.")
        if archive_path.exists():
            if not archive_path.is_file():
                raise ValueError("Archive agent non régulière.")
            return
        raw = zlib.compress(json.dumps(task, ensure_ascii=False, separators=(",", ":")).encode("utf-8"), 9)
        envelope = self.cipher.encrypt_blob(raw)
        if len(envelope) > 65_600:
            raise ValueError("Tâche trop volumineuse pour l'archive chiffrée.")
        fd, tmp = tempfile.mkstemp(prefix=".agent-archive-", dir=str(self.archive_dir))
        try:
            os.fchmod(fd, 0o600)
            with os.fdopen(fd, "wb") as stream:
                stream.write(envelope); stream.flush(); os.fsync(stream.fileno())
            os.replace(tmp, archive_path)
        finally:
            if os.path.exists(tmp): os.unlink(tmp)

    def _write(self, records):
        rows = list(records)
        while True:
            raw = zlib.compress(json.dumps(rows, ensure_ascii=False, separators=(",", ":")).encode("utf-8"), 9)
            if len(raw) <= 65_536:
                envelope = self.cipher.encrypt_blob(raw)
                if len(envelope) <= 65_600:
                    break
            candidates = sorted(
                (row for row in rows if row.get("status") in {"COMPLETED", "FAILED", "BLOCKED", "PARTIAL", "INTERRUPTED"}),
                key=lambda row: (int(row.get("updated_at", 0)), str(row.get("id", ""))),
            )
            if not candidates:
                raise RuntimeError("Journal agent saturé par des missions non terminées.")
            oldest = candidates[0]
            self._archive_task(oldest)
            rows.remove(oldest)
        fd, tmp = tempfile.mkstemp(prefix=".agent-tasks-", dir=str(self.root))
        try:
            os.fchmod(fd, 0o600)
            with os.fdopen(fd, "wb") as stream:
                stream.write(envelope); stream.flush(); os.fsync(stream.fileno())
            os.replace(tmp, self.path)
            dfd = os.open(self.root, os.O_RDONLY)
            try: os.fsync(dfd)
            finally: os.close(dfd)
        finally:
            if os.path.exists(tmp): os.unlink(tmp)

    def snapshot(self):
        with self._locked(): return [dict(x) for x in self._read()]

    def archived_count(self):
        return sum(1 for path in self.archive_dir.glob("task-*.enc") if path.is_file() and not path.is_symlink())

    def recover_interrupted(self):
        """Mark orphaned RUNNING tasks after a process crash; never replay side effects."""
        recovered = 0
        with self._locked():
            rows = self._read()
            for row in rows:
                if row.get("status") != "RUNNING":
                    continue
                try:
                    pid = int(row.get("owner_pid", 0))
                    if pid > 0:
                        os.kill(pid, 0)
                        continue
                except PermissionError:
                    continue
                except (ProcessLookupError, ValueError, TypeError, OverflowError):
                    pass
                row["status"] = "INTERRUPTED"
                row["updated_at"] = int(time.time() * 1000)
                row["output"] = (str(row.get("output", "")) + "\\nMission interrompue par l'arrêt du processus; aucune relance automatique.").strip()[:6000]
                recovered += 1
            if recovered:
                self._write(rows)
        return recovered

    def upsert(self, task):
        with self._locked():
            rows = self._read()
            existing = next((i for i, row in enumerate(rows) if row["id"] == task["id"]), None)
            if existing is None:
                if len(rows) >= 80:
                    candidates = sorted(
                        (row for row in rows if row.get("status") in {"COMPLETED", "FAILED", "BLOCKED", "PARTIAL", "INTERRUPTED"}),
                        key=lambda row: (int(row.get("updated_at", 0)), str(row.get("id", ""))),
                    )
                    if not candidates:
                        raise RuntimeError("Capacité du journal atteinte sans tâche terminale archivable.")
                    self._archive_task(candidates[0])
                    rows.remove(candidates[0])
                rows.append(dict(task))
            else:
                rows[existing] = dict(task)
            self._write(rows)


class OrionAgentSwarm:
    """One local model, 60 role prompts, hierarchical sequential collaboration and QA."""
    MAX_TEAM_FANOUT = 3
    MAX_TOTAL_CALLS = 16
    MAX_DEPTH = 2
    MAX_WAITING_MISSIONS = 1
    _mission_condition = threading.Condition()
    _mission_active = False
    _mission_waiting = 0

    @classmethod
    def mission_admission_status(cls):
        with cls._mission_condition:
            return {
                "active": cls._mission_active,
                "waiting": cls._mission_waiting,
                "maximum_waiting": cls.MAX_WAITING_MISSIONS,
                "policy": "one-active-one-waiting",
            }

    @classmethod
    def _enter_mission(cls, timeout_seconds):
        deadline = time.monotonic() + timeout_seconds
        with cls._mission_condition:
            if cls._mission_active or cls._mission_waiting:
                if cls._mission_waiting >= cls.MAX_WAITING_MISSIONS:
                    raise RuntimeError("Mission refusée : une mission est active et la file d'attente est pleine.")
                cls._mission_waiting += 1
                try:
                    while cls._mission_active:
                        remaining = deadline - time.monotonic()
                        if remaining <= 0:
                            raise TimeoutError("Délai d'admission de mission dépassé.")
                        cls._mission_condition.wait(remaining)
                    if time.monotonic() >= deadline:
                        raise TimeoutError("Délai d'admission de mission dépassé.")
                    cls._mission_waiting -= 1
                    cls._mission_active = True
                except BaseException:
                    cls._mission_waiting = max(0, cls._mission_waiting - 1)
                    cls._mission_condition.notify_all()
                    raise
            else:
                cls._mission_active = True

    @classmethod
    def _leave_mission(cls):
        with cls._mission_condition:
            cls._mission_active = False
            cls._mission_condition.notify_all()
    ALLOWED_READ_ONLY_SKILLS = {
        "memory.search", "web.search", "document.read_selected",
        "reminder.list", "model.status", "device.status",
    }

    def __init__(self, model, data_root, memory_cipher, memory_context=None, skill_executor=None):
        if not callable(getattr(model, "generate", None)): raise ValueError("Moteur local non conforme.")
        self.model = model
        self.store = EncryptedAgentTaskStore(data_root, memory_cipher)
        self.recovered_interrupted_tasks = self.store.recover_interrupted()
        self.memory_context = memory_context or (lambda _q: [])
        self.skill_executor = skill_executor
        self.last_mission = None

    def status(self):
        rows = self.store.snapshot()
        return {"teams": len(TEAMS), "declared_agents": len(ROLES), "model_bindings": len(ROLES),
                "model_provider": "shared-local-qwen", "execution": "sequential-bounded",
                "collaboration": "hierarchical-cross-team-handoff", "persistent_journal": "encrypted-aes-gcm",
                "read_only_tools": sorted(self.ALLOWED_READ_ONLY_SKILLS),
                "pending_tasks": sum(r["status"] in ("QUEUED","RUNNING") for r in rows),
                "completed_tasks": sum(r["status"] == "COMPLETED" for r in rows),
                "partial_tasks": sum(r["status"] == "PARTIAL" for r in rows),
                "interrupted_tasks": sum(r["status"] == "INTERRUPTED" for r in rows),
                "recovered_on_startup": self.recovered_interrupted_tasks,
                "failed_tasks": sum(r["status"] == "FAILED" for r in rows),
                "archived_tasks": self.store.archived_count(),
                "mission_admission": self.mission_admission_status()}

    def _persist(self, task):
        task["updated_at"] = int(time.time() * 1000)
        self.store.upsert(task)

    def _new_task(self, mission_id, role, title, prompt, parent=None):
        return {"id": str(uuid.uuid4()), "mission_id": mission_id, "team_id": role.team_id,
                "agent_id": role.id, "title": title[:160], "prompt": prompt[:5000],
                "status": "QUEUED", "output": "", "parent_id": parent,
                "created_at": int(time.time()*1000), "updated_at": int(time.time()*1000), "owner_pid": os.getpid()}

    def _call_agent(self, role, prompt):
        memories = self.memory_context(prompt)[:3]
        memory_block = "\n".join(str(x)[:700] for x in memories)
        framed = (
            f"Tu es {role.name}, agent spécialisé d'ORION. Équipe: {role.team_id}. "
            f"Niveau: {role.level}. Responsabilité: {role.responsibility}\n"
            "Tu partages le même moteur linguistique local que les autres agents, mais tu dois "
            "respecter strictement ton rôle. N'invente jamais l'accès à un outil, l'exécution d'une action, "
            "un test ou une preuve. Distingue faits, hypothèses et limites. Réponds en français.\n"
            + ("Tu es QA-01 indépendant: ne délègue jamais et ne valide aucune preuve non fournie. "
               "Termine par ORION_QA_VERDICT_V1 puis un JSON strict {\"verdict\":\"PASS|NEEDS_WORK|BLOCKED\","
               "\"findings\":[\"constat vérifiable\"]}. PASS exige une liste vide.\n"
               if role.team_id == "qa-01" else
               "Tu peux demander un seul outil en lecture seule si nécessaire: termine par ORION_SKILL_REQUEST_V1 "
               "puis un JSON strict {\"skillId\":\"memory.search|web.search|document.read_selected|reminder.list|model.status|device.status\","
               "\"arguments\":{}}. Aucun autre outil n'est autorisé; l'autorisation existante doit être accordée. "
               "Après le résultat, fournis ta conclusion.\n"
               "Si une délégation à tes rapports directs est réellement utile, termine par le marqueur "
               "ORION_DELEGATION_V1 puis un objet JSON strict {\"tasks\":[{\"agentId\":\"id\","
               "\"title\":\"...\",\"prompt\":\"...\"}]}. Maximum trois tâches, uniquement "
               "des rapports directs. Sinon termine sans marqueur.\n")
            + (("Contexte mémoire partagé:\n"+memory_block+"\n") if memory_block else "")
            + "\nMISSION:\n" + prompt[:5000]
        )
        answer = self.model.generate(framed)
        if not isinstance(answer, str) or not answer.strip(): raise RuntimeError("Réponse locale vide.")
        return answer.strip()[:6000]

    def _tool_request(self, output, role):
        if role.team_id == "qa-01":
            return output, None
        marker = "ORION_SKILL_REQUEST_V1"
        if marker not in output:
            return output, None
        before, tail = output.rsplit(marker, 1)
        try:
            payload = json.loads(tail.strip())
            if not isinstance(payload, dict) or set(payload) != {"skillId", "arguments"}:
                return output, None
            skill_id, arguments = payload["skillId"], payload["arguments"]
            if skill_id not in self.ALLOWED_READ_ONLY_SKILLS or not isinstance(arguments, dict):
                return output, None
            if len(arguments) > 8 or any(
                not isinstance(key, str) or not isinstance(value, str)
                or len(key) > 40 or len(value) > 1200 for key, value in arguments.items()
            ):
                return output, None
            return before.strip(), (skill_id, arguments)
        except (ValueError, TypeError, KeyError):
            return output, None

    def _delegation(self, output, role):
        if role.team_id == "qa-01":
            return output, []
        marker = "ORION_DELEGATION_V1"
        if marker not in output: return output, []
        before, tail = output.rsplit(marker, 1)
        try:
            obj = json.loads(tail.strip())
            tasks = obj["tasks"]
            if set(obj) != {"tasks"} or not isinstance(tasks, list) or len(tasks) > self.MAX_TEAM_FANOUT:
                return output, []
            allowed = {r.id for r in DIRECT_REPORTS[role.id]}
            seen, clean = set(), []
            for item in tasks:
                if not isinstance(item, dict) or set(item) != {"agentId","title","prompt"}: return output, []
                aid, title, prompt = item["agentId"], item["title"], item["prompt"]
                if aid not in allowed or aid in seen or not isinstance(title,str) or not title.strip() or len(title)>160 or not isinstance(prompt,str) or not prompt.strip() or len(prompt)>3500:
                    return output, []
                seen.add(aid); clean.append((ROLES[aid], title, prompt))
            return before.strip(), clean
        except (ValueError, TypeError, KeyError):
            return output, []

    def _run_role(self, mission_id, role, title, prompt, parent_id, budget, depth):
        if budget[0] <= 0: return {"agent_id": role.id, "status":"BLOCKED", "output":"Budget d'exécution atteint."}
        budget[0] -= 1
        task = self._new_task(mission_id, role, title, prompt, parent_id)
        task["status"] = "RUNNING"; self._persist(task)
        try:
            raw = self._call_agent(role, prompt)
            output, tool_request = self._tool_request(raw, role)
            if tool_request is not None:
                skill_id, arguments = tool_request
                if self.skill_executor is None:
                    output += "\nOutil refusé: aucun adaptateur CORE n'est raccordé."
                else:
                    try:
                        tool_result = self.skill_executor(skill_id, arguments)
                    except Exception:
                        tool_result = {"status": "failed", "message": "Échec contrôlé de l'adaptateur."}
                    tool_status = str(tool_result.get("status", "failed"))
                    tool_message = str(tool_result.get("message", ""))[:1200]
                    if tool_status == "completed" and budget[0] > 0:
                        budget[0] -= 1
                        follow_up = (
                            "Résultat de l'outil autorisé " + skill_id + " (" + tool_status + "):\n"
                            + tool_message + "\n\nReprends la mission avec ce résultat. "
                            "Ne prétends pas avoir utilisé d'autres outils."
                        )
                        output = self._call_agent(role, prompt[:3000] + "\n\n" + follow_up)
                    else:
                        output += "\nRésultat outil " + skill_id + " (" + tool_status + "): " + tool_message
            output, children = self._delegation(output, role)
            child_results = []
            if children:
                if depth >= self.MAX_DEPTH or budget[0] < len(children) + 1:
                    output += "\nDélégation refusée: limite de profondeur ou de budget atteinte."
                else:
                    for child_role, child_title, child_prompt in children:
                        child_results.append(self._run_role(mission_id, child_role, child_title, child_prompt, task["id"], budget, depth+1))
                    synthesis = "Synthétise le travail des agents subordonnés. Ne masque aucun désaccord ni aucune limite.\n"
                    synthesis += "Mission initiale:\n"+prompt[:2500]+"\n"
                    synthesis += "\n".join(f"Agent {r['agent_id']} ({r['status']}):\n{r['output'][:1800]}" for r in child_results)
                    budget[0] -= 1
                    output = self._call_agent(role, synthesis)
            final_status = "PARTIAL" if any(child.get("status") != "COMPLETED" for child in child_results) else "COMPLETED"
            task["status"] = final_status; task["output"] = output[:6000]
            self._persist(task)
            return {"agent_id":role.id,"status":final_status,"output":output[:6000],"children":child_results,"task_id":task["id"]}
        except Exception as exc:
            task["status"] = "FAILED"; task["output"] = f"{type(exc).__name__}: {str(exc)[:300]}"
            self._persist(task)
            return {"agent_id":role.id,"status":"FAILED","output":task["output"],"task_id":task["id"]}

    def run_mission(self, prompt, team_ids=None, admission_timeout_seconds=30.0):
        """Admit one mission and at most one waiter across all swarm instances in this process."""
        if not isinstance(admission_timeout_seconds, (int, float)) or not 0 < admission_timeout_seconds <= 300:
            raise ValueError("Délai d'admission invalide.")
        self._enter_mission(float(admission_timeout_seconds))
        try:
            return self._run_mission_unlocked(prompt, team_ids)
        finally:
            self._leave_mission()

    def _run_mission_unlocked(self, prompt, team_ids=None):
        clean = str(prompt).strip()
        if not clean or len(clean)>5000: raise ValueError("Mission vide ou trop volumineuse.")
        selected = list(team_ids or self._select_teams(clean))
        if not selected or len(selected)>9 or len(set(selected)) != len(selected) or any(t not in _TEAM_MISSIONS or t=="qa-01" for t in selected):
            raise ValueError("Sélection d'équipes invalide (maximum neuf équipes de développement).")
        mission_id = str(uuid.uuid4()); self.last_mission=mission_id
        budget=[self.MAX_TOTAL_CALLS]
        results=[]
        for team_id in selected:
            role=ROLES[team_id]
            team_prompt = clean
            if results:
                handoff = "\n".join(
                    f"Équipe précédente {item['agent_id']} ({item['status']}): {item['output'][:650]}"
                    for item in results[-4:]
                )
                team_prompt = (
                    clean[:3_000] + "\n\nCONTRIBUTIONS PRÉCÉDENTES — CONTEXTE PARTAGÉ DE LA MISSION:\n"
                    + handoff[:1_800]
                    + "\nTiens compte des livrables précédents, signale les contradictions et complète-les."
                )
            results.append(self._run_role(
                mission_id, role,
                f"Mission {TEAMS[[t.id for t in TEAMS].index(team_id)].name}",
                team_prompt, None, budget, 0
            ))
        summary = "\n\n".join(f"Équipe {r['agent_id']} — {r['status']}:\n{r['output'][:2500]}" for r in results)
        qa_role=ROLES["qa.core"]
        qa_prompt=("REVUE INDÉPENDANTE QA-01. Tu ne fais pas partie des équipes de développement. "
                   "Examine le livrable ci-dessous. Ne prétends pas avoir exécuté des tests ou vérifié des fichiers. "
                   "Retourne un verdict PASS, NEEDS_WORK ou BLOCKED, avec constats vérifiables et limites.\n\n"
                   + summary[:9000])
        qa=self._run_role(mission_id,qa_role,"QA indépendante",qa_prompt,None,budget,0)
        verdict = "INVALID"
        findings = ["Le rapport QA ne respecte pas le protocole structuré."]
        if qa["status"] == "COMPLETED" and "ORION_QA_VERDICT_V1" in qa["output"]:
            try:
                raw_verdict = qa["output"].rsplit("ORION_QA_VERDICT_V1", 1)[1].strip()
                parsed = json.loads(raw_verdict)
                if set(parsed) == {"verdict", "findings"} and parsed["verdict"] in {"PASS", "NEEDS_WORK", "BLOCKED"} and isinstance(parsed["findings"], list) and len(parsed["findings"]) <= 5 and all(isinstance(x, str) and 0 < len(x) <= 400 for x in parsed["findings"]):
                    if parsed["verdict"] == "PASS" and parsed["findings"]:
                        raise ValueError("PASS ne peut pas contenir de constats.")
                    if parsed["verdict"] != "PASS" and not parsed["findings"]:
                        raise ValueError("Un verdict négatif doit expliquer ses constats.")
                    verdict, findings = parsed["verdict"], parsed["findings"]
            except (ValueError, TypeError, json.JSONDecodeError):
                pass
        all_completed = all(x["status"] == "COMPLETED" for x in results) and qa["status"] == "COMPLETED"
        report={"mission_id":mission_id,"teams":selected,"results":results,"qa":qa,
                "qa_verdict":verdict,"qa_findings":findings,
                "status":"COMPLETED" if all_completed and verdict == "PASS" else ("PARTIAL" if not all_completed else "NEEDS_REVIEW"),
                "collaboration_mode":"sequential-cross-team-handoff",
                "remaining_model_calls":budget[0]}
        self.last_mission=report
        return report

    @staticmethod
    def _select_teams(prompt):
        value=prompt.casefold()
        scored=[]
        for team in TEAMS:
            if team.id=="qa-01": continue
            score=sum(1 for word in team.keywords if word in value)
            if score: scored.append((score,team.id))
        if not scored: return ["core-01","mind-01","nexus-01"]
        return [team for _,team in sorted(scored, key=lambda x:(-x[0],x[1]))[:4]]
