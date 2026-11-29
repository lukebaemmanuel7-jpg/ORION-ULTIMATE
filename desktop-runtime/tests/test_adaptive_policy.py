import unittest
import tempfile

from orion_platform.capabilities import CapabilityProfile, collect_profile
from orion_platform.policy import (
    ExecutionMode, NodeCandidate, assess_model_load, choose_execution_target, recommend_mode,
)


def profile(total_gib=4, available_mib=1600, low=False, thermal=None, battery=80, charging=False, cpus=8):
    return CapabilityProfile(
        os_name="TestOS", os_release="test", machine="x86_64", cpu_model="test-cpu",
        logical_cpus=cpus, total_memory_bytes=total_gib * 1024**3,
        available_memory_bytes=available_mib * 1024**2, free_storage_bytes=10 * 1024**3,
        gpu_name=None, npu_status="unknown", battery_percent=battery, charging=charging,
        thermal_celsius=thermal, network_state="not-tested", low_memory=low, collected_at=0.0,
    )


class AdaptivePolicyTests(unittest.TestCase):

    def test_local_profile_collection_returns_sanitized_profile(self):
        with tempfile.TemporaryDirectory() as directory:
            result = collect_profile(directory)
        public = result.to_public_dict()
        self.assertTrue(result.os_name)
        self.assertGreaterEqual(result.logical_cpus, 1)
        self.assertIn("free_storage_bytes", public)
        self.assertNotIn("home_directory", public)
    def test_low_memory_selects_eco(self):
        self.assertEqual(recommend_mode(profile(low=True)), ExecutionMode.ECO)

    def test_hot_device_selects_eco(self):
        self.assertEqual(recommend_mode(profile(thermal=82.0)), ExecutionMode.ECO)

    def test_high_capacity_selects_performance(self):
        self.assertEqual(recommend_mode(profile(total_gib=16, available_mib=6144)), ExecutionMode.PERFORMANCE)

    def test_large_model_is_rejected(self):
        result = assess_model_load(profile(available_mib=700), 1100 * 1024**2, 640)
        self.assertFalse(result.allowed)

    def test_small_model_can_fit(self):
        result = assess_model_load(profile(available_mib=1800), 480 * 1024**2, 640)
        self.assertTrue(result.allowed)

    def test_unpaired_remote_is_never_selected(self):
        local = profile(available_mib=700)
        remote = profile(total_gib=32, available_mib=12000)
        plan = choose_execution_target(local, 400 * 1024**2, remote_nodes=[
            NodeCandidate("pc", remote, reachable=True, paired=False)
        ])
        self.assertEqual(plan.target, "unavailable")

    def test_paired_remote_requires_approval(self):
        local = profile(available_mib=700)
        remote = profile(total_gib=32, available_mib=12000)
        plan = choose_execution_target(local, 400 * 1024**2, remote_nodes=[
            NodeCandidate("pc", remote, reachable=True, paired=True)
        ])
        self.assertEqual(plan.target, "remote_pending_approval")
        self.assertTrue(plan.requires_user_approval)


if __name__ == "__main__":
    unittest.main()
