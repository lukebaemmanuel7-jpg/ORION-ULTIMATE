import unittest

from adapters.adaptive_model_gateway import AdaptiveModelGateway
from adapters.model_gateway import ModelUnavailable


class FakeManager:
    def __init__(self):
        self.closed = False
        self.calls = []

    def generate(self, prompt):
        self.calls.append(prompt)
        if self.closed:
            raise RuntimeError("closed")
        return "réponse: " + prompt

    def status(self):
        return {"active_model": "0.5B", "healthy": True}

    def close(self):
        self.closed = True


class AdaptiveGatewayTests(unittest.TestCase):
    def test_gateway_delegates_generation_and_status_without_starting_early(self):
        manager = FakeManager()
        gateway = AdaptiveModelGateway(manager)
        self.assertTrue(gateway.available)
        self.assertEqual(gateway.status()["active_model"], "0.5B")
        self.assertEqual(gateway.generate("bonjour"), "réponse: bonjour")
        self.assertEqual(manager.calls, ["bonjour"])

    def test_gateway_sanitizes_manager_failures(self):
        class BrokenManager(FakeManager):
            def generate(self, _prompt):
                raise RuntimeError("private process details")

        gateway = AdaptiveModelGateway(BrokenManager())
        with self.assertRaises(ModelUnavailable) as raised:
            gateway.generate("test")
        self.assertNotIn("private process details", str(raised.exception))

    def test_close_is_idempotent_and_prevents_future_generation(self):
        manager = FakeManager()
        gateway = AdaptiveModelGateway(manager)
        gateway.close()
        gateway.close()
        self.assertTrue(manager.closed)
        self.assertFalse(gateway.available)
        with self.assertRaises(ModelUnavailable):
            gateway.generate("test")


if __name__ == "__main__":
    unittest.main()
