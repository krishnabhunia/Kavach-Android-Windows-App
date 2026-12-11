"""Create one sender. Administrator token is read from the environment, never argv."""
import argparse
import base64
import json
import os
from pathlib import Path
import secrets

import requests
from common.protocol import validate_server


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--server", required=True)
    parser.add_argument("--name", required=True)
    parser.add_argument("--output", type=Path, default=Path("sender-setup.json"))
    args = parser.parse_args()
    server = validate_server(args.server)
    admin = os.environ.get("KAVACH_ADMIN_TOKEN", "")
    if len(admin) < 32:
        parser.error("Set KAVACH_ADMIN_TOKEN in the environment first.")
    if args.output.exists():
        parser.error("Output already exists; choose a new filename.")
    response = requests.post(server + "/v1/devices", json={"name": args.name},
                             headers={"Authorization": f"Bearer {admin}"},
                             timeout=(8, 20), allow_redirects=False)
    if response.is_redirect:
        parser.error("Relay redirects are not permitted.")
    response.raise_for_status()
    bundle = {**response.json(), "server": server,
              "key": base64.b64encode(secrets.token_bytes(32)).decode()}
    with os.fdopen(os.open(args.output, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w") as stream:
        json.dump(bundle, stream, indent=2)
    print(f"Sender configuration saved to {args.output}. Transfer privately; never commit it.")


if __name__ == "__main__":
    main()
