"""Smoke-check the preserved, independently built Kotlin/Firebase/Electron stack.

This is source/structure validation; the unified workflow separately executes
Kotlin Gradle tests and Electron Windows build checks. No backend compatibility
with the HTTPS implementation is implied.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def test_independent_firebase_app_sources_are_preserved():
    for filename in (
        "docs/DESIGN.md",
        "docs/DATA_MODEL.md",
        "docs/FIREBASE_SECURITY_LEGACY.md",
        "docs/RELEASE.md",
        "firebase.json",
        "firebase/firestore.rules",
        "firebase/firestore.indexes.json",
        "android/sender/app/build.gradle.kts",
        "android/sender/app/src/main/java/com/krishna/kavach/kid/MainActivity.kt",
        "android/receiver/app/build.gradle.kts",
        "android/receiver/app/src/main/java/com/krishna/kavach/family/MainActivity.kt",
        "windows/receiver/package.json",
        "windows/receiver/package-lock.json",
        "windows/receiver/src/main.js",
        "windows/receiver/README.md",
    ):
        assert (ROOT / filename).is_file(), filename


def test_firebase_config_structure():
    json.loads((ROOT / "firebase.json").read_text(encoding="utf-8"))
    json.loads((ROOT / "firebase/firestore.indexes.json").read_text(encoding="utf-8"))
    assert "rules_version" in (ROOT / "firebase/firestore.rules").read_text(encoding="utf-8")
    manifest = json.loads((ROOT / "windows/receiver/package.json").read_text(encoding="utf-8"))
    assert "scripts" in manifest and "test" in manifest["scripts"]


def test_single_active_workflow_checks_both_stacks():
    workflows = list((ROOT / ".github/workflows").glob("*.yml"))
    workflows += list((ROOT / ".github/workflows").glob("*.yaml"))
    assert [file.name for file in workflows] == ["build-release.yml"]
    content = workflows[0].read_text(encoding="utf-8")
    assert "firebase_android:" in content
    assert "firebase_desktop:" in content
    assert "needs: [build, firebase_android, firebase_desktop]" in content
