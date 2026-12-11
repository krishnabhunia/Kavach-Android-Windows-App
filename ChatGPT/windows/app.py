"""Kavach Windows receiver. Run from the repository with: poetry run python -m windows.app"""
from __future__ import annotations

from dataclasses import asdict
from datetime import datetime
import json
import math
import os
import subprocess
import sys
import time
from typing import Callable

from PySide6.QtCore import QObject, QRunnable, QThreadPool, QTimer, Qt, QUrl, Signal
from PySide6.QtGui import QDesktopServices, QFont
from PySide6.QtWidgets import (QApplication, QButtonGroup, QCheckBox, QFrame, QGridLayout,
    QHBoxLayout, QHeaderView, QLabel, QLineEdit, QMainWindow, QMessageBox, QPlainTextEdit,
    QPushButton, QSpinBox, QStackedWidget, QTableWidget, QTableWidgetItem, QVBoxLayout, QWidget)

from common.build_info import VERSION
from common.protocol import Client, Configuration, claim_invite
from common.updates import Release, download_installer, latest_release
from windows.vault import Vault

STYLE = """
QMainWindow, QWidget#main { background: #f4f6fc; color: #172440; }
QWidget { font-family: 'Segoe UI'; font-size: 14px; }
QFrame#sidebar { background: #172440; border-radius: 0; }
QFrame#sidebar QLabel { color: #ffffff; background: transparent; }
QFrame#sidebar QPushButton { color: #cdd6ee; text-align: left; background: transparent; border: 0; padding: 13px; }
QFrame#sidebar QPushButton:checked { color: white; background: #5364ed; border-radius: 10px; }
QFrame#card { background: white; border: 1px solid #e2e7f2; border-radius: 14px; }
QPushButton { background: #5364ed; color: white; border: 0; padding: 11px 16px; border-radius: 9px; }
QPushButton:hover { background: #4253d9; }
QPushButton:disabled { background: #b5bdd8; }
QLineEdit, QPlainTextEdit, QSpinBox { background: white; color: #172440; border: 1px solid #dce2f0; padding: 9px; border-radius: 8px; }
QTableWidget { background: white; color: #172440; border: 1px solid #e2e7f2; gridline-color: #edf0f7; border-radius: 10px; }
QHeaderView::section { background: #eef1fb; color: #516080; border: 0; padding: 10px; }
QLabel#muted { color: #667494; }
QLabel#metric { font-size: 27px; font-weight: 700; color: #172440; }
QLabel#heading { font-size: 26px; font-weight: 700; }
QLabel#energy { color: #168249; font-size: 28px; font-weight: 700; }
"""


class Signals(QObject):
    done = Signal(object)
    failed = Signal(str)


class Worker(QRunnable):
    def __init__(self, function: Callable):
        super().__init__()
        self.function = function
        self.signals = Signals()

    def run(self):
        try:
            self.signals.done.emit(self.function())
        except Exception as error:
            self.signals.failed.emit(str(error))


def label(text: str = "", name: str = "") -> QLabel:
    value = QLabel(text)
    value.setTextFormat(Qt.TextFormat.PlainText)
    value.setWordWrap(True)
    if name:
        value.setObjectName(name)
    return value


def timestamp(milliseconds: float) -> str:
    if not milliseconds:
        return "Not yet"
    try:
        return datetime.fromtimestamp(milliseconds / 1000).strftime("%Y-%m-%d %H:%M:%S")
    except (ValueError, OverflowError, OSError):
        return "Unknown time"


def describe(event: dict) -> str:
    body = event.get("body", {})
    kind = event.get("kind")
    if kind == "sms":
        return f"{body.get('direction', '')} · {body.get('number', '')}\n{body.get('text', '')}"
    if kind == "call":
        return f"{body.get('direction', '')} · {body.get('name', '')} {body.get('number', '')} · {body.get('duration_seconds', 0)} sec"
    if kind == "battery":
        return f"{str(body['percent']) + '%' if 'percent' in body else ''} · {body.get('charging', '')} · {body.get('power_source', '')}"
    if kind == "location":
        return f"Location {body.get('status', '')}" + (f" · {body['latitude']}, {body['longitude']} · ±{body.get('accuracy', '?')} m" if 'latitude' in body else '')
    return "Sharing status changed"


class Window(QMainWindow):
    def __init__(self, vault: Vault | None = None):
        super().__init__()
        self.vault = vault or Vault()
        self.data = self.vault.load()
        self.config = Configuration.parse(self.data["config"]) if self.data.get("config") else None
        self.events = self.data.get("events", [])
        self.cursor = int(self.data.get("cursor", 0))
        self.remote = self.data.get("remote", {})
        self.requests = self.data.get("requests", [])
        self.release: Release | None = None
        self.workers: dict[str, Worker] = {}
        self.pool = QThreadPool(self)
        self.pool.setMaxThreadCount(3)
        self.setWindowTitle("Kavach Receiver")
        self.resize(1220, 790)
        self.setMinimumSize(980, 660)
        main = QWidget(); main.setObjectName("main"); self.setCentralWidget(main)
        layout = QHBoxLayout(main); layout.setContentsMargins(0, 0, 0, 0); layout.setSpacing(0)
        sidebar = QFrame(); sidebar.setObjectName("sidebar"); sidebar.setFixedWidth(205)
        side = QVBoxLayout(sidebar); side.setContentsMargins(18, 28, 18, 20)
        logo = label("◈  Kavach", "heading"); side.addWidget(logo)
        side.addWidget(label("Trusted device sharing")); side.addSpacing(25)
        self.nav = QButtonGroup(self); self.nav.setExclusive(True)
        self.stack = QStackedWidget()
        for index, title in enumerate(("Dashboard", "Calls", "SMS", "Battery", "Location", "Devices", "Settings")):
            button = QPushButton(title); button.setCheckable(True); self.nav.addButton(button, index)
            button.clicked.connect(lambda checked=False, item=index, name=title: self.navigate(item, name))
            side.addWidget(button)
        self.nav.button(0).setChecked(True); side.addStretch()
        side.addWidget(label("End-to-end encrypted\nSender controls sharing"))
        side.addWidget(label("v" + VERSION)); layout.addWidget(sidebar)
        right = QVBoxLayout(); right.setContentsMargins(28, 24, 28, 24); right.setSpacing(16); layout.addLayout(right, 1)
        header = QHBoxLayout(); self.heading = label("Dashboard", "heading"); header.addWidget(self.heading); header.addStretch()
        self.update_button = QPushButton(); self.update_button.hide(); self.update_button.clicked.connect(self.install_update); header.addWidget(self.update_button)
        refresh = QPushButton("Refresh"); refresh.clicked.connect(self.poll); header.addWidget(refresh); right.addLayout(header)
        self.status = label("Not paired. Open Devices to connect.", "muted"); right.addWidget(self.status); right.addWidget(self.stack, 1)
        self.tables: list[tuple[QTableWidget, str | None, QLineEdit | None]] = []
        self.dashboard = QWidget(); dashboard_layout = QVBoxLayout(self.dashboard); dashboard_layout.setContentsMargins(0, 0, 0, 0)
        metrics = QHBoxLayout(); self.metrics = {}
        for name in ("Calls", "SMS", "Battery", "Charging", "Requests"):
            card, box = self.card(name); value = label("—", "metric"); self.metrics[name] = value; box.addWidget(value); metrics.addWidget(card)
        dashboard_layout.addLayout(metrics)
        dashboard_layout.addWidget(label("Counts show locally retained activity. Battery values are last reported readings.", "muted"))
        dashboard_layout.addWidget(label("Recent activity")); self.recent = self.table(); self.tables.append((self.recent, None, None)); dashboard_layout.addWidget(self.recent, 1)
        request = QPushButton("Request one location · sender approval required"); request.clicked.connect(self.request_location); dashboard_layout.addWidget(request)
        self.stack.addWidget(self.dashboard)
        for kind in ("call", "sms"):
            page = QWidget(); box = QVBoxLayout(page); box.setContentsMargins(0, 0, 0, 0)
            search = QLineEdit(); search.setPlaceholderText("Search received " + ("call details" if kind == "call" else "messages")); search.textChanged.connect(self.render)
            box.addWidget(search); table = self.table(); box.addWidget(table); self.tables.append((table, kind, search)); self.stack.addWidget(page)
        battery_page = QWidget(); battery_layout = QVBoxLayout(battery_page); self.energy = label("No battery information received", "energy"); battery_layout.addWidget(self.energy)
        self.battery_time = label("Enable Battery percentage and Charging status on the sender.", "muted"); battery_layout.addWidget(self.battery_time)
        battery_table = self.table(); self.tables.append((battery_table, "battery", None)); battery_layout.addWidget(battery_table); self.stack.addWidget(battery_page)
        location_page = QWidget(); location_layout = QVBoxLayout(location_page)
        location_layout.addWidget(label("Location is collected once, only after the phone owner approves.", "muted"))
        self.location_status = label("No location received yet"); location_layout.addWidget(self.location_status)
        locate = QPushButton("Request current location"); locate.clicked.connect(self.request_location); location_layout.addWidget(locate)
        self.maps = QPushButton("Open last location in Maps"); self.maps.clicked.connect(self.open_map); self.maps.setEnabled(False); location_layout.addWidget(self.maps)
        location_table = self.table(); self.tables.append((location_table, "location", None)); location_layout.addWidget(location_table); self.stack.addWidget(location_page)
        self.build_devices(); self.build_settings()
        self.timer = QTimer(self); self.timer.timeout.connect(self.poll); self.timer.start(int(self.data.get("poll_seconds", 15)) * 1000)
        self.render(); QTimer.singleShot(0, self.poll); QTimer.singleShot(1000, self.check_updates)

    def card(self, title: str):
        card = QFrame(); card.setObjectName("card"); box = QVBoxLayout(card); box.setContentsMargins(16, 14, 16, 14)
        box.addWidget(label(title, "muted")); return card, box

    def table(self):
        table = QTableWidget(0, 3); table.setHorizontalHeaderLabels(["Time", "Type", "Details"])
        table.setEditTriggers(QTableWidget.EditTrigger.NoEditTriggers)
        table.setSelectionBehavior(QTableWidget.SelectionBehavior.SelectRows)
        table.verticalHeader().hide(); table.setColumnWidth(0, 165); table.setColumnWidth(1, 80)
        table.horizontalHeader().setSectionResizeMode(2, QHeaderView.ResizeMode.Stretch)
        table.cellDoubleClicked.connect(lambda row, column, source=table: self.show_details(source, row))
        return table

    def show_details(self, table, row):
        value = table.item(row, 2)
        if value:
            self.message("Received event", value.toolTip())

    def message(self, title: str, text: str):
        dialog = QMessageBox(self); dialog.setWindowTitle(title); dialog.setTextFormat(Qt.TextFormat.PlainText); dialog.setText(text); dialog.exec()

    def navigate(self, index: int, title: str):
        self.stack.setCurrentIndex(index); self.heading.setText(title)

    def build_devices(self):
        page = QWidget(); box = QVBoxLayout(page)
        self.device_details = label(); box.addWidget(self.device_details)
        box.addWidget(label("Pair from Android Sender → Devices → Pair a receiver. Invitations are one-use and expire after 10 minutes.", "muted"))
        self.invite = QPlainTextEdit(); self.invite.setPlaceholderText("Paste the private receiver invitation JSON here"); self.invite.setMaximumHeight(180); box.addWidget(self.invite)
        self.consent = QCheckBox("The phone owner has approved sharing with this receiver, including retained history."); box.addWidget(self.consent)
        connect = QPushButton("Connect securely"); connect.clicked.connect(self.connect_device); box.addWidget(connect)
        forget = QPushButton("Forget this receiver connection"); forget.clicked.connect(self.disconnect_device); box.addWidget(forget)
        box.addWidget(label("Forgetting removes this PC's local data. Revoke the receiver on the sender to invalidate its server credential.", "muted")); box.addStretch(); self.stack.addWidget(page)

    def build_settings(self):
        page = QWidget(); box = QVBoxLayout(page)
        box.addWidget(label("Kavach Receiver v" + VERSION, "heading"))
        box.addWidget(label("Update metadata is checked on startup. Installation begins only when you click Update.", "muted"))
        self.beta = QCheckBox("Include beta releases"); self.beta.setChecked(bool(self.data.get("beta", False))); box.addWidget(self.beta)
        box.addWidget(label("Private GitHub releases need a fine-grained token with read-only Contents access to this repository. Do not enter your relay administrator token.", "muted"))
        self.github_token = QLineEdit(); self.github_token.setEchoMode(QLineEdit.EchoMode.Password); self.github_token.setText(self.data.get("github_token", "")); self.github_token.setPlaceholderText("GitHub token, protected using Windows DPAPI"); box.addWidget(self.github_token)
        box.addWidget(label("Refresh interval (seconds)")); self.interval = QSpinBox(); self.interval.setRange(15, 300); self.interval.setValue(int(self.data.get("poll_seconds", 15))); box.addWidget(self.interval)
        save = QPushButton("Save settings"); save.clicked.connect(self.save_settings); box.addWidget(save)
        check = QPushButton("Check GitHub updates"); check.clicked.connect(self.check_updates); box.addWidget(check)
        self.update_status = label("", "muted"); box.addWidget(self.update_status)
        box.addWidget(label("No continuous location tracking, microphone access, call recording or remote SMS sending. Locally cached messages and credentials are encrypted with Windows DPAPI.", "muted"))
        box.addStretch(); self.stack.addWidget(page)

    def execute(self, key: str, function: Callable, done: Callable, silent: bool = False):
        if key in self.workers:
            return
        worker = Worker(function); self.workers[key] = worker
        def success(value):
            self.workers.pop(key, None)
            try:
                done(value)
            except Exception as error:
                self.message("Unable to save result", str(error))
        def failure(error):
            self.workers.pop(key, None)
            if key == "updates": self.update_status.setText(error)
            elif key == "poll": self.status.setText("Connection issue · " + error + " · Displayed values may be stale.")
            elif key == "install": self.update_button.setEnabled(True)
            if not silent: self.message("Action not completed", error)
        worker.signals.done.connect(success); worker.signals.failed.connect(failure); self.pool.start(worker)

    def persist(self):
        self.data.update(events=self.events, cursor=self.cursor, remote=self.remote, requests=self.requests)
        self.vault.save(self.data)

    def connect_device(self):
        if self.config:
            self.message("Already connected", "Forget the existing receiver connection before pairing another phone."); return
        if not self.consent.isChecked():
            self.message("Approval required", "Connect only with the phone owner's explicit permission."); return
        try:
            text = self.invite.toPlainText()
            if len(text) > 16000: raise ValueError("Invitation is too large")
            value = json.loads(text)
        except (ValueError, TypeError) as error:
            self.message("Invalid invitation", str(error)); return
        def connected(config):
            self.data["config"] = asdict(config); self.config = config
            self.events = []; self.cursor = 0; self.remote = {}; self.requests = []
            self.persist(); self.invite.clear(); self.render(); self.poll()
        self.execute("connect", lambda: claim_invite(value), connected)

    def disconnect_device(self):
        if QMessageBox.question(self, "Forget this connection?", "Delete this PC's cached data and credentials? Also revoke this receiver on the sender.") != QMessageBox.StandardButton.Yes:
            return
        self.config = None; self.events = []; self.cursor = 0; self.remote = {}; self.requests = []
        self.data.pop("config", None); self.persist(); self.render()

    def save_settings(self):
        self.data.update(beta=self.beta.isChecked(), github_token=self.github_token.text().strip(), poll_seconds=self.interval.value())
        try:
            self.persist(); self.timer.setInterval(self.interval.value() * 1000); self.check_updates()
        except Exception as error:
            self.message("Unable to save", str(error))

    def poll(self):
        config = self.config
        if config is None: return
        after = self.cursor
        def fetch():
            client = Client(config); collected = []; cursor = after
            try:
                for _ in range(10):
                    state = client.state(cursor); collected.extend(state["events"]); cursor = state["cursor"]
                    if not state.get("has_more"): break
                state["events"] = collected
                return state
            finally:
                client.session.close()
        def apply(state):
            if self.config != config: return
            merged = {event["id"]: event for event in self.events}
            merged.update({event["id"]: event for event in state["events"]})
            self.events = sorted(merged.values(), key=lambda item: item["seq"])[-500:]
            self.cursor = state["cursor"]; self.remote = state["device"]; self.requests = state["requests"]
            self.persist(); self.render()
        self.execute("poll", fetch, apply, silent=True)

    def request_location(self):
        config = self.config
        if not config: self.message("Not paired", "Connect a sender in Devices first."); return
        def send():
            client = Client(config)
            try: return client.request_location()
            finally: client.session.close()
        def complete(value):
            if self.config != config: return
            self.message("Location requested", "Waiting for the sender phone's approval. The request expires in three minutes."); self.poll()
        self.execute("location", send, complete)

    def latest_location(self):
        return next((event.get("body", {}) for event in reversed(self.events)
                     if event.get("kind") == "location" and event.get("body", {}).get("status") == "shared"), None)

    def open_map(self):
        location = self.latest_location()
        if not location: return
        lat, lon = float(location.get("latitude", float("nan"))), float(location.get("longitude", float("nan")))
        if not math.isfinite(lat) or not math.isfinite(lon) or abs(lat) > 90 or abs(lon) > 180: return
        QDesktopServices.openUrl(QUrl(f"https://www.openstreetmap.org/?mlat={lat}&mlon={lon}#map=16/{lat}/{lon}"))

    def render(self, *_):
        battery = {}; battery_time = 0
        for event in self.events:
            if event.get("kind") == "battery": battery.update(event.get("body", {})); battery_time = event.get("time", 0)
        self.metrics["Calls"].setText(str(sum(item.get("kind") == "call" for item in self.events)))
        self.metrics["SMS"].setText(str(sum(item.get("kind") == "sms" for item in self.events)))
        self.metrics["Battery"].setText(str(battery["percent"]) + "%" if "percent" in battery else "—")
        self.metrics["Charging"].setText(battery.get("charging", "Not shared"))
        self.metrics["Requests"].setText(str(sum(item.get("status") == "pending" for item in self.requests)))
        self.energy.setText(self.metrics["Battery"].text() + " · " + battery.get("charging", "Not shared"))
        self.battery_time.setText("Last reported: " + timestamp(battery_time) + " · " + battery.get("power_source", ""))
        if self.config:
            online = time.time() - float(self.remote.get("last_seen", 0)) < 90
            self.status.setText(("● Sender recently online" if online else "○ Sender offline or sharing paused") + " · " + self.config.name + " · Last seen: " + timestamp(float(self.remote.get("last_seen", 0)) * 1000))
            self.device_details.setText(f"Phone: {self.config.name}\nDevice: {self.config.device}\nRelay: {self.config.server}")
        else:
            self.status.setText("Not paired. Open Devices to connect."); self.device_details.setText("No sender connected")
        location = self.latest_location(); self.maps.setEnabled(location is not None)
        pending = self.requests[-1]["status"] if self.requests else "none"
        self.location_status.setText((f"Last location: {location.get('latitude')}, {location.get('longitude')} · ±{location.get('accuracy', '?')} m\nCaptured: {timestamp(location.get('captured_at', 0))}\n" if location else "No location received.\n") + "Latest request: " + pending)
        for table, kind, search in self.tables:
            query = search.text().casefold() if search else ""
            events = [event for event in reversed(self.events) if (not kind or event.get("kind") == kind)
                      and (not query or query in describe(event).casefold())]
            if table is self.recent: events = events[:20]
            table.setRowCount(len(events))
            for row, event in enumerate(events):
                detail = describe(event)
                values = [timestamp(event.get("body", {}).get("occurred_at", event.get("time", 0))), event.get("kind", "").upper(), detail.replace("\n", " ")[:180]]
                for column, value in enumerate(values):
                    item = QTableWidgetItem(value); item.setToolTip(detail if column == 2 else value); table.setItem(row, column, item)
                table.setRowHeight(row, 43)

    def check_updates(self):
        token = self.data.get("github_token", ""); beta = bool(self.data.get("beta", False))
        self.update_status.setText("Checking GitHub releases…")
        def complete(release):
            self.release = release; self.update_button.setVisible(release is not None)
            if release:
                self.update_button.setText("Update to v" + release.version); self.update_status.setText("Update available: v" + release.version)
            else: self.update_status.setText("No newer release on the selected channel.")
        self.execute("updates", lambda: latest_release(VERSION, beta, token), complete, silent=True)

    def install_update(self):
        if not self.release: return
        if QMessageBox.question(self, "Install update?", "Download and verify the release, then close Kavach and run its per-user installer silently?") != QMessageBox.StandardButton.Yes: return
        release = self.release; token = self.data.get("github_token", ""); self.update_button.setEnabled(False)
        self.update_status.setText("Downloading and verifying update…")
        def install():
            if os.name != "nt": raise OSError("Windows installation is only supported on Windows")
            path = download_installer(release, token)
            subprocess.Popen([str(path), "/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART"], close_fds=True)
            return path
        self.execute("install", install, lambda _: QApplication.instance().quit())


def main():
    if len(sys.argv) == 3 and sys.argv[1] == "--smoke-test":
        from pathlib import Path
        from windows.smoke import run
        return run(Path(sys.argv[2]))
    application = QApplication(sys.argv); application.setStyle("Fusion"); application.setFont(QFont("Segoe UI", 10)); application.setStyleSheet(STYLE)
    try:
        window = Window()
    except Exception as error:
        QMessageBox.critical(None, "Kavach could not start", "The encrypted local configuration could not be read. It has not been reset.\n" + str(error))
        return 1
    window.show()
    return application.exec()


if __name__ == "__main__":
    raise SystemExit(main())
