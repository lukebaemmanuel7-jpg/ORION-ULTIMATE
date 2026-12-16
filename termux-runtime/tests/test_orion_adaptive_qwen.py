import unittest
from types import SimpleNamespace
from orion_adaptive_qwen import AdaptiveQwenManager, QwenModelConfig

class Monitor:
    def __init__(self, available): self.available = available
    def snapshot(self): return SimpleNamespace(total_bytes=4 * 1024**3, available_mib=self.available)
class State:
    def __init__(self): self.active = None; self.stopped = []; self.fail_start = set(); self.fail_stop = 0; self.fail_generate = set()
class Supervisor:
    def __init__(self, config, state): self.config=config; self.state=state; self.started=False
    def start(self):
        if self.config.model_path in self.state.fail_start: raise RuntimeError("start failed")
        if self.state.active is not None: raise RuntimeError("parallel model load forbidden")
        self.state.active=self.config.name; self.started=True
    def stop(self):
        if self.state.fail_stop:
            self.state.fail_stop -= 1
            raise RuntimeError("stop failed")
        if self.started: self.state.stopped.append(self.config.name); self.state.active=None; self.started=False
class Client:
    def __init__(self,state): self.state=state
    def health(self): return self.state.active is not None
    def generate(self,prompt):
        if self.state.active in self.state.fail_generate: raise RuntimeError("inference failed")
        return f"{self.state.active}:{prompt}"

class AdaptiveQwenTests(unittest.TestCase):
    def setUp(self):
        self.primary=QwenModelConfig("1.5B","/bin/true","/models/1.5.gguf","a"*64,1024,2)
        self.fallback=QwenModelConfig("0.5B","/bin/true","/models/0.5.gguf","b"*64,2048,3)
        self.monitor=Monitor(2000); self.state=State()
        def factory(_exe,path,**_kwargs):
            cfg=self.primary if path==self.primary.model_path else self.fallback
            return Supervisor(cfg,self.state)
        self.manager=AdaptiveQwenManager(self.primary,self.fallback,monitor=self.monitor,
            supervisor_factory=factory,client_factory=lambda _url:Client(self.state))
    def tearDown(self): self.manager.close()
    def test_primary_selected_when_memory_is_sufficient(self):
        self.assertEqual("1.5B:hello",self.manager.generate("hello"))
    def test_fallback_selected_when_memory_is_low(self):
        self.monitor.available=1000
        self.assertEqual("0.5B:hello",self.manager.generate("hello"))
    def test_downgrades_below_lower_hysteresis_threshold(self):
        self.manager.start(); self.monitor.available=800; self.manager.generate("next")
        self.assertEqual("0.5B",self.manager.status()["active_model"])
        self.assertEqual(["1.5B"],self.state.stopped)
    def test_upgrades_after_memory_recovers(self):
        self.monitor.available=1000; self.manager.start(); self.monitor.available=1900
        self.manager.generate("next")
        self.assertEqual("1.5B",self.manager.status()["active_model"])
    def test_primary_start_failure_falls_back(self):
        self.state.fail_start.add(self.primary.model_path)
        self.assertEqual("0.5B:hello",self.manager.generate("hello"))
    def test_primary_inference_failure_falls_back_to_small_model(self):
        self.state.fail_generate.add("1.5B")
        self.assertEqual("0.5B:hello", self.manager.generate("hello"))
        self.assertEqual("0.5B", self.manager.status()["active_model"])
        self.assertEqual(["1.5B"], self.state.stopped)

    def test_primary_inference_failure_does_not_start_fallback_until_stop_is_confirmed(self):
        self.state.fail_generate.add("1.5B")
        self.state.fail_stop = 1
        with self.assertRaisesRegex(RuntimeError, "arrêt n'est pas confirmé"):
            self.manager.generate("hello")
        self.assertEqual("1.5B", self.state.active)
        self.assertEqual("1.5B", self.manager.status()["active_model"])
        self.assertIn("arrêt du moteur principal", self.manager.status()["last_error"])
        self.assertEqual([], self.state.stopped)

    def test_fallback_inference_failure_stops_owned_model_and_reports_error(self):
        self.monitor.available=1000
        self.state.fail_generate.add("0.5B")
        with self.assertRaisesRegex(RuntimeError, "inference failed"):
            self.manager.generate("hello")
        self.assertIsNone(self.state.active)
        self.assertEqual(["0.5B"], self.state.stopped)
        self.assertIn("RuntimeError", self.manager.status()["last_error"])

    def test_retries_failed_start_cleanup_before_fallback(self):
        self.state.fail_start.add(self.primary.model_path)
        self.state.fail_stop = 1
        self.assertEqual("0.5B:hello", self.manager.generate("hello"))
        self.assertEqual("0.5B", self.manager.status()["active_model"])
        self.assertEqual(["0.5B"], self.state.stopped)

    def test_close_is_idempotent_and_stops_owned_model(self):
        self.manager.start(); self.manager.close(); self.manager.close()
        self.assertIsNone(self.state.active)
        self.assertEqual(["1.5B"],self.state.stopped)

if __name__ == "__main__": unittest.main()
