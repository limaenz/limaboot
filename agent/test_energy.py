import csv
import os
from pathlib import Path
import sqlite3
import tempfile
import unittest

from energy import export
from limaboot import meters


class EnergyTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name)
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.executescript("""
            CREATE TABLE states_meta(metadata_id, entity_id);
            CREATE TABLE states(state_id INTEGER PRIMARY KEY, metadata_id, attributes_id, last_updated_ts, state);
            CREATE TABLE state_attributes(attributes_id, shared_attrs);
            INSERT INTO states_meta VALUES (1,'sensor.test_total_energy'),(2,'sensor.test_power');
            INSERT INTO state_attributes VALUES (1,'{"unit_of_measurement":"kWh"}'),(2,'{"unit_of_measurement":"W"}');
            INSERT INTO states VALUES (1,1,1,1,'3'),(2,1,1,999998,'0.154'),(3,2,2,999999,'121.5');
        """)

    def run_export(self):
        export(self.db, self.folder, {"office": "test"}, 1000000)
        return meters(self.folder / "meters.json")

    def test_separate_units_and_rolling_export(self):
        self.run_export()
        self.assertEqual(self.run_export()["office"]["energyKwh"], 0.154)
        with (self.folder / "energy.csv").open() as source:
            rows = list(csv.DictReader(source))
        self.assertEqual([(r["unit"], r["value"]) for r in rows], [("W", "121.5"), ("kWh", "0.154")])
        os.utime(self.folder / "meters.json", (1, 1))
        self.assertEqual(meters(self.folder / "meters.json"), {})

    def test_missing_or_wrong_units_do_not_reuse_the_old_meter(self):
        for state, attr in (("nan", 1), ("unavailable", 1), ("-1", 1), ("11", 2)):
            self.db.execute("INSERT INTO states VALUES (NULL,1,?,1000000,?)", (attr, state))
            self.assertEqual(self.run_export(), {})
