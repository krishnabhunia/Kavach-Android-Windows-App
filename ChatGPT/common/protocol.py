"""Version 1 wire format shared with Android Crypto.java.

blob = standard-base64(12-byte random nonce || AES-256-GCM ciphertext || tag)
AAD = UTF-8("kavach:v1:" + device_id + ":" + event_id)
"""
from __future__ import annotations

import base64
import json
import os
import time
import uuid
from dataclasses import dataclass
from urllib.parse import urlsplit

import requests
from cryptography.hazmat.primitives.ciphers.aead import AESGCM


def validate_server(url: str) -> str:
    parts = urlsplit(url)
    if (parts.scheme != "https" or not parts.hostname or parts.username or parts.password
            or parts.query or parts.fragment or parts.path not in ("", "/")):
        raise ValueError("Use an HTTPS server origin, without credentials, path, query or fragment.")
    return url.rstrip("/")


def decode_key(value: str) -> bytes:
    key = base64.b64decode(value, validate=True)
    if len(key) != 32:
        raise ValueError("The pairing key must contain exactly 32 bytes.")
    return key


def encrypt(key: str, device: str, event_id: str, payload: dict) -> str:
    nonce = os.urandom(12)
    raw = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    if len(raw) > 22000:
        raise ValueError("Event exceeds the 22 KB plaintext limit.")
    aad = f"kavach:v1:{device}:{event_id}".encode()
    return base64.b64encode(nonce + AESGCM(decode_key(key)).encrypt(nonce, raw, aad)).decode()


def decrypt(key: str, device: str, event_id: str, blob: str) -> dict:
    raw = base64.b64decode(blob, validate=True)
    if not 28 <= len(raw) <= 24000:
        raise ValueError("Invalid encrypted envelope length.")
    aad = f"kavach:v1:{device}:{event_id}".encode()
    result = json.loads(AESGCM(decode_key(key)).decrypt(raw[:12], raw[12:], aad))
    if not isinstance(result, dict) or result.get("kind") not in {"call", "sms", "battery", "location", "status"}:
        raise ValueError("Unsupported event payload.")
    return result


@dataclass(frozen=True)
class Configuration:
    server: str
    device: str
    token: str
    key: str
    role: str
    name: str = "My phone"

    @classmethod
    def parse(cls, value: dict, expected_role: str = "receiver") -> Configuration:
        config = cls(**{key: value[key] for key in ("server", "device", "token", "key", "role")},
                     name=str(value.get("name", "My phone"))[:80])
        validate_server(config.server)
        uuid.UUID(config.device)
        decode_key(config.key)
        if config.role != expected_role or not 32 <= len(config.token) <= 200:
            raise ValueError("Invalid role or device credential.")
        return config


class Client:
    def __init__(self, config: Configuration):
        self.config = config
        self.session = requests.Session()
        self.session.headers.update({"Authorization": f"Bearer {config.token}"})

    def request(self, method: str, path: str, data: dict | None = None) -> dict:
        if not path.startswith("/v1/"):
            raise ValueError("Invalid API path.")
        response = self.session.request(method, self.config.server + path, json=data,
                                        timeout=(8, 20), allow_redirects=False)
        if response.is_redirect:
            raise ValueError("The relay must not redirect authenticated requests.")
        if response.status_code == 401:
            raise ValueError("Pairing was revoked or the device credential is invalid.")
        if response.status_code == 429:
            raise ValueError("Request limit reached. Retry later.")
        response.raise_for_status()
        return response.json()

    def state(self, after: int = 0) -> dict:
        result = self.request("GET", f"/v1/state?after={after}")
        decoded = []
        for envelope in result["events"]:
            event = decrypt(self.config.key, self.config.device, envelope["id"], envelope["blob"])
            event.update(id=envelope["id"], seq=envelope["seq"], received_at=envelope["received_at"])
            decoded.append(event)
        result["events"] = decoded
        return result

    def publish(self, kind: str, body: dict, event_id: str | None = None) -> dict:
        event_id = event_id or str(uuid.uuid4())
        payload = {"kind": kind, "time": int(time.time() * 1000), "body": body}
        return self.request("POST", "/v1/events", {
            "id": event_id, "blob": encrypt(self.config.key, self.config.device, event_id, payload)
        })

    def request_location(self) -> dict:
        return self.request("POST", "/v1/location-requests", {})


def claim_invite(value: dict) -> Configuration:
    server = validate_server(str(value["server"]))
    decode_key(value["key"])
    uuid.UUID(value["device"])
    response = requests.post(server + "/v1/claim", json={"code": value["code"]},
                             timeout=(8, 20), allow_redirects=False)
    if response.is_redirect:
        raise ValueError("Pairing redirects are not allowed.")
    response.raise_for_status()
    result = response.json()
    if result["device"] != value["device"]:
        raise ValueError("Invitation device mismatch.")
    return Configuration.parse({**result, "server": server, "key": value["key"]})
