"""Exercise the actual packaged relay on loopback using an isolated Windows profile.

No Tailscale account, external requests or real phone data are used. This tests
packaging, DPAPI, HTTP, encryption, persistence and revocation, not live TLS.
"""
import base64
from datetime import datetime, timedelta
import json
from pathlib import Path
import secrets
import tempfile
import uuid
from zoneinfo import ZoneInfo

from PySide6.QtWidgets import QApplication
import requests

from common.protocol import encrypt, decrypt
from windows.relay_host import RelayHost
from windows.relay_ui import RelayWindow
from windows.vault import Vault


def run(report: Path) -> int:
    result = {"ok": False, "live_tailscale_tested": False, "physical_devices_tested": False}
    host = None
    window = None
    temporary = None
    stage = "initialization"
    try:
        stage = "bundled time-zone data"
        assert datetime(2026, 1, 1, tzinfo=ZoneInfo("Asia/Kolkata")).utcoffset() == timedelta(hours=5, minutes=30)
        result["timezone_data"] = True
        application = QApplication.instance() or QApplication([])
        temporary = tempfile.TemporaryDirectory(prefix="kavach-host-smoke-")
        directory = Path(temporary.name)
        host = RelayHost(directory, port=0)
        window = RelayWindow(host)
        window.show()
        application.processEvents()
        stage = "local server startup"
        host.start()
        admin = Vault(directory / "host.dpapi").load()["admin"]
        assert admin.encode() not in (directory / "host.dpapi").read_bytes()
        assert host._socket.getsockname()[0] == "127.0.0.1"
        with requests.Session() as session:
            session.trust_env = False
            def request(method, path, token=None, **kwargs):
                headers = {"Authorization": "Bearer " + token} if token else {}
                return session.request(method, host.local_url + path, headers=headers,
                                       timeout=10, allow_redirects=False, **kwargs)
            assert request("GET", "/health").json() == {"status": "ok", "protocol": 1}
            assert request("GET", "/v1/state").status_code == 401
            stage = "provision and pair"
            response = request("POST", "/v1/devices", admin, json={"name": "Smoke phone — कृष्ण"})
            response.raise_for_status()
            sender = response.json()
            invitation = request("POST", "/v1/pairings", sender["token"], json={"name": "Smoke receiver"}).json()
            response = request("POST", "/v1/claim", json={"code": invitation["code"]})
            response.raise_for_status()
            receiver = response.json()
            assert request("POST", "/v1/claim", json={"code": invitation["code"]}).status_code == 401
            key = base64.b64encode(secrets.token_bytes(32)).decode("ascii")
            event_id = str(uuid.uuid4())
            event = {"kind": "battery", "time": 1, "body": {"percent": 73, "charging": "Charging"}}
            blob = encrypt(key, sender["device"], event_id, event)
            stage = "encrypted delivery"
            assert request("POST", "/v1/events", sender["token"], json={"id": event_id, "blob": blob}).status_code == 200
            state = request("GET", "/v1/state", receiver["token"]).json()
            assert decrypt(key, sender["device"], event_id, state["events"][0]["blob"]) == event
            raw = (directory / "relay.json").read_text(encoding="utf-8")
            assert all(secret not in raw for secret in (admin, key, sender["token"], receiver["token"]))
            stage = "restart persistence"
            host.stop()
            host.start()
            state = request("GET", "/v1/state", receiver["token"]).json()
            assert len(state["events"]) == 1
            stage = "receiver revocation"
            receiver_id = request("GET", "/v1/receivers", sender["token"]).json()["receivers"][0]["id"]
            assert request("DELETE", "/v1/receivers/" + receiver_id, sender["token"]).status_code == 200
            assert request("GET", "/v1/state", receiver["token"]).status_code == 401
        host.stop()
        window.close()
        application.processEvents()
        result.update(ok=True, dpapi=True, host_ui=True, loopback_only=True,
                      encrypted_delivery=True, restart_persistence=True, receiver_revocation=True)
    except Exception as error:
        result.update(stage=stage, error_type=type(error).__name__, error=str(error))
    finally:
        if host:
            host.stop()
        if window:
            window.close()
        if temporary:
            temporary.cleanup()
        report.parent.mkdir(parents=True, exist_ok=True)
        report.write_text(json.dumps(result, indent=2), encoding="utf-8")
    return 0 if result["ok"] else 1
