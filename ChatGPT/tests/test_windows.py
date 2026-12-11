import os
from pathlib import Path

import pytest

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
from PySide6.QtWidgets import QApplication
from windows.app import Window, STYLE
from windows.vault import Vault


class FakeVault:
    def load(self): return {}
    def save(self, value): self.value = value


def test_receiver_ui_battery_and_navigation(monkeypatch):
    monkeypatch.setattr(Window, "poll", lambda self: None)
    monkeypatch.setattr(Window, "check_updates", lambda self: None)
    application = QApplication.instance() or QApplication([])
    application.setStyleSheet(STYLE)
    window = Window(FakeVault()); window.timer.stop()
    assert window.stack.count() == 7
    assert window.metrics["Battery"].text() == "—"
    window.events = [{"id": "one", "seq": 1, "kind": "battery", "time": 1000,
                      "body": {"percent": 78, "charging": "Charging", "power_source": "USB"}}]
    window.render()
    assert window.metrics["Battery"].text() == "78%"
    assert window.metrics["Charging"].text() == "Charging"
    window.navigate(3, "Battery")
    assert window.stack.currentIndex() == 3
    window.navigate(0, "Dashboard")
    window.show(); application.processEvents()
    output = Path("dist/test-reports"); output.mkdir(parents=True, exist_ok=True)
    assert window.grab().save(str(output / "windows-ui-smoke.png"))
    window.close(); window.deleteLater(); application.processEvents()


@pytest.mark.skipif(os.name != "nt", reason="DPAPI requires Windows")
def test_dpapi_credentials_are_not_plaintext(tmp_path):
    vault = Vault(tmp_path / "config.dpapi")
    data = {"token": "very-sensitive-test-token", "message": "नमस्कार"}
    vault.save(data)
    assert vault.load() == data
    assert b"very-sensitive-test-token" not in vault.path.read_bytes()
    vault.path.write_bytes(b"corrupt")
    with pytest.raises(Exception): vault.load()
