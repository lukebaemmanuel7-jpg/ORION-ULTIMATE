import json
import tempfile
import threading
import time
import unittest
import uuid
import sys
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from orion_agents import EncryptedAgentTaskStore, OrionAgentSwarm, ROLES, TEAMS, DIRECT_REPORTS
from orion_memory_crypto import OrionMemoryEncryption


class FakeCipher:
    unlocked = True
    def encrypt_blob(self, value):
        return b"TEST-ENCRYPTED:" + bytes(b ^ 0xA5 for b in value)
    def decrypt_blob(self, value):
        if not value.startswith(b"TEST-ENCRYPTED:"):
            raise ValueError("bad envelope")
        return bytes(b ^ 0xA5 for b in value[len(b"TEST-ENCRYPTED:"):])


class FakeModel:
    def __init__(self):
        self.calls = []
        self.delegated = False
    def generate(self, prompt):
        self.calls.append(prompt)
        if "Tu es CORE-01" in prompt and not self.delegated:
            self.delegated = True
            return ('Analyse initiale.\nORION_DELEGATION_V1\n' +
                    json.dumps({"tasks":[{"agentId":"core.contracts","title":"Contrats","prompt":"Examiner les contrats CORE."}]}))
        if "REVUE INDÉPENDANTE QA-01" in prompt:
            return "ORION_QA_VERDICT_V1\n" + json.dumps({"verdict":"PASS","findings":[]})
        return "Livrable vérifiable de l'agent."


class ToolRequestModel:
    def __init__(self):
        self.calls = []
        self.requested = False
    def generate(self, prompt):
        self.calls.append(prompt)
        if "Tu es CORE-01" in prompt and not self.requested:
            self.requested = True
            return ("Consultation nécessaire.\nORION_SKILL_REQUEST_V1\n" +
                    json.dumps({"skillId":"model.status","arguments":{}}))
        if "REVUE INDÉPENDANTE QA-01" in prompt:
            return "ORION_QA_VERDICT_V1\n" + json.dumps({"verdict":"PASS","findings":[]})
        return "Synthèse utilisant le résultat autorisé."


class AgentSwarmTests(unittest.TestCase):
    def test_canonical_organization_has_ten_teams_and_sixty_roles(self):
        self.assertEqual(len(TEAMS), 10)
        self.assertEqual(len(ROLES), 60)
        self.assertEqual(len([r for r in ROLES.values() if r.level == "DEPARTMENT_LEAD"]), 10)
        self.assertTrue(all(len(DIRECT_REPORTS[r.id]) <= 2 for r in ROLES.values()))
        expected_reports = {
            "core.contracts": {"core.architecture", "core.compatibility"},
            "core.integration": {"core.integration-tests"},
            "mind.memory": {"mind.retrieval", "mind.integrity"},
            "mind.context": {"mind.conversation"},
            "mission.queue": {"mission.scheduler", "mission.persistence"},
            "mission.lifecycle": {"mission.recovery"},
            "nexus.providers": {"nexus.local", "nexus.remote"},
            "nexus.routing": {"nexus.adaptive"},
            "android.native": {"android.gguf", "android.build"},
            "android.experience": {"android.jarvis"},
            "qa.core": {"qa.regression", "qa.security"},
            "qa.platform": {"qa.device"},
        }
        for parent, children in expected_reports.items():
            self.assertEqual({role.id for role in DIRECT_REPORTS[parent]}, children)

    def test_french_mission_keywords_select_relevant_teams(self):
        self.assertEqual(["mind-01"], OrionAgentSwarm._select_teams("Améliorer la mémoire et le contexte."))
        self.assertEqual(["sentinel-01"], OrionAgentSwarm._select_teams("Renforcer la sécurité et les autorisations."))

    def test_store_fails_closed_without_unlocked_encryption(self):
        with tempfile.TemporaryDirectory() as root:
            with self.assertRaises(RuntimeError):
                EncryptedAgentTaskStore(root, None)

    def test_task_journal_is_encrypted_and_survives_reopen(self):
        with tempfile.TemporaryDirectory() as root:
            cipher = FakeCipher()
            store = EncryptedAgentTaskStore(root, cipher)
            store.upsert({"id":"task-1","status":"COMPLETED","output":"secret deliverable"})
            raw = (Path(root) / "data/security/agent-tasks.enc").read_bytes()
            self.assertNotIn(b"secret deliverable", raw)
            reopened = EncryptedAgentTaskStore(root, cipher)
            self.assertEqual(reopened.snapshot()[0]["output"], "secret deliverable")

    def test_agent_tools_use_the_existing_permission_gated_skill_executor(self):
        with tempfile.TemporaryDirectory() as root:
            model = ToolRequestModel()
            calls = []
            def execute(skill_id, arguments):
                calls.append((skill_id, dict(arguments)))
                return {"status":"completed","message":"Qwen local disponible."}
            swarm = OrionAgentSwarm(model, root, FakeCipher(), skill_executor=execute)
            report = swarm.run_mission("Vérifier l'état du moteur local.", team_ids=["core-01"])
            self.assertEqual(report["status"], "COMPLETED")
            self.assertEqual(calls, [("model.status", {})])
            self.assertTrue(any("Qwen local disponible." in prompt for prompt in model.calls))

    def test_department_outputs_are_handed_to_the_next_team(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            swarm = OrionAgentSwarm(model, root, FakeCipher())
            report = swarm.run_mission(
                "Améliorer l'architecture et la mémoire partagée.",
                team_ids=["core-01", "mind-01"],
            )
            self.assertEqual(report["status"], "COMPLETED")
            self.assertEqual(report["collaboration_mode"], "sequential-cross-team-handoff")
            self.assertTrue(any(
                "CONTRIBUTIONS PRÉCÉDENTES" in prompt and "core-01" in prompt
                for prompt in model.calls
            ))

    def test_all_nine_departments_can_complete_one_bounded_mission(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            swarm = OrionAgentSwarm(model, root, FakeCipher())
            team_ids = [team.id for team in TEAMS if team.id != "qa-01"]
            report = swarm.run_mission("Auditer et améliorer le CORE ORION.", team_ids=team_ids)
            self.assertEqual(len(report["teams"]), 9)
            self.assertEqual(report["status"], "COMPLETED")
            self.assertEqual(report["qa_verdict"], "PASS")
            self.assertLessEqual(len(model.calls), swarm.MAX_TOTAL_CALLS)

    def test_orphaned_running_tasks_are_marked_interrupted_without_replay(self):
        with tempfile.TemporaryDirectory() as root:
            store = EncryptedAgentTaskStore(root, FakeCipher())
            store.upsert({
                "id": str(uuid.uuid4()), "status": "RUNNING",
                "owner_pid": 2_000_000_000, "output": "",
                "created_at": 1, "updated_at": 1,
            })
            swarm = OrionAgentSwarm(FakeModel(), root, FakeCipher())
            status = swarm.status()
            self.assertEqual(status["recovered_on_startup"], 1)
            self.assertEqual(status["interrupted_tasks"], 1)
            self.assertEqual(status["pending_tasks"], 0)

    def test_completed_tasks_are_archived_as_individual_encrypted_records(self):
        with tempfile.TemporaryDirectory() as root:
            store = EncryptedAgentTaskStore(root, FakeCipher())
            for index in range(82):
                store.upsert({
                    "id": str(uuid.uuid4()), "status": "COMPLETED",
                    "output": "private result " + str(index),
                    "created_at": index, "updated_at": index,
                })
            self.assertEqual(len(store.snapshot()), 80)
            self.assertEqual(store.archived_count(), 2)
            archived = list((Path(root) / "data/security/agent-archive").glob("task-*.enc"))
            self.assertEqual(len(archived), 2)
            self.assertTrue(all(b"private result" not in item.read_bytes() for item in archived))

    def test_hierarchical_collaboration_and_independent_qa(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            swarm = OrionAgentSwarm(model, root, FakeCipher())
            report = swarm.run_mission("Finaliser l'architecture et les contrats du CORE.")
            self.assertEqual(report["status"], "COMPLETED")
            self.assertEqual(report["qa_verdict"], "PASS")
            self.assertEqual(report["teams"], ["core-01"])
            self.assertEqual(report["results"][0]["children"][0]["agent_id"], "core.contracts")
            self.assertEqual(report["qa"]["agent_id"], "qa.core")
            self.assertGreaterEqual(len(model.calls), 4)
            self.assertEqual(swarm.status()["completed_tasks"], 3)


    def test_task_journal_uses_real_aes_gcm_and_survives_lock_unlock(self):
        with tempfile.TemporaryDirectory() as root:
            cipher = OrionMemoryEncryption(Path(root) / "memory-keyring.json")
            cipher.initialize("ORION test passphrase 2026")
            store = EncryptedAgentTaskStore(root, cipher)
            store.upsert({
                "id": "real-aead-task", "status": "COMPLETED",
                "output": "secret deliverable protected by AES-GCM",
                "created_at": 1, "updated_at": 1,
            })
            journal = Path(root) / "data/security/agent-tasks.enc"
            raw = journal.read_bytes()
            self.assertNotIn(b"secret deliverable", raw)
            reopened = EncryptedAgentTaskStore(root, cipher)
            self.assertEqual(
                "secret deliverable protected by AES-GCM",
                reopened.snapshot()[0]["output"],
            )
            cipher.lock()
            with self.assertRaises(RuntimeError):
                reopened.snapshot()
            cipher.unlock("ORION test passphrase 2026")
            resumed = EncryptedAgentTaskStore(root, cipher)
            self.assertEqual("COMPLETED", resumed.snapshot()[0]["status"])
            cipher.lock()

    def test_task_journal_rejects_tampered_real_aes_gcm_ciphertext(self):
        with tempfile.TemporaryDirectory() as root:
            cipher = OrionMemoryEncryption(Path(root) / "memory-keyring.json")
            cipher.initialize("ORION tamper test passphrase")
            store = EncryptedAgentTaskStore(root, cipher)
            store.upsert({
                "id": "tamper-task", "status": "COMPLETED",
                "output": "authenticated payload", "created_at": 1, "updated_at": 1,
            })
            journal = Path(root) / "data/security/agent-tasks.enc"
            raw = bytearray(journal.read_bytes())
            raw[-1] ^= 1
            journal.write_bytes(raw)
            with self.assertRaises(ValueError):
                EncryptedAgentTaskStore(root, cipher).snapshot()
            cipher.lock()


if __name__ == "__main__":
    unittest.main()


    def test_mission_admission_allows_one_active_and_one_waiting(self):
        entered = threading.Event()
        release = threading.Event()
        errors = []
        reports = []

        class BlockingModel:
            def generate(self, prompt):
                if "REVUE INDÉPENDANTE QA-01" in prompt:
                    return "ORION_QA_VERDICT_V1\\n" + json.dumps({"verdict":"PASS","findings":[]})
                entered.set()
                if not release.wait(4):
                    raise TimeoutError("test release timed out")
                return "Livrable contrôlé."

        with tempfile.TemporaryDirectory() as root:
            swarm_a = OrionAgentSwarm(BlockingModel(), root, FakeCipher())
            swarm_b = OrionAgentSwarm(BlockingModel(), root, FakeCipher())

            def run(swarm):
                try:
                    reports.append(swarm.run_mission("Mission de contrôle", ["core-01"], admission_timeout_seconds=3))
                except Exception as exc:
                    errors.append(exc)

            first = threading.Thread(target=run, args=(swarm_a,))
            first.start()
            self.assertTrue(entered.wait(2), "La première mission n'a pas démarré.")

            second = threading.Thread(target=run, args=(swarm_b,))
            second.start()
            deadline = time.monotonic() + 2
            while time.monotonic() < deadline and self.__class__ is not None:
                if OrionAgentSwarm.mission_admission_status()["waiting"] == 1:
                    break
                time.sleep(0.01)
            self.assertEqual(OrionAgentSwarm.mission_admission_status()["waiting"], 1)
            with self.assertRaises(RuntimeError):
                swarm_a.run_mission("Troisième mission", ["core-01"], admission_timeout_seconds=0.2)

            release.set()
            first.join(4)
            second.join(4)
            self.assertFalse(first.is_alive())
            self.assertFalse(second.is_alive())
            self.assertEqual(errors, [])
            self.assertEqual(len(reports), 2)
            self.assertTrue(all(report["status"] == "COMPLETED" for report in reports))
            self.assertEqual(OrionAgentSwarm.mission_admission_status()["active"], False)
            self.assertEqual(OrionAgentSwarm.mission_admission_status()["waiting"], 0)
