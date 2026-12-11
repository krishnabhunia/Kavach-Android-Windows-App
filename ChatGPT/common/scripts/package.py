"""Assemble exactly one cross-platform distributable directory / release ZIP."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--version", required=True)
    parser.add_argument("--variant", choices=("debug", "release"), required=True)
    args = parser.parse_args()
    output = Path("dist/package")
    (output / "portable").mkdir(parents=True, exist_ok=True)
    (output / "Android").mkdir(parents=True, exist_ok=True)
    shutil.copy2("dist/Kavach.exe", output / "portable" / f"Kavach_{args.version}.exe")
    for role in ("sender", "receiver"):
        candidates = list(Path(f"android/app/build/outputs/apk/{role}/{args.variant}").glob("*.apk"))
        if len(candidates) != 1 or "unsigned" in candidates[0].name:
            raise RuntimeError(f"Expected one installable {role} APK, found {candidates}")
        shutil.copy2(candidates[0], output / "Android" / f"Kavach{role.title()}_{args.version}.apk")
    installer = output / "windows-x64" / f"Kavach_{args.version}.exe"
    if not installer.is_file():
        raise RuntimeError("The Windows installer was not built")
    shutil.copytree("docs", output / "docs", dirs_exist_ok=True)
    reports = Path("dist/test-reports")
    if reports.exists():
        shutil.copytree(reports, output / "test-reports", dirs_exist_ok=True)
    if Path("poetry.lock").exists():
        shutil.copy2("poetry.lock", output / "poetry.lock")
    binaries = sorted([*output.rglob("*.apk"), *output.rglob("*.exe")])
    hashes = {path.relative_to(output).as_posix(): hashlib.sha256(path.read_bytes()).hexdigest() for path in binaries}
    manifest = {"version": args.version, "version_code": os.environ.get("KAVACH_VERSION_CODE"),
                "commit": os.environ.get("KAVACH_SOURCE_SHA", ""),
                "android_signing": "persistent-release-key" if args.variant == "release" else "disposable-preview-debug-key",
                "macOS": "not implemented; skipped", "sha256": hashes}
    (output / "release-manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    (output / "SHA256SUMS.txt").write_text("\n".join(f"{digest}  {name}" for name, digest in hashes.items()) + "\n", encoding="utf-8")
    (output / "START-HERE.txt").write_text(
        "Kavach " + args.version + "\nRead docs/SETUP.md before connecting devices.\n"
        "A separately deployed HTTPS relay is required. No relay is bundled or preconfigured.\n"
        + ("Preview APKs have a disposable signature and .preview package IDs. Do not use for production data.\n" if args.variant == "debug" else "Android APKs use the repository's configured persistent release key.\n"), encoding="utf-8")
    print(f"Packaged {len(binaries)} binaries. macOS skipped: no native macOS source exists.")


if __name__ == "__main__":
    main()
