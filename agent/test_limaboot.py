import json
import secrets
import subprocess
import threading
import unittest
from http.server import HTTPServer
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from limaboot import Api, Station, Plugs, commands_for


class TestService(unittest.TestCase):
    def setUp(self):
        self.key = secrets.token_hex(24)
        self.server = HTTPServer(("127.0.0.1", 0), Api)
        with patch("limaboot.os.geteuid", return_value=1000, create=True):
            self.server.station = Station("fedora", commands_for("fedora"))
        self.server.login = ""
        self.server.authorization = ("Bearer " + self.key).encode()
        thread = threading.Thread(target=self.server.serve_forever, args=(0.02,), daemon=True)
        thread.start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)

    def call(self, body=None, key=None, login=None):
        path = "/status" if body is None else "/action"
        url = f"http://127.0.0.1:{self.server.server_port}{path}"
        headers = {"Authorization": "Bearer " + (key or self.key), "Content-Type": "application/json"}
        if login:
            headers["Tailscale-User-Login"] = login
        request = Request(url, None if body is None else json.dumps(body).encode(), headers)
        try:
            with urlopen(request, timeout=2) as response:
                return response.status, json.load(response)
        except HTTPError as error:
            error.close()
            return error.code, {}

    def action(self, name, **fields):
        status = self.call()[1]
        return dict(action=name, instance=status["instance"], challenge=status["challenge"], **fields)

    def test_login_and_key_are_both_required(self):
        self.server.login = "owner@example.org"
        self.assertEqual(self.call()[0], 401)
        self.assertEqual(self.call(login="other@example.org")[0], 401)
        self.assertEqual(self.call(key="invalid", login=self.server.login)[0], 401)
        self.assertEqual(self.call(login=self.server.login)[0], 200)

    def test_stale_telemetry_does_not_enable_power(self):
        import tempfile
        import os
        with tempfile.NamedTemporaryFile(mode="w") as tmp:
            reading = {"relay": "off", "watts": "0", "updated": ""}
            json.dump({"living_room": reading, "office": reading}, tmp)
            tmp.flush()
            with patch.dict(os.environ, {"LIMABOOT_TELEMETRY": tmp.name}):
                data = self.call()[1]
                self.assertIn("plugs", data)
                self.assertNotIn("power_on", data["actions"])
                os.utime(tmp.name, (0, 0))
                self.assertNotIn("plugs", self.call()[1])

    def test_no_key_or_unknown_action(self):
        self.assertEqual(self.call(key="invalid")[0], 401)
        self.assertEqual(self.call(self.action("other"))[0], 409)

    @patch("limaboot.subprocess.run")
    def test_switch_once(self, run):
        body = self.action("switch")
        self.assertEqual(self.call(body)[0], 202)
        self.assertEqual(self.call(body)[0], 409)
        self.assertEqual(run.call_count, 1)
        self.assertEqual(run.call_args.args[0], ["/usr/bin/sudo", "-n", "/usr/local/sbin/bootcontrol", "windows"])

    @patch("limaboot.subprocess.run")
    def test_challenge_required_and_expires(self, run):
        with patch("limaboot.time.monotonic", return_value=500):
            body = self.action("shutdown")
            self.assertEqual(self.call(dict(body, challenge=None))[0], 409)
            self.assertEqual(self.call(dict(body, instance="old"))[0], 409)
        with patch("limaboot.time.monotonic", return_value=520):
            self.assertEqual(self.call(body)[0], 409)
        run.assert_not_called()

    @patch("limaboot.subprocess.run")
    def test_multiple_reads_and_restart(self, run):
        first, second = self.action("shutdown"), self.action("shutdown")
        self.assertNotEqual(first["challenge"], second["challenge"])
        self.assertEqual(self.call(first)[0], 202)
        self.assertNotIn("challenge", self.call()[1])
        self.server.station.blocked_until = 0
        self.assertEqual(self.call(second)[0], 409)
        self.assertEqual(run.call_count, 1)

    @patch("limaboot.subprocess.run", side_effect=subprocess.TimeoutExpired("mock", 20))
    def test_unknown_command_outcome_invalidates_all_requests(self, run):
        first, second = self.action("shutdown"), self.action("switch")
        self.assertEqual(self.call(first)[0], 502)
        self.assertEqual(self.call()[1]["actions"], [])
        self.server.station.blocked_until = 0
        self.assertEqual(self.call(first)[0], 409)
        self.assertEqual(self.call(second)[0], 409)
        self.assertEqual(run.call_count, 1)

    def test_read_only_service_never_issues_challenges(self):
        self.server.station = Station("fedora", {})
        status = self.call()[1]
        self.assertNotIn("challenge", status)
        self.assertEqual(status["actions"], [])

    def test_power_only_selected_room(self):
        plugs = Plugs("simulated", 0)
        self.server.station = Station("plugs", {}, plugs)
        for relay in ("on", "unavailable", "off"):
            self.server.station = Station("plugs", {}, plugs)
            def result(path, data=None):
                if path.startswith("services/"):
                    return []
                value = relay if "office" in path else "off"
                if "sensor." in path:
                    return {"state": "0", "attributes": {"unit_of_measurement": "W"}, "last_updated": "2026-12-28T18:00:00Z"}
                return {"state": value}
            with patch.object(plugs, "request", side_effect=result) as request:
                body = self.action("power_on", room="living_room")
                self.assertEqual(self.call(body)[0], 202 if relay == "off" else 409)
                writes = [item.args for item in request.call_args_list if item.args[0].startswith("services/")]
                expected = [("services/switch/turn_on", {"entity_id": "switch.living_room_socket"})]
                self.assertEqual(writes, expected if relay == "off" else [])

    def test_no_relay_cut_or_arbitrary_entity(self):
        plugs = Plugs("simulated", 0)
        for action in ("power_on", "power_off", "shutdown"):
            self.server.station = Station("plugs", {}, plugs)
            with patch.object(plugs, "status", return_value={}), patch.object(plugs, "request") as request:
                self.assertEqual(self.call(self.action(action, room="unknown"))[0], 409)
                request.assert_not_called()

    @patch.dict("os.environ", {"SystemRoot": "C:/Windows", "LIMABOOT_FEDORA_TASK": "1"}, clear=True)
    @patch("limaboot.subprocess.run")
    def test_windows_task_is_fixed(self, run):
        self.server.station = Station("windows", commands_for("windows"))
        with patch("limaboot.socket.create_connection", side_effect=OSError):
            body = dict(self.server.station.status(), action="switch", task="other")
        self.assertEqual(self.call(body)[0], 202)
        self.assertEqual(run.call_args.args[0][1:], ["/Run", "/TN", r"\BootControl - Fedora"])
        self.assertTrue(run.call_args.args[0][0].endswith("schtasks.exe"))

    @patch.dict("os.environ", {"SystemRoot": "C:/Windows"}, clear=True)
    def test_unconfigured_windows(self):
        commands = commands_for("windows")
        self.assertNotIn("switch", commands)
        self.assertEqual(commands["shutdown"][1:], ["/s", "/t", "0"])


if __name__ == "__main__":
    unittest.main()
