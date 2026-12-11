"""Opt-in, loopback-only relay hosting with private Tailscale HTTPS.

No account passwords, public tunnels, firewall edits or cloud resources are used.
The administrator credential is protected with current-user Windows DPAPI.
"""
from __future__ import annotations

import base64
import json
import os
from pathlib import Path
import re
import secrets
import socket
import subprocess
import threading
import time
from urllib.parse import urlsplit

from filelock import FileLock
import requests
import uvicorn

from server.app import create_app
from windows.vault import Vault

PORT = 8765


def host_directory() -> Path:
    if os.name != "nt" or not os.environ.get("LOCALAPPDATA"):
        raise OSError("Relay Host requires Windows and a current-user LOCALAPPDATA directory.")
    return Path(os.environ["LOCALAPPDATA"]) / "Kavach" / "relay"


def tailscale_executable() -> Path:
    path = Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "Tailscale" / "tailscale.exe"
    if not path.is_file():
        raise RuntimeError("Install Tailscale for Windows and sign in to your personal network first.")
    return path


def tailscale_json(*arguments: str) -> dict:
    result = subprocess.run(
        [str(tailscale_executable()), *arguments], capture_output=True, text=True,
        encoding="utf-8", timeout=15, check=False,
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
    )
    if result.returncode:
        raise RuntimeError("Tailscale is not ready. Open Tailscale and confirm you are connected.")
    try:
        value = json.loads(result.stdout)
    except ValueError:
        raise RuntimeError("Tailscale did not return a valid status; update or restart Tailscale.") from None
    if not isinstance(value, dict):
        raise RuntimeError("Unexpected Tailscale status format.")
    return value


def tailnet_origin(value: str) -> str:
    """Accept only an HTTPS origin in Tailscale's certificate namespace."""
    parts = urlsplit(value)
    host = parts.hostname or ""
    if (parts.scheme != "https" or parts.netloc != host or parts.path not in ("", "/")
            or parts.query or parts.fragment or not host.endswith(".ts.net")
            or len(host) > 253 or len(host.split(".")) < 4
            or any(not re.fullmatch(r"[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?", item)
                   for item in host.split("."))):
        raise ValueError("Use the private HTTPS ts.net address reported by this PC's Tailscale client.")
    return "https://" + host


def public_funnel_enabled(value: object) -> bool:
    if isinstance(value, dict):
        if "AllowFunnel" in value:
            allowed = value["AllowFunnel"]
            if allowed and (not isinstance(allowed, dict) or any(allowed.values())):
                return True
        return any(public_funnel_enabled(item) for item in value.values())
    if isinstance(value, list):
        return any(public_funnel_enabled(item) for item in value)
    return False


def private_origin() -> str:
    status = tailscale_json("status", "--json")
    if status.get("BackendState") != "Running":
        raise RuntimeError("Connect Tailscale on this PC and the Android sender first.")
    name = status.get("Self", {}).get("DNSName", "").rstrip(".").lower()
    origin = tailnet_origin("https://" + name)
    if public_funnel_enabled(tailscale_json("serve", "status", "--json")):
        raise RuntimeError("Public Tailscale Funnel is enabled. Disable it before using private Relay Host.")
    return origin


class RelayHost:
    def __init__(self, directory: Path | None = None, vault: Vault | None = None, port: int = PORT):
        self.directory = directory or host_directory()
        self.vault = vault or Vault(self.directory / "host.dpapi")
        self.port = port
        self._lock = FileLock(str(self.directory / "host.lock"), timeout=0, thread_local=False)
        self._server = None
        self._thread = None
        self._socket = None
        self._settings: dict = {}
        self.identity = ""

    @property
    def running(self) -> bool:
        return bool(self._server and self._server.started and self._thread and self._thread.is_alive()
                    and not self._server.should_exit)

    @property
    def local_url(self) -> str:
        return f"http://127.0.0.1:{self.port}"

    def start(self) -> None:
        if self.running:
            return
        self.directory.mkdir(parents=True, exist_ok=True, mode=0o700)
        self._lock.acquire()
        try:
            self._settings = self.vault.load()
            if not self._settings:
                if (self.directory / "relay.json").exists():
                    raise RuntimeError("Protected host credentials are missing. Restore the host backup; nothing was reset.")
                self._settings = {"schema": 1, "admin": secrets.token_urlsafe(48)}
                self.vault.save(self._settings)
            if (self._settings.get("schema") != 1 or not isinstance(self._settings.get("admin"), str)
                    or len(self._settings["admin"]) < 32):
                raise RuntimeError("Invalid protected host credentials. Nothing was reset.")
            app = create_app(self.directory, self._settings["admin"])
            app.state.store.transact(lambda state: None)  # Validate storage before accepting traffic.
            self.identity = secrets.token_urlsafe(32)

            @app.get("/_kavach_host")
            def host_identity():
                return {"host_instance": self.identity, "protocol": 1}

            self._socket = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            if os.name == "nt":
                self._socket.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
            self._socket.bind(("127.0.0.1", self.port))
            self.port = self._socket.getsockname()[1]
            config = uvicorn.Config(
                app, host="127.0.0.1", port=self.port, loop="asyncio", http="h11", ws="none",
                lifespan="off", log_config=None, access_log=False, proxy_headers=False,
                log_level="error", limit_concurrency=30, timeout_graceful_shutdown=3,
            )
            self._server = uvicorn.Server(config)
            self._thread = threading.Thread(target=self._server.run, kwargs={"sockets": [self._socket]}, daemon=True)
            self._thread.start()
            deadline = time.monotonic() + 10
            while not self._server.started and self._thread.is_alive() and time.monotonic() < deadline:
                time.sleep(0.025)
            if not self.running:
                raise RuntimeError("The relay could not start. Check that port 8765 is not used by another program.")
        except BaseException:
            self.stop()
            raise

    def stop(self) -> None:
        if self._server:
            self._server.should_exit = True
        if self._thread:
            self._thread.join(timeout=10)
            if self._thread.is_alive():
                raise RuntimeError("Relay shutdown has not finished. Keep the host window open and retry Stop.")
        if self._socket:
            self._socket.close()
        self._socket = self._thread = self._server = None
        self._settings = {}
        self._lock.release()

    def verify_https(self) -> str:
        if not self.running:
            raise RuntimeError("Start the local relay first.")
        origin = private_origin()
        # Never send the administrator credential to an external URL or an environment proxy.
        with requests.Session() as session:
            session.trust_env = False
            response = session.get(origin + "/_kavach_host", timeout=(5, 10), allow_redirects=False)
            if response.status_code != 200:
                raise RuntimeError("HTTPS is not ready. Run the displayed Tailscale Serve command first.")
            if response.json().get("host_instance") != self.identity:
                raise RuntimeError("The HTTPS address does not point to this relay. Check Tailscale Serve settings.")
        return origin

    def create_sender(self, name: str) -> dict:
        name = name.strip()
        if not 1 <= len(name) <= 80:
            raise ValueError("Enter a phone name between 1 and 80 characters.")
        origin = self.verify_https()
        with requests.Session() as session:
            session.trust_env = False
            response = session.post(
                self.local_url + "/v1/devices", json={"name": name},
                headers={"Authorization": "Bearer " + self._settings["admin"]},
                timeout=(3, 15), allow_redirects=False,
            )
            if response.status_code != 200:
                raise RuntimeError("Sender provisioning failed. No setup was displayed; check relay storage.")
            bundle = response.json()
        bundle.update(server=origin, key=base64.b64encode(secrets.token_bytes(32)).decode("ascii"))
        return bundle
