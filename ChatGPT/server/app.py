"""Authenticated, ciphertext-only relay. Run using uvicorn's --factory option."""
from __future__ import annotations

import base64
import hashlib
import json
import os
from pathlib import Path
import secrets
import tempfile
import time
from typing import Callable
import uuid

from fastapi import FastAPI, Header, HTTPException, Query, Request
from fastapi.responses import JSONResponse
from filelock import FileLock
from pydantic import BaseModel, Field

RETENTION = 7 * 24 * 3600
MAX_EVENTS = 2000


def digest(value: str) -> str:
    return hashlib.sha256(value.encode()).hexdigest()


class Store:
    """Small single-host durable store; locking also protects multiple local workers.

    Only ciphertext and routing metadata are persisted. Not intended for shared
    network filesystems or multi-host deployments. Corrupt files fail closed.
    """
    def __init__(self, directory: Path):
        directory.mkdir(parents=True, exist_ok=True, mode=0o700)
        self.path = directory / "relay.json"
        self.lock = FileLock(str(directory / "relay.lock"), timeout=15)

    def transact(self, operation: Callable):
        with self.lock:
            state = json.loads(self.path.read_text(encoding="utf-8")) if self.path.exists() else {
                "schema": 1, "devices": {}, "tokens": {}, "invites": {}
            }
            if state.get("schema") != 1:
                raise RuntimeError("Unsupported or damaged relay state; restore a backup.")
            result = operation(state)
            fd, temporary = tempfile.mkstemp(dir=self.path.parent, prefix=".relay-")
            try:
                with os.fdopen(fd, "w", encoding="utf-8") as stream:
                    json.dump(state, stream, ensure_ascii=False, separators=(",", ":"))
                    stream.flush()
                    os.fsync(stream.fileno())
                os.replace(temporary, self.path)
            finally:
                if os.path.exists(temporary):
                    os.unlink(temporary)
            return result


class Named(BaseModel):
    name: str = Field(min_length=1, max_length=80)


class Claim(BaseModel):
    code: str = Field(min_length=32, max_length=100)


class Envelope(BaseModel):
    id: uuid.UUID
    blob: str = Field(min_length=40, max_length=32000)


def create_app(directory: Path | None = None, admin: str | None = None,
               clock: Callable[[], float] = time.time) -> FastAPI:
    admin = admin or os.environ.get("KAVACH_ADMIN_TOKEN", "")
    if len(admin) < 32:
        raise RuntimeError("Set KAVACH_ADMIN_TOKEN to a random secret of at least 32 characters.")
    store = Store(directory or Path(os.environ.get("KAVACH_STATE_DIR", "state")))
    app = FastAPI(title="Kavach Relay", version="1", docs_url=None, redoc_url=None, openapi_url=None)
    app.state.store = store

    @app.middleware("http")
    async def limit_body(request: Request, call_next):
        body = bytearray()
        async for part in request.stream():
            body.extend(part)
            if len(body) > 65536:
                return JSONResponse({"detail": "Request too large"}, status_code=413)
        request._body = bytes(body)
        response = await call_next(request)
        response.headers["Cache-Control"] = "no-store"
        response.headers["X-Content-Type-Options"] = "nosniff"
        return response

    def bearer(header: str) -> str:
        if not header.startswith("Bearer ") or len(header) > 256:
            raise HTTPException(401, "Authentication required")
        return header[7:]

    def principal(state: dict, header: str, role: str | None = None):
        identity = state["tokens"].get(digest(bearer(header)))
        if identity is None:
            raise HTTPException(401, "Invalid or revoked credential")
        if role and identity["role"] != role:
            raise HTTPException(403, "Role not permitted")
        device = state["devices"].get(identity["device"])
        if device is None:
            raise HTTPException(401, "Device was removed")
        now = clock()
        device["events"] = [x for x in device["events"] if x["received_at"] > now - RETENTION]
        device["requests"] = [x for x in device["requests"] if x["expires_at"] > now - 3600]
        for item in device["requests"]:
            if item["status"] == "pending" and item["expires_at"] <= now:
                item["status"] = "expired"
        return identity, device

    def issue_token(state: dict, device: str, role: str, name: str):
        token = secrets.token_urlsafe(32)
        state["tokens"][digest(token)] = {
            "id": str(uuid.uuid4()), "device": device, "role": role, "name": name,
            "created_at": clock(), "last_request": 0
        }
        return token

    @app.get("/health")
    def health():
        return {"status": "ok", "protocol": 1}

    @app.post("/v1/devices")
    def new_device(body: Named, authorization: str = Header(default="")):
        if not secrets.compare_digest(bearer(authorization), admin):
            raise HTTPException(401, "Invalid administrator credential")
        def action(state):
            if len(state["devices"]) >= 1000:
                raise HTTPException(429, "Device limit reached")
            device_id = str(uuid.uuid4())
            state["devices"][device_id] = {
                "id": device_id, "name": body.name, "last_seen": 0, "seq": 0,
                "events": [], "requests": []
            }
            token = issue_token(state, device_id, "sender", body.name)
            return {"device": device_id, "name": body.name, "token": token, "role": "sender"}
        return store.transact(action)

    @app.post("/v1/pairings")
    def invite(body: Named, authorization: str = Header(default="")):
        def action(state):
            identity, _ = principal(state, authorization, "sender")
            state["invites"] = {k: v for k, v in state["invites"].items() if v["expires_at"] > clock()}
            if sum(x["device"] == identity["device"] for x in state["invites"].values()) >= 5:
                raise HTTPException(429, "Too many invitations; wait for expiry")
            code = secrets.token_urlsafe(32)
            state["invites"][digest(code)] = {
                "device": identity["device"], "name": body.name, "expires_at": clock() + 600
            }
            return {"code": code, "expires_at": clock() + 600}
        return store.transact(action)

    @app.post("/v1/claim")
    def claim(body: Claim):
        def action(state):
            invitation = state["invites"].get(digest(body.code))
            if not invitation or invitation["expires_at"] <= clock():
                raise HTTPException(401, "Invitation expired, consumed or invalid")
            device_id = invitation["device"]
            if sum(x["device"] == device_id and x["role"] == "receiver" for x in state["tokens"].values()) >= 10:
                raise HTTPException(429, "Receiver limit reached")
            token = issue_token(state, device_id, "receiver", invitation["name"])
            del state["invites"][digest(body.code)]
            return {"device": device_id, "name": state["devices"][device_id]["name"],
                    "token": token, "role": "receiver"}
        return store.transact(action)

    @app.get("/v1/receivers")
    def receivers(authorization: str = Header(default="")):
        def action(state):
            identity, _ = principal(state, authorization, "sender")
            return {"receivers": [{"id": t["id"], "name": t["name"]}
                                  for t in state["tokens"].values()
                                  if t["device"] == identity["device"] and t["role"] == "receiver"]}
        return store.transact(action)

    @app.delete("/v1/receivers/{receiver_id}")
    def revoke(receiver_id: uuid.UUID, authorization: str = Header(default="")):
        def action(state):
            identity, device = principal(state, authorization, "sender")
            found = [key for key, value in state["tokens"].items()
                     if value["device"] == identity["device"] and value["role"] == "receiver"
                     and value["id"] == str(receiver_id)]
            if not found:
                raise HTTPException(404, "Receiver not found")
            del state["tokens"][found[0]]
            for item in device["requests"]:
                if item["receiver_id"] == str(receiver_id) and item["status"] == "pending":
                    item["status"] = "cancelled"
            return {"revoked": True}
        return store.transact(action)

    @app.post("/v1/heartbeat")
    def heartbeat(authorization: str = Header(default="")):
        def action(state):
            _, device = principal(state, authorization, "sender")
            device["last_seen"] = clock()
            return {"ok": True}
        return store.transact(action)

    @app.post("/v1/events")
    def publish(body: Envelope, authorization: str = Header(default="")):
        try:
            raw = base64.b64decode(body.blob, validate=True)
        except ValueError:
            raise HTTPException(422, "Invalid envelope encoding") from None
        if not 28 <= len(raw) <= 24000:
            raise HTTPException(422, "Invalid envelope size")
        def action(state):
            _, device = principal(state, authorization, "sender")
            event_id = str(body.id)
            previous = next((x for x in device["events"] if x["id"] == event_id), None)
            if previous:
                if previous["blob"] != body.blob:
                    raise HTTPException(409, "Event ID already used for different content")
                return {"seq": previous["seq"], "duplicate": True}
            device["seq"] += 1
            device["last_seen"] = clock()
            device["events"].append({"id": event_id, "blob": body.blob,
                                     "seq": device["seq"], "received_at": clock()})
            device["events"] = device["events"][-MAX_EVENTS:]
            return {"seq": device["seq"], "duplicate": False}
        return store.transact(action)

    @app.get("/v1/state")
    def state(after: int = Query(default=0, ge=0), authorization: str = Header(default="")):
        def action(data):
            identity, device = principal(data, authorization, "receiver")
            events = [x for x in device["events"] if x["seq"] > after][:200]
            cursor = events[-1]["seq"] if events else max(after, device["seq"])
            return {"device": {key: device[key] for key in ("id", "name", "last_seen")},
                    "events": events, "cursor": cursor, "has_more": cursor < device["seq"],
                    "requests": [x for x in device["requests"] if x["receiver_id"] == identity["id"]]}
        return store.transact(action)

    @app.post("/v1/location-requests")
    def request_location(authorization: str = Header(default="")):
        def action(state):
            identity, device = principal(state, authorization, "receiver")
            pending = next((x for x in device["requests"] if x["receiver_id"] == identity["id"]
                            and x["status"] == "pending"), None)
            if pending:
                return pending
            if clock() - identity["last_request"] < 30:
                raise HTTPException(429, "Wait 30 seconds between requests")
            identity["last_request"] = clock()
            item = {"id": str(uuid.uuid4()), "receiver_id": identity["id"], "name": identity["name"],
                    "created_at": clock(), "expires_at": clock() + 180, "status": "pending"}
            device["requests"].append(item)
            return item
        return store.transact(action)

    @app.get("/v1/commands")
    def commands(authorization: str = Header(default="")):
        def action(state):
            _, device = principal(state, authorization, "sender")
            return {"requests": [x for x in device["requests"] if x["status"] == "pending"]}
        return store.transact(action)

    @app.post("/v1/commands/{request_id}/ack")
    def acknowledge(request_id: uuid.UUID, authorization: str = Header(default="")):
        def action(state):
            _, device = principal(state, authorization, "sender")
            request = next((x for x in device["requests"] if x["id"] == str(request_id)), None)
            if request is None or request["status"] not in ("pending", "completed"):
                raise HTTPException(409, "Request expired or cancelled")
            request["status"] = "completed"
            return {"ok": True}
        return store.transact(action)

    @app.delete("/v1/history")
    def clear_history(authorization: str = Header(default="")):
        def action(state):
            _, device = principal(state, authorization, "sender")
            device["events"] = []
            return {"cleared": True}
        return store.transact(action)

    @app.delete("/v1/device")
    def delete_device(authorization: str = Header(default="")):
        def action(state):
            identity, _ = principal(state, authorization, "sender")
            device_id = identity["device"]
            state["tokens"] = {k: v for k, v in state["tokens"].items() if v["device"] != device_id}
            state["invites"] = {k: v for k, v in state["invites"].items() if v["device"] != device_id}
            del state["devices"][device_id]
            return {"deleted": True}
        return store.transact(action)

    return app
