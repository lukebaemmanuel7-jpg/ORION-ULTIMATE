import os
import shutil
import subprocess
from pathlib import Path


INSTALLER = Path(__file__).resolve().parents[1] / "install_orion_termux.sh"


def _fake_termux(tmp_path):
    root = tmp_path / "termux-installer"
    runtime = root / "termux-runtime"
    bindir = root / "bin"
    runtime.mkdir(parents=True)
    bindir.mkdir()
    shutil.copy2(INSTALLER, runtime / "install_orion_termux.sh")
    (runtime / "requirements-sync.txt").write_text("cryptography\n", encoding="utf-8")
    (runtime / "requirements-kiwix.txt").write_text("libzim>=4.1.0,<5.0.0\n", encoding="utf-8")
    (bindir / "pkg").write_text("#!/bin/sh\nexit 0\n", encoding="utf-8")
    (bindir / "pkg").chmod(0o755)
    fake_python = bindir / "python"
    fake_python.write_text(
        "#!/bin/sh\n"
        'case "$1" in\n'
        '  --version) echo "Python 3.14.10"; exit 0 ;;\n'
        '  -c) case "$2" in *cryptography*) exit 0 ;; *sys.version_info*) exit 0 ;; *libzim*) exit 1 ;; esac ;;\n'
        '  -m) if [ "$2" = pip ] && [ "$3" = install ]; then\n'
        '        case "$*" in *requirements-kiwix.txt*) exit 1 ;; *) exit 0 ;; esac\n'
        '      fi ;;\n'
        'esac\n'
        "exit 0\n",
        encoding="utf-8",
    )
    fake_python.chmod(0o755)
    env = os.environ.copy()
    env["PATH"] = str(bindir) + os.pathsep + env.get("PATH", "")
    env["PREFIX"] = "/data/data/com.termux/files/usr"
    return runtime / "install_orion_termux.sh", env


def _run_installer(tmp_path, *args):
    script, env = _fake_termux(tmp_path)
    return subprocess.run(
        ["bash", str(script), *args],
        check=False,
        capture_output=True,
        text=True,
        env=env,
        timeout=10,
    )


def test_kiwix_option_does_not_require_python_313_or_libzim(tmp_path):
    result = _run_installer(tmp_path, "--kiwix")

    assert result.returncode == 0, result.stdout + result.stderr
    assert "catalogue et acquisition restent utilisables" in result.stderr
    assert "Termux ORION : dépendances vérifiées." in result.stdout


def test_missing_binary_wheel_does_not_abort_kiwix_install(tmp_path):
    result = _run_installer(tmp_path, "--install", "--kiwix")

    assert result.returncode == 0, result.stdout + result.stderr
    assert "aucune roue libzim compatible" in result.stderr
    assert "catalogue et acquisition restent utilisables" in result.stderr
    assert "Termux ORION : dépendances vérifiées." in result.stdout
