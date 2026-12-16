import tempfile
import unittest
from unittest.mock import patch

from orion_termux_control import restart


class TermuxControlRestartTests(unittest.TestCase):
    def test_restart_refuses_to_launch_default_degraded_runtime_without_saved_context(self):
        with tempfile.TemporaryDirectory() as root:
            with patch("orion_termux_control.os.execvpe") as execvpe:
                with self.assertRaisesRegex(RuntimeError, "Aucun contexte de lancement"):
                    restart(root)
                execvpe.assert_not_called()


if __name__ == "__main__":
    unittest.main()
