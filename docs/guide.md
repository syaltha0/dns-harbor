# DNS Harbor guide

[Breaks](#breaks) · [Permissions](#permissions) · [Protection](#protection) · [Live queries](#live-queries) · [Automation](#automation) · [Logs and backup](#logs-and-backup) · [Network requests](#network-requests) · [Troubleshooting](#troubleshooting) · [Development](#development)

## Breaks

| Connection | DNS | Return to Tailscale |
| --- | --- | --- |
| Tailscale active | Tailscale's DNS. Your previous Android setting returns, but a fixed private DNS server stays paused. | No timer |
| Mobile data | Your default private DNS server | After 1–120 minutes |
| Wi-Fi | Your Wi-Fi server, or the default one | Same timer |
| Trusted Wi-Fi | The network's own DNS | Same timer |
| Another VPN | Left alone | Waits until that VPN disconnects |

- **Turn off until I reconnect** cancels the timer. The choice survives restarts and network changes.
- **Connect for a while** appears when Tailscale is off until you reconnect. Tailscale connects for the time you choose and turns off again. **Stay connected** cancels the end.
- **Turn off private DNS** appears on Home during a break. Queries then go to the network's own DNS server and nothing is filtered. It ends when you turn private DNS on again or when Tailscale reconnects, so the next break is protected.
- **Breaks for apps** need Android usage access. Tailscale returns 15 seconds after you leave the app. Detection takes a few seconds.
- **Wi-Fi rules** turn Tailscale off on the networks you choose and request a reconnect 15 seconds after you leave. You can also turn it on for every other network. Reconnecting by hand is respected until you leave that network.
- The app asks Tailscale to reconnect. It cannot force the VPN if Android blocks background work or Tailscale needs a sign-in.

## Permissions

| Method | What happens |
| --- | --- |
| Manual | The app copies the hostname and opens Android settings. You switch it yourself. |
| Shizuku | Approve one request on the phone. A helper grants only this app's DNS permission and then stops. |
| ADB | Run the command from the README once. You can turn USB debugging off afterward. |

`WRITE_SECURE_SETTINGS` is powerful. The app writes only `private_dns_mode` and `private_dns_specifier`. To remove it, turn off switching and run:

```sh
adb shell pm revoke app.dnsnobeti android.permission.WRITE_SECURE_SETTINGS
```

Notifications, exact alarms, usage access and location are optional. Location is requested only for Wi-Fi rules, because Android protects network names that way. It has to be set to **Allow all the time**. Names stay on the phone and are never logged, and your position is not read.

**Settings → Setup health** lists what works and opens the right screen for anything missing. Some systems, including HyperOS, freeze apps that are off screen or do not let them start with the phone. Choose **No restrictions** for the battery and allow auto-start. Android does not reveal the auto-start setting, so the app judges it by whether it started after your last restart.

## Protection

- The **protection check** looks up telemetry hostnames of Google and of the device maker (Xiaomi, Huawei, Samsung, OPPO and OnePlus), and up to ten of your own. It never connects to them.
- When an address is not blocked, the app shows the answer the device used and asks your DNS server directly as well. If the server blocks the address, the **device takes answers from somewhere else**, for example from the DNS server of the Wi-Fi network. Otherwise the server's own filter lets it through.
- **Look up an address** on the Network page does the same for any hostname.
- **Alerts** appear when private DNS does not connect within 45 seconds or an address is not blocked. The same connection is checked at most once every ten minutes. A notification for the same addresses is repeated after a week at the earliest. Until then a line on Home shows the last result.
- A **stalled tunnel** is often what Tailscale calls "DNS unavailable". While the screen is on, the app looks every 30 seconds, and within seconds after the network changes or the screen turns on. After connecting, a tunnel has 30 seconds for its first answer. After two unanswered lookups the app turns Tailscale off and on. If two restarts in ten minutes do not help, it takes a break on private DNS. Each failed return doubles that break, up to one hour or your saved duration, whichever is longer.

- A **backup server** takes over when the main one does not respond for 25 seconds. The main server is tested every five minutes and used again when it answers. Choose a backup that filters too.
- A **watchdog** looks every 15 minutes whether protection is running and restarts it. If Android refuses, you get a notification.

A blocked hostname is not a guarantee. Apps with their own resolver or fixed IP addresses can bypass DNS filtering. A matching DNS address is a convenience, not proof that a Wi-Fi network is trustworthy.

## Live queries

Open **Logs → DNS queries**. The list refreshes while it is on screen. Tap a query to block or allow its address. The rule applies to every device that uses that server.

**AdGuard Home** needs the address and login of your panel.

- Plain HTTP is accepted only for private addresses, and only over Tailscale or your trusted Wi-Fi. Public servers need HTTPS.
- **This device** compares addresses. It can be empty when your server sees a router or a Tailscale node instead.

**AdGuard DNS** shows the queries answered during breaks. Create an API key in its dashboard and turn on the query log there.

Logins and keys are encrypted with the Android Keystore. They are not part of settings backups or reports.

Without a server, you can open an exported AdGuard JSON or JSONL file, up to 4 MiB and 5,000 entries. Try the [sample file](sample-queries.json). Android does not share other apps' DNS history.

## Automation

Turn on **Rules → Automation** and copy the key. Then let Tasker, MacroDroid or another app send a broadcast to the package `app.dnsnobeti`.

| Action | Result |
| --- | --- |
| `app.dnsnobeti.action.BREAK` | Starts a break. Add `minutes` (1–120) for a different length. |
| `app.dnsnobeti.action.DISCONNECT` | Turns Tailscale off until you reconnect |
| `app.dnsnobeti.action.CONNECT` | Ends the break. Add `minutes` (1–120) to turn Tailscale off again after that time. |

Every request needs the extra `key`. Requests without it are ignored.

```sh
adb shell am broadcast -n app.dnsnobeti/.AutomationReceiver \
  -a app.dnsnobeti.action.BREAK --es key YOUR_KEY --es minutes 10
```

## Logs and backup

The log keeps up to 3,000 events for 1, 7 or 30 days, and the weekly summary is calculated from it. You can save the full report or share the newest 400 events as text. Reports include the device maker and leave out hostnames, IP addresses and app names. Review a report before sharing it.

**Settings → Backup** saves DNS servers and preferences to a JSON file. The file contains your DNS hostname, so keep it private. A backup can be restored during first setup.

The traffic chart reads Android's counters once per second while the app is open. VPN traffic may be counted more than once. It is not a speed test.

## Network requests

| Request | When | Turn it off |
| --- | --- | --- |
| Lookups for the protection check and `example.com`. For an address that is not blocked, the same question goes to your DNS server directly. | After a connection or server change, and when you tap **Run check** | **Rules → Protection alerts** stops the automatic ones |
| Lookup of `example.com`, and every fourth time a TCP connection to port 443 without data | Every 30 seconds while Tailscale is connected and the screen is on | **Rules → Repair Tailscale when it stalls** |
| Latest release from `api.github.com`, without identifiers | Once a day | **Settings → About → Check for updates** |
| The new version from GitHub | When you tap **Download and install** | — |
| TLS handshake with your main DNS server, without a query | Every five minutes while the backup server is in use | Remove the backup server |
| Your AdGuard Home, or `api.adguard-dns.io` with your key | While the live query page is open | Disconnect in the connection sheet |

## Updates

When a new release is published, a notification and a line on Home open the update screen with the release notes. The app compares the download with the checksum GitHub publishes and with its own signing key. Android then asks you to confirm. Settings and logs stay.

## Troubleshooting

- **DNS stops working on one network.** It may block DNS-over-TLS on TCP 853. The app asks Android to try again after 10 seconds and then every 30 seconds. Turn off switching in Rules. The app does not fall back to another resolver on its own.
- **Tailscale is connected but no website opens.** Android 12 can keep using the private DNS server of the break after it was turned off. The app reminds Android of the current setting after every connection to prevent this. If it still happens, turn on **Repair Tailscale when it stalls**.
- **Your own Private DNS server is off while Tailscale is connected.** Without an exit node, Android has no route to it from the tunnel and no name would resolve. The app pauses such a setting and restores it when you turn off DNS switching.
- **Tailscale is shown as another VPN.** Keep Tailscale DNS enabled so the app can recognize it.
- **The timer runs late.** Check exact alarms, battery restrictions and auto-start settings.
- **An internal hostname stops resolving.** During a break your private DNS server answers, and it does not know the names of your tailnet or home network. They work again when Tailscale is connected.

## Development

Run `./gradlew testDebugUnitTest lintDebug assembleRelease` before sending a change. The release build is unsigned, so sign it with your own key. Install updates over the existing app with the same key to keep settings and logs.

| Folder in `src/main/java` | Contents |
| --- | --- |
| `core` | Decisions and calculations covered by the tests |
| `service` | The monitor, breaks, repair, widget, tile and automation |
| `net` | Protection check, AdGuard services and updates |
| `data` | Preferences, event log and backup |
| `ui` | Screens and controls |

For a build that sits beside the main app, use `./gradlew -PlocalAppId=app.dnsnobeti.dev assembleDebug` and grant the permission to that ID. Turn on DNS switching in only one of them.

Report security problems as described in [SECURITY.md](../SECURITY.md).
