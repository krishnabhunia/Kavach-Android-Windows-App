"""Retain static checks for the preserved Firebase reference files.

This is not Firebase deployment or a build test for the legacy Kotlin scaffold.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def test_legacy_scaffold_files_present():
    for filename in (
        "docs/DESIGN.md",
        "docs/DATA_MODEL.md",
        "docs/FIREBASE_SECURITY_LEGACY.md",
        "firebase.json",
        "firebase/firestore.rules",
        "firebase/firestore.indexes.json",
        "android/sender/README.md",
        "android/receiver/README.md",
        "windows/receiver/README.md",
    ):
        assert (ROOT / filename).is_file(), filename


def test_legacy_firebase_json_and_rules_header():
    json.loads((ROOT / "firebase.json").read_text(encoding="utf-8"))
    json.loads((ROOT / "firebase/firestore.indexes.json").read_text(encoding="utf-8"))
    assert "rules_version" in (ROOT / "firebase/firestore.rules").read_text(encoding="utf-8")


def test_one_active_release_workflow():
    workflow_files = [
        *((ROOT / ".github/workflows").glob("*.yml")),
        *((ROOT / ".github/workflows").glob("*.yaml")),
    ]
    assert len(workflow_files) == 1
    assert workflow_files[0].name == "build-release.yml"
