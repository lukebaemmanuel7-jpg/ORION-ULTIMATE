from __future__ import annotations
import sys, tempfile, threading, time, unittest
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from core.coordinator import BoundedCoordinator, QueueFull
from core.orchestrator import OrionServerCore

class FakeCapabilities:
    def calculate(self, text):
        if text == "2+2": return {"expression":"2+2","result":"4","verified":True}
        return None
    def knowledge_status(self): return {"available":True,"knowledge_files":0}
    def plan_web_research(self, text): return None
    def parse_document(self, file_name, data, mime_type=None):
        return {"status":"extracted","file_name":file_name,"text":data.decode("utf-8"),"persisted":False}
class FakeModel:
    available = False
    def generate(self, text): raise AssertionError("not configured")

class CoordinatorTests(unittest.TestCase):
    def test_rejects_third_request(self):
        gate = BoundedCoordinator()
        entered = threading.Event()
        release = threading.Event()
        def active():
            with gate.slot("active"):
                entered.set(); release.wait(2)
        first = threading.Thread(target=active); first.start()
        self.assertTrue(entered.wait(1))
        queued = threading.Event()
        def waiting():
            with gate.slot("waiting"): queued.set()
        second = threading.Thread(target=waiting); second.start()
        deadline = time.time()+1
        while gate.status()["waiting"] != 1 and time.time()<deadline: time.sleep(.005)
        with self.assertRaises(QueueFull):
            with gate.slot("third"): pass
        release.set(); first.join(1); second.join(1)
        self.assertTrue(queued.is_set())
        self.assertEqual(gate.status()["completed"],2)
    def test_timeout_removes_waiter(self):
        gate = BoundedCoordinator(wait_timeout=.02)
        with gate.slot("active"):
            errors=[]
            def wait():
                try:
                    with gate.slot("wait"): pass
                except Exception as e: errors.append(e)
            thread=threading.Thread(target=wait); thread.start(); thread.join(.5)
            self.assertIsInstance(errors[0], TimeoutError)
        self.assertEqual(gate.status()["waiting"],0)

class CoreTests(unittest.TestCase):
    def test_deterministic_capability_has_priority(self):
        core=OrionServerCore(FakeCapabilities(),FakeModel())
        result=core.execute("2+2")
        self.assertEqual(result["result"]["result"],"4")
        self.assertTrue(result["verified"])
    def test_model_is_not_fabricated_when_unavailable(self):
        core=OrionServerCore(FakeCapabilities(),FakeModel())
        result=core.execute("Explique les télécommunications")
        self.assertEqual(result["status"],"CAPABILITY_UNAVAILABLE")
    def test_private_context_is_used_only_for_language_generation(self):
        class CapturingModel:
            available = True
            def __init__(self): self.prompt = None
            def generate(self, prompt): self.prompt = prompt; return "réponse"
        model = CapturingModel()
        core = OrionServerCore(FakeCapabilities(), model)
        result = core.execute(
            "Explique les télécommunications",
            context={
                "conversation": [{"role": "USER", "content": "contexte récent"}],
                "memories": [{"title": "préférence", "content": "réponse concise"}],
                "knowledge": [],
            },
        )
        self.assertEqual(result["status"], "COMPLETED")
        self.assertIn("contexte récent", model.prompt)
        self.assertIn("réponse concise", model.prompt)

    def test_context_shape_is_validated_before_any_routing(self):
        core = OrionServerCore(FakeCapabilities(), FakeModel())
        with self.assertRaises(ValueError):
            core.execute("cherche sur le web : 5G", context={"unknown": ["private"]})

    def test_knowledge_is_routed_through_core(self):
        core=OrionServerCore(FakeCapabilities(),FakeModel())
        result=core.execute("statut de la bibliothèque Kiwix")
        self.assertEqual(result["capability"],"knowledge.library")
    def test_knowledge_explanation_is_not_misrouted_to_status(self):
        core=OrionServerCore(FakeCapabilities(),FakeModel())
        self.assertEqual(core.classify("Explique le fonctionnement de la bibliothèque Kiwix"),"language.generate")
    def test_unconnected_domains_fail_closed_without_model_fallback(self):
        core=OrionServerCore(FakeCapabilities(),FakeModel())
        cases = {
            "cherche dans kiwix : astronomie": "knowledge.kiwix_search",
            "lis le document joint": "documents.parse",
            "rappelle-toi ce que je t'ai dit": "memory.private_vault",
            "synchronise mes appareils": "federation.sync",
            "révoque le pair distant": "federation.revocation",
            "lance un agent de recherche": "agents.execute",
            "ouvre whatsapp": "automation.termux",
        }
        for prompt, capability in cases.items():
            with self.subTest(prompt=prompt):
                result = core.execute(prompt)
                self.assertEqual(result["status"], "CAPABILITY_UNAVAILABLE")
                self.assertEqual(result["capability"], capability)


    def test_document_parsing_is_admitted_by_the_same_core_scheduler(self):
        core = OrionServerCore(FakeCapabilities(), FakeModel())
        result = core.parse_document("notes.txt", b"ORION document", "text/plain")
        self.assertEqual(result["status"], "COMPLETED")
        self.assertEqual(result["capability"], "documents.parse")
        self.assertEqual(result["result"]["text"], "ORION document")
        self.assertEqual(core.coordinator.status()["completed"], 1)

    def test_legacy_core_not_instantiated(self):
        core=OrionServerCore(FakeCapabilities(),FakeModel())
        self.assertFalse(core.status()["legacy_core_instantiated"])

if __name__ == "__main__": unittest.main()
