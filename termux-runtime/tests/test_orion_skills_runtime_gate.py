import tempfile
import unittest

from orion_skills import SkillCapability
from orion_skills_runtime import OrionTermuxSkillsRuntime


class SkillPermissionGateTests(unittest.TestCase):
    def make_runtime(self, root, *, granted=True, handlers=None):
        calls = []
        mapping = handlers if handlers is not None else {
            SkillCapability.MODEL_STATUS: lambda args: calls.append(dict(args)) or "Qwen local disponible."
        }
        runtime = OrionTermuxSkillsRuntime(
            root, handlers=mapping,
            permission_check=lambda _capability: granted,
        )
        return runtime, calls

    def test_skill_requires_persistent_grant_before_execution(self):
        with tempfile.TemporaryDirectory() as root:
            runtime, calls = self.make_runtime(root)
            result = runtime.request("model.status", {}, request_id="request-0001")
            self.assertEqual(result.status, "rejected")
            self.assertEqual(result.message, "SKILL_PERMISSION_REQUIRED")
            self.assertEqual(calls, [])

    def test_grant_allows_only_registered_and_platform_authorized_skill(self):
        with tempfile.TemporaryDirectory() as root:
            runtime, calls = self.make_runtime(root)
            runtime.grant_skill("model.status")
            result = runtime.request("model.status", {}, request_id="request-0002")
            self.assertEqual(result.status, "completed")
            self.assertEqual(result.message, "Qwen local disponible.")
            self.assertEqual(calls, [{}])

    def test_revocation_blocks_the_next_execution(self):
        with tempfile.TemporaryDirectory() as root:
            runtime, calls = self.make_runtime(root)
            runtime.grant_skill("model.status")
            runtime.revoke_skill("model.status")
            result = runtime.request("model.status", {}, request_id="request-0003")
            self.assertEqual(result.status, "rejected")
            self.assertEqual(result.message, "SKILL_PERMISSION_REQUIRED")
            self.assertEqual(calls, [])

    def test_disabled_skill_cannot_be_executed_even_if_previously_granted(self):
        with tempfile.TemporaryDirectory() as root:
            runtime, calls = self.make_runtime(root)
            runtime.grant_skill("model.status")
            runtime.set_skill_enabled("model.status", False)
            result = runtime.request("model.status", {}, request_id="request-0004")
            self.assertEqual(result.status, "rejected")
            self.assertEqual(result.message, "SKILL_PERMISSION_REQUIRED")
            self.assertEqual(calls, [])

    def test_missing_adapter_prevents_grant(self):
        with tempfile.TemporaryDirectory() as root:
            runtime, _calls = self.make_runtime(root, handlers={})
            with self.assertRaises(PermissionError):
                runtime.grant_skill("model.status")

    def test_platform_permission_loss_blocks_execution_after_grant(self):
        with tempfile.TemporaryDirectory() as root:
            allowed = {"value": True}
            runtime = OrionTermuxSkillsRuntime(
                root,
                handlers={SkillCapability.MODEL_STATUS: lambda _args: "OK"},
                permission_check=lambda _capability: allowed["value"],
            )
            runtime.grant_skill("model.status")
            allowed["value"] = False
            result = runtime.request("model.status", {}, request_id="request-0005")
            self.assertEqual(result.status, "rejected")
            self.assertEqual(result.message, "PERMISSION_REQUIRED")


if __name__ == "__main__":
    unittest.main()
