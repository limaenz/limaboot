# Gaming on Android

## Set up once

1. Pair Nightjar with Rubylight on Windows. Open the PC in Nightjar so its library is cached. Test Desktop once. On a TV, put the TV in Game mode and run Nightjar full screen on the intended display.
2. Enter the exact paired PC name in **Connections**. The streaming target is always Desktop. The external dashboard offers gaming in portrait and landscape. Rotating the phone keeps the regular PC controls.
3. Allow **Do Not Disturb** access when prompted on the first start. Return to the external dashboard and select **Start gaming** again. Android 15 or later is required for the interruption rule.

## DeX auto-start

On Samsung phones, create a routine with **Samsung DeX → Started** and **Open an app → limaboot**. This opens the home screen only. A configured phone can move the dashboard to a single active public presentation display even before a controller connects. Use only trusted displays. Android can delay or block background launches. The routine runs for every DeX session.

Select **Start gaming**. With both outlets off, select the connected room and confirm power first. With Fedora active, confirm the restart after saving work. With one powered outlet, check the room and reported watts. A five-minute guard follows a power-on or OS switch request. After that, a reading up to 5 W may offer **PC is off · Restart**. The limit is provisional and does not distinguish sleep from shutdown. Only confirm after verifying full shutdown independently. Otherwise cancel. If the option is unavailable, the app can wait for Windows without switching power. Once Windows and Rubylight respond, limaboot requests **Desktop** on the same display. Keep the window visible. Focus can move away during Windows startup. Select the same window to continue. A changed display cancels the launch. Cancel stops monitoring. It cannot undo an accepted power command.

The app requires a Samsung device, an active, public secondary presentation display with hardware product information and support for the interruption rule. This is a conservative check. Android does not provide a portable guarantee of DeX mode. Some adapters omit product information. In that case only PC controls appear. Use extended DeX and a single connected screen.

## Controller navigation

Use the D-pad to move, A to choose a focused action and B to go back in limaboot. The app handles these keys only in its own window. The confirmation dialog starts on Cancel. Leaving preparation cancels further monitoring, even when an already accepted power request is still running.

After leaving Nightjar, return to limaboot. The active session puts **Resume Desktop** first, then **End session and keep PC on** and **Stop gaming**. After HDMI loss only session cleanup and the shutdown choice remain. The app never captures the Guide key or reroutes input from a running stream.

## Play and return

Android and DeX decide window placement. Nightjar owns full screen during playback. A controller count describes Android input devices. Actual player limits depend on the game.

The gaming rule requests silence for notifications, calls and repeat callers, suppresses visual interruptions and allows media and alarms. It does not reject calls, disable the SIM, change headset profiles, stop other modes or override emergency alerts. Other active rules can still mute media. No notification reader, accessibility service or background polling is required.

Open the [Nightjar Control Center](https://github.com/RamazanKara/nightjar/blob/v8.1.7/docs/controls.md#the-control-center) with Android Back or press and release **Start + Back + LB + RB** together using the default controller mapping. Choose **Leave** to disconnect. Check the per-game and host exit policies first. If the menu offers **Quit game**, save progress before confirming. limaboot returns to the front by itself. If it does not, select it in Recents. Tap **Stop gaming**. For a tracked Windows session, confirm shutdown or choose **End session and keep PC on**. Shutdown requires a fresh challenge from the same Windows agent instance. An unverified session only restores the phone. Neither option cuts outlet power. A later start can use the [confirmed outlet restart](../README.md#power-and-shutdown). If verification is impossible, leave the outlet on. If you just switch apps, [Nightjar 8.1.7](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/GameBackground.java) can keep an eligible stream for two minutes. Picture in picture or a visible second window can keep it active longer. Use **Resume Desktop** to open the paired Desktop directly after a new Windows identity and Rubylight check. The check times out after 15 seconds. A failed check leaves the session controls available. No power request is sent.

If the launcher fails, limaboot attempts to remove its rule immediately. Reopening the app checks for an existing session. A six-hour inexact alarm is a fallback for forgotten sessions. Android can delay it, and force-stop can cancel it. After reboot the app requests cleanup. If you revoke access mid-session, turn off **limaboot gaming** in Android's Modes or Do Not Disturb settings, or restore access and reopen limaboot.

## Phone modes

A Samsung mode such as **Sleep** can pause every app it does not allow, and Android then closes them. A stream that is still running when the mode starts can end. To play during a mode, open **Settings → Modes and Routines**, select the mode and allow limaboot, Nightjar and Tailscale. If only Nightjar is paused, limaboot says so before it sends any power request.

## Lost connection

When the connection drops, Nightjar closes the player and opens a new one, which DeX places in a window. limaboot fills the display with the new player, both during play and after a return to limaboot. This needs the one-time [DeX permissions](dex-platform.md#full-screen).

## Local session report

limaboot records its own timeline, so a field session needs no handwritten notes. Open **Display and controls** on the external dashboard or **Connections** on the phone. **Activity** keeps up to 60 entries from the last 48 hours with the local time, a fixed label and, for an outlet reading, the watts. It covers start requests, accepted switches and shutdowns, verified outlet changes, the first Windows response, the player request, whether the player opened in full screen, a player that opened again and the return.

A reading is recorded only while the dashboard is open, no computer responds and a single outlet is on. A long wait keeps the first reading and the latest eleven. Identical consecutive readings are stored once, so a repeated cloud value is not new evidence. Readings never authorize a power command.

**Copy report** places the text on the clipboard. **Clear report** removes it. The report holds no host names, addresses, account data or device IDs, and the app never sends it. No background sampler runs during gameplay. Returning to limaboot records the activity lifecycle, even if the user only switched apps. Player requested means Android accepted the launch. Neither event proves frame delivery.

After **Stop gaming**, review the dashboard. Leave the outlet on unless you independently verify full shutdown and the control becomes available. A powered outlet does not start an already shut-down PC. Choose Done to leave the review. If a restart was interrupted, refresh. When both outlets report off, select the correct room and use Power on. Never assume the previous command succeeded.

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
- A daily Android job can prefetch while charging, idle and on an unmetered network. Android can delay this job. Opening the dashboard also checks for a due update. Installation runs during the app launch flow, outside a limaboot gaming session. Start gaming cancels uncommitted update preparation when a trusted client is available. Finish an already submitted installation before starting. A queued DeX launch reuses a successful Rubylight check for up to 15 seconds, then checks again if needed.
- Android 12 and later can accept a [request to update without interaction](https://developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams#setRequireUserAction(int)). Android retains the final decision. When approval is required, limaboot presents the system installer. Failure or cancellation leaves the existing client available.

The updater keeps at most one staged APK for reuse. The next check removes abandoned partial files and mismatched or obsolete packages. Installation success or failure clears the staged APK. No backup copies are created.

Check for Gradle dependency updates by hand. Review compatibility, run the build and tests, and retest the launch shortcut before accepting updates. Bundled libraries change when a new limaboot APK is built and installed.
