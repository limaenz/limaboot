"""Ephemeral HTTP fixture for the JVM client. All side effects are in memory."""
import os
import secrets
import sys
from http.server import HTTPServer
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "agent"))
from limaboot import Api, Station


class Rooms:
    def __init__(self):
        self.active = None

    def status(self):
        return {room: dict(relay="on" if room == self.active else "off", watts=0, updated="")
                for room in ("office", "living_room")}

    def power_on(self, room):
        if self.active or room not in self.status():
            raise ValueError
        self.active = room
        print("power_on", room, flush=True)


def simulate(args, **kwargs):
    if args not in (["switch"], ["shutdown"]):
        raise AssertionError(args)
    print(*args, flush=True)


with HTTPServer(("127.0.0.1", 0), Api) as server, patch.dict(os.environ, {}, clear=True), \
        patch("limaboot.subprocess.run", simulate), patch("limaboot.socket.create_connection"):
    key = secrets.token_hex(20)
    server.authorization = f"Bearer {key}".encode()
    server.login = ""
    role = sys.argv[1]
    server.station = Station(role, {} if role == "plugs" else {"shutdown": ["shutdown"], "switch": ["switch"]},
                             Rooms() if role == "plugs" else None)
    print(server.server_port, key, flush=True)
    server.serve_forever()
