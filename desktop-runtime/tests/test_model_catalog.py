import unittest

from orion_platform.capabilities import CapabilityProfile
from orion_platform.catalog import ModelCatalog, ModelCatalogEntry, ModelIntegrity, ModelTask

GIB = 1024**3
MIB = 1024**2


def profile(os_name="linux", machine="aarch64", available=4 * GIB):
    return CapabilityProfile(
        os_name=os_name, os_release="test", machine=machine, cpu_model="test-cpu",
        logical_cpus=8, total_memory_bytes=8 * GIB, available_memory_bytes=available,
        total_storage_bytes=64 * GIB, free_storage_bytes=30 * GIB,
        gpu_name=None, gpu_memory_bytes=None, npu_status="unknown",
        battery_percent=80, charging=True, thermal_celsius=None,
        thermal_status="unknown", thermal_severity=-1, power_save_mode=False,
        network_state="not-tested", low_memory=False, captured_at_epoch_ms=0,
    )


def entry(
    model_id="qwen-small", tasks=frozenset({ModelTask.GENERAL_CHAT}),
    installed=True, integrity=ModelIntegrity.HEADER_VALIDATED,
    platforms=frozenset({"linux"}), architectures=frozenset({"aarch64"}),
    backend="llama.cpp", size=300 * MIB, rank=3, max_context=2048,
):
    return ModelCatalogEntry(
        model_id=model_id, display_name="Test model", family="Qwen",
        parameter_count_billions=0.5, quantization="Q4_K_M",
        file_name=f"{model_id}.gguf", file_bytes=size, max_context_tokens=max_context,
        recommended_min_ram_bytes=2 * GIB, supported_platforms=platforms,
        supported_architectures=architectures, runtime_backend=backend,
        tasks=tasks, quality_rank=rank, license_id="Apache-2.0",
        source_uri="https://example.org/model", installed=installed,
        integrity=integrity,
    )


class ModelCatalogTests(unittest.TestCase):
    def test_selects_best_validated_model_for_task(self):
        catalog = ModelCatalog([
            entry(model_id="chat", rank=2),
            entry(model_id="reasoner", tasks=frozenset({ModelTask.REASONING}), rank=9),
        ])
        selected = catalog.select(profile(), ModelTask.GENERAL_CHAT, 1024, "llama.cpp")
        self.assertEqual(selected.entry.model_id, "chat")
        self.assertTrue(selected.assessment.allowed)

    def test_uninstalled_and_unverified_models_are_excluded(self):
        catalog = ModelCatalog([
            entry(model_id="absent", installed=False),
            entry(model_id="unknown", integrity=ModelIntegrity.UNVERIFIED),
        ])
        selected = catalog.select(profile(), ModelTask.GENERAL_CHAT, 1024, "llama.cpp")
        self.assertIsNone(selected.entry)

    def test_platform_architecture_backend_and_task_are_enforced(self):
        catalog = ModelCatalog([
            entry(model_id="windows", platforms=frozenset({"windows"})),
            entry(model_id="x86", architectures=frozenset({"x86_64"})),
            entry(model_id="onnx", backend="onnx"),
            entry(model_id="coding", tasks=frozenset({ModelTask.CODING})),
        ])
        selected = catalog.select(profile(), ModelTask.GENERAL_CHAT, 1024, "llama.cpp")
        self.assertIsNone(selected.entry)

    def test_context_limit_is_enforced(self):
        catalog = ModelCatalog([entry(max_context=1024)])
        selected = catalog.select(profile(), ModelTask.GENERAL_CHAT, 2048, "llama.cpp")
        self.assertIsNone(selected.entry)

    def test_duplicate_ids_are_rejected(self):
        with self.assertRaises(ValueError):
            ModelCatalog([entry(), entry()])

    def test_checksum_status_requires_sha256(self):
        with self.assertRaises(ValueError):
            entry(integrity=ModelIntegrity.CHECKSUM_VERIFIED)

    def test_resource_policy_can_reject_every_compatible_model(self):
        catalog = ModelCatalog([entry(size=3 * GIB)])
        selected = catalog.select(profile(available=700 * MIB), ModelTask.GENERAL_CHAT, 512, "llama.cpp")
        self.assertIsNone(selected.entry)
        self.assertFalse(selected.assessment.allowed)


if __name__ == "__main__":
    unittest.main()
