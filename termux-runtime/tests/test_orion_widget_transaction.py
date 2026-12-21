import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
INSTALLER = ROOT / "install_orion_widget.sh"

TARGETS = (
    ".shortcuts/ORION.sh",
    ".shortcuts/tasks/ORION-status.sh",
    ".shortcuts/tasks/ORION-stop.sh",
)

MARKER = "ORION-WIDGET-MANAGED v1"


class WidgetTransactionTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="orion-widget-test-")
        self.addCleanup(self.temp.cleanup)

        self.base = Path(self.temp.name)
        self.home = self.base / "home"
        self.fakebin = self.base / "fakebin"
        self.home.mkdir()
        self.fakebin.mkdir()

        orion = self.home / ".orion/bin/orion"
        orion.parent.mkdir(parents=True)
        orion.write_text("#!/bin/sh\nexit 0\n", encoding="utf-8")
        orion.chmod(0o700)

        self.real_mv = shutil.which("mv")
        self.real_rm = shutil.which("rm")
        self.assertIsNotNone(self.real_mv)
        self.assertIsNotNone(self.real_rm)

        fake_mv = r'''#!/bin/bash
set -u

args=("$@")
src="${args[${#args[@]}-2]}"
dst="${args[${#args[@]}-1]}"
name="${dst##*/}"

fail_index="${ORION_WIDGET_TEST_FAIL_INSTALL_INDEX:-}"
index=""
case "$name" in
  ORION.sh) index="0" ;;
  ORION-status.sh) index="1" ;;
  ORION-stop.sh) index="2" ;;
esac

if [[ -n "$fail_index" && "$index" == "$fail_index" &&
      "${src##*/}" == .orion-widget.* &&
      ! -e "$ORION_WIDGET_TEST_FAIL_MARKER" ]]; then
  : > "$ORION_WIDGET_TEST_FAIL_MARKER"
  exit 97
fi

restore_target="${ORION_WIDGET_TEST_FAIL_RESTORE_TARGET:-}"
if [[ -n "$restore_target" &&
      "${src##*/}" == .orion-widget-restore.* &&
      "$name" == "$restore_target" &&
      ! -e "$ORION_WIDGET_TEST_RESTORE_MARKER" ]]; then
  : > "$ORION_WIDGET_TEST_RESTORE_MARKER"
  exit 98
fi

"$ORION_WIDGET_TEST_REAL_MV" "$@" || exit $?

if [[ "${ORION_WIDGET_TEST_TERM_AFTER_FIRST_INSTALL:-0}" == "1" &&
      "$index" == "0" &&
      "${src##*/}" == .orion-widget.* &&
      ! -e "$ORION_WIDGET_TEST_TERM_MARKER" ]]; then
  : > "$ORION_WIDGET_TEST_TERM_MARKER"
  kill -TERM "$PPID"
fi

exit 0
'''
        hook = self.fakebin / "mv"
        hook.write_text(fake_mv, encoding="utf-8")
        hook.chmod(0o700)

        fake_rm = r'''#!/bin/bash
set -u
mode="${ORION_WIDGET_TEST_FAIL_RM:-}"
marker="$ORION_WIDGET_TEST_RM_MARKER"

for arg in "$@"; do
  name="${arg##*/}"
  should_fail=0
  case "$mode:$name" in
    stage:.orion-widget.*) should_fail=1 ;;
    transaction:.orion-widget-transaction.*) should_fail=1 ;;
  esac
  if [[ "$should_fail" == "1" && ! -e "$marker" ]]; then
    : > "$marker"
    echo "FAUX RM : échec simulé pour $arg" >&2
    exit 96
  fi
done

exec "$ORION_WIDGET_TEST_REAL_RM" "$@"
'''

        rm_hook = self.fakebin / "rm"
        rm_hook.write_text(fake_rm, encoding="utf-8")
        rm_hook.chmod(0o700)

        self.shortcuts = self.home / ".shortcuts"
        self.tasks = self.shortcuts / "tasks"
        self.shortcuts.mkdir()
        self.tasks.mkdir()

    def target(self, index):
        return self.home / TARGETS[index]

    def create_managed_targets(self, existing=(0, 1, 2)):
        for index in existing:
            path = self.target(index)
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(
                f"#!/bin/sh\n# {MARKER}\nold-shortcut-{index}\n",
                encoding="utf-8",
            )
            path.chmod(0o700)

    def run_installer(self, **extra):
        for marker in (
            self.base / "fail-once",
            self.base / "restore-once",
            self.base / "term-once",
            self.base / "rm-once",
        ):
            marker.unlink(missing_ok=True)

        env = os.environ.copy()
        env.update({
            "HOME": str(self.home),
            "PATH": str(self.fakebin) + os.pathsep + env.get("PATH", ""),
            "ORION_WIDGET_TEST_REAL_MV": self.real_mv,
            "ORION_WIDGET_TEST_FAIL_MARKER": str(self.base / "fail-once"),
            "ORION_WIDGET_TEST_RESTORE_MARKER": str(self.base / "restore-once"),
            "ORION_WIDGET_TEST_TERM_MARKER": str(self.base / "term-once"),
            "ORION_WIDGET_TEST_REAL_RM": self.real_rm,
            "ORION_WIDGET_TEST_RM_MARKER": str(self.base / "rm-once"),
        })
        env.update({key: str(value) for key, value in extra.items()})

        return subprocess.run(
            ["bash", str(INSTALLER)],
            env=env,
            text=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            timeout=60,
            check=False,
        )

    def assert_old_targets_restored(self, existing=(0, 1, 2)):
        for index in range(3):
            path = self.target(index)
            if index in existing:
                self.assertTrue(path.is_file(), f"Cible absente : {path}")
                self.assertIn(
                    f"old-shortcut-{index}",
                    path.read_text(encoding="utf-8"),
                )
            else:
                self.assertFalse(
                    path.exists() or path.is_symlink(),
                    f"Une cible initialement absente subsiste : {path}",
                )

    def assert_no_transaction_artifacts(self):
        self.assertEqual(
            [],
            list(self.shortcuts.glob(".orion-widget-transaction.*")),
        )
        self.assertEqual(
            [],
            list(self.shortcuts.glob(".orion-widget.*")),
        )
        self.assertEqual(
            [],
            list(self.tasks.glob(".orion-widget.*")),
        )

    def test_success_installs_all_shortcuts_and_is_idempotent(self):
        self.create_managed_targets()

        first = self.run_installer()
        self.assertEqual(0, first.returncode, first.stdout)

        for index in range(3):
            path = self.target(index)
            self.assertTrue(path.is_file())
            self.assertIn(MARKER, path.read_text(encoding="utf-8"))
            self.assertEqual(0o700, path.stat().st_mode & 0o777)

        second = self.run_installer()
        self.assertEqual(0, second.returncode, second.stdout)
        self.assert_no_transaction_artifacts()

    def test_success_supports_a_mix_of_existing_and_absent_targets(self):
        existing = (0, 2)
        self.create_managed_targets(existing)

        result = self.run_installer()
        self.assertEqual(0, result.returncode, result.stdout)

        for index in range(3):
            path = self.target(index)
            self.assertTrue(path.is_file(), f"Cible absente : {path}")
            self.assertIn(MARKER, path.read_text(encoding="utf-8"))

        self.assert_no_transaction_artifacts()

    def test_each_install_failure_restores_previous_state(self):
        for index in range(3):
            with self.subTest(target=TARGETS[index]):
                self.create_managed_targets()
                result = self.run_installer(
                    ORION_WIDGET_TEST_FAIL_INSTALL_INDEX=index,
                )

                self.assertNotEqual(0, result.returncode, result.stdout)
                self.assert_old_targets_restored()
                self.assert_no_transaction_artifacts()

                for path in self.shortcuts.glob("*.sh"):
                    path.unlink(missing_ok=True)
                for path in self.tasks.glob("*.sh"):
                    path.unlink(missing_ok=True)

    def test_unmanaged_target_is_preserved_and_installation_refused(self):
        path = self.target(1)
        path.write_text("user-owned shortcut\n", encoding="utf-8")

        result = self.run_installer()

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertEqual(
            "user-owned shortcut\n",
            path.read_text(encoding="utf-8"),
        )
        self.assertFalse(self.target(0).exists())
        self.assertFalse(self.target(2).exists())

    def test_symlink_target_is_rejected_without_following_it(self):
        outside = self.base / "outside.txt"
        outside.write_text("do not modify\n", encoding="utf-8")
        self.target(1).symlink_to(outside)

        result = self.run_installer()

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertTrue(self.target(1).is_symlink())
        self.assertEqual("do not modify\n", outside.read_text())
        self.assertFalse(self.target(0).exists())
        self.assertFalse(self.target(2).exists())

    def test_rollback_failure_preserves_recovery_backup(self):
        self.create_managed_targets()

        result = self.run_installer(
            ORION_WIDGET_TEST_FAIL_INSTALL_INDEX=1,
            ORION_WIDGET_TEST_FAIL_RESTORE_TARGET="ORION.sh",
        )

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertIn("Sauvegardes et stages conservés", result.stdout)

        transaction_dirs = list(
            self.shortcuts.glob(".orion-widget-transaction.*")
        )
        self.assertTrue(transaction_dirs, "Sauvegardes de transaction absentes.")

        backup = transaction_dirs[0] / "backup-0"
        self.assertTrue(backup.is_file(), "Sauvegarde initiale non conservée.")
        self.assertIn("old-shortcut-0", backup.read_text(encoding="utf-8"))

    def test_term_signal_after_first_install_triggers_rollback(self):
        existing = (0, 1, 2)
        self.create_managed_targets(existing)

        result = self.run_installer(
            ORION_WIDGET_TEST_TERM_AFTER_FIRST_INSTALL=1,
        )

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assert_old_targets_restored(existing)
        self.assert_no_transaction_artifacts()


    def test_widget_rejects_symlink_lock_without_touching_target(self):
        outside = self.base / "outside-lock-target"
        outside.write_text("keep-this-content\n", encoding="utf-8")
        (self.home / ".orion-widget-install.lock").symlink_to(outside)

        result = self.run_installer()

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertIn("verrou", result.stdout.lower())
        self.assertEqual("keep-this-content\n", outside.read_text(encoding="utf-8"))
        self.assertFalse(self.target(0).exists())
        self.assertFalse(self.target(1).exists())
        self.assertFalse(self.target(2).exists())

    def test_widget_refuses_when_lock_is_already_held(self):
        import fcntl

        self.create_managed_targets()
        lock_path = self.home / ".orion-widget-install.lock"
        with lock_path.open("a+b") as lock:
            fcntl.flock(lock.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            result = self.run_installer()

        self.assertEqual(75, result.returncode, result.stdout)
        self.assert_old_targets_restored()


    def test_shortcuts_directory_symlink_is_rejected(self):
        outside = self.base / "outside-shortcuts"
        outside.mkdir()

        self.tasks.rmdir()
        self.shortcuts.rmdir()
        self.shortcuts.symlink_to(outside, target_is_directory=True)

        result = self.run_installer()

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertTrue(self.shortcuts.is_symlink())
        self.assertEqual([], list(outside.iterdir()))

    def test_tasks_directory_symlink_is_rejected(self):
        outside = self.base / "outside-tasks"
        outside.mkdir()

        self.tasks.rmdir()
        self.tasks.symlink_to(outside, target_is_directory=True)

        result = self.run_installer()

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertTrue(self.tasks.is_symlink())
        self.assertEqual([], list(outside.iterdir()))

    def test_orion_executable_symlink_is_rejected(self):
        outside = self.base / "outside-orion"
        outside.write_text("#!/bin/sh\nexit 0\n", encoding="utf-8")
        outside.chmod(0o700)

        binary = self.home / ".orion/bin/orion"
        binary.unlink()
        binary.symlink_to(outside)

        result = self.run_installer()

        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertTrue(binary.is_symlink())
        self.assertEqual("#!/bin/sh\nexit 0\n", outside.read_text(encoding="utf-8"))


    def test_stage_cleanup_failure_is_reported_after_rollback(self):
        self.create_managed_targets()
        result = self.run_installer(
            ORION_WIDGET_TEST_FAIL_INSTALL_INDEX=0,
            ORION_WIDGET_TEST_FAIL_RM="stage",
        )
        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertIn("NETTOYAGE INCOMPLET", result.stdout)
        self.assert_old_targets_restored()

        remaining = (
            list(self.shortcuts.glob(".orion-widget.*"))
            + list(self.tasks.glob(".orion-widget.*"))
        )
        self.assertTrue(remaining)
        self.assertEqual(
            [],
            list(self.shortcuts.glob(".orion-widget-transaction.*")),
        )

    def test_transaction_directory_cleanup_failure_is_reported(self):
        result = self.run_installer(
            ORION_WIDGET_TEST_FAIL_RM="transaction",
        )
        self.assertNotEqual(0, result.returncode, result.stdout)
        self.assertIn("NETTOYAGE INCOMPLET", result.stdout)

        for index in range(3):
            path = self.target(index)
            self.assertTrue(path.is_file(), f"Cible absente : {path}")
            self.assertIn(MARKER, path.read_text(encoding="utf-8"))

        self.assertTrue(
            list(self.shortcuts.glob(".orion-widget-transaction.*"))
        )

if __name__ == "__main__":
    unittest.main()
