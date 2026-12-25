<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/banner-dark.svg">
  <img src="docs/banner-light.svg" alt="DNS Harbor. Private DNS for Android that keeps working when Tailscale takes a break.">
</picture>

<p align="center">
  <a href="https://github.com/syaltha0/dns-harbor/releases/latest"><img src="https://img.shields.io/github/v/release/syaltha0/dns-harbor?color=16594a" alt="Latest release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-16594a" alt="License: GPL-3.0"></a>
  <img src="https://img.shields.io/badge/Android-12%2B-16594a" alt="Android 12 or later">
  <a href="https://github.com/syaltha0/dns-harbor/actions/workflows/android.yml"><img src="https://github.com/syaltha0/dns-harbor/actions/workflows/android.yml/badge.svg" alt="Android checks"></a>
</p>

Tailscale can filter your phone's DNS through your own server. Turn it off for a moment and that protection is gone. DNS Harbor switches Android to a private DNS server you trust, then reconnects Tailscale when the break ends. No root and no second VPN.

![DNS Harbor on a tablet and two phones, showing sample data](docs/devices.webp)

## What it does

- **Breaks** for a few minutes, until you reconnect, while a chosen app is open, or on chosen Wi-Fi networks
- **Timed connections** for when you need Tailscale only for a while
- **Protection check** that looks up known telemetry addresses, plus your own, and explains why one is not blocked
- **Repair** that turns Tailscale off and on when its DNS stops answering, and falls back to private DNS
- **Backup DNS server** and a watchdog that restarts protection when the system stops it
- **Live queries** from AdGuard Home or AdGuard DNS, with one-tap block and allow
- **Widget**, Quick Settings tile, Tasker support, weekly summary and settings backup
- **Phones, foldables and tablets**, light and dark, in English and Turkish

## Get started

Download the APK from the [latest release](https://github.com/syaltha0/dns-harbor/releases/latest) and install it, then:

1. Install [Tailscale](https://tailscale.com/download/android) and connect once.
2. Open DNS Harbor and enter a DNS-over-TLS hostname, or pick the public AdGuard preset.
3. Allow DNS changes. Use [Shizuku](https://shizuku.rikka.app/guide/setup/) on the phone, or run this once from a computer:

   ```sh
   adb shell pm grant app.dnsnobeti android.permission.WRITE_SECURE_SETTINGS
   ```

You can also skip the permission and switch DNS by hand. The [guide](docs/guide.md) covers every option, troubleshooting and limits.

> Before you uninstall, turn off DNS switching under **Rules** so Android gets its previous DNS settings back.

## Privacy

No analytics, ads or account. The app contacts only your DNS servers, the AdGuard service you connect, `example.com` to test the connection, and GitHub once a day for updates. Logs stay on the phone. See [what is sent and when](docs/guide.md#network-requests).

## Build

Needs JDK 21 and Android SDK 37, with `ANDROID_HOME` set.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

## License

Copyright © 2026 syaltha0. [GPL-3.0-or-later](LICENSE), without warranty. Component notices are in [notices.txt](src/main/res/raw/notices.txt). DNS Harbor is independent and not affiliated with Tailscale or AdGuard.
