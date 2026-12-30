# DeX customization limits

Researched December 29, 2026 for a Galaxy S25 FE (SM-S731B), Android 17, One UI 9 and a wired external display. This page covers what the platform supports. See [Samsung DeX setup](dex.md) for operation. The field notes below distinguish local observations from vendor documentation.

**Recommendation:** Keep Samsung's DeX desktop. Set a black wallpaper by hand if the menu allows it, and let limaboot draw its own full-screen home. Do not add a launcher, a Good Lock dependency or wallpaper code.

- **Documented**: stated by the linked vendor source for the version shown.
- **Unverified**: no primary source found for One UI 9 on this phone. Check on the handset.

## Summary

| Goal | Supported route | Status on S25 FE, One UI 9 |
| --- | --- | --- |
| Desktop wallpaper | Samsung DeX settings | Disabled on the connected Philips TV |
| Wallpaper from limaboot | None specific to DeX | Avoid. May change the phone wallpaper |
| Higher resolution | DeX settings, then MultiStar if needed | Settings documented since One UI 8. MultiStar result unverified |
| Themes | App icons only | Documented since One UI 8.0 |
| Replacement DeX desktop | No Samsung route found | Unverified. Do not depend on it |
| Full-screen limaboot | Window control or Android API | Launch bounds filled the monitor. The desktop caption remained until task relocation. |
| System keys in Nightjar | Android keyboard capture | API documented. DeX behavior unverified |

## Version baseline

- Samsung's [SM-S731B history](https://doc.samsungmobile.com/SM-S731B/035770251009/eng.html) lists One UI 9 first in build `S731BXXU9CZIF`. The newest build listed is `S731BXXSBCZK3`, Android 17 with the November 2026 patch. Regional rollouts vary.
- One UI 9 notes for DeX cover only moving windows between desktops and desktop previews in Recents. They list no wallpaper, launcher or keyboard change. Remembered window sizes and positions arrived in an earlier build.
- DeX was [redesigned in One UI 8.0](https://www.samsung.com/us/support/answer/ANS10001972/). Treat older DeX instructions as historical unless the handset confirms them.

## Wallpaper

**Try by hand.** With DeX active on the monitor, open **Settings → Samsung DeX**. If it is not there, try **Settings → Connected devices → Samsung DeX**. Samsung says this menu can [customize the wallpaper](https://www.samsung.com/us/support/answer/ANS10001955/), and its [tablet guide](https://www.samsung.com/us/support/answer/ANS10003426/) lists Wallpaper with the connected display settings. Neither page confirms the S25 FE on One UI 9.

An [older Samsung guide](https://www.samsung.com/nz/support/mobile-devices/accessories-galaxy-s8-how-to-customise-the-background-on-samsung-dex/) uses a right-click on the desktop. That gesture is unverified on the redesigned DeX. Before applying an image, note the phone wallpaper and check that it did not change.

**Do not automate.** [`WallpaperManager`](https://developer.android.com/reference/android/app/WallpaperManager) exposes home (`FLAG_SYSTEM`) and lock (`FLAG_LOCK`) targets, with no public DeX target. AOSP's [per-display design](https://source.android.com/docs/core/display/multi_display/system-decorations) suggests using a display context, but describes it as work for the device maker, not a guarantee to apps. A call could replace the personal wallpaper. Live wallpaper on DeX is also unverified.

limaboot's in-app backdrop needs no wallpaper permission and covers the desktop while full screen.

## Good Lock

Samsung's [Good Lock overview](https://www.samsung.com/in/support/mobile-devices/explore-good-lock-and-how-its-applications-enhance-your-samsung-device/) warns that availability varies by device and software version.

- **MultiStar** lists three DeX features: high resolution regardless of accessories, more simultaneous apps, and relaunching recent apps when DeX starts or ends. The page does not say which work on One UI 9. Try the built-in [per-display resolution setting](https://www.samsung.com/us/support/answer/ANS10001972/) first. MultiStar cannot be assumed to bypass hub, cable or TV limits.
- **Home Up** customizes One UI Home, and **Theme Park** creates themes. Neither entry mentions DeX. Samsung says DeX applies themes [only to app icons](https://www.samsung.com/us/support/answer/ANS10001972/).

None of these is needed for 1080p60 gaming. Leave automatic relaunch off so unrelated windows do not compete with limaboot.

## Full screen

DeX on One UI 9 opens apps in windows on an external display. limaboot handles its own window and the player's separately:

1. **limaboot:** the activity is declared with `resizeableActivity="false"` and the `com.samsung.android.multiwindow.nonresizeable` marker. One UI 9 opens a task with both in full screen and draws no caption. Neither is enough alone. If DeX still gives it a window, limaboot moves its own task out when it gains focus.
2. **Nightjar's player:** the player starts in a new task that limaboot cannot configure. DeX rejects launch bounds that match the display and ignores a full-screen launch mode. With the [one-time setup](dex.md#display-and-interaction), [limaboot](../android/app/src/main/java/dev/lima/limaboot/Placement.kt) looks for the player on the selected display and asks SystemUI to move that task out of the desktop. It checks the result, tries at most three times with about two seconds between requests, and stops after about 30 seconds.
3. **The way back:** repeating that request puts the DeX home screen in front of limaboot, so closing the game shows the home screen. limaboot checks the order for a few seconds. If needed, it becomes transparent and moves itself right behind the player. An opaque window would stop the player, and Nightjar ends the stream when it stops.
4. **A lost connection:** Nightjar closes the player and opens another in a new task, which DeX places in a window again. limaboot keeps watching the order until it is steady and fills the display with the new player. If limaboot returned to the front or its process ended, it starts watching again when it resumes.
5. **By hand:** the [full-screen icon](https://www.samsung.com/us/support/answer/ANS10002880/) at the top right of a window still works. Maximize is a separate control and keeps the caption.

`DUMP` and `PACKAGE_USAGE_STATS` are development permissions. Android never shows a prompt for them. They let an app read system diagnostics, so the code keeps only the order and window mode of the Nightjar, limaboot and home screen tasks. The command lists every open task, and limaboot discards the rest without storing it. Asking for a single package would avoid that, but it waits up to several seconds for the player to answer. Only the player and limaboot are moved. The code never starts a service or changes system settings. The shell command is not a public API, and a One UI update can remove it. In that case the player opens in a window as before, and the activity report says so.

[`requestFullscreenMode`](https://developer.android.com/reference/android/app/Activity#requestFullscreenMode(int,%20android.os.OutcomeReceiver%3Cjava.lang.Void,java.lang.Throwable%3E)) was removed from the app. One UI 9 on the S25 FE refused every request.

[Hiding system bars](https://developer.android.com/develop/adaptive-apps/guides/support-desktop-windowing) does not remove the header in desktop windowing. A transparent caption only lets the app draw behind it, and the window buttons remain. AOSP's [desktop-first mode](https://source.android.com/docs/core/display/desktop-windowing) opens apps in windows by default, but Samsung may differ.

Samsung's [DeX manifest hints](https://developer.samsung.com/samsung-dex/modify-optional.html) predate the redesign:

- `com.samsung.android.dex.launchwidth` and `launchheight` are marked deprecated since Android O. Do not add them.
- `com.samsung.android.sdk.multiwindow.deXLaunchWidth` and `deXLaunchHeight` are documented as maximum window sizes. They had no useful effect on One UI 9 and were removed.
- `com.samsung.android.dex.transient_bar_delay` delays the hover bar in full screen. It is a low-risk experiment for limaboot's own activity and cannot affect Nightjar. One UI 9 support is unverified.

Launch options are requests. Nightjar's own activity controls its window.

## Keyboard

- **limaboot:** normal focus, arrow, Enter and Back handling is enough. Do not capture system keys.
- **Nightjar:** Android 16.1 added [`setKeyboardCaptureEnabled`](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#setKeyboardCaptureEnabled(boolean)) with the normal-level [`CAPTURE_KEYBOARD`](https://developer.android.com/reference/android/Manifest.permission#CAPTURE_KEYBOARD) permission. Home, Overview and Power stay with the system. Holding Escape exits capture.
- [Nightjar 8.1.7](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/GamePcKeyboardInput.java) uses that API and falls back to Samsung's `SemWindowManager.requestMetaKeyEvent` through reflection. The fallback is not a public Android API. Capture is a Nightjar setting that [can be limited to full screen](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/preferences/PreferenceConfiguration.java), so a windowed stream may not receive system keys. Test Alt+Tab, the Windows key and Escape while streaming.
- **Layout:** in DeX, use **Settings → General management → [Physical keyboard](https://www.samsung.com/us/support/answer/ANS10001955/)**.

Samsung's published [DeX shortcut list](https://developer.samsung.com/sdp/blog/en/2017/06/22/samsung-dex-dex-launcher) dates from 2017. Do not present it as current.

## Alternative launchers

- Android defines [`SECONDARY_HOME`](https://developer.android.com/reference/android/content/Intent#CATEGORY_SECONDARY_HOME) for home activities on secondary displays. [AOSP](https://source.android.com/docs/core/display/multi_display/system-decorations) consults the selected launcher and can fall back to the system default. The device maker controls the final behavior.
- No Samsung source was found that offers a DeX launcher picker or confirms that One UI 9 honors a third-party `SECONDARY_HOME`. This is missing evidence, not proof that it is blocked.
- Changing the default home app affects the phone. A third-party launcher opened inside DeX is just another app window.

Keep limaboot a normal app, without `HOME` or `SECONDARY_HOME`. Add its shortcut to the DeX desktop or taskbar if the handset offers that.

## Avoid

ADB display overrides, hidden Samsung APIs, modified firmware, overlays and accessibility services used to force the layout. They are not needed for this setup, and updates can break them.

## Field notes and reproducible checks

The S25 FE ran Android 17 and One UI 9 in extended mode with a Philips Google TV over USB-C and HDMI. Connected display showed a disabled wallpaper control. Auto hide status bar and taskbar and Play sound on connected display were both enabled. The phone reported one 8BitDo Ultimate 2C Wireless controller. A cold launch addressed to the phone moved limaboot to the TV with the controller present. The app does not wake itself just because a cable was inserted.

The TV's Android compositor reported 3840 × 2160 at 60 Hz. The phone saw only 1920 × 1080 at 60 Hz for this connection. The TV's HDMI input was black in an Android capture. A [scrcpy display selection](https://github.com/Genymobile/scrcpy/blob/master/doc/video.md) on the phone targets the real DeX display for diagnostics. Its capture rate is independent of the HDMI signal. Disconnect diagnostic mirrors before measuring game latency.

### Fullscreen procedure

A freeform task with 1920 × 1080 bounds kept a 40 px caption despite immersive flags. These notes describe the builds before 0.22.0.

On December 29, 2026 this was checked on the S25 FE with limaboot 0.20.0 and 0.21.0:

- `requestFullscreenMode` was refused on every attempt, and the app received no callback. Launching with a fullscreen windowing mode also opened a freeform window.
- The window icon removed the caption and filled 1920 × 1080 without a developer tool. Android calls this state immersive. The task stays freeform and still reports multi-window mode, so limaboot reads the caption inset instead.
- With that icon, the state survived opening Nightjar and returning to the same limaboot window. An in-place app update kept it in two of three trials. A force-stop ended it. Persistence after closing the window normally was not established.
- Nightjar's PC list opened in a separate window with its own caption and icon. Its player activity is declared `singleTask`, so it is expected to use its own window as well. The owner's session later confirmed it: the stream played in a small window over limaboot.

[Android Authority](https://www.androidauthority.com/samsung-dex-one-ui-8-full-screen-3582164/) documented a long press on Maximize after maximizing in One UI 8. [Samsung Community](https://eu.community.samsung.com/t5/mobile-apps-services/help-with-new-dex-in-one-ui-8/m-p/13305735) discusses the same symptoms. Menu paths and [keyboard shortcuts](https://www.reddit.com/r/SamsungDex/comments/1r0m7lp/) vary by build.

[Omdroid's tablet experiment](https://github.com/zweck/omdroid/blob/main/docs/omarchy/fullscreen.md) suggested testing the WindowManager Shell task operation on a physical external display. On this phone the operation moved both limaboot and Nightjar's client window into fullscreen separately. Both tasks measured 1920 × 1080 without a caption. A launcher re-entry restored freeform. No persistence across reconnects is assumed. No Windows stream was running.

The optional [diagnostic helper](../android/tools/dex_fullscreen.py) requires an authorized ADB connection. From the repository root, use the phone serial and the package currently focused on the monitor. Omit --apply for inspection.

```sh
python3 android/tools/dex_fullscreen.py "$PHONE_SERIAL" br.dev.estacao --apply
python3 android/tools/dex_fullscreen.py "$PHONE_SERIAL" com.butterpollo.client --apply
```

This is a one-shot developer tool. It checks shell support and task identity before moving a single freeform task, then verifies geometry and caption state. It never starts apps or runs a resident service. Shell support and dump formats can change. Daily use does not need it. It remains useful to inspect placement after a system update.

## Community approaches evaluated

| Reference | What transfers to this setup | Trade-off |
| --- | --- | --- |
| [Xfce rice](https://www.reddit.com/r/SamsungDex/comments/1hjzcn1/dex_inspired_xfce_rice_in_termux_in_dex/) | A clear home workspace, monochrome backdrop and focused navigation | [Termux:X11](https://github.com/termux/termux-x11) adds an Android app and companion package for Linux apps |
| [Ubuntu-inspired tablet](https://www.reddit.com/r/SamsungDex/comments/1wa41nw/if_i_cant_have_my_dex_look_like_windows_on_my_tab/) | Consistent icons and restrained navigation | The author uses MultiStar, wallpaper and Edge panels on a tablet. The external wallpaper setting was disabled here |
| [TV launcher demo](https://www.reddit.com/r/SamsungDex/comments/1yvo5ct/i_made_a_tv_launcher_for_samsung_dex/) | Controller focus, large targets and few actions from the couch | The author describes a simulated demo on a different device |
| [Floating Linux apps](https://www.reddit.com/r/SamsungDex/comments/1wi5di0/floating_linux_gui_applications_on_dex/) and [Breadstick](https://breadstick.io/) | Separate windows for development tools | Adds a Linux environment to a phone already running native streaming software |
| [Dextop 2.0](https://www.reddit.com/r/SamsungDex/comments/1yh68xk/dextop_20_a_completely_free_alternative_to_linux/) and its [release notes](https://github.com/NarYuki/Dextop/releases/tag/v2.0.0) | Independent windows and a full desktop | Linux apps and privileged DeX management are separate features |
| [PXS Desktop](https://www.reddit.com/r/SamsungDex/comments/1ydjszx/linux_on_dex_ended_in_2019_pxs_desktop_for/) | A cohesive dock and launcher | The author describes a separate desktop with optional Debian and Xfce |
| [DeX on Windows](https://www.reddit.com/r/SamsungDex/comments/1yi3mmp/i_found_a_way_to_launch_dex_in_windows_after/) and [dex-any-os](https://github.com/jroachgit/dex-any-os) | Convenient diagnosis from a computer | A virtual display diverges from the physical HDMI output |
| [DX Manager](https://www.reddit.com/r/SamsungDex/comments/1ywcm0f/dx_manager_update_native_dex_at_up_to_120_fps/) and [upstream releases](https://github.com/maze-mei/DX-Manager/releases) | Separating capture rate and panel refresh | The author's experimental 120 FPS path uses a PC monitor. It does not change the hub's advertised modes |
| [120 Hz report](https://www.reddit.com/r/SamsungDex/comments/1x6dqhj/dex_now_runs_at_120hz/) | Check actual output after firmware changes | A Fold report cannot establish 120 Hz support on this S25 FE and TV |

Keep the physical path at 1080p60 SDR. Measure actual rendered frame pacing, decoding, network drops, controller latency and temperature during a Windows stream before increasing bitrate or changing codec. App startup frames alone cannot measure game performance.

## What the DeX app list changes for streaming

The [community app list and discussion](https://www.reddit.com/r/SamsungDex/comments/1xsdcid/master_list_of_must_have_apps_for_the_fullest/) covers desktop replacement, office work and gaming. For a dedicated Windows stream, prioritize getting the picture to the right surface, keeping controller mappings predictable and measuring the network path. None of these checks requires a new launcher.

| Candidate | Decision for this setup |
| --- | --- |
| [Game Booster +](https://www.samsung.com/in/support/mobile-devices/explore-good-lock-and-how-its-applications-enhance-your-samsung-device/) | Consider only if Samsung fails to treat Nightjar as a game and a specific Game Booster feature is needed. Test category recognition first. Keep remapping in one place. A category change alone does not establish faster decoding or charging bypass. |
| [Sound Assistant](https://galaxystore.samsung.com/detail/com.samsung.android.soundassistant) | Per-app volume is useful if another app competes with the stream. Keep HDMI as the media route. Simultaneous playback would conflict with the quiet session goal. |
| [Popup Factory 2](https://play.google.com/store/apps/details?id=com.rhyshan.popupfactory2) | Its grouped pop-up launches target multi-window workflows. They provide no documented guarantee that a DeX task loses its caption. |
| [MultiStar](https://www.samsung.com/in/support/mobile-devices/explore-good-lock-and-how-its-applications-enhance-your-samsung-device/) | Revisit only for a missing display mode. A resolution option is not proof of HDMI refresh rate. |
| Moonlight and remote desktop alternatives | Keep the paired Nightjar client and Rubylight host. Before changing a codec or bitrate remotely, check whether [Tailscale is direct or relayed](https://tailscale.com/docs/reference/device-connectivity) during traffic. A direct route is generally preferable. |

### Nightjar 8.1.7 field research

1. **External desktop.** limaboot starts Nightjar on the same eligible DeX display. Verify actual window mode on every cold start.
2. **Client research.** Nightjar also has a separate video output selector. Phone-side streaming is outside the limaboot workflow.

The second path is a candidate for avoiding desktop chrome. [GameVideoOutput](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/GameVideoOutput.java#L186-L225) creates a [fullscreen presentation](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/ui/StreamPresentation.java#L49-L60) only for a different output display. The [shortcut entry point](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/ShortcutTrampoline.java#L251-L260) and [intent builder](https://github.com/RamazanKara/nightjar/blob/v8.1.7/app/src/main/java/com/limelight/utils/ServerHelper.java#L212) do not forward that internal selection. Do not persist Android display IDs or assume an undocumented launch extra will select the output. Verify this path on a live Windows stream before changing the default.

Use the external desktop for acceptance with a repeatable scene, 1080p60 SDR, codec, bitrate, network and controller. Check HDMI audio, return to the game after reconnect, player order and stream exit. Compare Low latency with Balanced independently only after selecting the output path. [Nightjar statistics](https://github.com/RamazanKara/nightjar/blob/v8.1.7/docs/faq.md#is-the-overlay-latency-the-delay-i-feel) distinguish network, host, decoding and display waits. End-to-end controller latency requires an external measurement.
