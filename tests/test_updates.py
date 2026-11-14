import hashlib
import io
import zipfile

import pytest
from common.updates import API, Release, download_installer, latest_release, version_key
from common.scripts.version import next_version


class Response:
    def __init__(self, data=None, content=b"", redirect=None, status=200):
        self.data, self.content, self.status_code = data, content, status
        self.is_redirect = redirect is not None
        self.headers = {"Location": redirect} if redirect else {}
    def json(self): return self.data
    def close(self): pass
    def raise_for_status(self):
        if self.status_code >= 400: raise ValueError("HTTP failure")
    def iter_content(self, size): yield self.content


def test_semantic_versions_and_bumps():
    assert version_key("1.10.0") > version_key("1.9.9")
    assert version_key("1.0.0") > version_key("1.0.0-beta.99.1")
    assert version_key("1.0.0-beta.10.1") > version_key("1.0.0-beta.2.9")
    assert next_version(None, "feat: first") == "1.0.0"
    assert next_version("v1.2.3", "fix: bug") == "1.2.4"
    assert next_version("v1.2.3", "feat(ui): add battery") == "1.3.0"
    assert next_version("v1.2.3", "feat!: change protocol") == "2.0.0"
    assert next_version("v1.2.3", "") == "1.2.3"
    with pytest.raises(ValueError): version_key("1.0.0;evil")


def test_update_channel(monkeypatch):
    def release(version, beta):
        return {"tag_name": "v" + version, "prerelease": beta, "draft": False,
                "assets": [{"name": f"Kavach_{version}.zip", "url": API + "/releases/assets/1", "digest": "sha256:" + "a" * 64}]}
    monkeypatch.setattr("common.updates.requests.get", lambda *a, **k: Response([
        release("1.0.1", False), release("1.1.0-beta.3.1", True), release("99.0.0-beta.1.1", False)]))
    assert latest_release("1.0.0").version == "1.0.1"
    assert latest_release("1.0.0", True).version == "99.0.0-beta.1.1"
    assert latest_release("2.0.0", False) is None


def archive_bytes():
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w") as archive:
        archive.writestr("windows-x64/Kavach_1.0.1.exe", b"MZ-test-installer")
        archive.writestr("../escape.txt", b"must-not-extract")
    return output.getvalue()


def test_download_digest_exact_entry_and_token_not_forwarded(monkeypatch, tmp_path):
    content = archive_bytes(); calls = []
    def get(url, **kwargs):
        calls.append((url, kwargs))
        if len(calls) == 1: return Response(redirect="https://release-assets.githubusercontent.com/test?sig=sample")
        return Response(content=content)
    monkeypatch.setattr("common.updates.requests.get", get)
    release = Release("1.0.1", API + "/releases/assets/1", hashlib.sha256(content).hexdigest(), "")
    target = download_installer(release, "private-token", tmp_path)
    assert target.read_bytes() == b"MZ-test-installer"
    assert calls[0][1]["headers"]["Authorization"] == "Bearer private-token"
    assert "Authorization" not in calls[1][1]["headers"]
    assert not (tmp_path.parent / "escape.txt").exists()
    assert not (tmp_path / "release.zip.part").exists()


def test_checksum_failure_never_extracts(monkeypatch, tmp_path):
    monkeypatch.setattr("common.updates.requests.get", lambda *a, **k: Response(content=archive_bytes()))
    with pytest.raises(ValueError, match="checksum"):
        download_installer(Release("1.0.1", API + "/releases/assets/1", "0" * 64, ""), destination=tmp_path)
    assert not list(tmp_path.glob("*.exe"))


def test_untrusted_asset_and_redirect_rejected(monkeypatch, tmp_path):
    with pytest.raises(ValueError, match="asset URL"):
        download_installer(Release("1.0.1", "https://evil.invalid/file", "a" * 64, ""), destination=tmp_path)
    monkeypatch.setattr("common.updates.requests.get", lambda *a, **k: Response(redirect="https://githubusercontent.com.evil.invalid/a"))
    with pytest.raises(ValueError, match="Untrusted"):
        download_installer(Release("1.0.1", API + "/releases/assets/1", "a" * 64, ""), destination=tmp_path)
    with pytest.raises(ValueError, match="digest"):
        download_installer(Release("1.0.1", API + "/releases/assets/1", "", ""), destination=tmp_path)
