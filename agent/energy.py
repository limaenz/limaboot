"""Read the two configured Home Assistant meters without changing Recorder."""
import csv
from datetime import datetime, timezone
import json
import math
import os
from pathlib import Path
import sqlite3
import time

UNITS = {"power": "W", "total_energy": "kWh", "voltage": "V", "current": "A"}


def export(db, folder, devices, now):
    latest = {}
    staging = folder / "energy.csv.tmp"
    with staging.open("w", newline="", encoding="utf-8") as out:
        writer = csv.writer(out)
        writer.writerow(("reported_utc", "room", "metric", "value", "unit", "status"))
        for room, device in devices.items():
            for metric, unit in UNITS.items():
                rows = db.execute("""
                    SELECT s.last_updated_ts, s.state, json_extract(a.shared_attrs, '$.unit_of_measurement')
                    FROM states_meta m JOIN states s USING(metadata_id)
                    LEFT JOIN state_attributes a USING(attributes_id)
                    WHERE m.entity_id=? AND s.last_updated_ts BETWEEN ? AND ?
                    ORDER BY s.last_updated_ts, s.state_id
                """, (f"sensor.{device}_{metric}", now - 7 * 86400, now))
                for ts, raw, measured_unit in rows:
                    stamp = datetime.fromtimestamp(ts, timezone.utc).isoformat()
                    try:
                        value = float(raw)
                    except (TypeError, ValueError):
                        value = None
                    valid = measured_unit == unit and value is not None and math.isfinite(value) and value >= 0
                    writer.writerow((stamp, room, metric, value if valid else "", unit,
                                     "reported" if valid else "unavailable"))
                    if metric == "total_energy":
                        latest[room] = {"energyKwh": value, "energyUpdated": stamp} if valid else {}
    staging.replace(folder / "energy.csv")
    meter = folder / "meters.json.tmp"
    meter.write_text(json.dumps(latest), encoding="utf-8")
    meter.replace(folder / "meters.json")


if __name__ == "__main__":
    os.umask(0o077)
    root = Path.home() / ".local/share/limaboot"
    devices = {name: os.environ["LIMABOOT_" + name.upper()] for name in ("office", "living_room")}
    path = root / "homeassistant/home-assistant_v2.db"
    with sqlite3.connect(path.as_uri() + "?mode=ro", uri=True, timeout=2) as db:
        export(db, root, devices, time.time())
