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
    val status = text("", 21, ink, true)
    status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    statusLine.weight(status, 10)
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
                "rules" -> switchPage(1)
                "network" -> switchPage(3)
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
    body.add(stop, 8)
    updateNotice(body)
    healthNotice(body)
    val meter = if (pref("homeTraffic")) traffic(true) else null
    val cm = getSystemService(android.net.ConnectivityManager::class.java)!!
    refresh = {
        val path = prefs.getString("path", "").orEmpty()
        val state = prefs.getString("state", getString(R.string.label_checking_network)).orEmpty()
        val left = remainingSeconds(prefs.getLong("due", 0), SystemClock.elapsedRealtime())
        val held = pref("stayOff", false)
        val forApp = pref("appBreak", false) && path in listOf("HOME", "PRIVATE") && left == 0L
        val calm = pref("wifiBreak", false) && path in listOf("HOME", "PRIVATE") && left == 0L
        val paused = held && path in listOf("HOME", "PRIVATE", "OFFLINE")
        val counting =
            !held &&
                enabled() &&
                (pref("auto") || pref("appBreak", false) || pref("wifiBreak", false)) &&
                left > 0 &&
                path in listOf("HOME", "PRIVATE")
        val ok =
            state in
                listOf(
                    getString(R.string.label_tailscale_connected),
                    getString(R.string.label_private_dns_active),
                    getString(R.string.spare_active),
                    getString(R.string.label_trusted_network),
                )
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
        if (status.text != title) {
            status.text = title
            if (motion) {
                status.alpha = .4f
                status.animate().alpha(1f).setDuration(220).start()
            }
        }
        val healthy = enabled() && ready && ok && valid
        scene.linked = healthy
        dot.background.setTint(
            if (healthy) accent else if (!enabled()) muted else 0xffc58439.toInt()
        )
        timer.visibility = if (counting) View.VISIBLE else View.GONE
        later.visibility = timer.visibility
        if (counting) timer.text = String.format(Locale.ROOT, "%02d:%02d", left / 60, left % 60)
        hint.text =
            when {
                prefs.getBoolean("restoreFailed", false) ->
                    getString(R.string.label_check_android_private_dns_settings)
                manual -> getString(R.string.manual_hint)
                !ready -> getString(R.string.label_choose_a_server_and_check_the)
                !enabled() -> getString(R.string.label_using_android_dns_settings)
                !valid -> getString(R.string.label_android_has_not_verified_internet_access)
                paused -> getString(R.string.off_notice, state)
                forApp -> getString(R.string.app_break_hint)
                calm -> getString(R.string.wifi_break_hint)
                counting -> getString(R.string.label_tailscale_will_reconnect_when_the_timer)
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
                path == "TAIL" -> if (pref("auto")) "break" else "disconnect"
                path in listOf("PRIVATE", "HOME") &&
                    state != getString(R.string.label_tailscale_is_not_installed) -> "connect"
                else -> "network"
            }
        primary.text =
            when (command) {
                "disconnect" -> getString(R.string.stay_off)
                "manual" -> getString(R.string.manual_open)
                "setup" -> getString(R.string.label_finish_setup)
                "enable" -> getString(R.string.label_enable_dns_switching)
                "break" -> getString(R.string.duration, minutes)
                "rules" -> getString(R.string.label_set_up_reconnection)
                "connect" -> getString(R.string.label_connect_now)
                else -> getString(R.string.label_check_connection)
            }
        choose.visibility = if (command == "break" && pref("shortcuts")) View.VISIBLE else View.GONE
        stop.visibility = if (command == "break" || counting) View.VISIBLE else View.GONE
        stop.text = getString(if (counting) R.string.cancel_return else R.string.stay_off)
        hint.visibility =
            if (paused || forApp || calm || pref("hints") || !healthy) View.VISIBLE else View.GONE
        meter?.invoke()
    }
}
