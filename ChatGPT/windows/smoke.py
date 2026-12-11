"""Opt-in packaged-runtime check: offscreen, temporary profile, no network."""
from pathlib import Path
import json
import os
import tempfile


def run(report: Path) -> int:
    os.environ["QT_QPA_PLATFORM"] = "offscreen"
    from PySide6.QtWidgets import QApplication
    from windows.app import Window, STYLE
    from windows.vault import Vault
    from common.build_info import VERSION

    class OfflineWindow(Window):
        def poll(self):
            pass

        def check_updates(self):
            pass

    application = QApplication.instance() or QApplication([])
    application.setStyle("Fusion")
    application.setStyleSheet(STYLE)
    report.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="kavach-smoke-") as temporary:
        vault = Vault(Path(temporary) / "profile.dpapi")
        sample = {"events": [], "smoke": "encrypted runtime check"}
        vault.save(sample)
        if vault.load() != sample or b"encrypted runtime check" in vault.path.read_bytes():
            raise RuntimeError("Packaged DPAPI round trip failed")
        window = OfflineWindow(vault)
        window.timer.stop()
        window.events = [{"id": "smoke", "seq": 1, "kind": "battery", "time": 1000,
                          "body": {"percent": 78, "charging": "Charging", "power_source": "USB"}}]
        window.render()
        if window.stack.count() != 7 or window.metrics["Battery"].text() != "78%":
            raise RuntimeError("Packaged receiver rendering failed")
        for index, title in enumerate(("Dashboard", "Calls", "SMS", "Battery", "Location", "Devices", "Settings")):
            window.navigate(index, title)
            if window.stack.currentIndex() != index:
                raise RuntimeError("Packaged navigation failed")
        window.navigate(0, "Dashboard")
        window.show()
        application.processEvents()
        if not window.grab().save(str(report.with_suffix(".png"))):
            raise RuntimeError("Packaged receiver screenshot failed")
        window.close()
        window.deleteLater()
        application.processEvents()
    report.write_text(json.dumps({"ok": True, "version": VERSION, "pages": 7,
                                  "dpapi": True, "network": "disabled", "platform": "offscreen"}, indent=2), encoding="utf-8")
    return 0
