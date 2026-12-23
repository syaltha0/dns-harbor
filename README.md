![DNS Harbor — Private DNS during Tailscale breaks](docs/banner.svg)

# DNS Harbor

[Setup](#setup) · [Updating](#updating) · [Privacy](#privacy) · [Troubleshooting](#troubleshooting) · [Build](#build-and-verify)

DNS Harbor switches Android Private DNS when you take a break from Tailscale. Pick a DNS-over-TLS provider, choose how long to stay disconnected, and let the app request a reconnect when the timer runs out.

Built for Android 12 and later. English and Turkish are included. No root, second VPN or DNS Harbor account required. Use manual mode without special access, or enable automation with a one-time permission through Shizuku or ADB.

> **Status:** in development. There is no packaged release yet, so [build the app from source](#build-and-verify). Settings and behavior may change before 1.0.

## Timed and open-ended breaks

On Home, use the arrow beside the break button to choose a duration or open the custom timer. Tap **Turn off until I reconnect** to disconnect Tailscale without scheduling a return. During a timed break, **Cancel automatic reconnect** cancels the current timer without changing your saved duration.

DNS Harbor keeps managing Private DNS while disconnected. The hold survives network changes and restarts. Tap **Connect now** or connect in Tailscale to end it. An external always-on VPN policy or another automation can still start Tailscale.

## Automatic protection

- **Protection check** on Network looks up six Google and Xiaomi telemetry hostnames and shows whether your DNS blocks them. It never connects to them.
- **Protection alerts** notify you when private DNS does not connect within 45 seconds or a check finds an unblocked address. The check repeats after a route or DNS server change, at most once every ten minutes for the same connection.
- **Breaks for a stalled tunnel** start after three failed probes through Tailscale while Android still reports a working connection. Each failed return doubles the pause, up to one hour or your saved duration, whichever is longer.
- **Breaks for apps** turn Tailscale off while a selected app is open and request a reconnect 15 seconds after you leave it. Detection takes a few seconds and needs Android usage access.
- **Backup** in Settings saves DNS servers and preferences to a JSON file and restores them, including during first setup. The file contains your DNS hostname. Keep it private.

Some systems, including HyperOS, freeze apps that are off screen. Allow background activity from **Rules** or **Permissions**. On HyperOS, choose **No restrictions**. Otherwise switching can be delayed until you open the app.

## What happens during a timed break?

| Connection | DNS behavior | Reconnection |
| --- | --- | --- |
| Tailscale active | Restores the Android settings that were in place before the break | No timer |
| Mobile data | Uses your default encrypted DNS profile | After 1–120 minutes |
| Wi-Fi | Uses your Wi-Fi profile, or the default profile if you did not set one | Same timer across network changes |
| Wi-Fi with a matching DNS exception | Keeps the network DNS settings | Same timer |
| Another VPN | Leaves it in control | Paused until that VPN disconnects |

The app asks Tailscale to reconnect. It cannot force the VPN to connect if Android blocks background work or Tailscale needs you to sign in.

## Setup

1. Install [Tailscale for Android](https://tailscale.com/download/android) and connect once to approve the VPN.
2. [Build](#build-and-verify) and install the app. Choose English or Türkçe and decide whether to keep local diagnostics.
3. Enter a DNS-over-TLS hostname, or select the public AdGuard DNS preset. The public preset does not include rules from a personal AdGuard account.
4. Choose a setup method below. Notifications and exact alarms are optional. Exact alarms improve reconnection timing.
5. For automatic switching, try a short break and check **Network** before relying on it. In **Rules**, add the Quick Settings tile on Android 13 or later. On Android 12, edit the system panel to add the tile.

### Choose how to control DNS

| Method | What you need | What happens |
| --- | --- | --- |
| Manual | Just your phone | Copy the hostname and open Android settings. You apply it and restore your previous setting yourself. No automatic reconnect. |
| Shizuku | [Shizuku](https://shizuku.rikka.app/guide/setup/) running under the primary Android user | Start Shizuku via wireless debugging, select Shizuku in setup and approve the request. The helper grants only this app’s DNS settings permission and then stops. You may revoke the Shizuku authorization afterward. |
| ADB | An authorized ADB shell | Grant the permission directly. No Shizuku required. |

For ADB on a computer, install [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools), enable USB debugging and approve your own computer. Run this once.

```sh
adb shell pm grant app.dnsnobeti android.permission.WRITE_SECURE_SETTINGS
```

Return to the app and finish setup. You can turn USB debugging off afterward. If your device rejects a grant, manual mode remains available.

## Updating

Install the new build over the existing app, signed with the same key. Do not uninstall first. App settings, saved DNS profiles and log entries within the retention window remain in app-private storage. Updates apply database migrations in a transaction. After an update, check the permissions screen if Android has reset a grant.

**Before uninstalling or clearing app storage**, turn off DNS switching under Rules to restore your previous settings. If needed, open Android Settings and set Private DNS manually.

## Four views

- **Home** shows the active connection, break controls and an optional traffic chart. Use the arrow to open a duration panel with presets, one-minute steps and a slider, or extend a running break by five minutes.
- **Network** shows connection health, the DNS route and a live graph of upload and download rates. Expand details to check metering, address families, DNS server count, interface and MTU. IP addresses are hidden until you reveal them.
- **Rules** controls automatic switching, the return timer, the Wi-Fi DNS exception and the Quick Settings shortcut.
- **Logs** groups related events, with separate views for all entries and errors. The indicator moves between filters without replacing the entire screen. Tap a row to inspect the original records. The filter panel lets you choose an event category, search, export a report, edit log preferences or clear saved events. DNS query files are displayed separately.

Use the gear to choose the start screen, quick durations, chart visibility, history window, units, theme, motion, haptics, language, DNS profiles, and log preferences.

### Reading the traffic chart

The app samples Android’s aggregate byte counters once per second while it is on screen. The chart keeps up to two minutes in memory, survives moving between pages and starts again after you leave the app. The label at the top left shows the current scale. It measures traffic across all interfaces, so VPN traffic may be counted more than once. The graph is not a speed test or an estimate of carrier usage. No chart samples are added to the log or support report.

## Privacy

The app uses Android connectivity callbacks, the system DNS settings and explicit intents to Tailscale. It contains no analytics and has no server.

`INTERNET` is used for two things only. Protection checks look up the fixed telemetry hostnames and `example.com` through your current DNS. While Tailscale is connected and the screen is on, the stall probe looks up `example.com` and opens a TCP connection to it on port 443 every two minutes, without sending data. Turn off both options in **Rules** to stop all automatic requests. The manual check runs only when you tap it.

Usage access is optional. It is read only when you select apps for breaks. App names are not logged.

The **WRITE_SECURE_SETTINGS** grant is powerful. The app writes only `private_dns_mode` and `private_dns_specifier`. Revoke the grant after turning off switching if you no longer want the app to control DNS.

```sh
adb shell pm revoke app.dnsnobeti android.permission.WRITE_SECURE_SETTINGS
```

Your chosen DNS resolver can see queries sent to it. Software with its own DNS resolver or hard-coded IP addresses may bypass DNS filtering. A matching DNS address is a convenience rule, not proof that a Wi-Fi network is trustworthy.

### Local diagnostics

When enabled, the local log retains up to 3,000 events for 1, 7 or 30 days. It records network transitions, DNS mode changes, timer scheduling, connection requests and error types. Reports include timestamps, the Android API level, permission states and operating details. They omit DNS hostnames, IP addresses, account identifiers and imported queries. Review a report before sharing it. Nothing is uploaded automatically.

### DNS query files

Android does not expose a system-wide DNS history to ordinary apps. DNS Harbor can open AdGuard Home JSONL, AdGuard Home API responses and AdGuard DNS API JSON. Try the [sample file](docs/sample-queries.json) in **Logs → DNS queries**. Files are limited to 4 MiB and 5,000 entries. Query rows are held in memory. Close the file to discard them. A missing filter verdict is shown as unknown.

## Troubleshooting

- **DNS stops working on a particular network.** Some networks block DNS-over-TLS on TCP 853. Disable switching in Rules and check Android’s Private DNS setting. The app does not silently fall back to another resolver.
- **A VPN is shown instead of Tailscale.** Android may hide the VPN owner. Keep Tailscale DNS enabled so that DNS Harbor can identify its resolver. Unknown VPNs are left alone.
- **The timer runs late.** Check exact alarms, battery restrictions and your device’s auto-start settings. Force-stopping the app prevents automatic recovery.
- **An internal hostname stops resolving.** Check whether Android Private DNS was already pinned before the first break. The app restores that original choice on reconnection.

## Build and verify

Use JDK 21 and Android SDK 37. Set `ANDROID_HOME` and run the Gradle wrapper from the project root. On Windows, use `gradlew.bat`.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

The release build uses R8 and resource shrinking. The repository contains no signing key. Sign it with your own key before installing, or use the debug build. An APK signed with a different key cannot update an installed copy. For a side-by-side development build, use `./gradlew -PlocalAppId=app.dnsnobeti.dev assembleDebug` and substitute that ID in the grant command. Only enable one DNS controller at a time.

## License

Copyright © 2026 syaltha0. DNS Harbor is free software under the [GNU General Public License](LICENSE), version 3 or later. It comes with no warranty. Notices for bundled components are in [notices.txt](src/main/res/raw/notices.txt) and in the app under **Settings → About**.

DNS Harbor is an independent project. It is not affiliated with Tailscale or AdGuard.
