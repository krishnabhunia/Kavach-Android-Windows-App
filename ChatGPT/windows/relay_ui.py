"""Explicit, visible Windows Relay Host setup; no automatic network exposure."""
from __future__ import annotations

import json
import os
import sys

from PySide6.QtCore import QObject, QRunnable, QThreadPool, QTimer, Qt, QUrl, Signal
from PySide6.QtGui import QDesktopServices, QFont
from PySide6.QtWidgets import (QApplication, QHBoxLayout, QLabel, QLineEdit,
    QMainWindow, QMessageBox, QPlainTextEdit, QPushButton, QScrollArea, QVBoxLayout, QWidget)

from common.build_info import VERSION
from windows.relay_host import RelayHost


class TaskSignals(QObject):
    done = Signal(object)
    failed = Signal(str)


class Task(QRunnable):
    def __init__(self, function):
        super().__init__()
        self.function = function
        self.signals = TaskSignals()

    def run(self):
        try:
            self.signals.done.emit(self.function())
        except Exception as error:
            self.signals.failed.emit(str(error))


def note(text: str) -> QLabel:
    item = QLabel(text)
    item.setTextFormat(Qt.TextFormat.PlainText)
    item.setWordWrap(True)
    return item


class RelayWindow(QMainWindow):
    def __init__(self, host: RelayHost | None = None):
        super().__init__()
        self.host = host or RelayHost()
        self.task = None
        self.verified = False
        self.secret_clipboard = ""
        self.pool = QThreadPool(self)
        self.pool.setMaxThreadCount(1)
        self.setWindowTitle("Kavach Relay Host v" + VERSION)
        self.resize(850, 780)
        main = QWidget()
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setWidget(main)
        self.setCentralWidget(scroll)
        box = QVBoxLayout(main)
        box.setContentsMargins(24, 20, 24, 20)
        box.addWidget(note("Host Kavach on this Windows PC — no cloud VM or purchased domain"))
        box.addWidget(note("Keep this PC awake, this window open, and Tailscale connected. "
                           "The relay listens only on this PC's loopback address. Nothing starts automatically."))
        box.addWidget(note("1. Install Tailscale on this PC and your Android phone. Sign both into the same "
                           "Personal network. Enable MagicDNS and HTTPS certificates when Tailscale asks."))
        download = QPushButton("Open official Tailscale download page")
        download.clicked.connect(lambda: QDesktopServices.openUrl(QUrl("https://tailscale.com/download")))
        box.addWidget(download)
        controls = QHBoxLayout()
        self.start_button = QPushButton("2. Start local relay")
        self.start_button.clicked.connect(lambda: self.submit(self.host.start, self.started))
        self.stop_button = QPushButton("Stop local relay")
        self.stop_button.clicked.connect(lambda: self.submit(self.host.stop, self.stopped))
        controls.addWidget(self.start_button)
        controls.addWidget(self.stop_button)
        box.addLayout(controls)
        box.addWidget(note("3. Once only: run this command in an Administrator PowerShell window. "
                           "Approve HTTPS in the browser if asked. Use Serve, never public Funnel."))
        self.command = QPlainTextEdit()
        self.command.setReadOnly(True)
        self.command.setMaximumHeight(70)
        box.addWidget(self.command)
        self.copy_command = QPushButton("Copy Tailscale Serve command")
        self.copy_command.clicked.connect(lambda: QApplication.clipboard().setText(self.command.toPlainText()))
        box.addWidget(self.copy_command)
        self.verify_button = QPushButton("4. Verify private HTTPS connection")
        self.verify_button.clicked.connect(lambda: self.submit(self.host.verify_https, self.https_ready))
        box.addWidget(self.verify_button)
        self.origin = QLineEdit()
        self.origin.setReadOnly(True)
        self.origin.setPlaceholderText("Your private HTTPS address appears after verification")
        box.addWidget(self.origin)
        self.name = QLineEdit("My Android phone")
        self.name.setMaxLength(80)
        box.addWidget(self.name)
        self.create_button = QPushButton("5. Create private Android sender setup")
        self.create_button.clicked.connect(self.create_sender)
        box.addWidget(self.create_button)
        self.setup = QPlainTextEdit()
        self.setup.setReadOnly(True)
        self.setup.setPlaceholderText("Private setup JSON appears here. Paste it into Kavach Sender → Connect securely.")
        self.setup.setMinimumHeight(120)
        box.addWidget(self.setup, 1)
        secret_buttons = QHBoxLayout()
        self.copy_button = QPushButton("Copy private setup")
        self.copy_button.clicked.connect(self.copy_setup)
        clear = QPushButton("Clear displayed setup")
        clear.clicked.connect(self.clear_setup)
        secret_buttons.addWidget(self.copy_button)
        secret_buttons.addWidget(clear)
        box.addLayout(secret_buttons)
        box.addWidget(note("Transfer setup privately. It contains a sender credential and an encryption key, "
                           "not your relay administrator secret. Disable clipboard history/cloud sync before copying. "
                           "Sharing stays off until you explicitly enable it on the phone."))
        self.status = note("Stopped. Install and connect Tailscale, then start the local relay.")
        box.addWidget(self.status)
        self.refresh_controls()

    def refresh_controls(self):
        busy = self.task is not None
        running = self.host.running
        self.start_button.setEnabled(not busy and not running)
        self.stop_button.setEnabled(not busy and running)
        self.verify_button.setEnabled(not busy and running)
        self.create_button.setEnabled(not busy and running and self.verified and not self.setup.toPlainText())
        self.copy_button.setEnabled(bool(self.setup.toPlainText()))
        program = os.environ.get("ProgramFiles", r"C:\Program Files").replace("'", "''")
        self.command.setPlainText(f"& '{program}\\Tailscale\\tailscale.exe' serve --bg --https=443 http://127.0.0.1:{self.host.port}")

    def submit(self, function, callback):
        if self.task is not None:
            return
        task = Task(function)
        self.task = task
        def done(value):
            self.task = None
            callback(value)
            self.refresh_controls()
        def failed(message):
            self.task = None
            self.verified = False
            self.status.setText("Not completed: " + message)
            self.refresh_controls()
        task.signals.done.connect(done)
        task.signals.failed.connect(failed)
        self.status.setText("Checking locally…")
        self.refresh_controls()
        self.pool.start(task)

    def started(self, _):
        self.verified = False
        self.status.setText("Local relay running. Run the Serve command, then verify HTTPS.")

    def stopped(self, _):
        self.verified = False
        self.clear_setup()
        self.status.setText("Relay stopped; saved pairings are retained. To remove the HTTPS route, "
                            "run: tailscale serve --https=443 off. Do not reset unrelated Tailscale services.")

    def https_ready(self, origin):
        self.verified = True
        self.origin.setText(origin)
        self.status.setText("Private HTTPS reaches this relay. On the phone, check this address with /health appended.")

    def create_sender(self):
        name = self.name.text()
        def created(value):
            self.setup.setPlainText(json.dumps(value, ensure_ascii=False, indent=2))
            self.status.setText("Paste this setup into Kavach Sender and accept owner consent. Then on the phone: "
                                "Devices → Pair a receiver; paste that separate invitation into Windows Receiver → Devices.")
        self.submit(lambda: self.host.create_sender(name), created)

    def copy_setup(self):
        text = self.setup.toPlainText()
        if not text:
            return
        self.secret_clipboard = text
        QApplication.clipboard().setText(text)
        QTimer.singleShot(30000, lambda: self.clear_clipboard(text))
        self.status.setText("Copied. The current clipboard clears after 30 seconds if unchanged; "
                            "Windows clipboard history or other apps may retain copies.")

    def clear_clipboard(self, text):
        if QApplication.clipboard().text() == text:
            QApplication.clipboard().clear()
        if self.secret_clipboard == text:
            self.secret_clipboard = ""

    def clear_setup(self):
        if self.secret_clipboard:
            self.clear_clipboard(self.secret_clipboard)
        self.setup.clear()
        self.refresh_controls()

    def closeEvent(self, event):
        if self.task is not None:
            self.status.setText("An operation is still finishing. Stop the relay before closing.")
            event.ignore()
            return
        if self.host.running:
            answer = QMessageBox.question(self, "Stop this relay?", "Closing stops phone-to-receiver sync. "
                "Saved pairings remain. Keep this window open for continued sharing. Stop and close?")
            event.ignore()
            if answer == QMessageBox.StandardButton.Yes:
                self.submit(self.host.stop, lambda _: self.close())
            return
        self.clear_setup()
        event.accept()


def main() -> int:
    application = QApplication(sys.argv)
    application.setFont(QFont("Segoe UI", 10))
    try:
        window = RelayWindow()
    except Exception as error:
        QMessageBox.critical(None, "Cannot open Relay Host", str(error))
        return 1
    window.show()
    return application.exec()


if __name__ == "__main__":
    raise SystemExit(main())
