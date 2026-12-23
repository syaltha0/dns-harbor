package app.dnsnobeti

import android.app.AlarmManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.provider.Settings
import android.view.*
import android.widget.*

internal fun MainActivity.diagnostics() {
    val cm = getSystemService(ConnectivityManager::class.java)!!
    val health = panel()
    val status = health.label("", 20, ink, 0, true)
    val description = health.label("", 14, muted, 5)
    protectionPanel()
    // The two-pane layout already shows the chart beside this page.
    val meter = if (shape.pane) ({}) else traffic(false)
    val info = panel()
    fun field(box: LinearLayout, title: String): TextView {
        val r = row()
        val key = text(title, 14, muted)
        val value = text("—", 14, ink, true).apply { gravity = Gravity.END }
        r.weight(key)
        r.weight(value, 8)
        r.minimumHeight = dp(43)
        box.add(r)
        return value
    }
    val base = field(info, getString(R.string.base_link))
    val tunnel = field(info, getString(R.string.route_vpn))
    val provider = field(info, "DNS")
    val speed = field(info, getString(R.string.dns_time))
    val session = field(info, getString(R.string.route_time))
    val details = column()
    info.add(details)
    val metered = field(details, getString(R.string.data_plan))
    val protocol = field(details, "IP")
    val mtu = field(details, "MTU")
    val iface = field(details, getString(R.string.route_interface))
    val dns = field(details, getString(R.string.server_count))
    val alarm = field(details, getString(R.string.label_reconnect_alarm))
    alarm.text =
        getString(
            if (getSystemService(AlarmManager::class.java)!!.canScheduleExactAlarms())
                R.string.label_exact
            else R.string.label_android_may_delay_the_alarm
        )
    var expanded = pref("expandNet", false)
    var show = false
    val reveal = details.label("", 13, muted, 7)
    val addresses = details.label("", 14, ink, 6).apply { setTextIsSelectable(true) }
    val showButton =
        button("") {
            show = !show
            refresh()
        }
    details.add(showButton, 9)
    val fold =
        button("") {
            expanded = !expanded
            if (!expanded) show = false
            refresh()
        }
    info.add(fold, 6)
    val tools = panel()
    tools.label(getString(R.string.net_tools), 17, ink, 0, true)
    tools.add(
        button(getString(R.string.open_tailscale)) {
            val app = packageManager.getLaunchIntentForPackage(TAILSCALE)
            if (app == null) alert(getString(R.string.label_tailscale_is_not_installed))
            else startActivity(app)
        },
        10,
    )
    tools.add(
        button(getString(R.string.label_open_android_dns_settings)) {
            runCatching { startActivity(Intent("android.settings.PRIVATE_DNS_SETTINGS")) }
                .recoverCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
                .onFailure { alert(getString(R.string.failed_open)) }
        },
        8,
    )
    tools.label(getString(R.string.label_android_provides_these_details_dns_harbor), 13, muted, 10)
    var last = -2000L
    var previousNet: android.net.Network? = null
    refresh = {
        meter()
        details.visibility = if (expanded) View.VISIBLE else View.GONE
        fold.text = getString(if (expanded) R.string.less_details else R.string.view_details)
        val now = SystemClock.elapsedRealtime()
        if (now - last >= 900 || show != (addresses.visibility == View.VISIBLE)) {
            last = now
            val net = cm.activeNetwork
            if (net != previousNet) show = false
            previousNet = net
            val lp = cm.getLinkProperties(net)
            val caps = cm.getNetworkCapabilities(net)
            val vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            val servers = lp?.dnsServers.orEmpty()
            val tail =
                vpn &&
                    isTail(
                        servers.map { it.hostAddress },
                        enabled() && prefs.getString("path", "") == "TAIL",
                    )
            val valid = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val portal =
                caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true
            val waiting =
                net != null &&
                    !vpn &&
                    lp?.isPrivateDnsActive != true &&
                    Settings.Global.getString(contentResolver, "private_dns_mode") == "hostname"
            status.text =
                getString(
                    when {
                        net == null -> R.string.label_offline
                        portal -> R.string.sign_in_net
                        waiting -> R.string.label_waiting_for_server
                        valid -> R.string.healthy
                        else -> R.string.label_not_verified_alt
                    }
                )
            status.setTextColor(if (valid && !waiting && !portal) accent else errorTone)
            val connection =
                when {
                    caps == null -> "—"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                        getString(R.string.label_mobile_data)
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                    vpn -> "VPN"
                    else -> getString(R.string.label_other)
                }
            description.text =
                when {
                    net == null -> getString(R.string.offline_tip)
                    waiting -> getString(R.string.dns_tip)
                    portal -> getString(R.string.sign_in_net)
                    !valid -> getString(R.string.label_android_has_not_verified_internet_access)
                    tail -> getString(R.string.label_managed_by_tailscale)
                    vpn -> getString(R.string.label_this_vpn_will_stay_connected)
                    lp?.isPrivateDnsActive == true -> getString(R.string.label_private_dns_active)
                    else -> getString(R.string.label_system_settings)
                }
            base.text = connection
            tunnel.text =
                when {
                    tail -> "Tailscale"
                    vpn -> getString(R.string.label_other)
                    else -> getString(R.string.label_off)
                }
            provider.text =
                when {
                    net == null -> "—"
                    lp?.isPrivateDnsActive == true -> "DNS over TLS"
                    tail -> "Tailscale"
                    vpn -> "VPN"
                    waiting -> getString(R.string.label_waiting)
                    else -> getString(R.string.label_system_settings)
                }
            speed.text = Probe.latency?.let { getString(R.string.milliseconds, it) } ?: "—"
            val start = prefs.getLong("routeSince", 0L)
            session.text =
                if (enabled() && net != null && start in 1..now)
                    android.text.format.DateUtils.formatElapsedTime((now - start) / 1000)
                else "—"
            metered.text =
                if (caps == null) "—"
                else
                    getString(
                        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
                            R.string.unmetered
                        else R.string.metered
                    )
            val ips = lp?.linkAddresses.orEmpty().map { it.address }
            protocol.text =
                ips.map { if (it is java.net.Inet4Address) "IPv4" else "IPv6" }
                    .distinct()
                    .joinToString(" + ")
                    .ifEmpty { "—" }
            mtu.text = lp?.mtu?.takeIf { it > 0 }?.toString() ?: "—"
            iface.text = lp?.interfaceName ?: "—"
            dns.text = if (net == null) "—" else servers.size.toString()
            reveal.text = getString(R.string.private_detail)
            addresses.visibility = if (show) View.VISIBLE else View.GONE
            addresses.text =
                if (show)
                    (ips.map { "IP    " + it.hostAddress } +
                            servers.map { "DNS    " + it.hostAddress })
                        .joinToString("\n")
                else ""
            showButton.text =
                getString(if (show) R.string.hide_addresses else R.string.show_addresses)
        }
    }
}
