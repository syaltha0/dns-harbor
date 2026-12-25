package app.dnsnobeti

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import java.util.*

internal fun MainActivity.dashboard() {
    val manual = manualMode() && prefs.contains("host")
    val ready = prefs.contains("host") && canWrite()
    var minutes = prefs.getInt("minutes", 5)
    val hero = column(0)
    hero.background = surface(card, 21).apply { setStroke(dp(1), edge) }
    screen.add(hero, 12)
    val scene =
        Harbor(this).apply {
            night = dark
            movement = motion
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    if (pref("landscape")) hero.add(scene, 0, if (pref("compact", false)) 86 else shape.scene(132))
    val body = column(16)
    hero.add(body)
    val statusLine = row()
    val dot = View(this).apply { background = surface(accent, 8) }
    statusLine.addView(dot, dp(10), dp(10))
    val headline = text("", 21, ink, true)
    headline.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    statusLine.weight(headline, 10)
    val timer = text("", 18, accent, true)
    timer.typeface = Typeface.MONOSPACE
    statusLine.addView(timer)
    body.add(statusLine)
    val hint = body.label("", 14, muted, 5)
    val controls = row()
    var command = ""
    val primary =
        button("", true) {
            when (command) {
                "disconnect" -> watch("disconnect")
                "manual" -> manualDns()
                "setup" -> switchPage(2)
                "enable" -> {
                    prefs.edit().putBoolean("enabled", true).apply()
                    watch()
                    switchPage(0, true)
                }

                "network" -> switchPage(3)
                "keep" -> watch("connect")
                "break",
                "connect" -> watch(command)
            }
        }
    val later = button(getString(R.string.label_5_min)) { watch("later") }
    later.minWidth = dp(80)
    later.contentDescription = getString(R.string.label_delay_reconnection_by_five_minutes)
    val choose =
        button("") {
                durationSheet(minutes) { selected ->
                    minutes = selected
                    prefs.edit().putInt("minutes", minutes).apply()
                    refresh()
                }
            }
            .apply {
                contentDescription = getString(R.string.choose_time)
                val arrow =
                    android.graphics.drawable.ShapeDrawable(
                        object : android.graphics.drawable.shapes.Shape() {
                            override fun draw(canvas: Canvas, paint: Paint) {
                                paint.color = accent
                                paint.isAntiAlias = true
                                paint.strokeCap = Paint.Cap.ROUND
                                paint.strokeWidth = dp(2).toFloat()
                                canvas.drawLine(
                                    width * .2f,
                                    height * .355f,
                                    width * .5f,
                                    height * .65f,
                                    paint,
                                )
                                canvas.drawLine(
                                    width * .5f,
                                    height * .65f,
                                    width * .8f,
                                    height * .355f,
                                    paint,
                                )
                            }
                        }
                    )
                arrow.intrinsicWidth = dp(20)
                arrow.intrinsicHeight = dp(20)
                foreground = arrow
                foregroundGravity = Gravity.CENTER
            }
    controls.weight(primary)
    controls.addView(choose, LinearLayout.LayoutParams(dp(52), -2).apply { marginStart = dp(8) })
    controls.addView(later, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
    body.add(controls, 14)
    val stop = button(getString(R.string.stay_off)) { watch("disconnect") }
    val more = grid()
    more.weight(stop)
    val visit =
        button(getString(R.string.visit_start)) {
            durationSheet(
                prefs.getInt("visitMinutes", 30),
                R.string.visit_title,
                R.string.visit_help,
                R.string.label_connect_now,
            ) {
                prefs.edit().putInt("visitMinutes", it).apply()
                watch("visit", it)
            }
        }
    more.weight(visit, 8)
    val dns = button("") { watch(if (prefs.getBoolean("plainDns", false)) "dnson" else "dnsoff") }
    more.weight(dns, 8)
    body.add(more, 8)
    updateNotice(body)
    healthNotice(body)
    val leaks = leakNotice(body)
    val meter = if (pref("homeTraffic")) traffic(true) else null
    val cm = getSystemService(android.net.ConnectivityManager::class.java)!!
    refresh = {
        val path = prefs.getString("path", "").orEmpty()
        val status = Status.of(prefs.getString("state", null))
        val state = getString(status?.text ?: R.string.label_checking_network)
        val left = remainingSeconds(prefs.getLong("due", 0), SystemClock.elapsedRealtime())
        val visitLeft =
            if (path == "TAIL" && enabled())
                remainingSeconds(prefs.getLong("visitEnd", 0), SystemClock.elapsedRealtime())
            else 0L
        val held = pref("stayOff", false)
        val plain = pref("plainDns", false)
        val forApp = pref("appBreak", false) && path in listOf("HOME", "PRIVATE") && left == 0L
        val calm = pref("wifiBreak", false) && path in listOf("HOME", "PRIVATE") && left == 0L
        val paused = held && path in listOf("HOME", "PRIVATE", "OFFLINE")
        val counting =
            !held &&
                enabled() &&
                (pref("auto") || pref("appBreak", false) || pref("wifiBreak", false)) &&
                left > 0 &&
                path in listOf("HOME", "PRIVATE")
        val ok = status?.good == true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val valid =
            caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val title =
            when {
                prefs.getBoolean("restoreFailed", false) ->
                    getString(R.string.label_could_not_restore_dns)
                manual -> getString(R.string.setup_manual)
                !ready -> getString(R.string.label_setup_needed)
                !enabled() -> getString(R.string.label_switching_off)
                paused && ok -> getString(R.string.stay_off_event)
                else -> state
            }
        if (headline.text != title) {
            headline.text = title
            if (motion) {
                headline.alpha = .4f
                headline.animate().alpha(1f).setDuration(220).start()
            }
        }
        val healthy = enabled() && ready && ok && valid
        scene.linked = healthy
        dot.background.setTint(
            if (healthy) accent else if (!enabled()) muted else 0xffc58439.toInt()
        )
        later.visibility = if (counting) View.VISIBLE else View.GONE
        val shown = if (counting) left else visitLeft
        timer.visibility = if (shown > 0) View.VISIBLE else View.GONE
        timer.text = String.format(Locale.ROOT, "%02d:%02d", shown / 60, shown % 60)
        hint.text =
            when {
                prefs.getBoolean("restoreFailed", false) ->
                    getString(R.string.label_check_android_private_dns_settings)
                manual -> getString(R.string.manual_hint)
                !ready -> getString(R.string.label_choose_a_server_and_check_the)
                !enabled() -> getString(R.string.label_using_android_dns_settings)
                !valid -> getString(R.string.label_android_has_not_verified_internet_access)
                plain && path == "PRIVATE" -> getString(R.string.plain_hint)
                paused -> getString(R.string.off_notice, state)
                forApp -> getString(R.string.app_break_hint)
                calm -> getString(R.string.wifi_break_hint)
                counting -> getString(R.string.label_tailscale_will_reconnect_when_the_timer)
                visitLeft > 0 -> getString(R.string.visit_hint)
                path == "TAIL" -> getString(R.string.label_private_dns_takes_over_during_a)
                path == "OTHER" -> getString(R.string.label_this_vpn_will_stay_connected)
                path == "HOME" -> getString(R.string.label_keeping_the_dns_settings_from_this)
                else -> getString(R.string.label_see_network_for_details)
            }
        command =
            when {
                manual -> "manual"
                !ready -> "setup"
                !enabled() -> "enable"
                visitLeft > 0 -> "keep"
                path == "TAIL" -> if (pref("auto")) "break" else "disconnect"
                path in listOf("PRIVATE", "HOME") && status != Status.NOT_INSTALLED -> "connect"
                else -> "network"
            }
        primary.text =
            when (command) {
                "disconnect" -> getString(R.string.stay_off)
                "manual" -> getString(R.string.manual_open)
                "setup" -> getString(R.string.label_finish_setup)
                "enable" -> getString(R.string.label_enable_dns_switching)
                "break" -> getString(R.string.duration, minutes)

                "connect" -> getString(R.string.label_connect_now)
                "keep" -> getString(R.string.visit_keep)
                else -> getString(R.string.label_check_connection)
            }
        choose.visibility = if (command == "break" && pref("shortcuts")) View.VISIBLE else View.GONE
        stop.visibility =
            if (command == "break" || command == "keep" || counting) View.VISIBLE else View.GONE
        visit.visibility = if (paused && command == "connect") View.VISIBLE else View.GONE
        stop.text =
            getString(
                if (counting) R.string.cancel_return
                else if (command == "keep") R.string.visit_stop else R.string.stay_off
            )
        hint.visibility =
            if (paused || forApp || calm || visitLeft > 0 || pref("hints") || !healthy) View.VISIBLE
            else View.GONE
        dns.visibility = if (enabled() && ready && path == "PRIVATE") View.VISIBLE else View.GONE
        dns.text = getString(if (plain) R.string.plain_end else R.string.plain_start)
        leaks()
        meter?.invoke()
    }
}
