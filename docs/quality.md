# Quality gates

Run from the repository root with JDK 17, Python 3.10+, Android SDK 36, platform tools and ANDROID_HOME set. Test artifacts remain local. Record commit, build, device, time, result and observed failure for every hardware pass. Use Pass, Fail, Blocked or Pending. A successful build never closes a pending hardware gate.

## Automated

| Gate | Command or evidence | Pass criteria |
| --- | --- | --- |
| Source | `./tools/check` | No whitespace errors. Local Markdown destinations exist and retired controls are absent. |
| Service | Python unittest suite in agent | Identity, challenge lifetime, replay, command failures, readings and energy tests pass using fakes. |
| Display | Python unittest suite in android/tools | Reject inactive, ambiguous, mismatched, portrait and internal tasks. A caption or nonzero inset fails the borderless check. |
| Decision tables | PolicyTest and DockTest | All display, focus, rotation, room, action and boot combinations pass. |
| Integration | StationTest, OutletsTest, update and session tests | Malformed responses fail closed. Storage, expiry, versions, update cancellation and reading windows are checked. |
| Protocol E2E | SessionE2ETest | The JVM launches loopback Python fixtures, parses real HTTP responses, issues commands, checks replay rejection and confirms the selected outlet stays on. Real subprocess effects, sockets to Rubylight and outlet operations are mocked. Deployed TLS, Samsung services and live streaming are outside this gate. |
| Packaging | Release R8, Android lint and tools/verify.py | Release APK under 2 MiB, valid archive, no private key files, no new permission names, no errors, no unreviewed lint categories, all required JVM suites present with no skipped cases. Review dependency and target SDK advisories separately. |
| Android UI | `./tools/check-device SERIAL` | Supply one unlocked device. The runner installs only QA packages, refuses an existing QA install and removes its own packages on exit. Require an explicit passing instrumentation result. |

The Android suite uses the real composables with an isolated port. It injects logical window sizes, display changes, A presses and D-pad input. Cancel must receive confirmation focus. Down from Return to Nightjar must reach the keep-on action. Actual HDMI, device rotation, controller mapping and task placement still require observation. Run the host gate before the device gate. Avoid running both builds concurrently.

## Manual regression matrix

| Setup and steps | Required result |
| --- | --- |
| Phone only, rotate twice. Repeat at larger system font and in a resized window. | One PC identity, the same power and switch controls, accessible outlet rows. No Start gaming, fit command or Nightjar launch. |
| Open a confirmation, cancel it, then repeat and let it expire. Leave the app with a dialog open. | No call on cancel, timeout or return. Never confirm a live power operation for QA. |
| Connect one external display with the phone unlocked. Repeat with zero, one and multiple controllers. | Routine opens the dashboard. Controller count tracks physical devices. No automatic game, restart or power command. |
| Switch to mirroring, background the dashboard or unplug HDMI during preparation using a simulated host. | No launch on the phone. Reconnect without an implicit restart. |
| Open Check fit. Inspect the four edges, circle and inset guides. Exit and return from Nightjar. | No clipped controls or stretched circle. Verify caption absence separately. Record HDMI input and refresh rate. |
| Simulate both rooms off, one on, duplicate rooms, malformed payloads, conflicting hosts, stale challenges and a missing relay acknowledgement. | Explicit room and confirmation for safe startup. No command on conflict or bad credentials. Never switch off the other room. |
| Simulate pending update, denied installer consent, cancellation, expired probe and DND access loss. | Recover without duplicate launch or silent rule leak. Old stream evidence cannot authorize launch. |
| Simulate exit with Windows instance changed to Fedora, then changed to another Windows instance. | No shutdown. Repeat with matching instance and verify one shutdown with zero relay writes. |
| Windows available during a dedicated field session. Test HDMI audio, USB/Bluetooth controllers, LAN and remote paths and return from Nightjar. | Follow [performance checks](dex.md#performance-and-acceptance). Record real frame and temperature observations separately. |
| Disconnect DeX and inspect personal home, lock screen and interruptions. | Personal wallpaper, launcher and previous notification rules preserved. |

## Field record

The Philips HDMI 2 profile was verified at 1080p60 with Original selected. The owner confirmed all edges are visible. Samsung saved the DeX Started routine. The external dashboard moved from the phone to the monitor without requiring a controller. Fullscreen was verified after one-shot task placement. Automatic border removal after a cold start is still open. Native wallpaper installation, cold reconnect, Windows gameplay, long-run thermals and end-to-end latency remain pending. Live power effects are excluded from automated and manual QA.

### 0.16.1 candidate

The host gate passed 14 Python agent tests, three placement tests and 41 JVM tests. Android lint emitted 15 advisories and zero errors. The isolated Android runner passed 11 tests on a Galaxy S25 FE and removed both QA packages. The controller events in those tests were synthetic. On the installed candidate, opening the app on the phone moved it to the Philips display. Its first window was freeform. A one-shot placement operation then reported fullscreen without a caption. This is a reproducible manual limitation.
