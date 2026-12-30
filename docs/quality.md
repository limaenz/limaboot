# Quality gates

Run from the repository root with JDK 17, Python 3.10+, Android SDK Platform 37.1, platform tools and ANDROID_HOME set. Test artifacts remain local. Record commit, build, device, time, result and observed failure for every hardware pass. Use Pass, Fail, Blocked or Pending. A successful build never closes a pending hardware gate.

## Automated

| Gate | Command or evidence | Pass criteria |
| --- | --- | --- |
| Source | `./tools/check` | No whitespace errors. Local Markdown destinations exist and retired controls are absent. |
| Windows | PowerShell 7 on PATH during the host gate | Simulate both streaming ports, missing tools, conflicting services, malformed output and boot task mismatches. A skip is not a Windows pass. |
| Service | Python unittest suite in agent | Identity, challenge lifetime, replay, command failures, readings and energy tests pass using fakes. |
| Display | Python unittest suite in android/tools | Reject inactive, ambiguous, mismatched, zero-size and internal tasks. Accept exact portrait and landscape bounds. A caption or nonzero inset fails the borderless check. |
| Outlet decisions | PowerTest | Both outlets on after a shutdown can start from either room. One low reading, a gap, a load, a PC answer or a lost VPN blocks a cut. Only the selected relay is written. |
| Palette | PaletteTest | Text has at least 7:1 contrast on every surface, control edges 4.5:1, and every state has its own icon and words. |
| Outlet restart | RestartTest and ConsoleSessionTest | Simulate both rooms, vetoes before and after off, stale echoes, missing acknowledgements, cancellation and explicit recovery. No write retries. |
| Command replay | RelayBodyTest | The local 503 fixture receives two control POSTs and one one-shot command POST. |
| Boot lifecycle | BootLifecycleTest | Revoke VPN, either system, session, room mapping or grace eligibility before each write. Mark boot only after verified off and before on, even when acknowledgment is lost. Check display loss, cancellation, focus return and stop decisions with simulated equipment. |
| Decision tables | ConsoleSessionTest, PolicyTest and DockTest | All display, focus, rotation, room, action and boot combinations pass. |
| Integration | StationTest, OutletsTest, update and session tests | Malformed responses fail closed. Storage, expiry, versions, update cancellation and reading windows are checked. |
| Protocol E2E | SessionE2ETest | The JVM launches loopback Python fixtures, parses real HTTP responses, issues commands, checks replay rejection and confirms the selected outlet stays on. Real subprocess effects, sockets to Rubylight and outlet operations are mocked. Deployed TLS, Samsung services and live streaming are outside this gate. |
| Activity report | SessionReportTest | Entries are bounded by count and age, survive damaged storage and omit unchanged readings. A long wait cannot displace the session milestones. Watts require no responding PC, no error and a single powered direct outlet. |
| Packaging | Release R8, Android lint and tools/verify.py | Release APK under 2 MiB, valid archive, no private key files, no unreviewed permission names, no errors, no unreviewed lint categories, all required JVM suites present with no skipped cases. Review dependency and target SDK advisories separately. |
| Android UI | `./tools/check-device SERIAL` | Supply one unlocked device with display 0 awake. The runner checks both before installation. The runner installs only QA packages, refuses an existing QA install and removes its own packages on exit. Require an explicit passing instrumentation result. |

The Android suite checks the official Nightjar signature and shortcut when installed. It does not launch a stream. The Android suite uses the real composables with an isolated port. It injects logical window sizes, display changes, A presses and D-pad input. Cancel must receive confirmation focus. Down from Resume Desktop must reach the keep-on action. Actual HDMI, device rotation, controller mapping and task placement still require observation. Run the host gate before the device gate. Avoid running both builds concurrently.

### Simulated PC

QA builds include a simulated PC with two outlets. It replaces every network call, so no real relay can change. Only ADB can reach it, and release builds do not contain it.

```sh
adb install -t android/app/build/outputs/apk/qa/app-qa.apk
adb shell cmd notification allow_dnd br.dev.estacao.qa
adb shell content call --uri content://br.dev.estacao.qa.simulator --method set --arg office=on,living_room=on,pc=off
adb shell am force-stop br.dev.estacao.qa
```

Open the QA app after the first `set`. Later calls change the running scene. `--method log` lists every simulated relay write, and `--method clear` empties the app again.

| Key | Values |
| --- | --- |
| `office`, `living_room` | `on`, `off`, `offline` |
| `plugged` | The room with the PC |
| `pc` | `off`, `windows`, `fedora` |
| `boot` | Seconds until the PC answers |
| `faults` | Joined with `+`: `vpn`, `cloud`, `service`, `stream`, `unread`, `loaded`, `slow`, `refuse`, `ignore_off`, `ignore_on`, `lost_ack` |

Add the fault `stream` to stop before the real Nightjar opens. Uninstall the QA app when you finish.

## Manual regression matrix

| Setup and steps | Required result |
| --- | --- |
| Phone only, rotate twice. Repeat at larger system font and in a resized window. | One PC identity, the same power and switch controls, accessible outlet rows. No Start gaming, fit command or Nightjar launch. |
| Open a confirmation, cancel it, then repeat and let it expire. Leave the app with a dialog open. | No call on cancel, timeout or return. Never confirm a live power operation for QA. |
| Connect one external display with the phone unlocked. Repeat with zero, one and multiple controllers. | Routine opens the dashboard. Controller count tracks physical devices. No automatic game, restart or power command. |
| With the [simulator](#simulated-pc), show both outlets on and idle. Repeat with one on, without VPN, with a missing reading, under load, during boot grace and with a responding PC. | Only an idle outlet with every condition met offers Turn off or a restart. The others say why. Cancel must own initial focus. Verify phone and DeX routes. |
| With a fake Windows service, move focus away while booting. Return immediately, then after 15 seconds. Remove the display while waiting. | Hold in the visible unfocused window, probe again after expiry, cancel on display loss. No phone launch. |
| Switch to mirroring, background the dashboard or unplug HDMI during preparation using a simulated host. | No launch on the phone. Reconnect without an implicit restart. |
| Open Display and controls, then Check fit. Inspect the four edges, circle and inset guides. Exit and return from Nightjar. | No clipped controls or stretched circle. Verify caption absence separately. Record HDMI input and refresh rate. |
| Simulate both rooms off, one on, duplicate rooms, malformed payloads, conflicting hosts, stale challenges and a missing relay acknowledgement. | Explicit room and confirmation for safe startup. No command on conflict or bad credentials. Never switch off the other room. |
| Simulate pending update, denied installer consent, cancellation, expired probe and DND access loss. | Recover without duplicate launch or silent rule leak. Old stream evidence cannot authorize launch. |
| Simulate exit with Windows instance changed to Fedora, then changed to another Windows instance. | No shutdown. Repeat with matching instance and verify one shutdown with zero relay writes. |
| Windows available during a dedicated field session. Test HDMI audio, USB/Bluetooth controllers, LAN and remote paths and return from Nightjar. | Follow [performance checks](dex.md#performance-and-acceptance). Record real frame and temperature observations separately. |
| Disconnect DeX and inspect personal home, lock screen and interruptions. | Personal wallpaper, launcher and previous notification rules preserved. |
| Resize the external task through portrait, square, ultrawide and compact sizes with both simulated outlets off. | One Start gaming action. Preserve an explicit room on resize. Invalidate the choice when the relay state changes. |
| Open Resume Desktop and disconnect, cancel or replace the simulated agent before the response. | No launch, reboot or relay writes. On success inspect the explicit Desktop target and confirm the original display is still focused. |

## Field record

The Philips HDMI 2 profile was verified at 1080p60 with Original selected. The owner confirmed all edges are visible. Samsung saved the DeX Started routine. The external dashboard moved from the phone to the monitor without requiring a controller. Fullscreen was verified after one-shot task placement. Automatic border removal after a cold start is still open. Native wallpaper installation, cold reconnect, Windows gameplay, long-run thermals and end-to-end latency remain pending. Live power effects are excluded from automated and manual QA.

### 0.17.0 candidate

The host gate passed 14 Python agent tests, four placement tests and 43 JVM tests. Lint emitted 15 advisories and zero errors. All 14 Android instrumentation tests passed on the Galaxy S25 FE. Both isolated QA packages were removed. Simulated window sizes and controller events cover layout and input logic. The shortcut test checks the outgoing intent without launching the real player.

The installed release (code 22) moved from the phone to the Philips display. Its 1920 × 1080 window retained a 40 px caption until the one-shot helper moved that task into fullscreen. A separate inspection confirmed the caption was gone. Android reported zero janky frames and a 6 ms 95th percentile over the first 100 app frames. This short sample excludes game video, network and input latency. Physical portrait output and return after a live Nightjar stream still need verification.

### 0.19.0 candidate

The host gate passed 47 JVM tests, 14 Python agent tests, four display tests and five PowerShell fixture checks on Fedora. The latter covered four diagnostic scenarios and the scheduled task matcher. The Windows batch wrapper and real boot task were not executed. Android lint reported 15 advisories and zero errors. The unsigned optimized APK measured 1,408,791 bytes.

The Galaxy S25 FE passed all 17 instrumented tests with the official Nightjar 8.1.7 client installed. The QA packages were removed. The release build was installed over 0.17.0 with the existing local development key. Public distribution signing remains separate. Starting on the phone moved the dashboard to the 1920 × 1080, 60 Hz external display. The first 99 app frames had zero reported janky frames and a 5 ms 95th percentile. The window initially retained a 40 px caption. The one-shot placement tool moved the same task into fullscreen and a separate check confirmed borderless geometry.

No live power command or Windows game was run. A real player return, HDMI reconnect, controller combinations and sustained network, decoder, battery and thermal measurements remain open. Keep legacy controls available until repeatable physical sessions have passed.

### 0.20.0 candidate

The host gate passed 64 JVM tests, 14 Python agent tests, four placement tests and five PowerShell checks. Lint reported 15 advisories and no errors. Release, QA and QA instrumentation APKs compiled. RestartTest covers both rooms, loss of consent, transient PC or status vetoes, interrupted cycles, mismatched hubs, stale echoes and missing acknowledgements. The two-cycle test follows shutdown into a separately confirmed restart. All power operations were simulated. A local HTTP 503 fixture with immediate retry received two control POSTs and one protected command POST.

On the S25 FE running Android 17 at a500978, the first run failed 15 of 18 tests with no Compose hierarchy. Display 0 was off while DeX was active. Waking the unlocked phone with HDMI still attached gave 18 passes in 20.039 seconds on the same commit. The existing virtual display was left alone. QA packages were removed after both runs.

The installed signing certificate matched. An in-place update from 0.19.0 (23) to 0.20.0 (24) succeeded without clearing data. The dashboard had window focus on the 1920 × 1080, 60 Hz external display in freeform mode. The placement helper and a separate geometry check confirmed fullscreen without a caption. Automatic borderless entry remains open. For this same task, ActivityTaskManager logged “requestFullscreenMode: Not allow change to fullscreen windowing on desktop windowing.” The automatic request reached the OS. This build of DeX denied it. The placement helper uses a separate shell operation to move the task out of the desktop. The phone snapshot showed its launcher and TV capture failed. Outlet readings, account linkage, button focus and the visible route remain unverified. No live power command or player launch was attempted. The 5 W ceiling remains provisional.

The expanded QA run passed 19 tests in 21.474 seconds on the same S25 FE. ActivityLifecycleTest used two MainActivity instances in the QA package. It observed pause, stop and resume, verified that confirmation did not survive pause and checked that another panel refused a simulated restart while the test held the shared command lock. After release, an unconfigured fresh read rejected the request. Lock contention was simulated, not a concurrent pair of network writes. Both QA packages were removed. Offline preflight fixtures rejected an off or unknown internal display and a locked or unknown keyguard even with the external display on.

### 0.21.0

The host gate passed 75 JVM tests, the Python agent and placement suites and the PowerShell checks. Lint reported 11 advisories and no errors. The unsigned release measured 1,409,191 bytes. All 21 instrumented tests passed on the S25 FE in 23.799 seconds, and the QA packages were removed.

The release updated 0.20.0 (24) to 0.21.0 (25) in place with the same certificate and no cleared data. On the 1920 × 1080 TV display, a capture showed Fedora, both outlet states, the live watts and Start gaming with initial focus. With a 40 px caption present, the dashboard pointed to the full-screen icon. Selecting that icon removed the caption and the hint. A first build relied on the refusal callback and showed nothing, because One UI 9 never calls it. The dashboard now watches the caption instead.

No power command, switch or player launch was sent. The live activity report, the Nightjar window during a stream and the 5 W ceiling still need the owner-operated session.

Kotlin 2.5.0, coroutines 1.11.0 and ZXing 3.6.0 are in use. OkHttp 5 requires compileSdk 37, and Compose BOM 2026.12.00 requires Android Gradle plugin 9.1. Both wait for a separate toolchain migration.

### 0.23.0

The reported dead end was reproduced first: with both outlets on at 0.0 W after a normal shutdown, the previous code never offered a start. The regression test failed on 0.22.4 and passes now.

The host gate passed 104 JVM tests, 14 agent tests and four placement tests. PowerShell was not installed, so the Windows fixtures were skipped. Lint reported 3 advisories and no errors. The unsigned release measured 1,560,617 bytes. The 26 instrumented tests passed on the S25 FE in 30.7 seconds.

**Simulated PC on the S25 FE, docked to the 1920 × 1080 Philips TV.** No real relay was involved:

| Journey | Result |
| --- | --- |
| Both outlets on, choose Living room, Start gaming, Windows answers after 12 seconds | Pass, once. Two writes, both to Living room. Nightjar opened 60 seconds after Start gaming and reported the unknown simulated PC. |
| Cancel during the 30-second check | Pass. No write. |
| VPN lost during the check | Pass. No write. The dashboard offered Connect Tailscale. |
| Outlet ignores Turn off | Pass. One write and no retry. The dashboard asked for a refresh. |
| Both off, Fedora or Windows running, VPN off, outlet service down, PC service down, no power reading, loaded outlet, outlet offline | Reviewed on the TV. Each state named its reason and one next step. |
| Connections, Display and controls, the gaming page and its shutdown dialog | Reviewed on the TV. Connections used a temporary QA build, because the real page blocks screenshots. |
| Phone in portrait and landscape | Reviewed. Main action and both outlets fit on one portrait screen. |

**Installed release.** The update from 0.22.4 (30) to 0.23.0 (31) kept the certificate, the connections and the full-screen permissions. On the TV it read Fedora and both real outlets, and kept both protected while Fedora was running.

Release builds measured on the TV with the same script. Idle values are one 15-second sample each, so small differences mean little:

| Measure | 0.22.4 | 0.23.0 |
| --- | --- | --- |
| Cold start, median of 5 | 148 ms (141–167) | 141 ms (136–170) |
| CPU time while idle | 0.11 s | 0.04 s |
| Frames drawn while idle | 1 | 0 |
| Memory (PSS) | 64.2 MB | 68.7 MB |

Not tested: cutting a real outlet, a real start after a shutdown, a Windows stream with this version, unplugging HDMI and a resized DeX window. The instrumented suite covers window sizes and display loss with simulated input.

### 0.22.4

The host gate passed 87 JVM tests, the Python agent and placement suites and the PowerShell checks. Lint dropped from 11 to 3 advisories, with no errors. The unsigned release measured 1,544,229 bytes. The 22 instrumented tests passed on the S25 FE.

This version only changes the toolchain and libraries: Gradle 9.9.4, Android Gradle plugin 9.5.3, compile SDK 37.1, OkHttp 5.5.1, Compose BOM 2026.12.00, Activity 1.13.1 and Lifecycle 2.11.1. The local HTTP 503 fixture still received one protected command POST with OkHttp 5. The signed, optimized build read the Fedora service and both outlets on the phone. No power command was sent.

JVM tests now run on the QA variant, because Android Gradle plugin 9 creates them only for the tested build type.

### 0.22.3

A test player with Nightjar's activity declarations stood in for the real one on a 1920 × 1080 DeX desktop on the S25 FE, created as a virtual display. A diagnostic copy of limaboot targeted it. There was no TV, no Windows stream and no power command.

- **Lost connection:** the player closed and opened again in a new task, as Nightjar does. limaboot filled the display with it about 0.8 seconds later in 4 of 4 trials, and again when the connection dropped 2 seconds after opening. Without limaboot running, the new player stayed in a window.
- **Process ended during play:** limaboot restarted when the player closed, filled the display with the new player and was in front after leaving, once.
- **Resume Desktop with the D-pad:** the player opened in full screen and leaving it returned to limaboot, once.
- **Display removed during play:** the player stopped and both windows moved behind the app that was open on the phone. Nothing opened over it, once.
- **Phone mode:** Sleep started at 23:00 and paused limaboot, Nightjar and Tailscale, which can end a running stream.

The host gate passed 87 JVM tests, the Python agent and placement suites and the PowerShell checks. Lint reported 11 advisories and no errors. The unsigned release measured 1,425,499 bytes. The 22 instrumented tests passed on the S25 FE in 27 seconds. A stream with Nightjar itself is still unverified.

### 0.22.2

The host gate passed 85 JVM tests, the Python agent and placement suites and the PowerShell checks. Lint reported 11 advisories and no errors. The unsigned release measured 1,425,495 bytes. The 22 instrumented tests passed on the S25 FE in 28.6 seconds.

The return was reproduced on December 29, 2026 on a virtual 1920 × 1080 DeX display on the S25 FE. A test app imitated Nightjar's launch and exit, because no Windows stream was available:

- One full-screen request returned to limaboot in 8 of 8 trials. A second request left the DeX home screen in front in 6 of 6 trials.
- This version's code, in a test build aimed at the test app, returned to limaboot in 6 of 6 ordinary trials. The player filled the display about one second after launch. The package-specific check used before took more than four seconds with a busy player.
- When the home screen was forced in front, limaboot corrected the order in 4 of 4 trials. The player was paused for at most 0.2 seconds and never stopped.

Why the field session needed the correction is an inference: the report does not show whether 0.22.1 sent a second request. The report now records any correction. No power command, switch or player launch was sent.

### 0.22.1

The host gate passed 82 JVM tests, the Python agent and placement suites and the PowerShell checks. Lint reported 11 advisories and no errors. The unsigned release measured 1,425,495 bytes. The 22 instrumented tests passed on the S25 FE in 27.6 seconds.

Placement was checked on December 29, 2026 with the signed release build on the S25 FE, docked to a 1920 × 1080 Philips TV. Fedora was running and no stream was started:

- Opened from the phone's launcher, limaboot moved to the TV in full screen in 8 of 8 launches: four cold, two from the DeX home screen and two while already open.
- The Nightjar library window moved from a desktop window to full screen in 3 of 3 trials, and limaboot was still in full screen when it closed. That check did not verify which window was in front. The command was sent from the ADB shell.
- Forced into a desktop window while focused, limaboot stayed there with the 0.22.0 logic because only a focus change started the correction. This version returned to full screen in 3 of 3 trials, within about a second, with its own grant.
- The dashboard, Display and controls, and the way back from Connections were reviewed on the TV.

The player activity with a real stream is still unverified. No power command, switch or player launch was sent.

### 0.22.0

The host gate passed 81 JVM tests, the Python agent and placement suites and the PowerShell checks. Lint reported 11 advisories and no errors. The unsigned release measured 1,425,491 bytes. The 22 instrumented tests passed on the S25 FE after the suite began keeping the screen on. Earlier runs failed when the 30-second screen timeout ended during a test.

The build updated 0.21.0 (25) to 0.22.0 (26) in place with the same certificate and no cleared data. Placement was checked on a 1920 × 1080 DeX desktop on the S25 FE, created as a virtual display for diagnostics, with no TV and no Windows stream:

- limaboot opened in full screen with bounds of 1920 × 1080 in 24 of 25 launches: cold, after a wake, with another app's window open, with a window mode requested and after Nightjar closed. The other launch happened in the middle of a display wake, over a window left by a test app, and DeX gave it that window's mode. It could not be reproduced. The build then gained a correction for that case, which only unit tests have exercised.
- With limaboot's own identity and the one-time grant, the Nightjar library window moved from a desktop window to full screen in both measured trials. limaboot was still in full screen when it closed.
- The player activity itself needs a Windows stream. Its search and retries are covered by unit tests that use the dump format read from this phone.

No power command, switch or player launch was sent.

## First owner-operated session

The owner ran the session with 0.21.0 on December 29, 2026. Observations come from the owner's captures and the clock on the phone:

| Time | Observation |
| --- | --- |
| 17:45 | PC off. Office on at 0.0 W. Restart outlet offered. |
| 17:48 | Windows 11 responding. Living room on at 99.9 W. |
| 18:04 | Nightjar streaming Playnite in a small window over limaboot. Both windows had captions. |
| 18:13 | Session stopped. Living room at 0.0 W with its outlet still on. |
| 18:16 | limaboot offered Connect Tailscale again before the VPN was up. |
| 18:20 | Outlet restart confirmed, power restored and Windows 11 startup requested. |
| 18:24 | Switch to Fedora accepted. |

With Windows running the outlets reported 52.6 to 99.9 W, and 84.4 W with Fedora. A PC that was off reported 0.0 W. Sleep and update readings are still unknown, so the 5 W ceiling and the manual confirmation stay.

The activity report from the same session adds these times:

| Step | Measured |
| --- | --- |
| Shutdown accepted to 0.0 W | At most 31 and 32 seconds in two shutdowns. Readings 16 and 17 seconds in were 60.4 and 95.6 W. |
| Outlet restart confirmed to outlets verified off | 14 and 12 seconds |
| Outlets verified off to power on verified | 6 and 4 seconds |
| Power on verified to Windows responding | 52 seconds, once |

Its "Back in limaboot" entries appeared within a second of each player request, so they do not show when play ended. Version 0.22.1 corrects that.

A second session, on 0.22.1 the same evening, went from Start gaming on Fedora to the player request in 1 minute 34 seconds. The player filled the TV. Leaving it showed the DeX home screen. Shutdown reached 0.0 W within 32 seconds with the outlet on, and a later outlet restart brought Windows back.

Version 0.22.0 addresses the windows, the repeated Tailscale button, the missing progress and the inconsistent buttons and clock from that session.

**This PC also hosts T3 Code on Fedora.** Switching to Windows or shutting Fedora down ends the local development session and its agents. Keep this checklist on your phone. limaboot records the times and watts under **Connections → Activity**. Use **Copy report** there and share it after Fedora is back. Write down only what the app cannot see: physical shutdown, automatic sign-in and how the game felt.

Use the reviewed build after device QA. Record the build, date, room, display mode and controller count. Only the owner operates real power controls. Stop on uncertainty, sleep, updates, a mismatched room or an unexpected reading. Never infer shutdown from network loss or a low reading. Leave the 5 W ceiling unchanged until field measurements have been reviewed.

| Step | Result and observations |
| --- | --- |
| Physically confirm full shutdown. Keep the dashboard open for at least three minutes so it records the powered room's watts. Verify the other relay is off. | Pending · times and watts |
| Select Restart outlet only if eligible and still physically off. Verify the room before confirming. Start timing at confirmation. | Done at 18:20 · full timing not recorded |
| Record when Windows responds and when Rubylight becomes ready. | Windows 52 seconds after power on, once. From Fedora on 0.22.1: Windows 64 seconds after the switch, Rubylight 20 seconds later |
| Check whether Windows signed in automatically. | Pending · yes or no |
| Start gaming on DeX and play for 15 minutes. Check fullscreen edges, audio, input and stalls. | Full screen on 0.22.1, about 4 seconds after opening. A 15-minute session is pending |
| Exit the player to limaboot without shutting down. | Failed on 0.22.1 · DeX home screen instead of limaboot. Repeat on 0.22.4 |
| Resume the same desktop with the controller. | Pending · time and focus |
| Return and confirm Stop gaming. Verify normal OS shutdown with the outlet still on. | Done by 18:13 · 0.0 W, outlet on |
| Physically verify shutdown again. Repeat the same timed watt readings. | Pending · times and watts |
| Next day, confirm shutdown and the room again. Select Start gaming and verify the confirmed restart and desktop handoff. | Pending · time to play and prompts |
