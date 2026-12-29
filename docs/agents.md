# Private services

Each service listens on loopback. Use [Tailscale Serve](https://tailscale.com/docs/features/tailscale-serve) for HTTPS inside your tailnet. Restrict access with [grants](https://tailscale.com/docs/reference/examples/grants). Do not expose these ports with Funnel or public port forwarding.

Generate a different key for every service with `python3 -c 'import secrets; print(secrets.token_hex(32))'`. Store it privately. Power commands require a matching Tailscale login and a service key. Tagged clients lack the user identity header. Test from the intended phone first.

## Upgrading from 0.3

Version 0.4 pairs each command with a fresh, single-use challenge. Older apps cannot send actions to the new service. Older services remain visible in the new app with power controls disabled.

On Fedora, run these commands from the project root to replace only the service code. Keep the existing environment file, keys, and Tailscale settings.

```sh
install -m 600 agent/limaboot.py ~/.local/lib/limaboot/limaboot.py.new
mv ~/.local/lib/limaboot/limaboot.py.new ~/.local/lib/limaboot/limaboot.py
systemctl --user restart limaboot.service
systemctl --user is-active limaboot.service
```

Install the Android update with the same application ID and signing key. Verify the system name and plug readings before using a power action. For a read-only check, open the confirmation dialog and cancel it.

The phone discards a pending confirmation after 30 seconds or when the dashboard loses focus. After confirmation, it reads status again and checks the system, service instance, allowed action, and, for a cold start, the room and both relays. The service accepts the new challenge for 20 seconds. Starting a command invalidates all outstanding challenges, even if the command later times out. If the result is uncertain, check the computer before trying again.

## Fedora

Run from the repository root as your desktop user. Create the environment file only once.

```sh
install -d -m 700 ~/.config/limaboot ~/.local/lib/limaboot
mkdir -p ~/.config/systemd/user
install -m 600 agent/limaboot.py ~/.local/lib/limaboot/
install -m 600 agent/limaboot.service ~/.config/systemd/user/
python3 - <<'PY'
import os, secrets
from pathlib import Path
os.umask(0o077)
with (Path.home()/".config/limaboot/fedora.env").open("x") as f:
    print("LIMABOOT_KEY=" + secrets.token_hex(32), file=f)
    print("LIMABOOT_ENABLED=0", file=f)
PY
systemctl --user daemon-reload
systemctl --user enable --now limaboot.service
tailscale serve status
```

Set `LIMABOOT_LOGIN` to your exact Tailscale login in the private environment file. Restart the user service after edits. If 8443 is free, run the following command.

```sh
tailscale serve --bg --https=8443 http://127.0.0.1:18789
```

In **Connections → Fedora**, enter the HTTPS URL and key. Tap **Save and connect**. The service starts with the graphical session.

Before setting `LIMABOOT_ENABLED=1`, verify both local commands in `commands_for`. The Fedora integration expects an existing shutdown script at `~/.local/bin/workstation-poweroff-fedora` and a fixed, noninteractive sudo rule for `/usr/local/sbin/bootcontrol windows`. These machine-specific helpers are external. Never grant unrestricted sudo. The switch requests one restart without changing the GRUB default.

To disable the service, run `systemctl --user disable --now limaboot.service` and remove only its own Serve publication with `tailscale serve --https=8443 off`.

## Windows 11

### Check Windows while Fedora is offline

On a dual-boot PC, a session hosted on Fedora stops during a Windows boot. Keep a copy of the [offline instructions](../agent/START-HERE.txt) and [Windows check](../agent/check-windows.cmd) on your phone or download the repository on Windows. Extract the files and run `check-windows.cmd` as your normal user. It only writes a timestamped JSON report next to the script. Transfer the report back by phone. Do not transfer pairing credentials.

Report format 2 checks local listeners on both 47989 and 48989. Match the result to the configured streaming port. Neither listener proves a remote connection. The check uses Windows PowerShell. It reports local prerequisites and possible conflicts without testing a stream or changing settings. The PowerShell payload can be tested with `pwsh -NoProfile -File agent/test-windows-check.ps1` using simulated Tailscale and Python output. A live Windows run is still required to verify the batch wrapper and the actual machine.

### Optional dual-boot installer for Windows x64

This option requires a pre-existing, trusted **BootControl - Fedora** scheduled task in the root task folder. It must start the local BootControl PowerShell script with the Fedora target. The installer checks its action and uses the existing task without modifying it. Check that your desktop user can start it. Task submission alone cannot prove that the next boot succeeded.

Place the official [Python 3.13.17 embeddable package for Windows x64](https://www.python.org/downloads/release/python-31317/) next to the scripts as `python-3.13.17-embed-amd64.zip`. Leave the archive intact. Run `setup-dual-boot.cmd` as the regular desktop user. This verifies the pinned SHA-256 and installs an isolated runtime. When all execution policy scopes are undefined, the wrapper selects RemoteSigned for these processes only. It does not change system or user policy. Do not bypass a policy block.

The wrapper selects `-PortablePython -EnablePower -UseFedoraTask` and then runs pairing privately. It enables both shutdown and switching. For a read-only installation, use the commands below with `-PortablePython` on the Install command if needed. Keep pairing output off shared screens.

### Install at sign-in

The [Windows installer](../agent/windows.ps1) requires PowerShell, Python 3.10+ with the py launcher, and a signed-in Tailscale client. Run it from the project root as the Windows desktop user. Use a private terminal for pairing.

```powershell
.\agent\windows.ps1 -Mode Install
.\agent\windows.ps1 -Mode Pair
```

The default installation is read-only. To enable shutdown, add `-EnablePower` when installing. Add `-BootControl` only with a verified absolute path to the local executable described below. The script creates a limited interactive task for the current user, protects the key with Windows DPAPI, checks the loopback service, and publishes the private endpoint. It starts at user sign-in. Tailscale unattended mode alone does not start the task before sign-in.

To remove the task and its configuration, run `.\agent\windows.ps1 -Mode Uninstall`. Inspect any existing Serve configuration first. Windows setup still needs to be tested on the target OS.

### Foreground test without installation

Use a separate key and a separate Tailscale device. From PowerShell in the project root, start in read-only mode.

```powershell
$env:LIMABOOT_KEY = Read-Host "Windows service key"
$env:LIMABOOT_LOGIN = Read-Host "Tailscale login"
$env:LIMABOOT_ENABLED = "0"
py -3 -I agent/limaboot.py
```

Run the same Serve command on Windows after checking the port. Add its own URL under **Connections → Windows 11**. Check [unattended mode](https://tailscale.com/docs/how-to/run-unattended) if Tailscale must be available before sign-in. The local Rubylight port defaults to 47989 and can be changed with `LIMABOOT_STREAM_PORT`. An open port does not prove a successful video handshake.

In active mode the shutdown command is `shutdown.exe /s /t 0`. As an alternative to the fixed scheduled task, switching to Fedora requires a trusted local executable in `LIMABOOT_BOOTCONTROL` that accepts the argument `fedora` and performs the complete transition.

## Read-only telemetry on Fedora

Copy [the component](../homeassistant/custom_components/limaboot) into the Home Assistant config directory under `custom_components/limaboot`. Configure [Tuya](https://www.home-assistant.io/integrations/tuya/) first. Add the following section to `configuration.yaml`, replacing each example with the corresponding existing entity ID.

```yaml
limaboot:
  living_room:
    relay: switch.living_room_socket
    power: sensor.living_room_power
  office:
    relay: switch.office_socket
    power: sensor.office_power
```

Restart Home Assistant. Keep the configuration directory private. The component writes only relay state, watts and the reported update time to `limaboot.json` every 15 seconds. Set `LIMABOOT_TELEMETRY` to its absolute path in the Fedora service environment and restart the service. Snapshots older than 45 seconds are ignored. Sensor values may be older than the export. Always check the displayed timestamp.

## Energy history

The optional Fedora timer reads the local Home Assistant Recorder SQLite database in read-only mode. It writes a rolling seven-day CSV of available state changes to `~/.local/share/limaboot/energy.csv` every minute. The meter value in kWh is a raw sensor counter. It can reset and is not a daily total. A missing sample is never treated as zero. The export only covers periods recorded by Home Assistant. When the PC runs another OS or is off, this local setup cannot record new samples.

For the default layout, place the database under `~/.local/share/limaboot/homeassistant/home-assistant_v2.db`. Set `LIMABOOT_OFFICE` and `LIMABOOT_LIVING_ROOM` in a private `~/.config/limaboot/meters.env` file to the corresponding sensor name stems. For example, use `office` for `sensor.office_power`, `sensor.office_total_energy`, `sensor.office_voltage` and `sensor.office_current`. Add `LIMABOOT_METERS` with the absolute path of `~/.local/share/limaboot/meters.json` to the existing Fedora service environment.

```sh
install -m 600 agent/energy.py agent/limaboot.py ~/.local/lib/limaboot/
install -m 600 agent/limaboot-energy.service agent/limaboot-energy.timer ~/.config/systemd/user/
systemctl --user daemon-reload
systemctl --user enable --now limaboot-energy.timer
systemctl --user restart limaboot.service
```

## Optional independent plug service

The [direct Android integration](../README.md#link-the-outlets) needs no independent host. The following alternative uses a separate Home Assistant host for service-managed power-on and readings while the desktop is off. Configure a separate instance with its own `LIMABOOT_KEY`, `LIMABOOT_LOGIN`, `LIMABOOT_PORT`, local HTTP port `LIMABOOT_HA_PORT` (default 18123), `LIMABOOT_HA_TOKEN` and `LIMABOOT_ENABLED=1`. Keep the Home Assistant token on that host. The standalone service expects the four example entity IDs above. Publish the new port privately. Existing **Smart plugs** profiles remain editable. New installations use direct pairing.

The independent service controls offer power-on only when both plugs report off and no PC answers. The service checks both relays again before sending a single turn-on command. Test with an unloaded plug before connecting a computer.
