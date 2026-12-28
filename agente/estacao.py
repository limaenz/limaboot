"""Serviço local para Tailscale Serve. Configuração somente no host."""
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


class Tomadas:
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
        for room in ("sala", "escritorio"):
            switch = self.request(f"states/switch.tomada_{room}_socket")
            sensor = self.request(f"states/sensor.tomada_{room}_power")
            result[room] = {
                "relay": switch["state"],
                "watts": sensor["state"] if sensor["attributes"].get("unit_of_measurement") == "W" else None,
                "updated": sensor["last_updated"],
            }
        return result

    def power_on(self, room):
        if room not in ("sala", "escritorio"):
            raise ValueError
        readings = self.status()
        if any(item["relay"] != "off" for item in readings.values()):
            raise ValueError
        self.request("services/switch/turn_on", {"entity_id": f"switch.tomada_{room}_socket"})


def commands_for(system):
    if system == "fedora":
        if os.geteuid() == 0:
            raise SystemExit("Use a sessão pessoal do Fedora para o BootControl.")
        return {
            "shutdown": [str(Path.home() / ".local/bin/workstation-poweroff-fedora")],
            "switch": ["/usr/bin/sudo", "-n", "/usr/local/sbin/bootcontrol", "windows"],
        }
    if system == "windows":
        commands = {"shutdown": [str(Path(os.environ["SystemRoot"]) / "System32/shutdown.exe"), "/s", "/t", "0"]}
        # Usar exclusivamente o executável local que já faz a troca completa.
        path = os.getenv("ESTACAO_BOOTCONTROL")
        if path and Path(path).is_absolute() and Path(path).is_file() and path.lower().endswith(".exe"):
            commands["switch"] = [path, "fedora"]
        return commands
    return {}


class Station:
    def __init__(self, role, commands, plugs=None):
        self.role = role
        self.commands = commands
        self.plugs = plugs
        self.instance = secrets.token_hex(16)
        self.blocked_until = 0

    def status(self):
        result = {"role": self.role, "instance": self.instance, "actions": list(self.commands)}
        if self.plugs:
            result["plugs"] = self.plugs.status()
            result["actions"].append("power_on")
        if self.role == "windows":
            try:
                with socket.create_connection(("127.0.0.1", int(os.getenv("ESTACAO_PORTA_HOST", "47989"))), 1):
                    result["streamPort"] = True
            except OSError:
                result["streamPort"] = False
        if time.monotonic() < self.blocked_until:
            result["actions"] = []
        return result

    def execute(self, body):
        if body.get("instance") != self.instance or time.monotonic() < self.blocked_until:
            raise ValueError
        action = body["action"]
        if action == "power_on" and self.plugs:
            self.blocked_until = time.monotonic() + 10
            self.plugs.power_on(body["room"])
        elif action in self.commands:
            self.blocked_until = time.monotonic() + 120
            subprocess.run(self.commands[action], check=True, timeout=20, stdin=subprocess.DEVNULL,
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        else:
            raise ValueError
        self.instance = secrets.token_hex(16)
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
        if not hmac.compare_digest(self.headers.get("Authorization", "").encode(), self.server.authorization):
            self.reply(401, {})
            return
        try:
            if self.command == "GET" and self.path == "/status":
                self.reply(200, self.server.station.status())
                return
            if self.command == "POST" and self.path == "/action":
                size = int(self.headers.get("Content-Length", "0"))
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

    do_GET = do_POST = handle_request

    def setup(self):
        super().setup()
        self.connection.settimeout(8)


def serve():
    key = os.environ["ESTACAO_KEY"]
    if not 32 <= len(key) <= 128 or not key.isascii() or not key.isalnum():
        raise SystemExit("Use uma chave aleatória alfanumérica de 32 a 128 caracteres.")
    plugs = None
    if os.getenv("ESTACAO_HA_TOKEN"):
        role = "tomadas"
        plugs = Tomadas(os.environ["ESTACAO_HA_TOKEN"], int(os.getenv("ESTACAO_HA_PORT", "18123")))
    elif platform.system() == "Windows":
        role = "windows"
    elif platform.system() == "Linux" and 'ID=fedora' in Path("/etc/os-release").read_text().splitlines():
        role = "fedora"
    else:
        raise SystemExit("Sistema incompatível.")
    commands = commands_for(role) if os.getenv("ESTACAO_ATIVAR") == "1" else {}
    if plugs and os.getenv("ESTACAO_ATIVAR") != "1":
        raise SystemExit("Ative o controle de tomadas explicitamente.")
    with HTTPServer(("127.0.0.1", int(os.getenv("ESTACAO_PORT", "18789"))), Api) as server:
        server.authorization = f"Bearer {key}".encode()
        server.station = Station(role, commands, plugs)
        server.serve_forever()


if __name__ == "__main__":
    serve()
