# Runtime boundaries

## One dashboard

`Dashboard.kt` renders PC state, actions and power readings from `DashboardPort`. Compact and wide layouts reuse Status and Power. An eligible external display in either orientation adds Start gaming and fit diagnostics. A controller is optional. The port exposes configured roles and confirmation requests. It cannot read tokens, write outlets or launch an activity. The QA implementation has no access to the real station.

`Panel.kt` owns the operation lifetime, refresh cadence, pending confirmation, energy windows and boot deadline. It accepts one outstanding confirmation, expires it after 30 seconds and reads the target again. The session counter invalidates unfinished checks on departure. A request already accepted by the OS or the cloud cannot be recalled. The live refresh pauses during confirmations and startup. During a gaming session the dashboard does not poll.

`Station.kt` parses role-specific capabilities and verifies identities. The Android transport accepts private Tailscale HTTPS URLs and disallows redirects and connection retries. The loopback agent consumes challenges and changes instance after a command. A successful status response from Windows alone does not prove that Rubylight can stream. Probe its server information before handoff. DeX startup checks every six seconds with a four-minute deadline. A probe older than 15 seconds must be repeated after an update.

## Console lifecycle

[ConsoleSession](../android/app/src/main/java/dev/lima/limaboot/ConsoleSession.kt) owns the console phase. Start and resume create distinct in-memory tickets. Each ticket belongs to one display and can be consumed once. A pause drops unfinished attempts and prompts. Only an active interruption rule or its cleanup obligation can be recovered on resume. An active session tracks local ownership of that rule. Nightjar owns actual playback.

MainActivity handles Android lifecycle callbacks, focus, display routing and the external intent. Panel handles reads, cancellation and authenticated commands. The startup check verifies the installed client certificate and exported activity before accepting a gaming request and again at dispatch. Startup can cancel uncommitted maintenance. Android owns committed installations.

Both shutdown flows consume a ShutdownRequest. Optional outlet evidence is collected before acquiring the fresh PC challenge. A failed cloud read disables the disconnect option. The user may still request OS shutdown. If shutdown is acknowledged, the review begins at acknowledgement time. A room change, loss of the loaded outlet, conflicting hosts, an observed return online after going offline or expiry closes the review. A fresh reading and a separate explicit confirmation are required before any relay-off command. Losing an acknowledgement never triggers an automatic retry.

## Transitions

| Observation | Requested action | Required evidence | Failure behavior |
| --- | --- | --- | --- |
| Both relays off | Power on | Exact room pair, selected room, confirmation and a fresh reading | Do not retry a cloud write. Report uncertain state. |
| Fedora responds | Start gaming | Confirm restart, same Fedora instance, fresh challenge | Stay on the dashboard. |
| Windows responds | Start gaming | Single verified Windows host, stream probe, eligible focused screen | Keep waiting or cancel. |
| No PC, relay energized | Start gaming | Wait for Windows only | Never cycle power. |
| Multiple PCs | Any power action | None allowed | Check connection settings. |
| Tracked game | Stop gaming | Explicit confirmation, fresh challenge and matching Windows instance | End the phone session. Leave power on. |
| Session exit | Keep PC on | Remove the app's own DND rule | Show cleanup action if access was revoked. |
| Independent shutdown review | Disconnect outlet | Manual verification and separate confirmation under [the power rules](../README.md#power-and-shutdown) | Leave power on. |

## Device boundaries

- `Dock.kt` filters secondary presentation displays. Physical product information is a conservative compatibility signal. Multiple candidate monitors block automatic movement. The app never stores display IDs across launches.
- `MainActivity.kt` checks platform support, focus, foreground and current display again before Nightjar. [Desktop.kt](../android/app/src/main/java/dev/lima/limaboot/Desktop.kt) builds the same explicit [Nightjar launcher intent](https://github.com/RamazanKara/nightjar/blob/v8.1.7/docs/FRONTENDS.md#entry-format-and-direct-intents) for entry and resume. It passes only the paired host name and Desktop. The shortcut opens from the current activity without a forced new task. Nightjar controls the lifetime of its own player activity. Returning focus is not a playback acknowledgement.
- A resumed session probes the PC services only. The original Windows instance, a ready stream, an active interruption rule and the same focused display must all be present. Leaving the screen cancels the check. A new monitor can receive the controls without inheriting permission to resume playback. The phone may end an existing session after HDMI loss. It cannot launch or resume streaming locally.
- `Gaming.kt` owns a separate Android interruption rule, session identity and expiry. `Installer.kt` and `Updates.kt` handle verified standalone Nightjar updates independently of agent configuration.
- `Outlets.kt` owns the direct Smart Life path. Cloud wattage can be stale. A silent network, a missing measurement or a low reading cannot independently authorize a disconnect.
- Samsung owns desktop chrome and wallpaper. The live TV path does not require developer tools. Use the optional placement diagnostic only on a trusted test device.
- The Windows agent operates independently of Fedora. Keep GRUB on Windows by default. Never install streaming tools on Fedora to validate Windows behavior.

## Change standard

Add a failing regression case before fixing an observed behavior. Keep new transport effects outside composables. Make retries explicit for state changes. Keep active credentials, private addresses and test reports out of Git. Update [quality checks](quality.md) and operator instructions with control changes. Require an explicit hardware result before marking an untested path verified.
