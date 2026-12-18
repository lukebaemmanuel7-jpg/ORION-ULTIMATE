import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from start_orion_termux import cleanup_resources, validate_model_endpoint


class CleanupResourcesTests(unittest.TestCase):
    def test_script_main_guard_runs_after_all_helpers(self):
        source = Path(__file__).resolve().parents[1] / "start_orion_termux.py"
        text = source.read_text(encoding="utf-8")
        guard = text.index('if __name__ == "__main__":')
        self.assertGreater(guard, text.index("def cleanup_resources("))
        self.assertGreater(guard, text.index("def json_status("))
        self.assertGreater(guard, text.index("class OfflineProvider:"))

    def test_home_shortcut_passes_supervisor_port_to_local_qwen_client(self):
        shortcut = Path(__file__).resolve().parents[1] / "install_orion_shortcut.sh"
        source = shortcut.read_text(encoding="utf-8")
        self.assertIn('--model-url "http://127.0.0.1:\\${ORION_QWEN_PORT:-8080}"', source)
        self.assertIn('--adaptive-model', source)

    def test_android_run_command_launches_the_unified_adaptive_runtime(self):
        root = Path(__file__).resolve().parents[1]
        start_wrapper = (root / "bin" / "orion-android-start.sh").read_text(encoding="utf-8")
        cli = (root / "bin" / "orion").read_text(encoding="utf-8")
        self.assertIn('"$CLI" start', start_wrapper)
        self.assertIn("start_orion_termux.py", cli)
        self.assertIn("--adaptive-model --web --save-conversations", cli)
        self.assertIn("ORION_DATA_ROOT", cli)

    def test_deployment_installs_the_android_lifecycle_wrappers(self):
        root = Path(__file__).resolve().parents[1]
        deploy = (root / "deploy_orion_runtime.sh").read_text(encoding="utf-8")
        self.assertIn("install_wrapper orion", deploy)
        self.assertIn("install_wrapper orion-android-start.sh", deploy)
        self.assertIn("install_wrapper orion-android-stop.sh", deploy)
        self.assertIn("RUNTIME_DEST", deploy)

    def test_passive_federation_status_cli_never_claims_runtime_activation(self):
        source = Path(__file__).resolve().parents[1] / "start_orion_termux.py"
        source_text = source.read_text(encoding="utf-8")
        self.assertIn('"--federation-authority-status"', source_text)
        self.assertIn('federation_startup_snapshot(', source_text)
        self.assertIn('"cryptographic_signature_checked": False', source_text)
        self.assertIn('"handler_configured": False', source_text)

    def test_model_url_defaults_to_configured_qwen_port(self):
        source = Path(__file__).resolve().parents[1] / "start_orion_termux.py"
        source_text = source.read_text(encoding="utf-8")
        self.assertIn("os.environ.get('ORION_QWEN_PORT', '8080')", source_text)

    def test_unconfigured_memory_keyring_never_falls_back_to_plaintext_implicitly(self):
        source = Path(__file__).resolve().parents[1] / "start_orion_termux.py"
        source_text = source.read_text(encoding="utf-8")
        self.assertIn("Démarrage refusé pour empêcher ", source_text)
        self.assertIn("--memory-encryption initialize", source_text)
        self.assertIn("--memory-encryption off", source_text)
        self.assertNotIn(
            'print("AVERTISSEMENT : aucun trousseau mémoire configuré; données existantes conservées sans modification.")',
            source_text,
        )

    def test_model_endpoint_rejects_client_supervisor_port_mismatch(self):
        with self.assertRaisesRegex(ValueError, "ne correspond pas"):
            validate_model_endpoint("http://127.0.0.1:8080", 8081)

    def test_model_endpoint_accepts_matching_custom_port(self):
        validate_model_endpoint("http://127.0.0.1:8081", 8081)

    def test_model_endpoint_rejects_non_loopback_host(self):
        with self.assertRaises(ValueError):
            validate_model_endpoint("http://example.com:8081", 8081)

    def test_model_endpoint_rejects_https_before_supervisor_start(self):
        with self.assertRaises(ValueError):
            validate_model_endpoint("https://127.0.0.1:8081", 8081)

    def test_model_endpoint_rejects_path_query_and_credentials(self):
        for url in (
            "http://127.0.0.1:8081/v1",
            "http://127.0.0.1:8081/?redirect=1",
            "http://user@127.0.0.1:8081",
        ):
            with self.subTest(url=url):
                with self.assertRaises(ValueError):
                    validate_model_endpoint(url, 8081)

    def test_supervisor_and_lock_are_released_if_runtime_close_fails(self):
        events = []
        class Runtime:
            def close(self):
                events.append("runtime")
                raise RuntimeError("close failed")
        class Supervisor:
            def stop(self):
                events.append("supervisor")
        class Lock:
            def release(self):
                events.append("lock")
        with self.assertRaisesRegex(RuntimeError, "close failed"):
            cleanup_resources(Runtime(), Supervisor(), Lock())
        self.assertEqual(["runtime", "supervisor", "lock"], events)

    def test_lock_is_released_if_supervisor_stop_fails(self):
        events = []
        class Supervisor:
            def stop(self):
                events.append("supervisor")
                raise RuntimeError("stop failed")
        class Lock:
            def release(self):
                events.append("lock")
        with self.assertRaisesRegex(RuntimeError, "stop failed"):
            cleanup_resources(None, Supervisor(), Lock())
        self.assertEqual(["supervisor", "lock"], events)


if __name__ == "__main__":
    unittest.main()
