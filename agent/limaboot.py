"""Loopback-only service for Tailscale Serve."""
from collections import deque
import hmac
import json
import os
import platform
import secrets
import socket
import subprocess
import time
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from urllib.request import HTTPRedirectHandler, ProxyHandler, Request, build_opener


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


class Plugs:
    def __init__(self, token, port):
        self.token = token
        self.url = f"http://127.0.0.1:{port}/api/"
        self.http = build_opener(ProxyHandler({}), NoRedirect())

    def request(self, path, data=None):
        headers = {"Authorization": "Bearer " + self.token, "Content-Type": "application/json"}
        payload = json.dumps(data).encode() if data is not None else None
        with self.http.open(Request(self.url + path, payload, headers), timeout=3) as result:
            return json.load(result)

    def status(self):
        result = {}
        for room in ("living_room", "office"):
            switch = self.request(f"states/switch.{room}_socket")
            sensor = self.request(f"states/sensor.{room}_power")
            result[room] = {
                "relay": switch["state"],
                "watts": sensor["state"] if sensor["attributes"].get("unit_of_measurement") == "W" else None,
                "updated": sensor["last_updated"],
            }
        return result

    def power_on(self, room):
        if room not in ("living_room", "office"):
            raise ValueError
        readings = self.status()
        if any(item["relay"] != "off" for item in readings.values()):
            raise ValueError
        self.request("services/switch/turn_on", {"entity_id": f"switch.{room}_socket"})


def commands_for(system):
    if system == "fedora":
        if os.geteuid() == 0:
            raise SystemExit("Run BootControl from the Fedora user session.")
        return {
            "shutdown": [str(Path.home() / ".local/bin/workstation-poweroff-fedora")],
            "switch": ["/usr/bin/sudo", "-n", "/usr/local/sbin/bootcontrol", "windows"],
        }
    if system == "windows":
        commands = {"shutdown": [str(Path(os.environ["SystemRoot"]) / "System32/shutdown.exe"), "/s", "/t", "0"]}
        # Use only a trusted executable that performs the full boot transition.
        path = os.getenv("LIMABOOT_BOOTCONTROL")
        if os.environ.get("LIMABOOT_FEDORA_TASK") == "1":
            commands["switch"] = [str(Path(os.environ["SystemRoot"]) / "System32/schtasks.exe"),
                                  "/Run", "/TN", r"\BootControl - Fedora"]
        elif path and Path(path).is_absolute() and Path(path).is_file() and path.lower().endswith(".exe"):
            commands["switch"] = [path, "fedora"]
        return commands
    return {}


def meters(path):
    try:
        source = Path(path)
        if not 0 <= time.time() - source.stat().st_mtime <= 150:
            return {}
        raw = json.loads(source.read_text())
        return {room: {key: raw[room][key] for key in ("energyKwh", "energyUpdated")}
                for room in ("living_room", "office") if raw.get(room)}
    except (AttributeError, OSError, ValueError, KeyError, TypeError):
        return {}


def telemetry(path):
    try:
        source = Path(path)
        if not 0 <= time.time() - source.stat().st_mtime <= 45:
            return None
        raw = json.loads(source.read_text())
        return {room: {key: raw[room][key] for key in ("relay", "watts", "updated")}
                for room in ("living_room", "office")}
    except (OSError, ValueError, KeyError, TypeError):
        return None


CHALLENGE_TTL = 20


class Station:
    def __init__(self, role, commands, plugs=None):
        self.role = role
        self.commands = commands
        self.plugs = plugs
        self.instance = secrets.token_hex(16)
        self.blocked_until = 0
        self.challenges = deque(maxlen=32)

    def status(self):
        result = {"role": self.role, "instance": self.instance, "actions": list(self.commands)}
        if self.plugs:
            result["plugs"] = self.plugs.status()
            result["actions"].append("power_on")
        elif self.role == "fedora" and os.getenv("LIMABOOT_TELEMETRY"):
            readings = telemetry(os.environ["LIMABOOT_TELEMETRY"])
            if readings:
                if os.getenv("LIMABOOT_METERS"):
                    for room, meter in meters(os.environ["LIMABOOT_METERS"]).items():
                        readings[room].update(meter)
                result["plugs"] = readings
        if self.role == "windows":
            try:
                with socket.create_connection(("127.0.0.1", int(os.getenv("LIMABOOT_STREAM_PORT", "47989"))), 1):
                    result["streamPort"] = True
            except OSError:
                result["streamPort"] = False
        now = time.monotonic()
        if now < self.blocked_until:
            result["actions"] = []
        if result["actions"]:
            result["challenge"] = secrets.token_hex(16)
            self.challenges.append((result["challenge"], now + CHALLENGE_TTL))
        return result

    def execute(self, body):
        if body.get("instance") != self.instance or time.monotonic() < self.blocked_until:
            raise ValueError
        # The single-threaded HTTPServer serializes validation and consumption.
        now = time.monotonic()
        if not any(body.get("challenge") == token and now < expiry for token, expiry in self.challenges):
            raise ValueError
        action = body["action"]
        if action not in self.commands and not (action == "power_on" and self.plugs):
            raise ValueError
        # Even a failed or timed-out command might have had side effects.
        self.challenges.clear()
        self.instance = secrets.token_hex(16)
        if action == "power_on" and self.plugs:
            self.blocked_until = time.monotonic() + 10
            self.plugs.power_on(body["room"])
        else:
            self.blocked_until = time.monotonic() + 120
            subprocess.run(self.commands[action], check=True, timeout=20, stdin=subprocess.DEVNULL,
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return {"accepted": True}


class Api(BaseHTTPRequestHandler):
    def reply(self, status, data):
        payload = json.dumps(data).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def handle_request(self):
        login = self.server.login
        identity = self.headers.get_all("Tailscale-User-Login", [])
        auth = self.headers.get_all("Authorization", [])
        if ((login and identity != [login]) or len(auth) != 1 or
                not hmac.compare_digest(auth[0].encode(), self.server.authorization)):
            self.reply(401, {})
            return
        try:
            if self.command == "GET" and self.path == "/status":
                self.reply(200, self.server.station.status())
                return
            if self.command == "POST" and self.path == "/action":
                lengths = self.headers.get_all("Content-Length", [])
                if len(lengths) != 1 or "Transfer-Encoding" in self.headers:
                    raise ValueError
                size = int(lengths[0])
                if not 0 < size <= 512 or self.headers.get_content_type() != "application/json":
                    raise ValueError
                body = json.loads(self.rfile.read(size))
                if not isinstance(body, dict):
                    raise ValueError
                self.reply(202, self.server.station.execute(body))
                return
            self.reply(404, {})
        except (ValueError, TypeError, KeyError):
            self.reply(409, {})
        except (OSError, subprocess.SubprocessError):
            self.reply(502, {})

    def log_message(self, format, *args):
        # Do not log URL query strings or tokens.
        pass

    do_GET = do_POST = handle_request

    def setup(self):
        super().setup()
        self.connection.settimeout(8)


def serve():
    key = os.environ["LIMABOOT_KEY"]
    if not 32 <= len(key) <= 128 or not key.isascii() or not key.isalnum():
        raise SystemExit("Provide a random 32 to 128 character alphanumeric key.")
    plugs = None
    if os.getenv("LIMABOOT_HA_TOKEN"):
        role = "plugs"
        plugs = Plugs(os.environ["LIMABOOT_HA_TOKEN"], int(os.getenv("LIMABOOT_HA_PORT", "18123")))
    elif platform.system() == "Windows":
        role = "windows"
    elif platform.system() == "Linux" and 'ID=fedora' in Path("/etc/os-release").read_text().splitlines():
        role = "fedora"
    else:
        raise SystemExit("Unsupported operating system.")
    commands = commands_for(role) if os.getenv("LIMABOOT_ENABLED") == "1" else {}
    if plugs and os.getenv("LIMABOOT_ENABLED") != "1":
        raise SystemExit("Enable plug control explicitly.")
    with HTTPServer(("127.0.0.1", int(os.getenv("LIMABOOT_PORT", "18789"))), Api) as server:
        server.login = os.getenv("LIMABOOT_LOGIN", "")
        if (commands or plugs) and not server.login:
            raise SystemExit("LIMABOOT_LOGIN is required for power commands.")
        server.authorization = f"Bearer {key}".encode()
        server.station = Station(role, commands, plugs)
        server.serve_forever()


if __name__ == "__main__":
    serve()
