# Samsung DeX as a gaming console

Samsung lists [DeX support for the Galaxy S25 FE](https://www.samsung.com/uk/smartphones/galaxy-s/galaxy-s25-fe-jetblack-128gb-sm-s731bzkdeub/). Its [SM-S731B update history](https://doc.samsungmobile.com/SM-S731B/035770251009/eng.html) documents Android 17 with One UI 9 in build `S731BXXU9CZIF`. These notes cover a phone driving an external display. Keep the existing wired hub, controllers and Windows Desktop entry. The goal is a single transition from limaboot to Umbreon with no extra launcher, overlay or persistent service.

## Evidence and open questions

Check the [Samsung Brazil release record](https://doc.samsungmobile.com/SM-S731B/035770251009/por-br.html) and Software update on the handset. Rollouts vary. Check Galaxy Store separately. No additional module is required.

Use a single Windows startup path for Playnite Fullscreen with your chosen theme. Keep [Rubylight](https://github.com/RamazanKara/Rubylight/releases/tag/v8.1.7) and [Nightjar](https://github.com/RamazanKara/nightjar/releases/tag/v8.1.7) paired. Verify the actual HDMI refresh rate separately from the internal panel.

## Vanta desktop

The validated display profile is HDMI 2, 1920 × 1080 at 60 Hz, 16:9, **Screen → Original** on the Philips TV. The owner confirmed that all four edges are visible. Verify other TVs independently. Leave sharpness, refresh rate and global animation scales at their current values until a comparison demonstrates a benefit.

![Vanta desktop artwork](vanta.webp)

The static [Vanta wallpaper](vanta.webp) uses the limaboot mark and overlapping silver contours on black. Render a 3840 × 2160 PNG with `java -Djava.awt.headless=true tools/Vanta.java vanta.png` from the repository root. Open the image in Gallery and select a dedicated **Samsung DeX** wallpaper target only if the firmware offers one. Cancel if the only targets are the phone home or lock screen. The S25 FE editor required a privileged settings permission during testing. The app does not request that permission. Wallpaper installation remains a separate manual check.

Use one desktop with auto-hide for status bar and taskbar, HDMI audio and the [Samsung routine](gaming.md#dex-auto-start). The system launcher, icons and personal screens remain under One UI control. Keep limaboot available from the DeX taskbar if pinning is supported.

## Display and interaction

The phone and monitor share one power dashboard. A narrow window stacks the PC and outlet sections. A wide window uses two columns. The DeX dashboard adds the Desktop action. Open the monitor icon for **Display and controls**. It shows the output mode and nominal refresh rate, safe area in window pixels, detected controller count and a local session report. The output refresh rate is independent of decoded game FPS. **Check fit** draws a white edge, 2.5% and 5% inset guides and a circle. Missing edges can indicate cropping. A stretched circle suggests nonuniform scaling. A 1920 × 1080 task may still have a desktop caption.

limaboot opens in full screen without a title bar. Nightjar's player needs a one-time setup from a computer with an authorized ADB connection:

```sh
adb shell pm grant br.dev.estacao android.permission.DUMP
adb shell pm grant br.dev.estacao android.permission.PACKAGE_USAGE_STATS
```

After that, limaboot moves the player out of its window each time it starts or resumes a session. The setup survives app updates and restarts. Uninstalling limaboot removes it, and `adb shell pm revoke` with the same names undoes it. Without it, Connections says so and the startup screen points to the full-screen icon at the top right of the Nightjar window. [How it works](dex-platform.md#full-screen) explains the limits.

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

Proposed gates: three successful launches on the correct display, no duplicate play requests or unwanted power actions, no persistent system chrome or personal banners, all attached controllers usable, HDMI audio retained, no thermal warning, no stream disconnects, and less than 1% dropped frames where measurable. Compare against a manual Nightjar launch on the same path. A hidden warning is not evidence of a healthy link. Repeat after unplugging HDMI, reconnecting the controller, canceling an update and stopping gaming. Mark unobserved cases as pending.
