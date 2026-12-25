package app.dnsnobeti

/**
 * What the service last reported. Preferences keep the name and the event log keeps [log], so
 * neither depends on the language.
 */
enum class Status(val text: Int, val log: String, val good: Boolean = false) {
    TAILSCALE(R.string.label_tailscale_connected, "Tailscale connected", true),
    PRIVATE(R.string.label_private_dns_active, "Private DNS active", true),
    BACKUP(R.string.spare_active, "Backup DNS active", true),
    HOME(R.string.label_trusted_network, "Trusted network", true),
    WAITING(R.string.label_connecting_to_private_dns, "Connecting to Private DNS"),
    PLAIN(R.string.plain_state, "Private DNS turned off"),
    OTHER_VPN(R.string.label_another_vpn_is_active_alt, "Another VPN is active"),
    OFFLINE(R.string.label_waiting_for_network, "Waiting for network"),
    CONNECTING(R.string.label_connecting_to_tailscale, "Connecting to Tailscale"),
    NOT_ALLOWED(R.string.label_tailscale_permission_required, "Tailscale permission required"),
    NOT_INSTALLED(R.string.label_tailscale_is_not_installed, "Tailscale is not installed"),
    DNS_FAILED(R.string.label_dns_change_failed, "DNS change failed");

    val failed
        get() = this == NOT_ALLOWED || this == NOT_INSTALLED || this == DNS_FAILED

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name }
    }
}
