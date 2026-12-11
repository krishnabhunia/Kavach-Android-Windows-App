"""Local-host safety and real loopback HTTP tests; Tailscale itself is not simulated as verified."""
import base64
import json
import socket
import subprocess

import pytest
import requests
from filelock import Timeout

from server.app import Store
from windows.relay_host import RelayHost, private_origin, public_funnel_enabled, tailnet_origin, tailscale_json


class MemoryVault:
    """Test double only; production uses Windows DPAPI without a plaintext fallback."""
    def __init__(self, value=None):
        self.value = value or {}
        self.saves = 0
    def load(self):
        return dict(self.value)
    def save(self, value):
        self.value = dict(value)
        self.saves += 1


@pytest.fixture
def host(tmp_path):
    instance = RelayHost(tmp_path, vault=MemoryVault(), port=0)
    instance.start()
    try:
        yield instance
    finally:
        instance.stop()


def call(host, method, path, **kwargs):
    with requests.Session() as session:
        session.trust_env = False
        return session.request(method, host.local_url + path, timeout=5, allow_redirects=False, **kwargs)


@pytest.mark.parametrize("url", [
    "http://pc.test.ts.net", "https://pc.test.ts.net.evil.invalid", "https://pc.test.ts.net@evil.invalid",
    "https://pc.test.ts.net/path", "https://pc.test.ts.net?key=value", "https://pc.test.ts.net#fragment",
    "https://pc.test.ts.net:443", "https://pc.test.ts.net:8765", "https://localhost", "https://ts.net",
    "https://bad_name.test.ts.net", "https://user:password@pc.test.ts.net",
])
def test_only_private_https_origin(url):
    with pytest.raises(ValueError):
        tailnet_origin(url)
    assert tailnet_origin("https://pc.test.ts.net/") == "https://pc.test.ts.net"


def test_tailnet_status_and_funnel_rejection(monkeypatch):
    status = {"BackendState": "Running", "Self": {"DNSName": "PC.Test.ts.net."}}
    serve = {"AllowFunnel": {"pc.test.ts.net:443": False}}
    monkeypatch.setattr("windows.relay_host.tailscale_json", lambda *args: status if args[0] == "status" else serve)
    assert private_origin() == "https://pc.test.ts.net"
    serve["AllowFunnel"]["pc.test.ts.net:443"] = True
    with pytest.raises(RuntimeError, match="Funnel"):
        private_origin()
    assert public_funnel_enabled({"Foreground": [{"AllowFunnel": {"x": True}}]})
    status["BackendState"] = "NeedsLogin"
    with pytest.raises(RuntimeError, match="Connect Tailscale"):
        private_origin()


def test_cli_does_not_use_shell_or_disclose_stderr(monkeypatch):
    monkeypatch.setattr("windows.relay_host.tailscale_executable", lambda: "tailscale.exe")
    captured = {}
    def fake_run(args, **kwargs):
        captured.update(kwargs)
        return subprocess.CompletedProcess(args, 1, "", "PRIVATE VALUE")
    monkeypatch.setattr("windows.relay_host.subprocess.run", fake_run)
    with pytest.raises(RuntimeError, match="not ready") as error:
        tailscale_json("status", "--json")
    assert "PRIVATE VALUE" not in str(error.value)
    assert not captured.get("shell")
    assert captured["timeout"] == 15


def test_host_binds_only_loopback_and_requires_credentials(host):
    assert host.running
    assert host._socket.getsockname()[0] == "127.0.0.1"
    assert call(host, "GET", "/health").json() == {"status": "ok", "protocol": 1}
    assert call(host, "POST", "/v1/devices", json={"name": "Phone"}).status_code == 401
    assert call(host, "GET", "/v1/state").status_code == 401
    info = call(host, "GET", "/_kavach_host").json()
    assert info == {"host_instance": host.identity, "protocol": 1}
    assert host._settings["admin"] not in json.dumps(info)


def test_restart_retains_credentials_and_unicode_devices(host, monkeypatch):
    monkeypatch.setattr(host, "verify_https", lambda: "https://pc.test.ts.net")
    sender = host.create_sender("कृष्ण — Phone")
    assert sender["role"] == "sender"
    assert len(base64.b64decode(sender["key"], validate=True)) == 32
    admin = host._settings["admin"]
    text = (host.directory / "relay.json").read_text(encoding="utf-8")
    for secret in (sender["token"], sender["key"], admin):
        assert secret not in text
    host.stop()
    host.start()
    assert host._settings["admin"] == admin
    assert call(host, "POST", "/v1/heartbeat", headers={"Authorization": "Bearer " + sender["token"]}).status_code == 200
    assert host.vault.saves == 1


def test_second_host_and_port_conflicts_do_not_replace_state(host, tmp_path):
    second = RelayHost(host.directory, vault=MemoryVault(), port=0)
    with pytest.raises(Timeout):
        second.start()
    other = RelayHost(tmp_path / "other", vault=MemoryVault(), port=host.port)
    with pytest.raises(OSError):
        other.start()
    assert host.running
    assert call(host, "GET", "/health").status_code == 200


def test_missing_or_corrupt_credentials_fail_closed(tmp_path):
    (tmp_path / "relay.json").write_text('{"schema":1,"devices":{},"tokens":{},"invites":{}}')
    instance = RelayHost(tmp_path, vault=MemoryVault(), port=0)
    with pytest.raises(RuntimeError, match="missing"):
        instance.start()
    assert instance.vault.saves == 0
    instance = RelayHost(tmp_path, vault=MemoryVault({"schema": 1, "admin": "short"}), port=0)
    with pytest.raises(RuntimeError, match="Invalid"):
        instance.start()
    assert instance.vault.saves == 0


def test_corrupt_store_is_not_reset(tmp_path):
    (tmp_path / "relay.json").write_text("broken", encoding="utf-8")
    instance = RelayHost(tmp_path, vault=MemoryVault({"schema": 1, "admin": "a" * 64}), port=0)
    with pytest.raises(ValueError):
        instance.start()
    assert (tmp_path / "relay.json").read_text() == "broken"


def test_utf8_store_is_explicit_even_without_pythonutf8(tmp_path):
    store = Store(tmp_path)
    store.transact(lambda state: state.update(label="कृष्ण"))
    assert store.transact(lambda state: state["label"]) == "कृष्ण"


def test_provision_requires_verified_https(host, monkeypatch):
    def not_verified():
        raise RuntimeError("Unverified HTTPS")
    monkeypatch.setattr(host, "verify_https", not_verified)
    with pytest.raises(RuntimeError, match="Unverified"):
        host.create_sender("Phone")
    assert not json.loads((host.directory / "relay.json").read_text())["devices"]
    with pytest.raises(ValueError):
        host.create_sender(" ")


def test_https_identity_mismatch_and_redirect_are_rejected(host, monkeypatch):
    monkeypatch.setattr("windows.relay_host.private_origin", lambda: "https://pc.test.ts.net")
    class Reply:
        status_code = 200
        def json(self):
            return {"host_instance": "wrong"}
    calls = []
    def get(session, url, **kwargs):
        calls.append((session.trust_env, url, kwargs))
        return Reply()
    monkeypatch.setattr("requests.Session.get", get)
    with pytest.raises(RuntimeError, match="does not point"):
        host.verify_https()
    assert calls[0][0] is False
    assert calls[0][2]["allow_redirects"] is False
    assert "headers" not in calls[0][2]
    Reply.status_code = 302
    with pytest.raises(RuntimeError, match="not ready"):
        host.verify_https()


def test_stop_releases_socket(host):
    port = host.port
    host.stop()
    assert not host.running
    with socket.socket() as client:
        client.settimeout(1)
        assert client.connect_ex(("127.0.0.1", port)) != 0
