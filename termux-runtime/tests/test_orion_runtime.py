import os, sqlite3, tempfile, unittest
from contextlib import contextmanager
from pathlib import Path
from unittest.mock import patch
import orion_runtime as runtime

@contextmanager
def managed_test_connection(path):
    db = sqlite3.connect(path)
    try:
        with db:
            yield db
    finally:
        db.close()



class RuntimeTests(unittest.TestCase):
    def test_environment_overrides_dotenv(self):
        with tempfile.TemporaryDirectory() as home:
            root=Path(home); (root/".orion-env").write_text("ORION_BRIDGE_PORT=8123\n")
            with patch.object(runtime,"HOME",root), patch.dict(os.environ,{"ORION_BRIDGE_PORT":"8124"},clear=True):
                self.assertEqual(runtime.config()["ORION_BRIDGE_PORT"],"8124")
    def test_model_candidates_only_use_existing_files(self):
        with tempfile.TemporaryDirectory() as root:
            model=Path(root)/"qwen.gguf"; model.write_bytes(b"test")
            with patch.object(runtime,"memory_mb",return_value=700):
                self.assertEqual([x[0] for x in runtime.candidates({"ORION_QWEN_0_5B_MODEL":str(model)})],["0.5B"])
                self.assertEqual(runtime.candidates({}),[])
    def test_database_is_idempotent_and_non_destructive(self):
        with tempfile.TemporaryDirectory() as root:
            data=Path(root)/"data"; dbfile=data/"runtime.sqlite3"
            with patch.object(runtime,"DATA",data),patch.object(runtime,"DB_FILE",dbfile):
                runtime.init_db()
                with managed_test_connection(dbfile) as db: db.execute("INSERT INTO memory(content,created_at) VALUES(?,?)",("kept",1.0))
                runtime.init_db()
                with managed_test_connection(dbfile) as db: self.assertEqual(db.execute("SELECT content FROM memory").fetchone()[0],"kept")
    def test_memory_api_storage_is_deduplicated_and_readable(self):
        with tempfile.TemporaryDirectory() as root:
            data=Path(root)/"data"; dbfile=data/"runtime.sqlite3"
            with patch.object(runtime,"DATA",data),patch.object(runtime,"DB_FILE",dbfile):
                runtime.init_db()
                runtime.add_memory("Préférence de test")
                runtime.add_memory("Préférence de test")
                self.assertEqual(runtime.read_memory(),["Préférence de test"])
    def test_inference_probe_requires_a_real_nonempty_response(self):
        with patch.object(runtime,"infer",return_value="OK"):
            self.assertTrue(runtime.inference_probe({})["success"])
        with patch.object(runtime,"infer",side_effect=RuntimeError("offline")):
            self.assertFalse(runtime.inference_probe({})["success"])
    def test_chat_identity_is_injected_as_system_message(self):
        messages=runtime.build_chat_messages([("user","Bonjour")],[],{})
        self.assertEqual(messages[0]["role"],"system")
        self.assertIn("majordome artificiel",messages[0]["content"])
        self.assertIn("Comprendre. Anticiper. Analyser. Agir.",messages[0]["content"])
        self.assertEqual(messages[1],{"role":"user","content":"Bonjour"})
    def test_chat_identity_is_honest_about_unavailable_features(self):
        system=runtime.build_chat_messages([],[],{})[0]["content"]
        self.assertIn("Tu ne peux pas exécuter d'actions Android",system)
        self.assertIn("Ne prétends pas avoir accès au Web",system)
    def test_chat_context_is_bounded_and_keeps_latest_turn(self):
        messages=runtime.build_chat_messages([("user","ancien"),("assistant","x"*5000),("user","dernier")],[],{"ORION_CONTEXT_MAX_CHARS":"2200"})
        self.assertLessEqual(sum(len(m["content"]) for m in messages),2200)
        self.assertEqual(messages[-1]["content"],"dernier")
    def test_status_payload_exposes_versioned_contract_and_truthful_encryption_state(self):
        with patch.object(runtime,"model_ready",return_value=True), patch.object(runtime,"data_ready",return_value=True):
            payload=runtime.status_payload()
        self.assertEqual(payload["api_version"],"1")
        self.assertEqual(payload["service"],"ORION")
        self.assertEqual(payload["runtime_state"],"ready")
        self.assertTrue(payload["model_status"]["available"])
        self.assertTrue(payload["memory"]["available"])
        self.assertFalse(payload["memory"]["encrypted"])
        self.assertTrue(payload["conversation"]["history_enabled"])

    def test_status_payload_reports_degraded_when_model_or_store_is_unavailable(self):
        with patch.object(runtime,"model_ready",return_value=False), patch.object(runtime,"data_ready",return_value=True):
            payload=runtime.status_payload()
        self.assertEqual(payload["runtime_state"],"degraded")
        self.assertFalse(payload["ready"])
        self.assertFalse(payload["model_status"]["available"])

    def test_never_claim_pid_one_is_owned(self):
        self.assertFalse(runtime.owned({"pid":1}))
if __name__=="__main__": unittest.main()
