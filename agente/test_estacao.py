import json
import secrets
import threading
import unittest
from http.server import HTTPServer
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from estacao import Api, Station, Tomadas, commands_for


class TestService(unittest.TestCase):
    def setUp(self):
        self.key = secrets.token_hex(24)
        self.server = HTTPServer(("127.0.0.1", 0), Api)
        with patch("estacao.os.geteuid", return_value=1000, create=True):
            self.server.station = Station("fedora", commands_for("fedora"))
        self.server.authorization = ("Bearer " + self.key).encode()
        thread = threading.Thread(target=self.server.serve_forever, args=(0.02,), daemon=True)
        thread.start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)

    def call(self, body=None, key=None):
        path = "/status" if body is None else "/action"
        url = f"http://127.0.0.1:{self.server.server_port}{path}"
        headers = {"Authorization": "Bearer " + (key or self.key), "Content-Type": "application/json"}
        request = Request(url, None if body is None else json.dumps(body).encode(), headers)
        try:
            with urlopen(request, timeout=2) as response:
                return response.status, json.load(response)
        except HTTPError as error:
            error.close()
            return error.code, {}

    def test_no_key_or_unknown_action(self):
        self.assertEqual(self.call(key="invalid")[0], 401)
        self.assertEqual(self.call({"action": "other", "instance": self.call()[1]["instance"]})[0], 409)

    @patch("estacao.subprocess.run")
    def test_switch_once(self, run):
        body = {"action": "switch", "instance": self.call()[1]["instance"]}
        self.assertEqual(self.call(body)[0], 202)
        self.assertEqual(self.call(body)[0], 409)
        self.assertEqual(run.call_count, 1)
        self.assertEqual(run.call_args.args[0], ["/usr/bin/sudo", "-n", "/usr/local/sbin/bootcontrol", "windows"])

    def test_power_only_selected_room(self):
        plugs = Tomadas("simulado", 0)
        self.server.station = Station("tomadas", {}, plugs)
        for relay in ("on", "unavailable", "off"):
            self.server.station = Station("tomadas", {}, plugs)
            def result(path, data=None):
                if path.startswith("services/"):
                    return []
                value = relay if "escritorio" in path else "off"
                if "sensor." in path:
                    return {"state": "0", "attributes": {"unit_of_measurement": "W"}, "last_updated": "2026-12-28T18:00:00Z"}
                return {"state": value}
            with patch.object(plugs, "request", side_effect=result) as request:
                body = {"action": "power_on", "room": "sala", "instance": self.call()[1]["instance"]}
                self.assertEqual(self.call(body)[0], 202 if relay == "off" else 409)
                writes = [item.args for item in request.call_args_list if item.args[0].startswith("services/")]
                expected = [("services/switch/turn_on", {"entity_id": "switch.tomada_sala_socket"})]
                self.assertEqual(writes, expected if relay == "off" else [])

    def test_no_relay_cut_or_arbitrary_entity(self):
        plugs = Tomadas("simulado", 0)
        self.server.station = Station("tomadas", {}, plugs)
        for action in ("power_on", "power_off", "shutdown"):
            self.assertEqual(self.call({"action": action, "room": "outro", "instance": self.server.station.instance})[0], 409)

    @patch.dict("os.environ", {"SystemRoot": "C:/Windows"}, clear=True)
    def test_unconfigured_windows(self):
        commands = commands_for("windows")
        self.assertNotIn("switch", commands)
        self.assertEqual(commands["shutdown"][1:], ["/s", "/t", "0"])


if __name__ == "__main__":
    unittest.main()
