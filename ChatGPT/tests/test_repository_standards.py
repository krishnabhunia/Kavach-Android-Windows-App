"""Repository/manifest contract checks; these do not replace real-device tests."""
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID_NAME = "{http://schemas.android.com/apk/res/android}name"


def test_required_platform_layout_and_single_workflow():
    for folder in ("docs", "windows", "macOS", "android", "common"):
        assert (ROOT / folder).is_dir()
    workflows = ROOT.parent / ".github/workflows"
    workflow = workflows / "chatgpt-release.yml"
    content = workflow.read_text(encoding="utf-8")
    assert content.count("uses: actions/upload-artifact@") == 1
    assert "ChatGPT/**" in content
    assert "working-directory: ChatGPT" in content
    assert "path: ChatGPT/dist/package/" in content


def test_receiver_manifest_excludes_sensitive_permissions():
    manifest = ET.parse(ROOT / "android/app/src/main/AndroidManifest.xml").getroot()
    permissions = {node.attrib[ANDROID_NAME] for node in manifest.findall("uses-permission")}
    sensitive = {"READ_SMS", "READ_CALL_LOG", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "RECORD_AUDIO"}
    assert not permissions.intersection({"android.permission." + name for name in sensitive})
    services = {node.attrib[ANDROID_NAME] for node in manifest.findall("application/service")}
    assert ".SharingService" not in services


def test_sender_uses_no_background_location_audio_or_remote_sms_permission():
    manifest = ET.parse(ROOT / "android/app/src/sender/AndroidManifest.xml").getroot()
    permissions = {node.attrib[ANDROID_NAME] for node in manifest.findall("uses-permission")}
    assert "android.permission.READ_SMS" in permissions
    assert "android.permission.READ_CALL_LOG" in permissions
    for forbidden in ("ACCESS_BACKGROUND_LOCATION", "RECORD_AUDIO", "SEND_SMS", "CAMERA"):
        assert "android.permission." + forbidden not in permissions
    service = manifest.find("application/service")
    assert service.attrib["{http://schemas.android.com/apk/res/android}exported"] == "false"


def test_transport_and_backup_are_explicitly_restricted():
    app = ET.parse(ROOT / "android/app/src/main/AndroidManifest.xml").getroot().find("application")
    namespace = "{http://schemas.android.com/apk/res/android}"
    assert app.attrib[namespace + "usesCleartextTraffic"] == "false"
    assert app.attrib[namespace + "allowBackup"] == "false"
