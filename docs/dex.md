# Samsung DeX as a gaming console

Samsung lists [DeX support for the Galaxy S25 FE](https://www.samsung.com/uk/smartphones/galaxy-s/galaxy-s25-fe-jetblack-128gb-sm-s731bzkdeub/). Its [SM-S731B update history](https://doc.samsungmobile.com/SM-S731B/035770251009/eng.html) documents Android 17 with One UI 9 in build `S731BXXU9CZIF`. These notes cover a phone driving an external display. Keep the existing wired hub, controllers and Windows Desktop entry. The goal is a single transition from limaboot to Umbreon with no extra launcher, overlay or persistent service.

## Evidence and open questions

Check the [Samsung Brazil release record](https://doc.samsungmobile.com/SM-S731B/035770251009/por-br.html) and Software update on the handset. Rollouts vary. Check Galaxy Store separately. No additional module is required.

Use a single Windows startup path for Playnite Fullscreen with your chosen theme. Keep [Rubylight](https://github.com/RamazanKara/Rubylight/releases/tag/v8.1.7) and [Nightjar](https://github.com/RamazanKara/nightjar/releases/tag/v8.1.7) paired. Verify the actual HDMI refresh rate separately from the internal panel.

## Design contract

**System desktop.** Use one extended desktop, a static black background if separately configurable, dark appearance and a single prominent limaboot shortcut where supported. Keep Nightjar reachable in Apps. Leave personal wallpaper, shortcuts, SIM, alarms, Bluetooth, notifications and the phone's launcher unchanged outside a session. Do not install a replacement desktop or change global animation scales. Check whether personal notifications or recent apps appear on the TV before screen sharing.

**Console surface.** At 1920 × 1080, use 6% side margins, 5% vertical margins, a small white limaboot mark and controller count, left-aligned Desktop and one primary white pill. Keep the right side mostly black, optionally with a static dim contour. Use #000000, #FFFFFF, #B0B0B0, and translucent white borders. No wallpaper animation, audio, continuous telemetry or game catalog here. At 1080p target roughly 64–80 px headings and 26–32 px action text, then scale with Android density, user font settings and actual window size. Preserve 48 dp minimum controls. Keep controls within TV safe bounds and reflow on narrow or resized windows.

**Interaction.** Start on the primary action with visible keyboard/gamepad focus and a high-contrast outline. Support D-pad, confirm, Back, pointer and touch. Offer a 120–180 ms opacity transition and brief 0.97 press scale, respecting reduced motion. Use the native gamepad mapping instead of assuming button labels. During playback all input belongs to Nightjar. No interception of Home, Guide or volume buttons. Test that the existing Umbreon guide script receives the intended input.

| State | Visible content | Behavior |
| --- | --- | --- |
| Ready | Start gaming, power action, PC controls | Wait for an explicit selection. |
| Preparing | One current operation, Cancel | Run independent readiness checks concurrently. Avoid fake countdowns and success toasts. Skip applies only to update preparation. |
| Handoff | Nightjar on the chosen display | A started activity does not confirm video, fullscreen or latency. |
| Return | Stop gaming, Return to Nightjar | Restore the phone and offer verified Windows shutdown. |
| Recovery | One actionable reason and retry | Keep power unchanged. Never equate a network error with shutdown. |

## Architecture and implementation priorities

1. **P0 — Establish a baseline.** Record the connected display modes, current window bounds, HDMI audio route and controller behavior in each room. Confirm updates on the handset. Install only an offered stable OTA outside a session, then recheck DeX before changing another variable. Avoid manual firmware flashing and forced refresh settings.
2. **P1 — Harden dock recognition.** [Current launch logic](../android/app/src/main/java/dev/lima/limaboot/MainActivity.kt) uses a non-default presentation display, landscape configuration, paired host, Windows status and a Rubylight probe. A presentation flag alone cannot identify a wired Samsung dock. Use the [activity's current display](https://developer.android.com/develop/adaptive-apps/guides/support-connected-displays), observe display changes only while visible and revalidate display, and focus after every asynchronous wait. Exclude private, invalid or ambiguous targets. If uncertain, require explicit Start gaming. Never persist a transient display ID. Do not trigger twice on focus changes or reconnect.
3. **P1 — Input.** [Controller detection](../android/app/src/main/java/dev/lima/limaboot/Console.kt) accepts one or more physical gamepads and [joysticks with axes and action buttons](https://developer.android.com/games/sdk/game-controller/controller-input). Composite interfaces sharing a positive controller number count once. Other devices use their Android input IDs. No fixed count is required. A controller may connect after startup. During play Nightjar handles reconnection and player limits depend on the streaming stack and game.
4. **P1 — Fullscreen handoff.** Start limaboot on the monitor. Keep the display-scoped launch request and [Samsung bounds hint](https://developer.samsung.com/samsung-dex/modify-optional.html). A maximized window can retain system chrome. [Android immersive mode](https://developer.android.com/develop/ui/views/layout/immersive) alone cannot hide a desktop caption. Validate the actual game surface separately after [Nightjar's shortcut](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/ShortcutTrampoline.java) builds its activity stack. Use the DeX fullscreen window control once if required and test persistence. If placement fails, evaluate [Nightjar's own output selector](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/GameVideoOutput.java) where exposed. [Dual screen](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/DualScreen.java) excludes presentation displays. Avoid a second stream.
5. **P2 — Return and maintenance.** Keep [limaboot's DND rule](../android/app/src/main/java/dev/lima/limaboot/Gaming.kt), media and alarms. Avoid overlapping Samsung routines. Stop gaming restores the phone. Nightjar owns Disconnect and [may retain a background stream for two minutes](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/GameBackground.java). Test loss of HDMI, network and app process separately. Keep [Nightjar checks](gaming.md#updates) and [Rubylight maintenance](https://github.com/RamazanKara/Rubylight/blob/v8.1.7/docs/configuration.md) separate from OS updates. No permanent monitor, notification reader, ADB dependency or backup files.

## Keep one desktop

The external landscape home lives inside limaboot. It leaves the Samsung launcher, wallpaper and phone home screen intact. Use **Start gaming** for Desktop or the separate power action for system control. **Check fit** draws three frames at the edge, 2.5% and 5% insets, plus a circle. Compare the reported surface size with the HDMI signal. Missing edges indicate cropping somewhere downstream. An oval indicates uneven scaling. A desktop caption can cover the top even with a full-size surface. On the Philips HDMI input, use **TV options → Screen → Original** as a starting point and inspect the physical panel.

1. Connect the powered USB-C hub and TV. If the TV mirrors the phone, select **Samsung DeX** from the phone's DeX notification. [Standalone tablet mode and DeX for PC](https://www.samsung.com/us/support/answer/ANS10001955/) are separate features. Samsung dropped DeX for PC in One UI 7.
2. From the phone, choose **Console → Open on connected display**. Alternatively, open **Apps** on the bottom taskbar and launch limaboot on the TV. Use [DeX auto-start](gaming.md#dex-auto-start) to open the dashboard when docking. Use the [window's full-screen control](https://www.samsung.com/us/support/answer/ANS10002880/) when available. The streaming client controls playback.
3. Close unrelated windows before disconnecting. The [One UI 8 redesign notes](https://www.samsung.com/us/support/answer/ANS10001972/) describe earlier session-restore limitations. The [Brazilian firmware history](https://doc.samsungmobile.com/SM-S731B/035770251009/eng.html) later introduced remembered window positions and sizes. Verify that fullscreen persists independently after a reconnect. DeX has its own app order, lacks Apps menu folders, and can show duplicate taskbar icons. Themes affect icons only.
4. On [One UI 9](https://doc.samsungmobile.com/SM-S731B/035770251009/eng.html), use the top window menu to move an app between desktops and **Recents** to preview them. On the S25 FE, **Auto hide status bar and taskbar** appears in Samsung DeX settings and is disabled without a connected display. Enable it on the monitor if available.

## Match the TV and stream

Open **Settings → Connected devices → Samsung DeX → Connected display**. [Samsung documents per-display resolution, position, and rotation](https://www.samsung.com/us/support/answer/ANS10001972/) starting with One UI 8. Start with 1920 × 1080 at 60 Hz if available. Check the TV's input information and set the stream separately. Verify 1440p, 4K, or higher refresh rates with the actual hub, cable, and TV before using them as defaults.

## Limit charging while docked

Consider **Settings → Battery → Battery protection → Maximum → 80%** only if the user accepts a device-wide charging cap. Keep the existing personal setting by default. [Samsung offers 80%, 85%, 90%, and 95% since One UI 7](https://www.samsung.com/uk/support/galaxy-battery/battery-protection-tips/).

[Game Booster's USB PD charging pause](https://www.samsung.com/au/support/apps-services/pause-usb-pd-power-delivery-charging-when-gaming-feature-on-your-galaxy-device/) is separate. It requires a running game, at least 20% battery, and a USB PD charger supporting PPS at 25 W or more. Samsung does not confirm that this hub passes PPS or that Game Booster recognizes the streaming client. Test power flow before choosing a charging policy. Do not force bypass charging or disable thermal controls.

## Performance and acceptance

Use wired video. For a TV, enable Game mode and disable motion interpolation and overscan if available. Prefer the existing 5 GHz or 6 GHz LAN where stable. Verify the actual path in both rooms. For remote use, determine whether [Tailscale is direct or relayed](https://tailscale.com/kb/1257/connection-types). A direct connection still needs measurement. Do not disable the VPN globally.

- Start with 1080p60 SDR, hardware decode, Low latency pacing and the current automatic bitrate. Compare 15 Mbps fixed locally as a single-variable test. On unstable links compare 720p60 at 8 Mbps and Balanced pacing separately. Leave frame generation, microphone forwarding, recording and permanent overlays off. These are test presets, not measured optima.
- Start with automatic audio. Verify HDMI sound after plugging in each controller. Use TV / HDMI in [Nightjar](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/res/values/strings.xml) if USB audio takes over. Test the existing background mute setting when the phone gains focus. Do not change call routing.
- Use one controller wired as a baseline, then add available controllers one at a time, then Bluetooth. Test navigation, simultaneous inputs, hot-plug and player order. Confirm no speaker or microphone endpoint changes unexpectedly.
- Verify phone-screen dimming or sleep without locking out the stream. Keep the phone's security timeout intact. Test raised refresh rates only after confirming host, stream, hub and display support together.

For **each room**, run three launches, one 15-minute repeatable game scene per candidate and a 45-minute final run. Use temporary diagnostics only. Keep a single comparison in the test report. No persistent telemetry. Record time to first controllable frame, negotiated resolution/Hz, rendered fps, drop rate, network jitter, decode time, thermal status, battery change and charging state. Use an external high-speed camera only if available to measure end-to-end button-to-screen delay. Network and decode counters alone cannot establish that delay.

Proposed gates: three successful launches on the correct display, no duplicate play requests or unwanted power actions, no persistent system chrome or personal banners, both controllers usable, HDMI audio retained, no thermal warning, no stream disconnects, and less than 1% dropped frames where measurable. Compare against a manual Nightjar launch on the same path. A hidden warning is not evidence of a healthy link. Repeat after unplugging HDMI, reconnecting the controller, canceling an update and stopping gaming. Mark unobserved cases as pending.
