# Console experience review

Baseline [0.17.0](https://github.com/limaenz/limaboot/tree/b07dc5559b72b26a07fafdcf50f0acf237579ee0). The initial review below describes the baseline. The delivery order includes outstanding field work. The [runtime architecture](architecture.md) and [field record](quality.md) describe the current build.

## 0.23.0

- Start gaming works after a normal shutdown, when both outlets are still on. It used to wait forever.
- Each outlet has its own Turn off and Turn on. The other outlet is never written.
- Before removing power, limaboot watches for 30 seconds of silence. The dialog and the progress screen show the same numbered steps.
- DeX uses the whole window in every state, with text sized for a TV and a visible focus ring for controllers.
- A new palette gives each state one color, icon and label. Text has at least 7:1 contrast.
- Waiting stops by itself when the PC turns out to be off.

The next field session should restart a real outlet from Start gaming.

## Delivered in 0.22.4

- The build uses Gradle 9.9.4, Android Gradle plugin 9.5.3, OkHttp 5.5.1 and Compose BOM 2026.12.00. The app still targets Android 16 (API 36).

The next stream on the TV should confirm the return and a reconnection with Nightjar itself.

## Delivered in 0.22.3

- A player that opens again after a lost connection fills the display again.
- limaboot says when a phone mode, such as Sleep, is holding Nightjar.
- The activity report tells whether the player opened, stayed in a window or opened again. It notes the first Fedora response after a switch.
- "Player in full screen" is no longer recorded for a player that is closing.

## Delivered in 0.22.2

- Leaving the game returns to limaboot instead of the DeX home screen.
- The player fills the display sooner, because the check no longer waits for it to answer.
- "Integration unavailable" no longer appears while a system is starting or shutting down.
- "Back in limaboot" is recorded only after the player has opened. The 0.22.1 correction was not enough.

## Delivered in 0.22.1

- The activity report no longer notes a return to limaboot while the player is still opening.
- limaboot leaves a DeX window by itself even when the window mode changes without a change of focus.

## Delivered in 0.22.0

- limaboot opens in full screen on DeX without any action. With a one-time ADB setup it also moves the Nightjar player out of its window.
- The title shows the action in progress. Secondary actions share one button, and times follow the phone's clock format.
- Connect Tailscale waits for the VPN before checking the PC again.

A full-screen stream on the TV is the remaining check.

## Delivered in 0.21.0

- Borderless detection reads the window caption. The app points to the DeX control that works and no longer offers one that the OS refuses.
- The activity report records the field session by itself, including outlet watts with no PC responding.

The [owner-operated session](quality.md#first-owner-operated-session) used this version.

## Delivered in 0.20.0

The previous build covered shutdown and review only. This version adds a separately confirmed restart on a later visit, a five-minute boot guard and focus-aware Windows startup. Physical calibration of the 5 W ceiling and visible-window behavior on DeX are pending. Keep the manual confirmation even after calibration.

## Delivered in 0.19.0

- Shared OS shutdown and optional outlet review with separate consent. No automatic relay-off path.
- A single console phase, one-use launch attempts, client signing and shortcut checks, quiet-mode cleanup and deferred pre-install work.
- A local event timeline, output mode diagnostics, a two-port Windows check and an expanded simulated session test.

The next verification requires a real Windows streaming session. Observe return behavior, off-device input, frame delivery and window placement before deciding whether to extend the player. Do not retire legacy controls until the replacement has completed repeated physical cycles. No firmware, launcher, server or user-startup changes are included.

## Product contract

One PC, two possible rooms. On the phone, show PC status and the actions that are safe now. On an eligible external desktop, add one primary action for the current session. Both orientations share the same decisions. Keep technical information under Display and controls or Connections. No resident companion, VPS, overlay, ADB connection, accessibility service or new hardware in the daily path.

The acceptance journey is dock, start, play, leave, resume, leave, shut down, then start again. The last step matters. A one-time successful launch cannot demonstrate a repeatable console.

## Evidence and gaps

| Layer | Evidence | Remaining risk |
| --- | --- | --- |
| Phone and DeX | Samsung routine saved. Dashboard moved to the external display. Synthetic portrait, square and landscape layouts passed. | Product information filters some sinks. No portable DeX guarantee. A maximized window can retain a caption. |
| Nightjar | The [direct intent](../android/app/src/main/java/dev/lima/limaboot/Desktop.kt) targets Desktop. An earlier phone session decoded video and accepted pointer input. | Intent dispatch, a responding server and an active interruption rule cannot establish first frame, actual playback or player exit. |
| Windows | The mounted installation has a limited interactive logon task. The installed launcher matches after text normalization. The Python difference concerns optional meter data. Rubylight's Desktop starts Playnite Fullscreen. | A Windows boot can stop before sign-in. A configured update policy cannot prove the next install. |
| Diagnostics | The inspected host uses port 48989. The Android check tries 48989 and 47989 over a tailnet IPv4 address. The offline checker only tests 47989. | A healthy installation can receive a misleading diagnostic. Local video playback and remote control reachability are different observations. |
| Fedora | The installed agent and energy script match the repository. The service and timer were active. A historical return did not reach authenticated status before timeout. | No evidence establishes the cause of the Wi-Fi failure. Distinguish boot, network, VPN and user service readiness. |
| Power | Direct Tuya status works independently of Fedora. Cloud watts lack a measurement timestamp. | Gaming shutdown skips the normal review path. An energized outlet and an unreachable PC lead to waiting. No basis for an automatic cut. |
| Maintenance | Nightjar has signed artifact checks. Rubylight has its own install policy. Legacy automation may still start at login. | A dependency check can delay play. Verify actual usage before retiring a fallback. |

## Delivery order

### 1. Repeat the power cycle with simulated equipment

Unify the two shutdown paths in [Panel](../android/app/src/main/java/dev/lima/limaboot/Panel.kt). Preserve the session identity, fresh single-use challenge and shutdown capability. Capture optional baseline telemetry without making cloud availability a requirement for OS shutdown. Clear stale review state. Distinguish accepted, unconfirmed and still reachable. Do not resend after a timeout.

Offer the existing, independent outlet review only when every [power condition](../README.md#power-and-shutdown) holds. A missing response, sleep, low watts, stale data or a timer never authorizes a cut. Preserve a separate explicit human verification. If verification is impossible remotely, leave power on and explain why the next start may require physical intervention. Investigate wake support separately only if the existing hardware and network can deliver it.

Exit gate: simulate two full cycles, a room change, both relays on, delayed shutdown, update restart, stale low watts, cloud failure, agent replacement, canceled confirmation, lost acknowledgement and process death. Assert zero relay writes from Stop gaming and at most one off and one on per independently confirmed restart. Require an observed off state before returning power. Test power with mocks only.

### 2. Give the session one owner

Extract a small Kotlin coordinator behind the current Compose screens. Keep Android window operations in the activity, station transport in Panel and interruption cleanup in Gaming. Use one operation ID per attempt. Cancel stale callbacks on display change, pause or replacement. Restore cleanup responsibility across process death. Never restore a pending command or display ID.

| State | Primary action | Exit condition |
| --- | --- | --- |
| Phone | Available PC control | Eligible dock gains focus |
| Dock ready | Start gaming | Validate the client, display, host and permissions before requesting any PC action |
| Preparing | Cancel | Verified Windows and stream response on the same display |
| Opening Desktop | Return if launch fails | Client takes focus or reports a failure |
| Back in limaboot | Resume Desktop | Fresh check of the same Windows instance or explicit session end |
| Ending | Keep PC on or confirm shutdown | Local interruption rule cleared, command outcome shown separately |
| Power review | Leave connected | Expire safely or verify and confirm manually |

Check the installed client signer and exported shortcut on start and resume. Keep maintenance off the launch path when the trusted installed client is usable. Never interrupt an installation already committed. Distinguish client unavailable, VPN unreachable, Windows pending and stream unavailable. Keep the last useful error visible. On return, default focus to a safe action. Preserve the user's notification rules.

Exit gate: run the coordinator against simulated transports and a fake player activity. Exercise double input, choice cancellation, focus loss, uninstall, permission revocation, deferred update, HDMI loss, multiple displays, a recreated activity and expired session. Verify no duplicate launch, phone playback or leaked interruption rule.

### 3. Prove the player boundary

Start with the [Nightjar frontend contract](https://github.com/RamazanKara/nightjar/blob/v8.1.7/docs/FRONTENDS.md). Verify whether Leave actually returns focus to limaboot. Measure the shortcut and player windows separately. If either return or borderless playback remains blocked, prototype an upstream player change for an explicit session result and player-owned fullscreen. Keep it isolated until validated. A modified build needs its own signing, update, pairing and license plan. Do not silently replace the installed client.

Respect [Android desktop windowing](https://developer.android.com/develop/adaptive-apps/guides/support-desktop-windowing). Fit content inside system insets and keep a monitor-specific check available. No hidden API, forced personal wallpaper changes or permanent shell helper.

### 4. Measure the complete setup

BootLifecycleTest exercises Panel's restart executor with simulated relays and the console's focus, stop and resume decisions. ActivityLifecycleTest covers Android pause, stop and resume with two activities and a test-held shared command mutex. A real DeX focus change during a Windows boot remains a field check. Keep the lock around the entire command, including the fresh read. Verify that only one activity proceeds and recovery guidance survives refresh without automatically restoring power.

Use [quality gates](quality.md) and the [DeX field procedure](dex.md#performance-and-acceptance). Fix the offline port check first. Collect a short local, redacted run report on Android so it survives the Fedora-to-Windows switch. Record elapsed times for status, stream probe, client launch and return. Mark first frame unknown unless independently observed. Do not store credentials, host names, device IDs, screenshots or raw logs.

Start with one physical monitor, one controller and the current 1080p60 profile. Repeat with the TV, resized and rotated windows, hotplug, additional controllers, direct LAN and remote Tailscale. Stop diagnostic mirrors before timing. Compare identical moving scenes, frame drops, decoding, network, heat and battery over sustained runs. Report idle desktop measurements separately. Validate that a second launch works without a developer tool. Keep native desktop customization and legacy service removal separate from this gate.
