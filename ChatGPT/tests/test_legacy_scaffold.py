"""Check independent implementation boundaries after the repository split."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
REPO = ROOT.parent


def test_independent_claude_sources_are_preserved():
    for name in (
        "VERSION",
        "firebase.json",
        "firebase/firestore.rules",
        "android/sender/app/build.gradle.kts",
        "android/receiver/app/build.gradle.kts",
        "windows/receiver/package.json",
    ):
        assert (REPO / "Claude" / name).is_file(), name
    for name in ("firebase.json", "firebase", "android/sender", "android/receiver", "windows/receiver"):
        assert not (ROOT / name).exists(), name


def test_workflow_boundaries_and_release_signing():
    workflows = REPO / ".github/workflows"
    claude = (workflows / "claude-release.yml").read_text(encoding="utf-8")
    chatgpt = (workflows / "chatgpt-release.yml").read_text(encoding="utf-8")
    assert "Claude/**" in claude
    assert "ChatGPT/**" in chatgpt
    assert "testSenderDebugUnitTest" in chatgpt
    assert "testReceiverDebugUnitTest" in chatgpt
    assert "testSenderReleaseUnitTest" not in chatgpt
    assert "apksigner.bat" in chatgpt
    assert "GOOGLE_SERVICES_JSON" not in chatgpt
