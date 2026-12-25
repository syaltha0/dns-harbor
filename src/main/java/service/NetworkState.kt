package app.dnsnobeti

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities

/** The active network as one consistent reading. */
internal class NetworkState(
    val online: Boolean,
    private val caps: NetworkCapabilities?,
    private val link: LinkProperties?,
    tailscale: Int,
) {
    private fun has(capability: Int) = caps?.hasCapability(capability) == true

    private fun over(transport: Int) = caps?.hasTransport(transport) == true

    val hasTailscale = tailscale >= 0
    val vpn = over(NetworkCapabilities.TRANSPORT_VPN)
    val wifi = over(NetworkCapabilities.TRANSPORT_WIFI)
    val cellular = over(NetworkCapabilities.TRANSPORT_CELLULAR)
    /** The VPN carries all IPv4 traffic, as with a Tailscale exit node. */
    val fullTunnel =
        vpn &&
            link?.routes.orEmpty().any {
                it.isDefaultRoute &&
                    it.destination.address is java.net.Inet4Address &&
                    it.`interface` != null
            }
    val servers = link?.dnsServers.orEmpty().map { it.hostAddress }
    val tail = isTail(servers, caps?.ownerUid == tailscale)
    private val validated = has(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    /** Android reached [host] over TLS and confirmed internet access. */
    fun answers(host: String) =
        validated && link?.isPrivateDnsActive == true && link.privateDnsServerName == host

    /** For the event log. Contains no addresses or names. */
    fun summary(transport: String, path: Route): String {
        val portal = has(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        val metered = caps != null && !has(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return "$transport · ${path.name} · DNS=${servers.size} " +
            "TLS=${link?.isPrivateDnsActive == true} validated=$validated portal=$portal " +
            "metered=$metered MTU=${link?.mtu ?: 0}"
    }
}

/**
 * Reports changes of the default network that can alter a decision. Android also calls back for
 * every change of signal strength or bandwidth, which would wake the service for nothing.
 */
internal class NetworkWatch(private val changed: () -> Unit) :
    ConnectivityManager.NetworkCallback() {
    private var caps: List<Any?> = emptyList()
    private var link: List<Any?> = emptyList()

    override fun onAvailable(n: Network) = changed()

    override fun onLost(n: Network) {
        caps = emptyList()
        link = emptyList()
        changed()
    }

    override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) {
        val next =
            listOf(
                n,
                c.ownerUid,
                c.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            )
        if (next == caps) return
        caps = next
        changed()
    }

    override fun onLinkPropertiesChanged(n: Network, p: LinkProperties) {
        val next = listOf(n, p.dnsServers, p.isPrivateDnsActive, p.privateDnsServerName, p.mtu)
        if (next == link) return
        link = next
        changed()
    }
}
