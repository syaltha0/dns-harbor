# DNS Harbor guide

[Breaks](#breaks) · [Permissions](#permissions) · [Protection](#protection) · [AdGuard Home](#adguard-home) · [Logs and backup](#logs-and-backup) · [Network requests](#network-requests) · [Troubleshooting](#troubleshooting) · [Development](#development)

## Breaks

| Connection | DNS | Return to Tailscale |
| --- | --- | --- |
| Tailscale active | Your previous Android setting | No timer |
| Mobile data | Your default private DNS server | After 1–120 minutes |
| Wi-Fi | Your Wi-Fi server, or the default one | Same timer |
| Trusted Wi-Fi | The network's own DNS | Same timer |
| Another VPN | Left alone | Waits until that VPN disconnects |

- **Turn off until I reconnect** cancels the timer. The choice survives restarts and network changes.
- **Breaks for apps** need Android usage access. Tailscale returns 15 seconds after you leave the app. Detection takes a few seconds.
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

Notifications, exact alarms and usage access are optional. Some systems, including HyperOS, freeze apps that are off screen. Allow background activity from **Rules**, and on HyperOS choose **No restrictions**.

## Protection

- The **protection check** looks up six Google and Xiaomi telemetry hostnames and up to ten of your own. It never connects to them.
- **Alerts** appear when private DNS does not connect within 45 seconds or an address is not blocked. The same connection is checked at most once every ten minutes.
- A **stalled tunnel** means three failed probes while Android reports a working connection. Each failed return doubles the break, up to one hour or your saved duration, whichever is longer.

A blocked hostname is not a guarantee. Apps with their own resolver or fixed IP addresses can bypass DNS filtering. A matching DNS address is a convenience, not proof that a Wi-Fi network is trustworthy.

## AdGuard Home

Open **Logs → DNS queries** and connect with the address and login of your panel. The list refreshes every four seconds while it is on screen. Tap a query to block or allow its address. The rule applies to every device that uses that server.

- The login is encrypted with a key in the Android Keystore. It is not part of backups or reports.
- Plain HTTP is accepted only for private addresses, and only over Tailscale or your trusted Wi-Fi. Public servers need HTTPS.
- **This phone** compares addresses. It can be empty when your server sees a router or a Tailscale node instead.

Without a server, you can open an exported AdGuard JSON or JSONL file, up to 4 MiB and 5,000 entries. Try the [sample file](sample-queries.json). Android does not share other apps' DNS history.

## Logs and backup

The log keeps up to 3,000 events for 1, 7 or 30 days, and the weekly summary is calculated from it. Reports leave out hostnames, IP addresses and app names. Review a report before sharing it.

**Settings → Backup** saves DNS servers and preferences to a JSON file. The file contains your DNS hostname, so keep it private. A backup can be restored during first setup.

The traffic chart reads Android's counters once per second while the app is open. VPN traffic may be counted more than once. It is not a speed test.

## Network requests

| Request | When | Turn it off |
| --- | --- | --- |
| Lookups for the protection check and `example.com` | After a connection or server change, and when you tap **Run check** | **Rules → Protection alerts** stops the automatic ones |
| Lookup and TCP connection to `example.com:443`, without data | Every two minutes while Tailscale is connected and the screen is on | **Rules → Take a break when Tailscale stalls** |
| Your AdGuard Home | While the live query page is open | Disconnect in the connection sheet |

## Troubleshooting

- **DNS stops working on one network.** It may block DNS-over-TLS on TCP 853. Turn off switching in Rules. The app does not fall back to another resolver on its own.
- **Tailscale is shown as another VPN.** Keep Tailscale DNS enabled so the app can recognize it.
- **The timer runs late.** Check exact alarms, battery restrictions and auto-start settings.
- **An internal hostname stops resolving.** Check whether Private DNS was already set before the first break. The app restores that choice.

## Development

Run `./gradlew testDebugUnitTest lintDebug assembleRelease` before sending a change. The release build is unsigned, so sign it with your own key. Install updates over the existing app with the same key to keep settings and logs.

For a build that sits beside the main app, use `./gradlew -PlocalAppId=app.dnsnobeti.dev assembleDebug` and grant the permission to that ID. Turn on DNS switching in only one of them.

Report security problems as described in [SECURITY.md](../SECURITY.md).
