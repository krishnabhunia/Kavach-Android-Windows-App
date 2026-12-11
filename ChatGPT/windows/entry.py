"""Packaged entry point: receiver by default, explicit local relay hosting otherwise."""
from pathlib import Path
import sys


def main() -> int:
    if len(sys.argv) == 2 and sys.argv[1] == "--host-relay":
        from windows.relay_ui import main as host_main
        return host_main()
    if len(sys.argv) == 3 and sys.argv[1] == "--smoke-relay":
        from windows.relay_smoke import run
        return run(Path(sys.argv[2]))
    from windows.app import main as receiver_main
    return receiver_main()


if __name__ == "__main__":
    raise SystemExit(main())
