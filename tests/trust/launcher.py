"""CLI launcher and private control pipe. Loopback test source only, no input."""
import json
import os
from pathlib import Path
import re
import select
import socket
import subprocess
import sys
import tempfile
import time

server = Path(sys.argv[1]).resolve(strict=True)
base = [str(server), "--source", "test", "--width", "640", "--height", "480",
        "--fps", "24", "--codec", "h264", "--no-hw", "--no-input",
        "--audio", "none", "--no-discovery", "--bind-address", "127.0.0.1"]


def run(mode, root, valid=True):
    with socket.socket() as test:
        test.bind(("127.0.0.1", 0))
        port = test.getsockname()[1]
    status, output = os.pipe()
    cmd, writer = os.pipe()
    with subprocess.Popen([*base, "--port", str(port), mode, str(root),
                           "--status-fd", str(output), "--control-fd", str(cmd)],
                          pass_fds=(output, cmd), stdin=subprocess.DEVNULL,
                          stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL) as child:
        os.close(output)
        os.close(cmd)
        lines = b""
        limit = time.monotonic() + 12

        def event():
            nonlocal lines
            while b"\n" not in lines:
                assert time.monotonic() < limit, "Timeout waiting for launcher event"
                if not select.select([status], [], [], 0.25)[0]:
                    continue
                block = os.read(status, 4096)
                assert block, "Early server exit"
                lines += block
            raw, lines = lines.split(b"\n", 1)
            assert b"pairing_code" not in raw
            return json.loads(raw)

        try:
            assert event()["state"] == "starting"
            security = event()
            if not valid:
                assert security.get("state") == "error" and child.wait(timeout=3) != 0
                return None
            assert security.get("type") == "trusted_security"
            pin = security["fingerprint"]
            assert re.fullmatch("[a-f0-9]{64}", pin)
            while event().get("state") != "listening":
                pass
            os.write(writer, b"PAIR_LIST\nPAIR_OPEN\nPAIR_CLOSE\n")
            wanted = [("trusted_begin", "clients", 0),
                      ("pairing_window", "open", True),
                      ("pairing_window", "open", False)]
            while wanted:
                msg = event()
                if msg.get("type") == wanted[0][0]:
                    _, key, expected = wanted.pop(0)
                    assert msg[key] == expected
            return pin
        finally:
            os.close(writer)
            if child.poll() is None:
                child.terminate()
                try:
                    assert child.wait(timeout=5) == 0
                except subprocess.TimeoutExpired:
                    child.kill()
                    raise
            os.close(status)


with tempfile.TemporaryDirectory(prefix="metuxa-ipc-") as root:
    store = Path(root) / "devices"
    legacy = subprocess.run([*base, "--remember-devices", str(store), "--validate"],
                            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    assert legacy.returncode != 0 and not store.exists()
    pin = run("--create-device-store", store)
    assert pin == run("--remember-devices", store)
    run("--create-device-store", store, valid=False)
    (store / "identity.p8").unlink()
    run("--remember-devices", store, valid=False)
    assert not (store / "identity.p8").exists()
print("Trusted launcher: private status, list, open/close, restart, no implicit init or key repair passed.")
