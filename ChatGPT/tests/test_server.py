import base64
import json
import uuid
from concurrent.futures import ThreadPoolExecutor

import pytest
from fastapi.testclient import TestClient
from common.protocol import encrypt, decrypt
from server.app import create_app, Store

ADMIN = "test-admin-" + "x" * 40
KEY = base64.b64encode(bytes(range(32))).decode()


@pytest.fixture
def relay(tmp_path):
    now = [1000000.0]
    app = create_app(tmp_path, ADMIN, lambda: now[0])
    with TestClient(app) as client:
        yield client, now, tmp_path


def auth(token):
    return {"Authorization": "Bearer " + token}


def create_sender(client, name="Phone"):
    response = client.post("/v1/devices", headers=auth(ADMIN), json={"name": name})
    assert response.status_code == 200
    return response.json()


def receiver(client, sender):
    invite = client.post("/v1/pairings", headers=auth(sender["token"]), json={"name": "PC"}).json()
    return client.post("/v1/claim", json={"code": invite["code"]}).json()


def envelope(device, event_id=None):
    event_id = event_id or str(uuid.uuid4())
    return {"id": event_id, "blob": encrypt(KEY, device, event_id,
            {"kind": "battery", "body": {"percent": 78, "charging": "Charging"}})}


def test_pairing_is_single_use_and_expires(relay):
    client, now, _ = relay
    sender = create_sender(client)
    headers = auth(sender["token"])
    invite = client.post("/v1/pairings", headers=headers, json={"name": "PC"}).json()
    assert client.post("/v1/claim", json={"code": invite["code"]}).status_code == 200
    assert client.post("/v1/claim", json={"code": invite["code"]}).status_code == 401
    invite = client.post("/v1/pairings", headers=headers, json={"name": "Phone 2"}).json()
    now[0] += 601
    assert client.post("/v1/claim", json={"code": invite["code"]}).status_code == 401


def test_role_and_device_isolation(relay):
    client, _, _ = relay
    sender = create_sender(client)
    other = create_sender(client, "Other")
    recipient = receiver(client, sender)
    other_recipient = receiver(client, other)
    item = envelope(sender["device"])
    assert client.post("/v1/events", headers=auth(recipient["token"]), json=item).status_code == 403
    assert client.post("/v1/events", headers=auth(sender["token"]), json=item).status_code == 200
    assert client.get("/v1/state", headers=auth(sender["token"])).status_code == 403
    assert client.get("/v1/state", headers=auth(other_recipient["token"])).json()["events"] == []
    received = client.get("/v1/state", headers=auth(recipient["token"])).json()["events"][0]
    assert decrypt(KEY, sender["device"], received["id"], received["blob"])["body"]["percent"] == 78


def test_idempotency_and_conflicting_ids(relay):
    client, _, _ = relay
    sender = create_sender(client)
    item = envelope(sender["device"])
    headers = auth(sender["token"])
    first = client.post("/v1/events", headers=headers, json=item).json()
    second = client.post("/v1/events", headers=headers, json=item).json()
    assert first["seq"] == second["seq"] == 1
    assert second["duplicate"]
    assert client.post("/v1/events", headers=headers,
                       json=envelope(sender["device"], item["id"])).status_code == 409


def test_revocation_cancels_requests(relay):
    client, _, _ = relay
    sender = create_sender(client)
    recipient = receiver(client, sender)
    assert client.post("/v1/location-requests", headers=auth(recipient["token"])).status_code == 200
    receivers = client.get("/v1/receivers", headers=auth(sender["token"])).json()["receivers"]
    assert client.delete("/v1/receivers/" + receivers[0]["id"], headers=auth(sender["token"])).status_code == 200
    assert client.get("/v1/state", headers=auth(recipient["token"])).status_code == 401
    assert client.get("/v1/commands", headers=auth(sender["token"])).json()["requests"] == []


def test_location_request_is_bounded_and_expires(relay):
    client, now, _ = relay
    sender = create_sender(client)
    recipient = receiver(client, sender)
    headers = auth(recipient["token"])
    first = client.post("/v1/location-requests", headers=headers).json()
    assert client.post("/v1/location-requests", headers=headers).json()["id"] == first["id"]
    now[0] += 181
    assert client.get("/v1/commands", headers=auth(sender["token"])).json()["requests"] == []
    assert client.post(f"/v1/commands/{first['id']}/ack", headers=auth(sender["token"])).status_code == 409


def test_delete_and_retention(relay):
    client, now, _ = relay
    sender = create_sender(client)
    recipient = receiver(client, sender)
    client.post("/v1/events", headers=auth(sender["token"]), json=envelope(sender["device"]))
    now[0] += 8 * 86400
    assert client.get("/v1/state", headers=auth(recipient["token"])).json()["events"] == []
    assert client.delete("/v1/device", headers=auth(sender["token"])).status_code == 200
    assert client.post("/v1/heartbeat", headers=auth(sender["token"])).status_code == 401
    assert client.get("/v1/state", headers=auth(recipient["token"])).status_code == 401


def test_auth_validation_and_size_limit(relay):
    client, _, _ = relay
    assert client.get("/v1/state").status_code == 401
    assert client.post("/v1/devices", headers=auth("wrong"), json={"name": "x"}).status_code == 401
    assert client.post("/v1/claim", content=b"x" * 65537).status_code == 413
    assert client.get("/health").headers["cache-control"] == "no-store"


def test_disk_has_no_payload_or_plaintext_tokens(relay):
    client, _, directory = relay
    sender = create_sender(client)
    item = envelope(sender["device"])
    client.post("/v1/events", headers=auth(sender["token"]), json=item)
    text = (directory / "relay.json").read_text()
    assert sender["token"] not in text
    assert "Charging" not in text
    assert KEY not in text


def test_atomic_store_and_corruption_fail_closed(tmp_path):
    store = Store(tmp_path)
    def increment(_):
        store.transact(lambda state: state.update(count=state.get("count", 0) + 1))
    with ThreadPoolExecutor(max_workers=4) as executor:
        list(executor.map(increment, range(20)))
    assert json.loads(store.path.read_text())["count"] == 20
    store.path.write_text("broken")
    with pytest.raises(json.JSONDecodeError):
        store.transact(lambda state: state)
    assert store.path.read_text() == "broken"
