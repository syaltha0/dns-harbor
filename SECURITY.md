# Security and privacy

DNS Harbor changes Android Private DNS settings with a one-time WRITE_SECURE_SETTINGS grant. Treat any replacement APK as privileged software. Install updates signed by the same release certificate.

Manual mode needs no privileged grant. The optional Shizuku setup uses a non-persistent service with a fixed command targeting this application ID. The service accepts no package, permission or command arguments. Shizuku access is powerful. Only authorize it on a device you control. You may remove that authorization after setup. Switching to manual mode stops automation but does not revoke previously issued Android grants.

## Reporting an issue

For security vulnerabilities, use GitHub private vulnerability reporting if available. Otherwise open an issue requesting a private contact method, without posting exploit details or personal data.

For ordinary bugs, include the app version, Android version, the network type, the expected behavior and the steps to reproduce. You can save a report from Logs. Review it before sharing. Reports contain timestamps and device configuration details. Never attach a DNS query file, a personal DNS hostname, a keystore, credentials or an unredacted system log.

## Local data

App preferences and the bounded diagnostic log are stored in app-private storage. Backup and device transfer are disabled. Network requests are listed in the [guide](docs/guide.md#network-requests). AdGuard Home logins and AdGuard DNS keys are encrypted with the Android Keystore and are sent only to that service. The automation receiver is exported by design. It is off by default and ignores requests without the generated key. Settings backups contain your DNS hostname. Imported DNS data stays in memory until closed or the activity is destroyed. Files exported via the Android document picker are outside app storage and must be removed separately.

Disable switching before uninstalling the app or revoking the ADB permission.
