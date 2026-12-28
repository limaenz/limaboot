# limaboot

An Android remote for a Windows 11 and Fedora dual-boot PC. Check which system is running, switch operating systems, and see power readings from your Tuya plugs. Windows 11 is the normal startup target. Fedora stays dedicated to work and personal use.

<p align="center">
  <img src="docs/portrait.png" width="26%" alt="limaboot in portrait with the Nightjar and Smart Life shortcuts">
  &nbsp;
  <img src="docs/landscape.png" width="67%" alt="limaboot in landscape with status on the left and shortcuts on the right">
</p>

## Get started

1. Install the [Android app](#build-and-test). Manual mode works without a personal server, Alexa, or TriggerCMD.
2. Set up [Tap-to-Run](#tap-to-run) to turn on the plug where the PC is connected. The firmware must support powering on when electricity returns.
3. In **Connections**, enter the PC name paired with [Nightjar](https://github.com/RamazanKara/nightjar) to open its Desktop session. Leave it blank to open the library.
4. Add the [optional services](docs/agents.md) to monitor the PC, request a restart or shutdown, and display plug readings. The Android client uses private HTTPS through Tailscale.

For a dual-boot setup, start with the [offline Windows check](docs/agents.md#check-windows-while-fedora-is-offline). It works while the Fedora service is down.

## Tap-to-Run

1. In Smart Life, create a manual Tap-to-Run scene for each room. Choose one plug and set **Switch 1** to **ON**. Use distinct names. Avoid OFF, reverse, toggle, and timers.
2. In limaboot, open **Tap-to-Run → Add scene widget**. Allow this widget when Android asks. Permanent permission is unnecessary. Give Smart Life a moment to populate the list.
3. Check the room before tapping a scene. Smart Life executes it immediately. If the widget is unavailable, open Smart Life directly. Removing the widget leaves your scenes intact.

The [Android widget host](https://developer.android.com/develop/ui/views/appwidgets/host) displays the provider's own controls. Smart Life handles authentication, styling, scene selection, and execution. The widget may show other scenes from your account. It does not use the limaboot service or its confirmation dialog. Review your scenes in Smart Life before using them.

This path needs a signed-in Smart Life app with a compatible scene widget and connectivity to your plugs. It needs no desktop service or VPS. An ON command does not restart a computer whose plug is already on. Never disconnect power on the basis of a timeout or an old reading.

## After shutdown

A shutdown request leaves the relay powered. The phone shows **Shutdown check** with the last powered room if only one plug was on. **Check Smart Life** opens the provider app for a manual check. If a computer is still responding, an update is in progress, or the outcome is uncertain, leave power connected.

An optional Smart Life automation can send a **Message Center** alert when power drops below a threshold. Choose the threshold after measuring your own desktop. A low reading can also mean sleep or a restart. Only switch off the correct outlet manually after independently verifying full shutdown. Never use a timer, an unreachable host, or low wattage alone to cut power.

## How it works

- **Windows 11** is the default in GRUB. The app can wait for the Windows service and the local Rubylight port before launching Nightjar. Nightjar handles the connection and streaming.
- **Fedora** hides gaming shortcuts. Switching systems or shutting down requires a confirmation and a fresh status check. No gaming software runs on Fedora.
- **Power** stays separate from system shutdown. The service cannot turn a plug off. An unreachable PC might still be running.
- **Tuya** readings come from Home Assistant. When Home Assistant runs on the same computer, the readings are only available while that system is running. Tap-to-Run works independently of those readings.

### Energy across boots

Use **Energy in Smart Life** to launch Smart Life. Tap the room’s plug name, then **Electric**. On supported metering plugs this shows current power (W), today’s energy (kWh), and usage history even while Windows is running or the PC is off. Keep the plug powered and connected. The shortcut does not switch the relay.

The optional [Fedora energy monitor](docs/agents.md#energy-history) records power, energy, voltage, and current. The **Home Assistant** value in limaboot is a sensor counter with its own timestamp, not today's total. Its seven-day CSV has gaps while Fedora is offline. Do not add that counter to the daily value in Smart Life.

The dashboard checks configured services every 15 seconds while it is open and idle. **Checked** shows when the phone completed its check. Each watt reading carries the Home Assistant timestamp. **Last report** flags values at least five minutes old. An unchanged reading can be older even if the plug is online.

Service power confirmations expire after 30 seconds or when the app leaves the foreground. Update the Android app and the [service](docs/agents.md#upgrading-from-03) together to enable controls.

The OLED interface uses the [Vantablack palette](https://omarchytheme.com/themes/vantablack/), translucent panels, and a waveform drawn in Jetpack Compose. The layout adapts to window size and uses independent scrolling in wide windows.

## Build and test

Use JDK 17, Android SDK 36, and Python 3.10 or later. Set `ANDROID_HOME` or create `android/local.properties`.

```sh
./android/gradlew -p android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
python3 -m unittest discover -s agent -v
```

The debug APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`. Minimum Android version is 8.0. The application ID is unchanged for in-place updates.

## Project status

Experimental version 0.7.1. Portrait and landscape were checked on a Galaxy S25 FE. Fedora status and both Tuya relay states were verified on the phone. A Smart Life scene turned on an unloaded test plug from inside limaboot. A cold start with the PC connected, live dual-boot transitions, a full Windows stream, and external controllers on DeX still need hardware verification.

## Contributing

Use US English, [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/), and [Conventional Branch](https://conventionalbranch.org/) with purpose-based names such as `feat/windows-first-boot` and `fix/plug-status`. Keep credentials and local connection settings out of Git.

Original code is [MIT licensed](LICENSE). The Gradle Wrapper retains its [Apache 2.0 license](android/gradle/LICENSE).
