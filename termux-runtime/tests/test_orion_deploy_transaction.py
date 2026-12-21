import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
DEPLOY = ROOT / "deploy_orion_runtime.sh"
WRAPPERS = (
    "orion",
    "orion-android-start.sh",
    "orion-android-stop.sh",
)


class DeploymentTransactionIntegrationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="orion-deploy-test-")
        self.addCleanup(self.temp.cleanup)

        self.base = Path(self.temp.name)
        self.home = self.base / "home"
        self.fakebin = self.base / "fakebin"
        self.home.mkdir()
        self.fakebin.mkdir()

        real_mv = shutil.which("mv")
        self.assertIsNotNone(real_mv)

        (self.fakebin / "pkg").write_text(
            "#!/bin/sh\nexit 0\n", encoding="utf-8"
        )

        mv_script = r'''#!/data/data/com.termux/files/usr/bin/bash
set -u

args=("$@")
src="${args[${#args[@]}-2]}"
dst="${args[${#args[@]}-1]}"
mode="${ORION_TEST_FAIL_MV:-}"
match=0

case "$mode" in
  runtime-backup)
    [[ "$src" == "$HOME/.orion/termux-runtime" &&
       "$dst" == "$HOME/.orion/termux-runtime.backup."* ]] && match=1
    ;;
  runtime-install)
    [[ "$src" == "$HOME/.orion/.termux-runtime.stage."* &&
       "$dst" == "$HOME/.orion/termux-runtime" ]] && match=1
    ;;
  launcher-backup:*)
    launcher="${mode#*:}"
    [[ "${src##*/}" == "$launcher" &&
       "$dst" == "$HOME/.orion/bin/$launcher.backup."* ]] && match=1
    ;;
  launcher-install:*)
    launcher="${mode#*:}"
    [[ "${src##*/}" == .orion-launcher.new.* &&
       "$dst" == "$HOME/.orion/bin/$launcher" ]] && match=1
    ;;
esac

if [[ "$match" == 1 && ! -e "$ORION_TEST_FAIL_MARKER" ]]; then
    : > "$ORION_TEST_FAIL_MARKER"
    exit 97
fi

restore_mode="${ORION_TEST_FAIL_RESTORE:-}"
restore_match=0

case "$restore_mode" in
  launcher:*)
    launcher="${restore_mode#*:}"
    [[ "${src##*/}" == "$launcher.backup."* &&
       "$dst" == "$HOME/.orion/bin/$launcher" ]] && restore_match=1
    ;;
esac

if [[ "$restore_match" == 1 &&
      ! -e "${ORION_TEST_RESTORE_MARKER:-/dev/null}" ]]; then
    : > "$ORION_TEST_RESTORE_MARKER"
    exit 98
fi

exec "$ORION_TEST_REAL_MV" "$@"
'''
        (self.fakebin / "mv").write_text(mv_script, encoding="utf-8")

        for path in self.fakebin.iterdir():
            path.chmod(0o700)

        self.real_path = os.environ.get("PATH", "")
        self.real_mv = real_mv

    def prepare_old_installation(self):
        orion = self.home / ".orion"
        runtime = orion / "termux-runtime"
        bindir = orion / "bin"

        shutil.rmtree(orion, ignore_errors=True)
        runtime.mkdir(parents=True)
        bindir.mkdir(parents=True)

        (runtime / "OLD_RUNTIME_MARKER").write_text(
            "old-runtime", encoding="utf-8"
        )

        for name in WRAPPERS:
            (bindir / name).write_text(
                "old-launcher:" + name, encoding="utf-8"
            )
            (bindir / name).chmod(0o700)

        marker = self.base / "failure-injected"
        marker.unlink(missing_ok=True)
        return runtime, bindir, marker

    def run_deployment(self, failure=None, restore_failure=None):
        env = os.environ.copy()
        env.update({
            "HOME": str(self.home),
            "PREFIX": "/data/data/com.termux/files/usr",
            "PATH": str(self.fakebin) + os.pathsep + self.real_path,
            "ORION_TEST_REAL_MV": self.real_mv,
            "ORION_TEST_FAIL_MARKER": str(self.base / "failure-injected"),
            "ORION_TEST_RESTORE_MARKER": str(self.base / "restore-failure-injected"),
        })

        if failure:
            env["ORION_TEST_FAIL_MV"] = failure
        else:
            env.pop("ORION_TEST_FAIL_MV", None)

        if restore_failure:
            env["ORION_TEST_FAIL_RESTORE"] = restore_failure
        else:
            env.pop("ORION_TEST_FAIL_RESTORE", None)

        return subprocess.run(
            ["bash", str(DEPLOY)],
            env=env,
            text=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            timeout=180,
            check=False,
        )

    def run_deployment_with_install_interceptor(self, mode):
        real_install = shutil.which("install")
        self.assertIsNotNone(real_install)

        interceptor = self.fakebin / "install"
        interceptor.write_text(
            r"""#!/bin/bash
"$ORION_TEST_REAL_INSTALL" "$@" || exit $?
case "${ORION_TEST_INSTALL_MODE:-}" in
    failure-after-create)
        exit 97
        ;;
    term-after-create)
        kill -TERM "$PPID"
        ;;
esac
exit 0
""",
            encoding="utf-8",
        )
        interceptor.chmod(0o700)

        env = os.environ.copy()
        env.update({
            "HOME": str(self.home),
            "PREFIX": "/data/data/com.termux/files/usr",
            "PATH": str(self.fakebin) + os.pathsep + self.real_path,
            "ORION_TEST_REAL_MV": self.real_mv,
            "ORION_TEST_REAL_INSTALL": real_install,
            "ORION_TEST_INSTALL_MODE": mode,
            "ORION_TEST_FAIL_MARKER": str(self.base / "failure-injected"),
            "ORION_TEST_RESTORE_MARKER": str(self.base / "restore-failure-injected"),
        })
        return subprocess.run(
            ["bash", str(DEPLOY)],
            env=env,
            text=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            timeout=180,
            check=False,
        )

    def assert_old_installation_restored(self, runtime, bindir):
        self.assertTrue(
            (runtime / "OLD_RUNTIME_MARKER").is_file(),
            "L'ancien runtime n'a pas été restauré.",
        )

        for name in WRAPPERS:
            path = bindir / name
            self.assertTrue(path.is_file(), f"Lanceur absent : {name}")
            self.assertEqual(
                "old-launcher:" + name,
                path.read_text(encoding="utf-8"),
                f"L'ancien lanceur n'a pas été restauré : {name}",
            )

    def test_preflight_install_failure_after_temp_creation_cleans_temp(self):
        runtime, bindir, _ = self.prepare_old_installation()

        result = self.run_deployment_with_install_interceptor("failure-after-create")

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assert_old_installation_restored(runtime, bindir)
        leftovers = list(bindir.glob(".orion-launcher.new.*"))
        self.assertEqual([], leftovers, f"Fichiers temporaires résiduels : {leftovers}")

    def test_term_signal_after_temp_creation_cleans_temp(self):
        runtime, bindir, _ = self.prepare_old_installation()

        result = self.run_deployment_with_install_interceptor("term-after-create")

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assert_old_installation_restored(runtime, bindir)
        leftovers = list(bindir.glob(".orion-launcher.new.*"))
        self.assertEqual([], leftovers, f"Fichiers temporaires résiduels : {leftovers}")

    def test_successful_deployment_installs_runtime_and_all_wrappers(self):
        runtime, bindir, _ = self.prepare_old_installation()

        result = self.run_deployment()

        self.assertEqual(0, result.returncode, result.stdout)
        self.assertTrue((runtime / "start_orion_termux.py").is_file())

        for name in WRAPPERS:
            path = bindir / name
            self.assertTrue(path.is_file(), f"Lanceur absent : {name}")
            self.assertNotEqual(
                "old-launcher:" + name,
                path.read_text(encoding="utf-8"),
            )

        backups = list((self.home / ".orion").glob("termux-runtime.backup.*"))
        self.assertEqual(1, len(backups), "L'ancienne version doit être conservée.")

    def test_runtime_backup_failure_preserves_old_installation(self):
        runtime, bindir, _ = self.prepare_old_installation()

        result = self.run_deployment("runtime-backup")

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assert_old_installation_restored(runtime, bindir)

    def test_runtime_install_failure_restores_old_installation(self):
        runtime, bindir, _ = self.prepare_old_installation()

        result = self.run_deployment("runtime-install")

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assert_old_installation_restored(runtime, bindir)

    def test_each_launcher_backup_failure_restores_previous_state(self):
        for name in WRAPPERS:
            with self.subTest(launcher=name):
                runtime, bindir, _ = self.prepare_old_installation()

                result = self.run_deployment("launcher-backup:" + name)

                self.assertNotEqual(0, result.returncode, result.stdout)
                self.assert_old_installation_restored(runtime, bindir)

    def test_each_launcher_install_failure_restores_previous_state(self):
        for name in WRAPPERS:
            with self.subTest(launcher=name):
                runtime, bindir, _ = self.prepare_old_installation()

                result = self.run_deployment("launcher-install:" + name)

                self.assertNotEqual(0, result.returncode, result.stdout)
                self.assert_old_installation_restored(runtime, bindir)


    def test_term_signal_after_runtime_install_restores_old_installation(self):
        runtime, bindir, _ = self.prepare_old_installation()

        env = os.environ.copy()
        env.update({
            "HOME": str(self.home),
            "PREFIX": "/data/data/com.termux/files/usr",
            "PATH": str(self.fakebin) + os.pathsep + self.real_path,
            "ORION_TEST_REAL_MV": self.real_mv,
            "ORION_TEST_FAIL_MARKER": str(self.base / "fail-once"),
            "ORION_TEST_TERM_AFTER_RUNTIME_INSTALL": "1",
        })

        hook = self.fakebin / "mv"
        original = hook.read_text()

        replacement = (
            '"$ORION_TEST_REAL_MV" "$@" || exit $?\n'
            'if [[ "${ORION_TEST_TERM_AFTER_RUNTIME_INSTALL:-0}" == 1 && '
            '"$src" == "$HOME/.orion/.termux-runtime.stage."* && '
            '"$dst" == "$HOME/.orion/termux-runtime" ]]; then\n'
            '    kill -TERM "$PPID"\n'
            'fi\n'
            'exit 0'
        )

        if 'exec "$ORION_TEST_REAL_MV" "$@"' not in original:
            self.fail("Point d'injection mv introuvable dans le faux exécutable.")

        hook.write_text(
            original.replace('exec "$ORION_TEST_REAL_MV" "$@"', replacement),
        )

        try:
            result = subprocess.run(
                ["bash", str(DEPLOY)],
                env=env,
                text=True,
                capture_output=True,
                timeout=180,
            )
        finally:
            hook.write_text(original)

        self.assertNotEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assert_old_installation_restored(runtime, bindir)


    def test_launcher_restore_failure_does_not_block_runtime_restore(self):
        failed_launcher = "orion-android-stop.sh"
        runtime, bindir, _ = self.prepare_old_installation()

        result = self.run_deployment(
            "launcher-install:" + failed_launcher,
            "launcher:" + failed_launcher,
        )

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertTrue(
            (runtime / "OLD_RUNTIME_MARKER").is_file(),
            "L'ancien runtime doit être restauré malgré l'échec du lanceur.",
        )

        for name in WRAPPERS:
            if name == failed_launcher:
                continue
            path = bindir / name
            self.assertTrue(path.is_file(), f"Lanceur absent : {name}")
            self.assertEqual(
                "old-launcher:" + name,
                path.read_text(encoding="utf-8"),
                f"Ancien lanceur non restauré : {name}",
            )

        failed_backups = list(bindir.glob(f"{failed_launcher}.backup.*"))
        self.assertTrue(
            failed_backups,
            "La sauvegarde du lanceur en échec doit être conservée.",
        )

        recovery_stages = list(
            (self.home / ".orion").glob(".termux-runtime.stage.*")
        )
        self.assertTrue(
            recovery_stages,
            "Le staging doit être conservé après un rollback incomplet.",
        )



    def test_deployment_rejects_symlink_lock_without_touching_target(self):
        outside = self.base / "outside-lock-target"
        outside.write_text("keep-this-content\n", encoding="utf-8")
        (self.home / ".orion-deploy.lock").symlink_to(outside)

        result = self.run_deployment()

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertIn("verrou", result.stdout.lower())
        self.assertEqual("keep-this-content\n", outside.read_text(encoding="utf-8"))
        self.assertFalse((self.home / ".orion" / "termux-runtime").exists())

    def test_deployment_refuses_when_lock_is_already_held(self):
        import fcntl

        runtime, bindir, _ = self.prepare_old_installation()
        lock_path = self.home / ".orion-deploy.lock"
        with lock_path.open("a+b") as lock:
            fcntl.flock(lock.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            result = self.run_deployment()

        self.assertEqual(75, result.returncode, result.stdout)
        self.assert_old_installation_restored(runtime, bindir)


    def test_widget_failure_rolls_back_entire_deployment(self):
        runtime, bindir, _ = self.prepare_old_installation()

        real_bash = shutil.which("bash")
        self.assertIsNotNone(real_bash)

        wrapper = self.fakebin / "bash"
        wrapper.write_text(
            "#!/bin/sh\n"
            'case "${1:-}" in\n'
            '  */install_orion_widget.sh)\n'
            '    echo "Échec Widget simulé" >&2\n'
            '    exit 97\n'
            '    ;;\n'
            "esac\n"
            f'exec "{real_bash}" "$@"\n',
            encoding="utf-8",
        )
        wrapper.chmod(0o700)

        result = self.run_deployment()

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertIn("Widget", result.stdout)
        self.assert_old_installation_restored(runtime, bindir)

        self.assertFalse(
            list((self.home / ".orion").glob("termux-runtime.backup.*")),
            "Une sauvegarde runtime résiduelle inattendue subsiste.",
        )
        self.assertFalse(
            list((self.home / ".orion").glob(".termux-runtime.stage.*")),
            "Un staging résiduel inattendu subsiste après rollback complet.",
        )


if __name__ == "__main__":
    unittest.main()
