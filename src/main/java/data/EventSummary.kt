package app.dnsnobeti

import android.content.Context

/** Group a bounded burst of callbacks without changing or deleting the raw journal. */
fun eventGroups(entries: List<Entry>, mode: Int): List<List<Entry>> {
    if (mode == 1) return entries.map { listOf(it) }
    if (mode == 2) return entries.filter { it.kind == Kind.ERROR }.map { listOf(it) }
    val groups = mutableListOf<MutableList<Entry>>()
    for (event in entries) {
        val group = groups.lastOrNull()
        val boundary =
            group == null ||
                group.size >= 24 ||
                group.first().time - event.time !in 0L..4_000L ||
                (event.kind == Kind.ERROR) != (group.first().kind == Kind.ERROR) ||
                group.any { it.detail.startsWith("Command ·") }
        if (boundary) groups.add(mutableListOf(event)) else group.add(event)
    }
    return groups
}

fun highlight(group: List<Entry>) =
    group.maxBy { event ->
        val s = event.detail
        when {
            event.kind == Kind.ERROR -> 100
            s == "Stay disconnected" -> 95
            s.startsWith("Tunnel ") || s.startsWith("App ") || s == "Wi-Fi break" -> 93
            s == "Backup server in use" || s == "Monitor revived" -> 92
            s.startsWith("Reconnected ·") ||
                s.startsWith("Break requested") ||
                s.endsWith("· later") -> 90
            s == "Package updated" || s == "Boot completed" -> 85
            event.kind == Kind.VPN -> 80
            event.kind == Kind.DNS && !s.startsWith("DNS mode") -> 70
            event.kind == Kind.TIMER -> 60
            event.kind == Kind.NETWORK -> 50
            else -> 10
        }
    }

fun Context.eventTitle(row: Entry): String {
    val s = row.detail
    val id =
        when (row.kind) {
            Kind.NETWORK ->
                when {
                    "portal=true" in s -> R.string.sign_in_net
                    "OFFLINE" in s -> R.string.log_offline
                    "validated=true" in s -> R.string.log_ok
                    else -> R.string.log_net
                }
            Kind.DNS ->
                when {
                    checkPassed(s) -> R.string.log_check_ok
                    checkUnfinished(s) -> R.string.log_check_unknown
                    s == "Backup server in use" -> R.string.log_spare
                    s == "Main server restored" -> R.string.log_main
                    s == "Özel DNS etkin" || s == "Private DNS active" ->
                        R.string.label_private_dns_active
                    s == "Özel DNS bağlanıyor" || s == "Connecting to Private DNS" ->
                        R.string.label_connecting_to_private_dns
                    s == "Private DNS turned off" -> R.string.plain_state
                    s == "Güvenilen ağ" || s == "Trusted network" -> R.string.label_trusted_network
                    else -> R.string.log_dns
                }
            Kind.VPN ->
                when {
                    s == "Stay disconnected" -> R.string.stay_off_event
                    s.startsWith("Timed connection") -> R.string.log_visit
                    s.startsWith("Break requested") -> R.string.log_paused
                    s.startsWith("Tunnel stalled") -> R.string.stuck_title
                    s == "Tunnel restarted" -> R.string.log_restart
                    s == "App break" -> R.string.log_app_break
                    s == "Wi-Fi break" -> R.string.log_wifi_break
                    s == "App closed" -> R.string.log_app_gone
                    s.startsWith("Reconnected") ||
                        s == "Tailscale bağlı" ||
                        s == "Tailscale connected" -> R.string.label_tailscale_connected
                    s.startsWith("Connect requested") ||
                        s == "Connecting to Tailscale" ||
                        s == "Tailscale bağlantısı istendi" -> R.string.log_resume
                    else -> R.string.log_net
                }
            Kind.TIMER ->
                when {
                    s.startsWith("Reconnect ·") -> R.string.log_scheduled
                    s.startsWith("Timed connection") -> R.string.log_visit_timer
                    else -> R.string.log_timer_end
                }
            Kind.ERROR ->
                when {
                    s.startsWith("Previous crash") -> R.string.log_crash
                    s.startsWith("Protection check") -> R.string.log_check_leak
                    s.startsWith("Device bypassed") -> R.string.log_bypass
                    s == "Protection off · no answer" -> R.string.alert_wait
                    s == "Both DNS servers failed" -> R.string.log_neither
                    s.startsWith("Monitor stopped") -> R.string.keeper_title
                    s.startsWith("Update not") -> R.string.update_error_refused
                    s == "Protection off · write failed" -> R.string.alert_off
                    "permission" in s || "izin" in s || "izni" in s || "Shizuku" in s ->
                        R.string.log_permission
                    "DNS" in s -> R.string.log_dns_error
                    else -> R.string.log_error
                }
            Kind.APP ->
                when {
                    s == "Package updated" -> R.string.log_updated
                    s == "Boot completed" -> R.string.log_boot
                    s == "Settings restored" -> R.string.log_restored
                    s == "Monitor revived" -> R.string.log_revived
                    s.startsWith("Automation ·") -> R.string.log_automation
                    s.startsWith("Process start") -> R.string.log_open
                    s.endsWith("· later") -> R.string.log_extended
                    s == "Monitor started" || s == "İzleme hizmeti başladı" -> R.string.log_start
                    s == "Monitor stopped" || s == "İzleme hizmeti durdu" -> R.string.log_stop
                    else -> R.string.log_app
                }
        }
    return getString(id)
}
