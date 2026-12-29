# Gaming on Android

## Set up once

1. Pair Nightjar with Rubylight on Windows. Open the PC in Nightjar so its library is cached. Test Desktop once. On a TV, put the TV in Game mode and run Nightjar full screen on the intended display.
2. In limaboot → Connections, enter the paired PC name exactly. Leave **Launch title** empty for Desktop or enter an exact library title such as Steam Big Picture if your host publishes it. Leave the PC blank to open Nightjar itself.
3. On Android 15 or newer, tap the controller icon and allow **Do Not Disturb** access for limaboot. Return to limaboot and tap **Start gaming**. If you prefer, **Play without silence** skips this access. Earlier Android releases launch Nightjar without changing interruption settings.

## DeX auto-start

Connect the hub, monitor and one or more gamepads. Use extended DeX. A fresh launcher start on the phone can transfer to a single active public presentation display on Android 11 or later when a controller, a Windows connection and a paired name are present. This can show PC status on that display. Use only trusted displays. Active gaming and installation block transfer. For manual placement open limaboot **on the monitor** in a landscape window and keep it in the foreground. Android must expose the display as a secondary presentation display and identify a physical gamepad. A phone in landscape or simple screen mirroring does not qualify.

The automatic path always requests **Desktop**. It checks the Windows service and Rubylight before launch. If Fedora is running, save your work and confirm the switch. If both outlets are off, choose the correct room and confirm power-on. Neither action runs automatically. Once startup is being tracked, **Cancel** stops automatic preparation. Leaving limaboot or changing displays, losing focus or disconnecting the last controller before launch cancels automatic waiting. Stopping gaming returns to the dashboard without immediately launching again.

With one active public presentation display, open Console on the phone and select **Open on connected display**. This moves the dashboard to the monitor. The app requests the current display bounds on Android 11 and later. Earlier versions use the default window bounds. Android, DeX and the client can override placement or restore a previous window. The stream uses the client’s own video settings. A PC that only works by LAN address may still need the manual launcher if its private service is unavailable.

## Play and return

**Start gaming** launches the selected title. **Browse library** opens the paired library without requesting a game. **Play when ready** waits for the Windows stream port before starting. Open limaboot on the intended display first. Android and DeX decide window placement, and Nightjar owns full screen during playback. A controller count describes Android input devices, not the number of players accepted by the host.

The gaming rule requests silence for notifications, calls and repeat callers, suppresses visual interruptions and allows media and alarms. It does not reject calls, disable the SIM, change headset profiles, stop other modes or override emergency alerts. Other active rules can still mute media. No notification reader, accessibility service or background polling is required.

Open the [Nightjar Control Center](https://github.com/RamazanKara/nightjar/blob/v8.1.7/docs/controls.md#the-control-center) with Android Back or press and release **Start + Back + LB + RB** together using the default controller mapping. Choose **Leave** to disconnect. Check the per-game and host exit policies first. If the menu offers **Quit game**, save progress before confirming. Return to limaboot in Recents and tap **Stop gaming**. This removes the limaboot rule, cancels its timeout, restores the dashboard and resumes readings. It never quits a game on Windows or switches the PC off. If you just switch apps, [Nightjar 8.1.7](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/GameBackground.java) can keep an eligible stream for two minutes. Picture in picture or a visible second window can keep it active longer. Use **Return to Nightjar** to bring the client forward.

If the launcher fails, limaboot attempts to remove its rule immediately. Reopening the app checks for an existing session. A six-hour inexact alarm is a fallback for forgotten sessions. Android can delay it, and force-stop can cancel it. After reboot the app requests cleanup. If you revoke access mid-session, turn off **limaboot gaming** in Android's Modes or Do Not Disturb settings, or restore access and reopen limaboot.

## Nightjar starting profile

Configure these in Nightjar once. The launch shortcut does not write client preferences.

- Start with 1080p, 60 fps, SDR, automatic hardware decoding, **Low latency** frame pacing and 15 Mbps on stable local Wi-Fi. Match host frame rate and display refresh. Disable frame generation, recording, picture in picture and persistent overlays for the baseline.
- For a direct USB-C controller, avoid simultaneously pairing the same controller over Bluetooth. Connect your controllers before launch and test each in the game. Use wired audio or HDMI for predictable audio delay. Leave microphone forwarding off unless needed.
- On a variable remote path or a warm phone, try 720p60 at 8 Mbps first. If frame delivery is uneven, compare **Balanced** pacing. Test **Ultra low latency** only on a stable path. For 120 fps, check the encoder, phone, hub and display first. Higher rates can increase power and heat.
- Verify with the same game and scene for 15 minutes on each display. Temporarily enable stream statistics. Compare network loss, decode time, dropped frames and battery drain. Turn statistics off after testing. Stop if Android shows a thermal warning. These are suggested starting values, not measured results.

## Updates

Use the official standalone Nightjar APK. In **Connections**, choose **Enable automatic Nightjar updates**. Allow limaboot as an installation source. For a standalone, single-APK installation with no recorded installer, setup resubmits the installed signed APK to Android without uninstalling it. Confirm the Nightjar update if prompted. Do not use this setup to migrate a store-managed installation.

Android grants installation-source access to the entire limaboot app. Only enable it for a build you trust. To revoke it, disable limaboot under Android Settings → Install unknown apps. The updater only accepts the pinned Nightjar signer and package. A new signing key needs review and a new limaboot build.

- **Checking dependencies…** checks the official GitHub release on an unmetered network. A successful check is cached for 24 hours. GitHub sees the connection IP. No pairing information is sent.
- **Updating dependencies…** prepares the stable APK and verifies its published size, SHA-256 digest, package, signing certificate, version name and increasing version code. Android performs the final installation. **Skip** cancels the pending request before submission and defers preparation for 24 hours.
- A daily Android job can prefetch while charging, idle and on an unmetered network. Android can delay this job. Opening the dashboard also checks for a due update. Installation runs during the app launch flow, outside a limaboot gaming session. A queued DeX launch reuses a successful Rubylight check for up to 15 seconds, then checks again if needed.
- Android 12 and later can accept a [request to update without interaction](https://developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams#setRequireUserAction(int)). Android retains the final decision. When approval is required, limaboot presents the system installer. Failure or cancellation leaves the existing client available.

The updater keeps at most one staged APK for reuse. The next check removes abandoned partial files and mismatched or obsolete packages. Installation success or failure clears the staged APK. No backup copies are created.

Dependabot checks the Gradle project weekly. Review compatibility, run the build and tests, and retest the launch shortcut before accepting updates. Bundled libraries change when a new limaboot APK is built and installed.
