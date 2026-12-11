"""Calculate SemVer from stable tags and conventional commits; PRs are beta builds."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import time


def next_version(latest: str | None, messages: str, initial: str = "1.0.0") -> str:
    if latest is None:
        return initial
    major, minor, patch = map(int, latest.removeprefix("v").split("."))
    if not messages.strip():
        return f"{major}.{minor}.{patch}"
    if "BREAKING CHANGE:" in messages or re.search(r"(?m)^\w+(?:\([^)]*\))?!:", messages):
        return f"{major + 1}.0.0"
    if re.search(r"(?m)^feat(?:\([^)]*\))?:|\[feat\]", messages):
        return f"{major}.{minor + 1}.0"
    return f"{major}.{minor}.{patch + 1}"


def git(*args):
    return subprocess.check_output(["git", *args], text=True, encoding="utf-8").strip()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--beta", action="store_true")
    args = parser.parse_args()
    tags = [value for value in git("tag", "--list", "v*").splitlines() if re.fullmatch(r"v\d+\.\d+\.\d+", value)]
    latest = max(tags, key=lambda value: tuple(map(int, value[1:].split("."))), default=None)
    messages = git("log", "--format=%B", f"{latest}..HEAD" if latest else "HEAD", "--", ".")
    version = next_version(latest, messages, Path("VERSION").read_text().strip())
    if args.beta:
        version += f"-beta.{os.environ.get('GITHUB_RUN_NUMBER', '0')}.{os.environ.get('GITHUB_RUN_ATTEMPT', '1')}"
    # Seconds since 2024-01-01: monotonic across reruns, below Android's limit until 2092.
    code = int(time.time()) - 1704067200
    if not 0 < code < 2100000000:
        raise ValueError("Build clock is outside the supported versionCode range")
    Path("common/build_info.py").write_text(f'VERSION = "{version}"\n', encoding="utf-8")
    output = f"version={version}\ncode={code}\n"
    if os.environ.get("GITHUB_OUTPUT"):
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as stream:
            stream.write(output)
    print(output, end="")


if __name__ == "__main__":
    main()
