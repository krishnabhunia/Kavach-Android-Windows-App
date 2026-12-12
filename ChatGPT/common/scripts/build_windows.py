"""Build the Windows receiver and fail on unhandled packaging warnings."""
from pathlib import Path
import re
import shutil
import subprocess
import sys


def main():
    reports = Path("dist/test-reports")
    reports.mkdir(parents=True, exist_ok=True)
    # Windows has no system IANA time-zone database. Bundle the hash-locked
    # tzdata wheel; keep dependency verification and the warning gate enabled.
    requirements = Path("common/windows-build-requirements.txt")
    install = subprocess.run(
        [sys.executable, "-m", "pip", "install", "--require-hashes", "--no-deps",
         "--only-binary=:all:", "-r", str(requirements)],
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
        text=True, encoding="utf-8", errors="replace",
    )
    (reports / "windows-build-dependencies.log").write_text(install.stdout, encoding="utf-8")
    print(install.stdout, end="")
    if install.returncode:
        return install.returncode
    shutil.copy2(requirements, reports / requirements.name)
    freeze = subprocess.check_output([sys.executable, "-m", "pip", "freeze"], text=True, encoding="utf-8")
    (reports / "python-packages.txt").write_text(freeze, encoding="utf-8")
    command = [sys.executable, "-m", "PyInstaller", "--noconfirm", "--clean", "--onefile",
               "--windowed", "--name", "Kavach", "--paths", ".",
               "--hidden-import", "uvicorn.loops.asyncio",
               "--hidden-import", "uvicorn.protocols.http.h11_impl",
               "--hidden-import", "uvicorn.lifespan.off", "windows/entry.py"]
    result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding="utf-8", errors="replace")
    (reports / "windows-build.log").write_text(result.stdout, encoding="utf-8")
    print(result.stdout, end="")
    if result.returncode:
        return result.returncode
    if re.search(r"(?m)\bWARNING:|\b[A-Za-z]+Warning:", result.stdout):
        print("Unhandled Windows packaging warning; inspect dist/test-reports/windows-build.log", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
