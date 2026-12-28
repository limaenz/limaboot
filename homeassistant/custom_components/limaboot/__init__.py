"""Publish a local read-only snapshot of two configured plugs."""
from datetime import timedelta
import json
from pathlib import Path

from homeassistant.helpers.event import async_track_time_interval


def publish(path, readings):
    staging = path.with_suffix(".tmp")
    staging.write_text(json.dumps(readings), encoding="utf-8")
    staging.chmod(0o644)
    staging.replace(path)


async def async_setup(hass, config):
    mapping = config["limaboot"]
    path = Path(hass.config.path("limaboot.json"))

    async def update(_):
        readings = {}
        for room in ("office", "living_room"):
            relay = hass.states.get(mapping[room]["relay"])
            power = hass.states.get(mapping[room]["power"])
            watts = power and power.attributes.get("unit_of_measurement") == "W"
            readings[room] = {
                "relay": relay.state if relay else "unavailable",
                "watts": power.state if watts else None,
                "updated": power.last_updated.isoformat() if watts else "",
            }
        await hass.async_add_executor_job(publish, path, readings)

    hass.data["limaboot"] = async_track_time_interval(hass, update, timedelta(seconds=15))
    await update(None)
    return True
