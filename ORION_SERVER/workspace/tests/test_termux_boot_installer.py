from pathlib import Path
import os
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[2] / "bin" / "install_termux_boot.sh"
MARKER = "# ORION-TERMUX-BOOT v1"


class TermuxBootInstallerTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.home = self.root / "home"
        self.home.mkdir()
        self.server_home = self.home / "orion-server"
        start = self.server_home / "current" / "bin" / "start.sh"
        start.parent.mkdir(parents=True)
        start.write_text("#!/usr/bin/env bash\nexit 0\n", encoding="utf-8")
        start.chmod(0o700)
        self.prefix = self.root / "data" / "com.termux" / "files" / "usr"
        self.prefix.mkdir(parents=True)
        self.env = {
            **os.environ,
            "HOME": str(self.home),
            "PREFIX": str(self.prefix),
            "ORION_SERVER_HOME": str(self.server_home),
        }

    def tearDown(self):
        self.temp.cleanup()

    def run_installer(self):
        return subprocess.run(
            ["bash", str(SCRIPT)],
            env=self.env,
            capture_output=True,
            text=True,
            timeout=5,
        )

    def test_installs_private_termux_boot_hook_and_is_idempotent(self):
        first = self.run_installer()
        self.assertEqual(first.returncode, 0, first.stderr)
        target = self.home / ".termux" / "boot" / "ORION-server"
        self.assertTrue(target.is_file())
        self.assertEqual(target.stat().st_mode & 0o777, 0o700)
        content = target.read_text(encoding="utf-8")
        self.assertIn(MARKER, content)
        self.assertIn(str(self.server_home), content)
        self.assertIn('while [[ ! -e "$STOP_MARKER" ]]', content)
        self.assertIn('BACKOFF < 300', content)
        self.assertIn('STOP_MARKER="$RUN_DIR/boot.disabled"', content)
        self.assertIn('CURRENT_DIR="$SERVER_HOME/current"', content)
        self.assertIn('BIN_DIR="$CURRENT_DIR/bin"', content)
        syntax = subprocess.run(["bash", "-n", str(target)], capture_output=True, text=True, timeout=5)
        self.assertEqual(syntax.returncode, 0, syntax.stderr)
        # Execute the generated hook with its stop marker already present.
        # This exercises strict-mode variable expansion without entering the retry loop.
        run_dir = self.server_home / "run"
        run_dir.mkdir()
        (run_dir / "boot.disabled").write_text("test stop\\n", encoding="utf-8")
        execution = subprocess.run(
            ["bash", str(target)],
            env=self.env,
            capture_output=True,
            text=True,
            timeout=5,
        )
        self.assertEqual(execution.returncode, 0, execution.stderr)
        self.assertTrue((self.server_home / "logs").is_dir())
        second = self.run_installer()
        self.assertEqual(second.returncode, 0, second.stderr)
        self.assertIn(MARKER, target.read_text(encoding="utf-8"))

    def test_generated_hook_rejects_broken_stop_marker_symlink(self):
        result = self.run_installer()
        self.assertEqual(result.returncode, 0, result.stderr)
        run_dir = self.server_home / "run"
        run_dir.mkdir()
        marker = run_dir / "boot.disabled"
        marker.symlink_to(run_dir / "missing-target")
        target = self.home / ".termux" / "boot" / "ORION-server"
        execution = subprocess.run(
            ["bash", str(target)],
            env=self.env,
            capture_output=True,
            text=True,
            timeout=5,
        )
        self.assertEqual(execution.returncode, 73, execution.stderr)
        self.assertFalse((self.server_home / "logs").exists())

    def test_refuses_to_replace_unmanaged_boot_script(self):
        boot = self.home / ".termux" / "boot"
        boot.mkdir(parents=True)
        target = boot / "ORION-server"
        target.write_text("# custom user boot hook\n", encoding="utf-8")
        result = self.run_installer()
        self.assertEqual(result.returncode, 75)
        self.assertEqual(target.read_text(encoding="utf-8"), "# custom user boot hook\n")

    def test_refuses_symlinked_termux_configuration_directory(self):
        external = self.root / "external"
        external.mkdir()
        (self.home / ".termux").symlink_to(external, target_is_directory=True)
        result = self.run_installer()
        self.assertEqual(result.returncode, 73)

    def test_refuses_symlinked_target(self):
        boot = self.home / ".termux" / "boot"
        boot.mkdir(parents=True)
        target = boot / "ORION-server"
        sentinel = self.root / "sentinel"
        sentinel.write_text("keep", encoding="utf-8")
        target.symlink_to(sentinel)
        result = self.run_installer()
        self.assertEqual(result.returncode, 73)
        self.assertEqual(sentinel.read_text(encoding="utf-8"), "keep")


    def test_refuses_non_regular_boot_target_without_reading_it(self):
        boot = self.home / ".termux" / "boot"
        boot.mkdir(parents=True)
        target = boot / "ORION-server"
        os.mkfifo(target)
        result = self.run_installer()
        self.assertEqual(result.returncode, 73)
        self.assertTrue(target.is_fifo())

    def test_refuses_symlinked_server_launcher(self):
        start = self.server_home / "current" / "bin" / "start.sh"
        start.unlink()
        external = self.root / "external-start.sh"
        external.write_text("#!/usr/bin/env bash\nexit 0\n", encoding="utf-8")
        external.chmod(0o700)
        start.symlink_to(external)
        result = self.run_installer()
        self.assertEqual(result.returncode, 73)
        self.assertTrue(external.is_file())

    def test_refuses_non_termux_environment(self):
        self.env["PREFIX"] = "/usr"
        result = self.run_installer()
        self.assertEqual(result.returncode, 64)


if __name__ == "__main__":
    unittest.main()
