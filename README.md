# limaboot

An Android remote for a Windows 11 and Fedora dual-boot PC. Check which system is running, switch operating systems, and see power readings from your Tuya plugs. Windows 11 is the normal startup target. Fedora stays dedicated to work and personal use.

<p align="center">
  <img src="docs/portrait.png" width="26%" alt="Fedora controls and outlet readings in portrait">
  &nbsp;
  <img src="docs/landscape.png" width="67%" alt="System controls and power readings side by side in landscape">
</p>

## Get started

1. [Build the app](#build-and-test) and install the [private services](docs/agents.md) on Windows and Fedora. Under **Connections**, enter each Tailscale Serve HTTPS address and its own key. Use the [offline Windows check](docs/agents.md#check-windows-while-fedora-is-offline) while Fedora is down.
2. [Link the outlets](#link-the-outlets) for direct power readings and room selection. Enable power-on after AC restoration in firmware if you want the PC to start when an outlet turns on.
3. For streaming, pair [Nightjar](https://github.com/RamazanKara/nightjar) with Rubylight on Windows. Use the [gaming setup](docs/gaming.md) for one-tap launch, interruption controls and the return flow. Fedora has no gaming controls.

The OLED dashboard stacks controls in portrait and separates system actions and outlets in wide windows. A single reachable system gets its own controls. If both respond, check your addresses. If neither responds, check the phone's VPN and the desktop network. **Connect Tailscale** is offered on compatible phones without an active VPN when the PC is unreachable and startup is unavailable.

## DeX and maintenance

Open limaboot on the landscape external display with one or more USB or Bluetooth gamepads connected. With a paired PC name, an available Windows service and a verified Rubylight response, limaboot requests a full-screen Desktop session on that display. Switching from Fedora and powering on still require confirmation. See [DeX field tests](docs/dex-platform.md), [Samsung DeX setup](docs/dex.md) and [gaming and updates](docs/gaming.md) for operating limits.

For the standalone Android release of Nightjar, choose **Connections → Enable automatic Nightjar updates**. Android may ask you to approve limaboot as an installation source and confirm the first update. See [update behavior and permissions](docs/gaming.md#updates).

## Link the outlets

On Android 10 or later, go to **Connections → Outlets**. Use the user code from Smart Life under **Me → Settings → Account and Security**. Save the temporary QR, then choose **+ → Scan → Album** in Smart Life. Select the newest QR, review the authorization, and return to **Finish pairing**. Choose **Find outlets**, assign a different outlet to each room, then **Link outlets** and **Save and connect**.

This experimental integration uses the [Tuya Device Sharing protocol](https://github.com/tuya/tuya-device-sharing-sdk) with the [Home Assistant authorization flow](https://www.home-assistant.io/integrations/tuya/). The grant can cover the entire account. Only approve a login you initiated. The QR is temporarily visible to gallery apps and may sync. The app removes it on completion, cancellation or expiry while running. Check the gallery if Android kills the app during setup. Credentials are encrypted using Android Keystore. **Unlink outlets** clears local credentials. Revoke access separately in Smart Life.

Routine operation needs internet access to Tuya and powered, connected plugs. No running Home Assistant instance, VPS, Alexa, TriggerCMD or paid developer project is required for this path. Tuya may change access or require reauthorization. Supported outlets report category `cz`, relay `switch_1` and `cur_power` in tenths of a watt.

## Power and shutdown

- **Power on** appears when both outlets report off, no PC responds and no blocking error is present. Confirm the room where the PC is plugged in. The app never cycles a live outlet. Windows 11 remains the GRUB default.
- **Switch** and **Shut down** require confirmation and a fresh service challenge. Confirmations expire after 30 seconds or when leaving the app. While waiting for Windows, **Play when ready** checks Rubylight over the private network before opening Nightjar. Keep the dashboard visible.
- **Shut down** leaves power connected. After an accepted request, **Disconnect outlet** is available only for the same single powered room, originally above 10 W, then at most 5 W during the 30–300 second review window, with the other outlet off, no PC response and no blocking errors. It requires a new check and separate confirmation. **Independently verify full shutdown first.** Sleep, updates, a network failure or an old cloud reading can mislead you. If unsure, leave power connected.

## Energy

The dashboard checks about every 15 seconds while open and idle. **Checked** is the phone's query time. Tuya can return the last reported watts without a measurement timestamp. The kWh estimate integrates adjacent readings while the dashboard is active. It appears after a minute and resets on missing data or gaps over 45 seconds. It is neither a daily meter nor a background history.

The [optional Fedora monitor](docs/agents.md#energy-history) records separate history while Fedora runs. Existing service readings can be displayed when direct pairing is absent. Direct pairing takes precedence.

## Build and test

Use JDK 17, Android SDK 36, and Python 3.10 or later. Set `ANDROID_HOME` or create `android/local.properties`.

```sh
./android/gradlew -p android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
python3 -m unittest discover -s agent -v
```

The debug APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`. Minimum Android version is 8.0. The application ID is unchanged for in-place updates.

## Project status

Experimental version 0.14.0. A Galaxy S25 FE completed Smart Life authorization, linked two outlets and displayed Fedora status and Tuya power readings. Power transitions are covered by mock tests. With 0.12.1 on a Galaxy S25 FE, Android reported one connected gamepad and a 1920 × 1080 DeX window on three consecutive direct launches. Live shutdown, cold start, Windows streaming and controller input during gameplay still need verification with this version.

## Contributing

Use US English, [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/), and [Conventional Branch](https://conventionalbranch.org/) with purpose-based names such as `feat/windows-first-boot` and `fix/plug-status`. Keep credentials and local connection settings out of Git.

Original code is [MIT licensed](LICENSE). The Gradle Wrapper retains its [Apache 2.0 license](android/gradle/LICENSE).
