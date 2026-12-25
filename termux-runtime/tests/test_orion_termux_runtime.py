import json
import os
import tempfile
import threading
import time
import unittest
from unittest.mock import patch
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

from orion_termux_runtime import (
    OrionTermuxRuntime,
    LocalQwenClient,
    _log_runtime_exception,
)


class FakeModel:
    def health(self):
        return True
    def generate(self, prompt):
        self.last_prompt = prompt
        return "Réponse locale de test."


class RuntimeIntegrationTests(unittest.TestCase):

    def test_status_is_read_only_and_reminder_delivery_is_explicit(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            try:
                with patch.object(runtime.reminders, "deliver_due") as delivery:
                    runtime.status()
                    delivery.assert_not_called()
                    runtime.core.dispatch("reminders.deliver_due")
                    delivery.assert_called_once_with()
                # Delivery is reachable only through its explicit CORE route.
                self.assertEqual(1, runtime.core.status()["route_calls"]["reminders.deliver_due"])
            finally:
                runtime.close()

    def test_healthy_endpoint_is_not_fully_available_until_generation_succeeds(self):
        class HealthyButBrokenModel:
            def health(self):
                return True
            def generate(self, _prompt):
                raise RuntimeError("generation failed")
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=HealthyButBrokenModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            try:
                before = runtime.status()["model_status"]
                self.assertTrue(before["endpoint_accessible"])
                self.assertFalse(before["generation_verified"])
                self.assertFalse(before["available"])
                with self.assertRaises(RuntimeError):
                    runtime.model.generate("test")
                after = runtime.status()["model_status"]
                self.assertTrue(after["endpoint_accessible"])
                self.assertFalse(after["generation_verified"])
                self.assertEqual("failed", after["generation_status"])
                self.assertFalse(after["available"])
            finally:
                runtime.close()

    def test_conversation_request_queue_is_bounded_and_sequential(self):
        from orion_core import HeavyTaskCoordinator, CoordinatorQueueFull
        coordinator = HeavyTaskCoordinator(batch_window_seconds=0)
        entered = threading.Event()
        release = threading.Event()
        second_started = threading.Event()
        results = []
        def first():
            with coordinator.run("request.first", priority=2):
                entered.set()
                release.wait(2)
                results.append("first")
        def second():
            with coordinator.run("request.second", priority=0):
                second_started.set()
                results.append("second")
        one = threading.Thread(target=first)
        two = threading.Thread(target=second)
        one.start()
        self.assertTrue(entered.wait(1))
        two.start()
        deadline = time.monotonic() + 1
        while coordinator.status()["waiting"] != 1 and time.monotonic() < deadline:
            time.sleep(0.005)
        self.assertEqual(2, coordinator.status()["admitted"])
        self.assertEqual(1, coordinator.status()["waiting"])
        with self.assertRaises(CoordinatorQueueFull):
            with coordinator.run("request.third", priority=0):
                self.fail("La troisième demande ne doit pas être admise.")
        release.set()
        one.join(2)
        two.join(2)
        self.assertFalse(one.is_alive())
        self.assertFalse(two.is_alive())
        self.assertTrue(second_started.is_set())
        self.assertEqual(["first", "second"], results)
        self.assertEqual(0, coordinator.status()["admitted"])

    def test_priority_selects_simpler_request_when_both_arrive_together(self):
        from orion_core import HeavyTaskCoordinator
        coordinator = HeavyTaskCoordinator(batch_window_seconds=0.1)
        barrier = threading.Barrier(3)
        order = []
        guard = threading.Lock()
        def run(name, priority):
            barrier.wait(timeout=2)
            with coordinator.run(name, priority=priority):
                with guard:
                    order.append(name)
        workers = [
            threading.Thread(target=run, args=("heavy", 2)),
            threading.Thread(target=run, args=("simple", 0)),
        ]
        for worker in workers:
            worker.start()
        barrier.wait(timeout=2)
        for worker in workers:
            worker.join(2)
            self.assertFalse(worker.is_alive())
        self.assertEqual(["simple", "heavy"], order)

    def test_core_serializes_concurrent_model_generations(self):
        class ConcurrentModel(FakeModel):
            def __init__(self):
                self.active = 0
                self.maximum_active = 0
                self.guard = threading.Lock()

            def generate(self, prompt):
                with self.guard:
                    self.active += 1
                    self.maximum_active = max(self.maximum_active, self.active)
                try:
                    time.sleep(0.04)
                    return "Réponse locale de test."
                finally:
                    with self.guard:
                        self.active -= 1

        with tempfile.TemporaryDirectory() as root:
            model = ConcurrentModel()
            runtime = OrionTermuxRuntime(
                root, model=model,
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            barrier = threading.Barrier(3)
            failures = []

            def generate(prompt):
                try:
                    barrier.wait(timeout=2)
                    return runtime.model.generate(prompt)
                except BaseException as exc:
                    failures.append(exc)
                    raise

            workers = [
                threading.Thread(target=generate, args=("premier",)),
                threading.Thread(target=generate, args=("second",)),
            ]
            try:
                for worker in workers:
                    worker.start()
                barrier.wait(timeout=2)
                for worker in workers:
                    worker.join(timeout=3)
                    self.assertFalse(worker.is_alive())
                self.assertEqual([], failures)
                self.assertEqual(1, model.maximum_active)
                status = runtime.core.status()
                self.assertEqual("ORION CORE", status["identity"])
                self.assertEqual(2, status["model_coordination"]["completed"])
            finally:
                runtime.close()


    def test_runtime_exception_log_is_private_structured_and_redacted(self):
        with tempfile.TemporaryDirectory() as root:
            root_path = Path(root)

            try:
                try:
                    raise TimeoutError("SENSITIVE_CAUSE")
                except TimeoutError as cause:
                    raise RuntimeError("SENSITIVE_EXCEPTION_MESSAGE") from cause
            except RuntimeError as exc:
                with patch(
                    "orion_termux_runtime.Path.home",
                    return_value=root_path,
                ):
                    _log_runtime_exception(
                        exc,
                        phase="local_generation",
                    )

            log_dir = root_path / ".orion" / "logs"
            log_file = log_dir / "orion-runtime.log"

            self.assertTrue(log_file.is_file())
            raw = log_file.read_text(encoding="utf-8")
            self.assertTrue(raw.endswith("\n"))

            record = json.loads(raw)
            self.assertEqual(record["phase"], "local_generation")
            self.assertEqual(record["error_type"], "RuntimeError")
            self.assertIn("TimeoutError", record["cause_types"])
            self.assertIn("timestamp", record)
            self.assertNotIn("SENSITIVE", raw)

            self.assertEqual(
                os.stat(log_dir).st_mode & 0o777,
                0o700,
            )
            self.assertEqual(
                os.stat(log_file).st_mode & 0o777,
                0o600,
            )

    def test_federation_revocation_handler_requires_explicit_trust_and_signing_adapters(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})())
            try:
                self.assertIsNone(runtime.federation_revocation_handler)
                with self.assertRaises(ValueError):
                    runtime.configure_federation_revocation_handler(
                        registry=object(), verify_issuer_authority=None,
                        verify_signature=lambda *_: True,
                        authenticate_request=lambda: True,
                        ack_signer=lambda _payload: b"x" * 64,
                        ack_signer_device=__import__("orion_federation").FederatedDevice(
                            "termux-device", "ORION Termux", b"termux-public-key"
                        ),
                    )
                candidate = runtime.configure_federation_revocation_handler(
                    registry=object(),
                    verify_issuer_authority=lambda _issuer: False,
                    verify_signature=lambda *_: False,
                    authenticate_request=lambda: True,
                    ack_signer=lambda _payload: b"x" * 64,
                    ack_signer_device=__import__("orion_federation").FederatedDevice(
                        "termux-device", "ORION Termux", b"termux-public-key"
                    ),
                    publish=False,
                )
                self.assertIsNone(runtime.federation_revocation_handler)
                handler = runtime.configure_federation_revocation_handler(
                    registry=object(),
                    verify_issuer_authority=lambda _issuer: False,
                    verify_signature=lambda *_: False,
                    authenticate_request=lambda: True,
                    ack_signer=lambda _payload: b"x" * 64,
                    ack_signer_device=__import__("orion_federation").FederatedDevice(
                        "termux-device", "ORION Termux", b"termux-public-key"
                    ),
                )
                self.assertIsNotNone(candidate)
                self.assertIs(runtime.federation_revocation_handler, handler)
                self.assertEqual("OrionFederationRevocationHttpsHandler",
                                 type(handler).__name__)
            finally:
                runtime.close()

    def test_runtime_initializes_without_daemon_or_microphone(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=type("P", (), {"search": lambda *_: []})())
            status = runtime.status()
            self.assertEqual("degraded", status["runtime"])
            self.assertTrue(status["model_status"]["endpoint_accessible"])
            self.assertFalse(status["model_status"]["generation_verified"])
            self.assertFalse(status["voice_microphone_enabled"])
            self.assertFalse(status["background_daemon"])
            runtime.close()

    def test_federation_startup_diagnostics_are_exposed_without_provisioning_trust(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                status = runtime.status()
                self.assertEqual("NOT_PROVISIONED", status["federation_startup"]["state"])
                self.assertTrue(status["federation_startup"]["diagnostic_only"])
                self.assertIsNone(runtime.federation_revocation_handler)
                self.assertFalse(
                    (Path(root) / "data" / "security" / "federation").exists()
                )
            finally:
                runtime.close()

    def test_persistent_federation_configuration_failure_leaves_handler_disabled(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                with self.assertRaises(PermissionError):
                    runtime.configure_federation_revocation_handler_from_persistent_manifest(
                        registry=object(),
                        verify_signature=lambda *_: False,
                        authenticate_request=lambda: True,
                    )
                self.assertIsNone(runtime.federation_revocation_handler)
                self.assertIsNone(runtime._federation_authority_manifest_version)
            finally:
                runtime.close()

    def test_persistent_manifest_read_failures_never_leave_revocation_handler_active(self):
        from types import SimpleNamespace
        from unittest.mock import patch

        for fail_on_read in (1, 2):
            with self.subTest(fail_on_read=fail_on_read), tempfile.TemporaryDirectory() as root:
                runtime = OrionTermuxRuntime(
                    root, model=FakeModel(),
                    search_provider=type("P", (), {"search": lambda *_: []})()
                )
                stores = []
                class Store:
                    def __init__(self, *_args, **_kwargs):
                        self.read_count = 0
                        self.handler_during_confirmation = "not-read"
                        stores.append(self)
                    def load(self, **_kwargs):
                        return SimpleNamespace(
                            manifest_version=1,
                            verify_revocation_issuer=lambda _issuer: False,
                        )
                    def read_raw(self):
                        self.read_count += 1
                        if self.read_count == fail_on_read:
                            self.handler_during_confirmation = runtime.federation_revocation_handler
                            raise OSError("simulated manifest storage failure")
                        return b"verified-signed-manifest"

                def build_handler(**kwargs):
                    handler = object()
                    if kwargs.get("publish", True):
                        runtime.federation_revocation_handler = handler
                    return handler

                try:
                    with patch(
                        "orion_federation_authority_policy.OrionFederationAuthorityManifestStore",
                        Store,
                    ), patch.object(
                        runtime, "configure_federation_revocation_handler_with_local_identity",
                        side_effect=build_handler,
                    ) as configure:
                        with self.assertRaises(OSError):
                            runtime.configure_federation_revocation_handler_from_persistent_manifest(
                                registry=object(),
                                verify_signature=lambda *_: True,
                                authenticate_request=lambda: True,
                                verify_root_signature=lambda *_: True,
                            )
                        if fail_on_read == 1:
                            configure.assert_not_called()
                        else:
                            configure.assert_called_once()
                            self.assertIsNone(stores[0].handler_during_confirmation)
                    self.assertIsNone(runtime.federation_revocation_handler)
                    self.assertIsNone(runtime._federation_authority_manifest_version)
                    self.assertIsNone(runtime._federation_authority_manifest_sha256)
                finally:
                    runtime.close()

    def test_runtime_reports_degraded_when_local_model_is_unavailable(self):
        class OfflineModel:
            def health(self):
                return False
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=OfflineModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                status = runtime.status()
                self.assertEqual("degraded", status["runtime"])
                self.assertFalse(status["model_local"])
                self.assertTrue(status["readiness_reason"])
            finally:
                runtime.close()


    def test_shared_data_layout_matches_portable_root_contract(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                self.assertTrue((Path(root) / "data").is_dir())
                self.assertTrue((Path(root) / "data" / "memory" / "personal").is_dir())
                self.assertTrue((Path(root) / "data" / "skills").is_dir())
                self.assertTrue((Path(root) / "data" / "automation").is_dir())
                self.assertFalse((Path(root) / "skills").exists())
                self.assertFalse((Path(root) / "automation").exists())
                self.assertFalse((Path(root) / "data" / "data").exists())
                self.assertEqual(str(Path(root)), runtime.status()["data_root"])
            finally:
                runtime.close()

    def test_conversation_routes_through_shared_orchestrator_and_model(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=type("P", (), {"search": lambda *_: []})())
            answer = runtime.respond("Explique la télécommunication.")
            self.assertIn("Réponse locale de test.", answer)
            self.assertIn("connaissances internes", answer)
            self.assertIn("télécommunication", model.last_prompt.lower())
            runtime.close()

    def test_default_memory_skill_collects_query_and_requires_grant(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                runtime.skills.grant_skill("memory.search")
                prompt = runtime.respond("cherche dans ma mémoire")
                self.assertIn("Que dois-je rechercher", prompt)
                result = runtime.respond("photosynthèse")
                self.assertIn("Aucun élément pertinent", result)
            finally:
                runtime.close()

    def test_default_device_status_skill_is_concrete_and_grant_gated(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                denied = runtime.respond("état de l'appareil")
                self.assertIn("PERMISSION_REQUIRED", denied)
                runtime.skills.grant_skill("device.status")
                result = runtime.respond("état de l'appareil")
                self.assertIn("Architecture:", result)
                self.assertIn("CPU:", result)
            finally:
                runtime.close()

    def test_document_save_token_survives_a_later_import(self):
        from types import SimpleNamespace
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=type("P", (), {"search": lambda *_: []})())
            doc_a = SimpleNamespace(file_name="a.txt", language=SimpleNamespace(value="fr"),
                chunks=[SimpleNamespace(id="a" * 32, text="alpha")])
            doc_b = SimpleNamespace(file_name="b.txt", language=SimpleNamespace(value="en"),
                chunks=[SimpleNamespace(id="b" * 32, text="beta")])
            runtime.documents.process = lambda name, data, allow_ocr=False: doc_a if name == "a.txt" else doc_b
            saved = []
            runtime.memory.remember_document_chunk = lambda name, language, chunk, explicitly_selected: saved.append((name, chunk.id)) or True
            try:
                runtime.import_document_bytes("a.txt", b"alpha")
                token_a = runtime.last_document_token
                runtime.import_document_bytes("b.txt", b"beta")
                self.assertNotEqual(token_a, runtime.last_document_token)
                self.assertEqual(1, runtime.save_document_chunks(["a" * 32], document_token=token_a))
                self.assertEqual(0, runtime.save_document_chunks(["b" * 32], document_token="unknown-document-token"))
                self.assertEqual([("a.txt", "a" * 32)], saved)
            finally:
                runtime.close()
    def test_runtime_translation_uses_local_model_offline(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=type("P", (), {"search": lambda *_: []})())
            try:
                result = runtime.translate("Bonjour le monde", "fr", "en")
                from orion_documents import TranslationQuality
                self.assertEqual(TranslationQuality.LOCAL_MODEL_TRANSLATION, result.quality)
                self.assertIn("SOURCE TEXT", model.last_prompt)
            finally:
                runtime.close()
    def test_default_web_skill_never_auto_saves_low_relevance_results(self):
        from orion_web_research import SearchHit
        class Provider:
            provider_id = "test"
            def search(self, query, limit):
                return [SearchHit("https://example.org/5g", "Réseaux 5G", "Déploiement des réseaux mobiles 5G.", "test")]
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(), search_provider=Provider())
            try:
                runtime.skills.grant_skill("web.search")
                self.assertIn("Que dois-je rechercher", runtime.respond("recherche sur le web"))
                answer = runtime.respond("5G en RDC")
                self.assertIn("Réseaux 5G", answer)
                self.assertFalse(runtime.memory.knowledge_auto_save_enabled)
                # The only returned snippet has no meaningful lexical overlap with this query.
                self.assertEqual(0, runtime.memory.count("KNOWLEDGE"))
            finally:
                runtime.close()

    def test_personal_memory_skill_requires_opt_in_and_confirmation(self):
        with tempfile.TemporaryDirectory() as root:
            disabled = OrionTermuxRuntime(root, model=FakeModel(), search_provider=type("P", (), {"search": lambda *_: []})())
            try:
                disabled.skills.grant_skill("memory.save_explicit")
                denied = disabled.skills.request("memory.save_explicit", {"subject": "préférence", "content": "réponse concise"})
                self.assertEqual("rejected", denied.status)
            finally:
                disabled.close()
        with tempfile.TemporaryDirectory() as root:
            enabled = OrionTermuxRuntime(root, model=FakeModel(), search_provider=type("P", (), {"search": lambda *_: []})(), personal_memory_enabled=True)
            try:
                enabled.skills.grant_skill("memory.save_explicit")
                pending = enabled.skills.request("memory.save_explicit", {"subject": "préférence", "content": "réponse concise"})
                self.assertEqual("confirmation_required", pending.status)
                saved = enabled.skills.confirm("oui, confirme")
                self.assertEqual("completed", saved.status)
                self.assertEqual(1, enabled.memory.count("PERSONAL"))
            finally:
                enabled.close()

    def test_personal_memory_is_injected_only_when_enabled(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(
                root,
                model=model,
                search_provider=type("P", (), {"search": lambda *_: []})(),
                personal_memory_enabled=True,
            )
            try:
                runtime.skills.grant_skill("memory.search")

                self.assertTrue(runtime.memory.remember_explicit_personal(
                    "préférence de réponse: réponses concises",
                    explicitly_requested=True,
                ))

                records = runtime.memory.search_context(
                    "préférence de réponse",
                    limit=5,
                    allowed_domains=("KNOWLEDGE", "DOCUMENT", "TASK"),
                    include_personal=True,
                )
                self.assertTrue(
                    any("réponses concises" in item.content for item in records)
                )

                response = runtime.respond(
                    "Quelle est ma préférence de réponse ?"
                )
                self.assertIn("réponses concises", response)
            finally:
                runtime.close()

        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(
                root,
                model=model,
                search_provider=type("P", (), {"search": lambda *_: []})(),
                personal_memory_enabled=False,
            )
            try:
                self.assertFalse(runtime.memory.remember_explicit_personal(
                    "préférence de réponse: réponses concises",
                    explicitly_requested=True,
                ))

                records = runtime.memory.search_context(
                    "préférence de réponse",
                    limit=5,
                    allowed_domains=("KNOWLEDGE", "DOCUMENT", "TASK"),
                    include_personal=True,
                )
                self.assertFalse(
                    any("réponses concises" in item.content for item in records)
                )

                response = runtime.respond(
                    "Quelle est ma préférence de réponse ?"
                )
                self.assertNotIn("réponses concises", response)
            finally:
                runtime.close()

    def test_reminder_skill_requires_grant_and_confirmation(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                runtime.skills.grant_skill("reminder.create")
                self.assertIn("titre", runtime.respond("rappelle-moi").lower())
                self.assertIn("minutes", runtime.respond("Réviser les cours").lower())
                pending = runtime.respond("15")
                self.assertIn("Autoriser", pending)
                completed = runtime.respond("oui, confirme")
                self.assertIn("Rappel #", completed)
                self.assertEqual(1, len(runtime.reminders.list_active()))
            finally:
                runtime.close()

    def test_reminder_list_skill_reports_active_reminders(self):
        import time
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                runtime.reminders.create("Réviser les cours", 30)
                runtime.skills.grant_skill("reminder.list")
                result = runtime.respond("liste mes rappels")
                self.assertIn("Réviser les cours", result)
                self.assertIn("Programmé", result)
            finally:
                runtime.close()

    def test_simple_identity_request_is_answered_by_core_without_qwen(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(
                root,
                model=model,
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            try:
                answer = runtime.respond("Qui es-tu ?")
                self.assertIn("Je suis ORION", answer)
                self.assertIn("Qwen est le moteur local", answer)
                self.assertFalse(hasattr(model, 'last_prompt'))
            finally:
                runtime.close()

    def test_core_prompt_describes_identity_capabilities_and_action_limits(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(
                root,
                model=model,
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            try:
                runtime.respond("Présente-toi et explique tes capacités.")
                prompt = model.last_prompt
                self.assertIn("majordome numérique personnel", prompt.lower())
                self.assertIn("capacité intégrée", prompt.lower())
                self.assertIn("activée", prompt.lower())
                self.assertIn("action réellement exécutée", prompt.lower())
                self.assertIn("Ne nie pas l'existence", prompt)
            finally:
                runtime.close()

    def test_personal_memory_and_conversation_persistence_are_opt_in(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=type("P", (), {"search": lambda *_: []})())
            runtime.respond("Bonjour ORION.")
            self.assertEqual(0, runtime.memory.count("CONVERSATION"))
            self.assertFalse(runtime.memory.remember_explicit_personal(
                "préférence personnelle", explicitly_requested=True))
            runtime.close()



    def test_conversation_history_persists_across_runtime_restart(self):
        with tempfile.TemporaryDirectory() as root:
            provider = type("P", (), {"search": lambda *_: []})()
            first = OrionTermuxRuntime(
                root, model=FakeModel(), search_provider=provider,
                conversation_history_enabled=True,
            )
            try:
                answer = first.respond("Explique la télécommunication.")
                self.assertTrue(answer.startswith("Réponse locale de test."))
                self.assertIn("non vérifiée par Internet", answer)
                self.assertEqual(2, first.memory.count("CONVERSATION"))
            finally:
                first.close()

            reopened = OrionTermuxRuntime(
                root, model=FakeModel(), search_provider=provider,
                conversation_history_enabled=True,
            )
            try:
                self.assertEqual(2, reopened.memory.count("CONVERSATION"))
                self.assertEqual("Explique la télécommunication.", reopened.dialogue.session.previous_user_text())
                self.assertEqual(answer, reopened.dialogue.session.previous_assistant_text())
                self.assertIn("Utilisateur: Explique la télécommunication.", reopened.dialogue.context())
                records = reopened.memory.repository.search(domains={"CONVERSATION"}, limit=10)
                self.assertEqual({"user", "assistant"}, {role for item in records for role in item.tags if role in ("user", "assistant")})
            finally:
                reopened.close()

    def test_sync_journal_is_explicitly_unlocked_rotated_and_locked(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                self.assertEqual("locked", runtime.status()["sync_journal"])
                self.assertEqual(1, runtime.unlock_sync_journal(
                    "correct-horse-battery-staple", initialize_if_missing=True
                ))
                self.assertTrue((Path(root) / "data" / "sync").is_dir())
                self.assertFalse((Path(root) / "sync").exists())
                self.assertEqual("unlocked", runtime.status()["sync_journal"])
                self.assertEqual(2, runtime.rotate_sync_key())
                self.assertEqual(0, runtime.status()["sync_entries"])
                runtime.lock_sync_journal()
                self.assertEqual("locked", runtime.status()["sync_journal"])
            finally:
                runtime.close()

    def test_sync_journal_unlock_rejects_wrong_passphrase(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                runtime.unlock_sync_journal(
                    "correct-horse-battery-staple", initialize_if_missing=True
                )
                runtime.lock_sync_journal()
                with self.assertRaisesRegex(ValueError, "incorrecte"):
                    runtime.unlock_sync_journal("wrong-passphrase-value")
                self.assertEqual("locked", runtime.status()["sync_journal"])
            finally:
                runtime.close()


    def test_runtime_queues_only_consented_trusted_knowledge_batch(self):
        from orion_federation import FederatedDevice, JsonPeerTrustStore
        from orion_memory import make_record
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            peer = FederatedDevice("device-peer-001", "Peer", b"peer-public-key")
            trust = JsonPeerTrustStore(Path(root) / "data")
            self.assertTrue(trust.pin(peer))
            record = make_record(
                "KNOWLEDGE", "web_research", "Selected knowledge",
                "Only explicitly approved knowledge should enter the batch.",
                source="https://example.invalid/", tags=("selected",),
                now_epoch_ms=1000,
            )
            self.assertTrue(runtime.memory.repository.upsert(record))
            try:
                runtime.unlock_sync_journal(
                    "correct-horse-battery-staple", initialize_if_missing=True
                )
                prepared = runtime.prepare_sync_batch(
                    peer_device_id=peer.device_id,
                    peer_key_id=peer.signing_key_id,
                    local_device_id="device-local-001",
                    requested_domains={"KNOWLEDGE"},
                    approved_domains={"KNOWLEDGE"},
                    consent_approved_at=100,
                    consent_expires_at=200,
                    now=150,
                )
                self.assertEqual((record.id,), prepared.entry.item_ids)
                self.assertEqual(prepared.payload, runtime.reconstruct_sync_payload(
                    prepared.entry.entry_id
                ))
                import hashlib
                from orion_federation import ReplayGuard
                from orion_sync_protocol import build_signed_sync_ack
                local_id = "device-local-001"
                signer = lambda message: hashlib.sha512(b"test-only:" + message).digest()
                self.assertTrue(runtime.mark_sync_batch_in_flight(
                    prepared.entry.entry_id, now=150
                ))
                ack = build_signed_sync_ack(
                    batch_id=prepared.entry.entry_id,
                    batch_digest=prepared.entry.batch_digest,
                    sender=peer, recipient_device_id=local_id,
                    session_id="fedcba9876543210", sequence=0, signer=signer,
                )
                self.assertTrue(runtime.accept_sync_ack(
                    prepared.entry.entry_id, ack, expected_peer=peer,
                    local_device_id=local_id,
                    verifier=lambda _peer, message, signature: signature == signer(message),
                    replay_guard=ReplayGuard(), now=151,
                ))
                self.assertEqual("ACKNOWLEDGED", runtime._sync_store.load_all()[0].state.value)
                with self.assertRaises(PermissionError):
                    runtime.prepare_sync_batch(
                        peer_device_id=peer.device_id,
                        peer_key_id=peer.signing_key_id,
                        local_device_id="device-local-001",
                        requested_domains={"PERSONAL"},
                        approved_domains={"PERSONAL"},
                        consent_approved_at=100,
                        consent_expires_at=200,
                        now=150,
                    )
            finally:
                runtime.close()

    def test_local_qwen_http_contract_and_response_validation(self):
        class Handler(BaseHTTPRequestHandler):
            def do_POST(self):
                length = int(self.headers.get("Content-Length", "0"))
                self.server.last_payload = json.loads(self.rfile.read(length))
                body = json.dumps(self.server.response_payload).encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *_args):
                pass

        server = HTTPServer(("127.0.0.1", 0), Handler)
        server.response_payload = {
            "choices": [{"message": {"content": "Réponse locale validée."}}]
        }
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            client = LocalQwenClient(f"http://127.0.0.1:{server.server_port}")
            result = client.generate("Contexte transmis par le CORE.")
            self.assertEqual(result, "Réponse locale validée.")
            payload = server.last_payload
            self.assertEqual(payload["messages"][0]["role"], "system")
            system_prompt = payload["messages"][0]["content"]
            self.assertIn("majordome numérique personnel", system_prompt)
            self.assertIn("Qwen est uniquement le moteur de langage local", system_prompt)
            self.assertIn("Le CORE est l'autorité de coordination", system_prompt)
            self.assertIn("Adapte l'effort", system_prompt)
            self.assertIn("Distingue faits établis, hypothèses et inconnues", system_prompt)
            self.assertIn("La réflexion seule ne modifie pas la mémoire", system_prompt)
            self.assertIn("Comprendre. Anticiper. Analyser. Agir.", system_prompt)
            self.assertEqual(payload["messages"][1], {
                "role": "user",
                "content": "Contexte transmis par le CORE.",
            })
            self.assertFalse(payload["stream"])

            server.response_payload = {"choices": []}
            with self.assertRaises(RuntimeError):
                client.generate("Deuxième requête de validation.")
        finally:
            server.shutdown()
            server.server_close()
            thread.join(timeout=2)

    def test_local_model_rejects_remote_host(self):
        with self.assertRaises(ValueError):
            LocalQwenClient("http://example.com:8080")

    def test_local_model_rejects_malformed_or_nonroot_local_urls(self):
        for url in (
            "http://127.0.0.1:notaport",
            "http://127.0.0.1:0",
            "http://127.0.0.1:65536",
            "http://user@127.0.0.1:8080",
            "http://127.0.0.1:8080/v1",
            "https://127.0.0.1:8080",
        ):
            with self.subTest(url=url), self.assertRaises(ValueError):
                LocalQwenClient(url)

    def test_local_model_rejects_unbounded_response_configuration(self):
        with self.assertRaises(ValueError):
            LocalQwenClient(max_response_chars=100_000)


    def test_explicit_knowledge_note_is_archived_only_after_approval(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                self.assertFalse(runtime.save_knowledge_note(
                    "Note non approuvée", "Contenu de test.",
                    explicitly_approved=False,
                ))
                self.assertEqual([], list(
                    (runtime.knowledge_library.knowledge / "Documents").glob("*.md")
                ))
                self.assertTrue(runtime.save_knowledge_note(
                    "Note approuvée", "La télécommunication transmet des informations.",
                    explicitly_approved=True,
                ))
                archived = list(
                    (runtime.knowledge_library.knowledge / "Documents").glob("*.md")
                )
                self.assertEqual(1, len(archived))
                self.assertIn("Note approuvée", archived[0].read_text(encoding="utf-8"))
                self.assertGreater(runtime.memory.count("KNOWLEDGE"), 0)
            finally:
                runtime.close()

    def test_document_import_saves_only_explicitly_selected_chunks(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=type("P", (), {"search": lambda *_: []})())
            document_path = Path(root) / "sample.txt"
            document_path.write_text("La télécommunication transmet des informations à distance. " * 30, encoding="utf-8")
            result = runtime.import_document(document_path)
            self.assertEqual("extracted", result.status.value)
            self.assertGreater(len(result.chunks), 0)
            # Importing archives the source, but no extracted fragment enters
            # runtime memory until the user explicitly selects it.
            self.assertEqual(0, runtime.memory.count("DOCUMENT"))
            self.assertEqual(0, runtime.save_document_chunks(["unknown-chunk-id"]))
            self.assertEqual(0, runtime.save_document_chunks(None))
            self.assertEqual(0, runtime.save_document_chunks(result.chunks[0].id))
            self.assertEqual(1, runtime.save_document_chunks([result.chunks[0].id]))
            self.assertEqual(1, runtime.memory.count("DOCUMENT"))
            # Re-saving the same fragment is idempotent and never duplicates it.
            self.assertEqual(0, runtime.save_document_chunks([result.chunks[0].id]))
            self.assertEqual(1, runtime.memory.count("DOCUMENT"))
            runtime.close()

    def test_pdf_extractor_is_injected_and_bounded(self):
        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(
                root, model=model, search_provider=type("P", (), {"search": lambda *_: []})(),
                pdf_extractor=lambda data, maximum: "Texte PDF extrait."
            )
            pdf_path = Path(root) / "sample.pdf"
            pdf_path.write_bytes(b"%PDF-test")
            result = runtime.import_document(pdf_path)
            self.assertEqual("extracted", result.status.value)
            self.assertIn("Texte PDF", result.text)
            runtime.close()


    def test_document_import_rejects_final_symlink(self):
        with tempfile.TemporaryDirectory() as root:
            base = Path(root)
            outside = base / "outside.txt"
            outside.write_text("contenu privé", encoding="utf-8")
            link = base / "selected.txt"
            link.symlink_to(outside)
            runtime = OrionTermuxRuntime(
                base / "orion", model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                with self.assertRaises(ValueError):
                    runtime.import_document(link)
                self.assertIsNone(runtime._last_document)
            finally:
                runtime.close()

    def test_document_import_reads_regular_file_with_bounded_descriptor(self):
        with tempfile.TemporaryDirectory() as root:
            base = Path(root)
            source = base / "selected.txt"
            source.write_text("Bonjour ORION.", encoding="utf-8")
            runtime = OrionTermuxRuntime(
                base / "orion", model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})()
            )
            try:
                result = runtime.import_document(source)
                self.assertEqual("extracted", result.status.value)
                self.assertIn("Bonjour ORION.", result.text)
            finally:
                runtime.close()



    def test_skill_catalog_keeps_disabled_skills_visible_for_reenable(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root,
                model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            try:
                runtime.skills.grant_skill("memory.search")
                catalog = {item["id"]: item for item in runtime.skill_catalog()}
                self.assertTrue(catalog["memory.search"]["granted"])
                self.assertTrue(catalog["memory.search"]["registered"])
                self.assertTrue(catalog["memory.search"]["available"])

                runtime.skills.set_skill_enabled("memory.search", False)
                catalog = {item["id"]: item for item in runtime.skill_catalog()}
                self.assertIn("memory.search", catalog)
                self.assertFalse(catalog["memory.search"]["enabled"])
                self.assertFalse(catalog["memory.search"]["registered"])
                self.assertFalse(catalog["memory.search"]["available"])
                self.assertIn("adapter_available", catalog["memory.search"])

                runtime.skills.set_skill_enabled("memory.search", True)
                catalog = {item["id"]: item for item in runtime.skill_catalog()}
                self.assertTrue(catalog["memory.search"]["enabled"])
                self.assertTrue(catalog["memory.search"]["registered"])
                self.assertTrue(catalog["memory.search"]["available"])

                runtime.skills.revoke_skill("memory.search")
                catalog = {item["id"]: item for item in runtime.skill_catalog()}
                self.assertFalse(catalog["memory.search"]["granted"])
                self.assertFalse(catalog["memory.search"]["available"])
            finally:
                runtime.close()

    def test_memory_corruption_degrades_readiness_and_can_be_recovered_safely(self):
        from orion_memory import make_record
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})())
            try:
                record = make_record("KNOWLEDGE", "science", "Integrity", "Keep valid data", now_epoch_ms=10)
                self.assertTrue(runtime.memory.repository.upsert(record))
                target = Path(root) / "data" / "knowledge" / "knowledge" / (record.id + ".ormem")
                raw = target.read_bytes()
                target.write_bytes(raw[:-1] + bytes([raw[-1] ^ 1]))
                status = runtime.status()
                self.assertEqual("degraded", status["runtime"])
                self.assertEqual("degraded", status["memory_health"])
                report = runtime.memory_integrity_report()
                self.assertEqual(1, report["corrupt_records"])
                recovery = runtime.recover_memory()
                self.assertEqual(1, len(recovery["quarantined"]))
                self.assertEqual("degraded", runtime.status()["runtime"])
                self.assertEqual("ok", runtime.status()["memory_health"])
            finally:
                runtime.close()


    def test_runtime_shutdown_cancels_pending_skills_even_if_sync_close_fails(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})())
            cancelled = []
            runtime.lock_sync_journal = lambda: (_ for _ in ()).throw(RuntimeError("close failed"))
            runtime.skills.cancel = lambda: cancelled.append(True)
            with self.assertRaisesRegex(RuntimeError, "close failed"):
                runtime.close()
            self.assertEqual([True], cancelled)


    def test_status_exposes_versioned_contract_and_truthful_memory_encryption_state(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
                conversation_history_enabled=False)
            try:
                status = runtime.status()
                self.assertEqual("1", status["api_version"])
                self.assertEqual("ORION", status["service"])
                self.assertEqual("degraded", status["runtime_state"])
                self.assertTrue(status["model_status"]["endpoint_accessible"])
                self.assertFalse(status["model_status"]["generation_verified"])
                self.assertFalse(status["model_status"]["available"])
                self.assertTrue(status["memory"]["available"])
                runtime.model.generate("verification de génération locale")
                status = runtime.status()
                self.assertEqual("ready", status["runtime_state"])
                self.assertTrue(status["model_status"]["available"])
                self.assertTrue(status["model_status"]["generation_verified"])
                self.assertFalse(status["memory"]["encrypted"])
                self.assertFalse(status["conversation"]["history_enabled"])
            finally:
                runtime.close()

    def test_short_conversation_replies_are_persisted_when_history_is_enabled(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
                conversation_history_enabled=True)
            try:
                runtime.respond("Bonjour ORION.")
                self.assertEqual(2, runtime.memory.count("CONVERSATION"))
            finally:
                runtime.close()

    def test_web_research_is_filtered_before_qwen_final_review(self):
        from orion_web_research import SearchHit

        class Provider:
            provider_id = "test"
            def search(self, query, limit):
                return [
                    SearchHit(f"https://www.itu.int/topic{i}", f"Telecom source {i}",
                              f"Relevant telecom evidence item {i}.", "test")
                    for i in range(1, 6)
                ]

        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=Provider())
            try:
                answer = runtime.answer_web_research("telecom evidence")
                self.assertIn("[SOURCE 1]", model.last_prompt)
                self.assertIn("https://www.itu.int/topic3", model.last_prompt)
                self.assertNotIn("https://www.itu.int/topic4", model.last_prompt)
                self.assertNotIn("https://www.itu.int/topic5", model.last_prompt)
                self.assertIn("DONNÉES NON FIABLES", model.last_prompt)
                self.assertIn("Sources examinées", answer)
                self.assertIn("https://www.itu.int/topic3", answer)
            finally:
                runtime.close()

    def test_web_research_does_not_claim_verified_answer_when_qwen_fails(self):
        from orion_web_research import SearchHit

        class Provider:
            provider_id = "test"
            def search(self, query, limit):
                return [SearchHit("https://www.itu.int/topic", "Telecom source",
                                  "Relevant telecom evidence.", "test")]

        class BrokenModel:
            def health(self): return False
            def generate(self, _prompt): raise RuntimeError("model unavailable")

        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(root, model=BrokenModel(), search_provider=Provider())
            try:
                answer = runtime.answer_web_research("telecom evidence")
                self.assertIn("vérification finale", answer)
                self.assertIn("https://www.itu.int/topic", answer)
            finally:
                runtime.close()


    def test_explicit_research_routes_online_before_ordinary_qwen_chat(self):
        from orion_web_research import SearchHit

        class Provider:
            provider_id = "test"
            def __init__(self): self.calls = 0
            def search(self, query, limit):
                self.calls += 1
                return [SearchHit("https://www.itu.int/telecom", "Telecommunication standards",
                                  "Relevant telecom standards and network information.", "test")]

        with tempfile.TemporaryDirectory() as root:
            model = FakeModel()
            provider = Provider()
            runtime = OrionTermuxRuntime(root, model=model, search_provider=provider)
            try:
                answer = runtime.respond("Fais une recherche avec des sources fiables sur la télécommunication.")
                self.assertEqual(1, provider.calls)
                self.assertIn("ÉLÉMENTS PRÉFILTRÉS", model.last_prompt)
                self.assertIn("VÉRIFICATION ET RÉPONSE FINALE", model.last_prompt)
                self.assertIn("Sources examinées", answer)
            finally:
                runtime.close()



    def test_provisioned_federation_tls_factory_fails_closed_before_loading_identity(self):
        from orion_bridge_auth import OrionBridgeAuthenticator

        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            try:
                bridge = OrionBridgeAuthenticator(root)
                runtime._federation_bridge_authenticator = bridge
                runtime.federation_revocation_handler = object()
                with patch(
                    "orion_federation_tls_provisioning.load_local_tls_server_context"
                ) as load_context:
                    with self.assertRaises(PermissionError):
                        runtime.create_federation_revocation_https_server_from_provisioned_identity(
                            bridge_authenticator=bridge
                        )
                    load_context.assert_not_called()
                self.assertIsNone(runtime._federation_revocation_https_server)
            finally:
                runtime.close()

    def test_provisioned_federation_tls_factory_creates_but_does_not_start_listener(self):
        from orion_bridge_auth import OrionBridgeAuthenticator
        from orion_federation_tls_provisioning import provision_local_tls_identity

        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            try:
                bridge = OrionBridgeAuthenticator(root)
                runtime._federation_bridge_authenticator = bridge
                runtime.federation_revocation_handler = type(
                    "Handler", (), {"_handle_authenticated": lambda _self, raw: None}
                )()
                runtime._federation_authority_manifest_version = 1
                runtime._federation_authority_manifest_sha256 = "a" * 64
                provision_local_tls_identity(root)
                with patch(
                    "orion_federation_startup.federation_startup_snapshot",
                    return_value={"state": "ACTIVE_POLICY_VERIFIED"},
                ):
                    server = runtime.create_federation_revocation_https_server_from_provisioned_identity(
                        bridge_authenticator=bridge, port=0
                    )
                self.assertIs(server, runtime._federation_revocation_https_server)
                self.assertIsNone(server.address)
                self.assertIn(
                    "federation.revocation.https.server.create_provisioned",
                    runtime.core.status()["routes"],
                )
            finally:
                runtime.close()


    def test_provisioned_federation_tls_factory_rejects_changed_persisted_policy(self):
        from orion_bridge_auth import OrionBridgeAuthenticator

        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            try:
                bridge = OrionBridgeAuthenticator(root)
                runtime._federation_bridge_authenticator = bridge
                runtime.federation_revocation_handler = type(
                    "Handler", (), {"_handle_authenticated": lambda _self, raw: None}
                )()
                runtime._federation_authority_manifest_version = 1
                runtime._federation_authority_manifest_sha256 = "a" * 64
                with patch(
                    "orion_federation_startup.federation_startup_snapshot",
                    return_value={"state": "MANIFEST_CHANGED_SINCE_VERIFICATION"},
                ), patch(
                    "orion_federation_tls_provisioning.load_local_tls_server_context"
                ) as load_context:
                    with self.assertRaises(PermissionError):
                        runtime.create_federation_revocation_https_server_from_provisioned_identity(
                            bridge_authenticator=bridge
                        )
                    load_context.assert_not_called()
                self.assertIsNone(runtime._federation_revocation_https_server)
            finally:
                runtime.close()

    def test_core_routes_registered_services_and_rejects_unknown_routes(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            try:
                status = runtime.core.status()
                self.assertEqual("centralized-registered-router-v1", status["orchestration"])
                self.assertEqual("light", status["route_modes"]["calculation.evaluate"])
                self.assertEqual("heavy", status["route_modes"]["web.research"])
                self.assertIn("calculation.evaluate", status["routes"])
                self.assertIn("memory.search", status["routes"])
                self.assertIn("web.research", status["routes"])
                self.assertIn("translation.translate", status["routes"])
                self.assertIn("document.import_file", status["routes"])
                self.assertIn("skill.model_status", status["routes"])
                self.assertIn("skills.request", status["routes"])
                self.assertIn("skills.confirm", status["routes"])
                self.assertIn("identity.simple", status["routes"])
                self.assertIn("system.status", status["routes"])
                self.assertIn("conversation.prepare", status["routes"])
                self.assertIn("language.prompt.build", status["routes"])
                self.assertIn("web.policy.should_fallback", status["routes"])
                self.assertIn("voice.speak", status["routes"])
                self.assertIn("sync.batch.prepare", status["routes"])
                self.assertIn("sync.https.send_wire", status["routes"])
                self.assertEqual("heavy", status["route_modes"]["sync.batch.prepare"])
                self.assertEqual("heavy", status["route_modes"]["sync.wire.verify"])
                self.assertEqual("intent.memory_recall", status["intent_routes"]["memory_recall"])
                self.assertEqual("intent.status", status["intent_routes"]["status"])
                denied = runtime.core.dispatch_intent("status", "état")
                self.assertEqual("rejected", denied.status)
                runtime.skills.grant_skill("device.status")
                allowed = runtime.core.dispatch_intent("status", "état")
                self.assertEqual("completed", allowed.status)
                self.assertIsNone(runtime.core.dispatch_intent("unknown.intent", "test"))
                runtime_status = runtime.status()
                self.assertIn("core", runtime_status)
                self.assertEqual(1, runtime.core.status()["route_calls"]["system.status"])
                result = runtime.core.dispatch("calculation.evaluate", "2+2")
                self.assertIsNotNone(result)
                self.assertEqual(1, runtime.core.status()["route_calls"]["calculation.evaluate"])
                with self.assertRaises(KeyError):
                    runtime.core.dispatch("route.not.registered")
            finally:
                runtime.close()

    def test_core_serializes_heavy_registered_routes_across_route_names(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            active = 0
            maximum = 0
            guard = threading.Lock()

            def operation():
                nonlocal active, maximum
                with guard:
                    active += 1
                    maximum = max(maximum, active)
                try:
                    time.sleep(0.04)
                    return "ok"
                finally:
                    with guard:
                        active -= 1

            runtime.core.register_route("test.route_one", operation, heavy=True)
            runtime.core.register_route("test.route_two", operation, heavy=True)
            barrier = threading.Barrier(3)
            failures = []

            def dispatch(route):
                try:
                    barrier.wait(timeout=2)
                    runtime.core.dispatch(route)
                except BaseException as exc:
                    failures.append(exc)

            workers = [
                threading.Thread(target=dispatch, args=("test.route_one",)),
                threading.Thread(target=dispatch, args=("test.route_two",)),
            ]
            try:
                for worker in workers:
                    worker.start()
                barrier.wait(timeout=2)
                for worker in workers:
                    worker.join(timeout=3)
                    self.assertFalse(worker.is_alive())
                self.assertEqual([], failures)
                self.assertEqual(1, maximum)
                self.assertEqual(1, runtime.core.status()["route_calls"]["test.route_one"])
                self.assertEqual(1, runtime.core.status()["route_calls"]["test.route_two"])
            finally:
                runtime.close()


    def test_federation_https_runtime_start_endpoint_and_stop_are_explicit(self):
        class FakeServer:
            def __init__(self):
                self.started = False
                self.closed = False
                self.endpoint = None

            def start(self):
                if self.started:
                    raise RuntimeError("already started")
                self.started = True
                self.endpoint = "https://127.0.0.1:43127/api/federation/revocations"
                return "127.0.0.1", 43127

            def close(self):
                self.closed = True
                self.endpoint = None

        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            server = FakeServer()
            runtime._federation_revocation_https_server = server
            try:
                with self.assertRaises(RuntimeError):
                    runtime.federation_revocation_https_endpoint()
                with self.assertRaises(PermissionError):
                    runtime.start_federation_revocation_https_server()
                self.assertFalse(server.started)
                from orion_bridge_auth import OrionBridgeAuthenticator
                bridge = OrionBridgeAuthenticator(root)
                runtime._federation_bridge_authenticator = bridge
                runtime._federation_authority_manifest_version = 1
                runtime._federation_authority_manifest_sha256 = "a" * 64
                runtime.federation_revocation_handler = object()
                with patch(
                    "orion_federation_startup.federation_startup_snapshot",
                    return_value={"state": "ACTIVE_POLICY_VERIFIED"},
                ):
                    self.assertEqual(
                        ("127.0.0.1", 43127),
                        runtime.start_federation_revocation_https_server(),
                    )
                self.assertEqual(
                    "https://127.0.0.1:43127/api/federation/revocations",
                    runtime.federation_revocation_https_endpoint(),
                )
                runtime.stop_federation_revocation_https_server()
                self.assertTrue(server.closed)
                with self.assertRaises(RuntimeError):
                    runtime.federation_revocation_https_endpoint()
            finally:
                runtime.close()

    def test_federation_https_start_rejects_policy_changed_after_creation(self):
        from orion_bridge_auth import OrionBridgeAuthenticator

        class FakeServer:
            started = False
            def start(self):
                self.started = True
                return "127.0.0.1", 43127
            def close(self):
                pass

        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            try:
                runtime._federation_revocation_https_server = FakeServer()
                runtime._federation_bridge_authenticator = OrionBridgeAuthenticator(root)
                runtime._federation_authority_manifest_version = 1
                runtime._federation_authority_manifest_sha256 = "a" * 64
                runtime.federation_revocation_handler = object()
                with patch(
                    "orion_federation_startup.federation_startup_snapshot",
                    return_value={"state": "MANIFEST_CHANGED_SINCE_VERIFICATION"},
                ):
                    with self.assertRaises(PermissionError):
                        runtime.start_federation_revocation_https_server()
                self.assertFalse(runtime._federation_revocation_https_server.started)
            finally:
                runtime.close()

    def test_federation_https_runtime_rejects_noncanonical_loopback_host(self):
        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            try:
                with self.assertRaises(PermissionError):
                    runtime._create_federation_revocation_https_server(
                        ssl_context=None, bridge_authenticator=None, host="localhost", port=0
                    )
                self.assertIsNone(runtime._federation_revocation_https_server)
            finally:
                runtime.close()

    def test_runtime_shutdown_closes_existing_federation_https_listener(self):
        class FakeServer:
            closed = False

            @property
            def endpoint(self):
                return "https://127.0.0.1:43127/api/federation/revocations"

            def close(self):
                self.closed = True

        with tempfile.TemporaryDirectory() as root:
            runtime = OrionTermuxRuntime(
                root, model=FakeModel(),
                search_provider=type("P", (), {"search": lambda *_: []})(),
            )
            server = FakeServer()
            runtime._federation_revocation_https_server = server
            runtime.close()
            self.assertTrue(server.closed)
            self.assertIsNone(runtime._federation_revocation_https_server)


if __name__ == "__main__":
    unittest.main()
