import base64
import os
import uuid

import pytest
from cryptography.exceptions import InvalidTag
from common.protocol import encrypt, decrypt, validate_server, Configuration


KEY = base64.b64encode(bytes(range(32))).decode()
DEVICE = "11111111-1111-4111-8111-111111111111"
EVENT = "22222222-2222-4222-8222-222222222222"


def test_roundtrip_unicode_and_random_nonces():
    payload = {"kind": "sms", "time": 1, "body": {"text": "नमस्कार, Krishna"}}
    first = encrypt(KEY, DEVICE, EVENT, payload)
    second = encrypt(KEY, DEVICE, EVENT, payload)
    assert first != second
    assert decrypt(KEY, DEVICE, EVENT, first) == payload


def test_device_and_event_are_authenticated():
    blob = encrypt(KEY, DEVICE, EVENT, {"kind": "battery", "body": {"percent": 78}})
    with pytest.raises(InvalidTag):
        decrypt(KEY, str(uuid.uuid4()), EVENT, blob)
    with pytest.raises(InvalidTag):
        decrypt(KEY, DEVICE, str(uuid.uuid4()), blob)
    raw = bytearray(base64.b64decode(blob))
    raw[-1] ^= 1
    with pytest.raises(InvalidTag):
        decrypt(KEY, DEVICE, EVENT, base64.b64encode(raw).decode())


@pytest.mark.parametrize("url", ["http://example.com", "https://u:p@example.com", "https://example.com/x",
                                 "https://example.com?key=x", "https://example.com/#secret", "file:///tmp/x"])
def test_reject_unsafe_server_origins(url):
    with pytest.raises(ValueError):
        validate_server(url)


def test_valid_origin_and_config():
    assert validate_server("https://example.com/") == "https://example.com"
    config = Configuration.parse({"server": "https://example.com", "device": DEVICE,
                                   "key": KEY, "token": "a" * 43, "role": "receiver"})
    assert config.role == "receiver"
    with pytest.raises(ValueError):
        Configuration.parse({"server": config.server, "device": DEVICE, "key": KEY,
                             "token": "a" * 43, "role": "sender"})


def test_invalid_key_and_payload():
    with pytest.raises(ValueError):
        encrypt(base64.b64encode(os.urandom(8)).decode(), DEVICE, EVENT, {})
    with pytest.raises(ValueError):
        encrypt(KEY, DEVICE, EVENT, {"body": "x" * 23000})
