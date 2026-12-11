"""The same public fixture is independently decrypted by Android's JCA test."""
import json
from pathlib import Path
from common.protocol import decrypt


def test_public_java_python_aes_gcm_vector():
    vector = json.loads((Path(__file__).resolve().parents[1] / "common/testdata/protocol-v1.json").read_text(encoding="utf-8"))
    assert decrypt(vector["key"], vector["device"], vector["event"], vector["blob"]) == vector["plaintext"]
