package app.dnsnobeti

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import java.util.*

internal fun MainActivity.automation() {
    val enabledBox = panel()
    toggle(
        enabledBox,
        getString(R.string.label_dns_switching),
        getString(R.string.label_turn_off_to_restore_your_previous),
        enabled(),
    ) {
        val on = it && !manualMode() && canWrite() && prefs.contains("host")
        prefs.edit().putBoolean("enabled", on).apply()
        if (it && !on) {
            alert(
                getString(
                    if (manualMode()) R.string.enable_method
                    else R.string.label_choose_a_server_and_grant_dns
                )
            )
            switchPage(2)
        } else watch()
    }
    enabledBox.line()
    if (pref("stayOff", false)) enabledBox.label(getString(R.string.hold_help), 14, accent, 8)
    toggle(
        enabledBox,
        getString(R.string.label_auto_reconnect),
        getString(R.string.label_tailscale_will_wait_while_another_vpn),
        pref("auto"),
    ) {
        prefs.edit().putBoolean("auto", it).apply()
        if (enabled()) watch("reset")
    }
    val delay = panel()
    val current = prefs.getInt("minutes", 5)
    delay.label(getString(R.string.label_reconnect_to_tailscale), 18, ink, 0, true)
    delay.label(getString(R.string.label_changing_the_delay_restarts_the_timer), 14, muted, 6)
    val duration =
        button(getString(R.string.minutes, current)) {
            durationSheet(current) { selected ->
                if (current != selected) {
                    prefs.edit().putInt("minutes", selected).apply()
                    if (enabled()) watch("reset")
                    switchPage(1, true)
                }
            }
        }
    duration.contentDescription = getString(R.string.label_reconnect_delay) + " · " + duration.text
    delay.add(duration, 12)
    smartPanel()
    wifiPanel()
    automationPanel()
    val home = panel()
    home.label(getString(R.string.label_trusted_wifi), 17, ink, 0, true)
    home.label(getString(R.string.label_keep_network_dns_when_this_server), 14, muted, 6)
    val known = !prefs.getString("home", "").isNullOrBlank()
    home.add(
        button(
            if (known) getString(R.string.label_edit_local_dns)
            else getString(R.string.label_add_local_dns)
        ) {
            editHost(true)
        },
        12,
    )
    val widgets = getSystemService(android.appwidget.AppWidgetManager::class.java)
    if (widgets?.isRequestPinAppWidgetSupported == true)
        screen.add(
            button(getString(R.string.widget_add)) {
                widgets.requestPinAppWidget(
                    ComponentName(this, HarborWidget::class.java),
                    null,
                    null,
                )
            },
            16,
        )
    if (Build.VERSION.SDK_INT >= 33) {
        screen.add(
            button(getString(R.string.label_add_break_tile_to_quick_settings)) {
                getSystemService(StatusBarManager::class.java)?.requestAddTileService(
                    ComponentName(this, PauseTile::class.java),
                    getString(R.string.label_tailscale_break),
                    android.graphics.drawable.Icon.createWithResource(this, R.drawable.tile),
                    mainExecutor,
                ) { result ->
                    val msg =
                        when (result) {
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                                getString(R.string.label_tile_added)
                            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                                getString(R.string.label_tile_already_added)
                            else -> getString(R.string.label_you_can_also_add_the_tile)
                        }
                    alert(msg)
                }
            },
            16,
        )
    }
}
