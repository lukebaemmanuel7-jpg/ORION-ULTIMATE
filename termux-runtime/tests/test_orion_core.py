import threading
import time
import unittest

from orion_core import HeavyTaskCoordinator, OrionCore, SerializedModel


class ConcurrentModel:
    def __init__(self):
        self.active = 0
        self.maximum_active = 0
        self.lock = threading.Lock()

    def generate(self, prompt):
        with self.lock:
            self.active += 1
            self.maximum_active = max(self.maximum_active, self.active)
        try:
            time.sleep(0.03)
            return "answer:" + prompt
        finally:
            with self.lock:
                self.active -= 1


class FailingModel:
    def generate(self, _prompt):
        raise RuntimeError("expected test failure")


class OrionCoreTests(unittest.TestCase):
    def test_all_model_generations_share_one_serialized_coordinator(self):
        raw = ConcurrentModel()
        core = OrionCore(raw)
        results = []
        workers = [
            threading.Thread(target=lambda value=value: results.append(core.model.generate(value)))
            for value in ("one", "two", "three", "four")
        ]
        for worker in workers:
            worker.start()
        for worker in workers:
            worker.join(timeout=2)
            self.assertFalse(worker.is_alive())

        self.assertEqual(4, len(results))
        self.assertEqual(1, raw.maximum_active)
        state = core.status()["coordination"]
        self.assertEqual("single-heavy-task", state["execution"])
        self.assertEqual(4, state["completed"])
        self.assertEqual(0, state["failed"])
        self.assertFalse(state["active"])
        self.assertEqual(0, state["waiting"])

    def test_failed_generation_releases_coordinator_and_is_counted(self):
        core = OrionCore(FailingModel())
        with self.assertRaisesRegex(RuntimeError, "expected test failure"):
            core.model.generate("failure")
        state = core.status()["coordination"]
        self.assertEqual(1, state["failed"])
        self.assertFalse(state["active"])
        self.assertEqual(0, state["waiting"])

    def test_heavy_task_wait_queue_is_bounded(self):
        from concurrent.futures import ThreadPoolExecutor

        coordinator = HeavyTaskCoordinator()
        entered = threading.Event()
        release = threading.Event()
        executor = ThreadPoolExecutor(max_workers=9)
        try:
            holder = executor.submit(
                coordinator.execute, "holder",
                lambda: (entered.set(), release.wait(timeout=3))
            )
            self.assertTrue(entered.wait(timeout=2))
            waiters = [
                executor.submit(coordinator.execute, f"waiter-{index}", lambda: None)
                for index in range(8)
            ]
            deadline = time.monotonic() + 2
            while coordinator.status()["waiting"] < 8 and time.monotonic() < deadline:
                time.sleep(0.005)
            self.assertEqual(8, coordinator.status()["waiting"])
            with self.assertRaisesRegex(RuntimeError, "queue is full"):
                coordinator.execute("overflow", lambda: None)
            release.set()
            holder.result(timeout=2)
            for waiter in waiters:
                waiter.result(timeout=3)
            self.assertEqual(0, coordinator.status()["waiting"])
        finally:
            release.set()
            executor.shutdown(wait=True, cancel_futures=True)

    def test_reentrant_heavy_operations_do_not_deadlock(self):
        coordinator = HeavyTaskCoordinator()
        result = coordinator.execute(
            "outer",
            lambda: coordinator.execute("inner", lambda: "ok"),
        )
        self.assertEqual("ok", result)
        self.assertEqual(2, coordinator.status()["completed"])


if __name__ == "__main__":
    unittest.main()
