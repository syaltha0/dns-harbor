package app.dnsnobeti

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** [good] is null when Android gives no answer yet. */
internal class HealthItem(val title: Int, val detail: Int, val good: Boolean?, val fix: () -> Unit)

internal const val HEALTH_SECTION = 9

private fun MainActivity.open(vararg intents: Intent) {
    for (intent in intents) if (runCatching { startActivity(intent) }.isSuccess) return
    alert(getString(R.string.failed_open))
}

internal fun MainActivity.appDetails() =
    Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
    )

/** Vendor screens are not public API, so app details is always the last choice. */
private fun MainActivity.openAutostart() {
    fun screen(pkg: String, name: String) = Intent().setComponent(ComponentName(pkg, name))
    open(
        screen(
            "com.miui.securitycenter",
            "com.miui.permcenter.autostart.AutoStartManagementActivity",
        ),
        screen(
            "com.huawei.systemmanager",
            "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        ),
        screen(
            "com.coloros.safecenter",
            "com.coloros.safecenter.startupapp.StartupAppListActivity",
        ),
        appDetails(),
    )
}

internal fun MainActivity.granted(permission: String) =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

internal fun MainActivity.wifiAccess(): Boolean =
    granted(Manifest.permission.ACCESS_FINE_LOCATION) &&
        granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION) &&
        getSystemService(LocationManager::class.java)!!.isLocationEnabled

/** Asks for one step at a time, in the order Android requires. */
internal fun MainActivity.requestWifiAccess() {
    when {
        !granted(Manifest.permission.ACCESS_FINE_LOCATION) ->
            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
                2,
            )
        !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION) ->
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 3)
        else -> open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), appDetails())
    }
}

@SuppressLint("InlinedApi")
internal fun MainActivity.healthItems(): List<HealthItem> {
    val out = mutableListOf<HealthItem>()
    fun add(title: Int, detail: Int, good: Boolean?, fix: () -> Unit) {
        out.add(HealthItem(title, detail, good, fix))
    }
    add(R.string.health_server, R.string.health_server_why, prefs.contains("host")) {
        editHost(false)
    }
    add(R.string.health_dns, R.string.health_dns_why, canWrite()) {
        settingsSection = 5
        switchPage(2)
    }
    add(R.string.health_service, R.string.health_service_why, enabled() && WatchService.alive) {
        if (enabled()) {
            watch()
            ui.postDelayed({ if (!isDestroyed) switchPage(page, true) }, 900)
        } else switchPage(1)
    }
    add(R.string.health_background, R.string.battery_help, backgroundAllowed()) {
        requestBackground()
    }
    add(R.string.health_start, R.string.health_start_why, Keeper.startsAlone(this)) {
        openAutostart()
    }
    add(
        R.string.health_notifications,
        R.string.health_notifications_why,
        getSystemService(NotificationManager::class.java)!!.areNotificationsEnabled(),
    ) {
        val asked = prefs.getBoolean("askedNotifications", false)
        prefs.edit().putBoolean("askedNotifications", true).apply()
        if (Build.VERSION.SDK_INT >= 33 && !asked)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        else
            open(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                appDetails(),
            )
    }
    add(
        R.string.health_alarm,
        R.string.health_alarm_why,
        getSystemService(AlarmManager::class.java)!!.canScheduleExactAlarms(),
    ) {
        open(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")),
            appDetails(),
        )
    }
    add(R.string.health_tailscale, R.string.health_tailscale_why, hasTail()) {
        open(
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.tailscale.ipn")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://tailscale.com/download/android")),
        )
    }
    if (breakApps().isNotEmpty())
        add(R.string.health_usage, R.string.health_usage_why, usageAllowed()) { openUsageAccess() }
    if (pref("wifiRules", false))
        add(R.string.health_wifi, R.string.health_wifi_why, wifiAccess()) { requestWifiAccess() }
    return out
}

internal fun MainActivity.healthPanel() {
    val items = healthItems()
    val missing = items.count { it.good == false }
    val box = panel()
    box.label(
        if (missing == 0) getString(R.string.health_ok)
        else resources.getQuantityString(R.plurals.health_missing, missing, missing),
        19,
        if (missing == 0) accent else errorTone,
        0,
        true,
    )
    // Problems first, then unknown, then everything that already works.
    val order = items.sortedBy { if (it.good == false) 0 else if (it.good == null) 1 else 2 }
    for (item in order) {
        box.add(View(this).apply { setBackgroundColor(edge) }, 7, 1)
        val line = row()
        line.minimumHeight = dp(46)
        val tone = if (item.good == true) accent else if (item.good == null) muted else errorTone
        val kind = if (item.good == true) "check" else if (item.good == null) "info" else "alert"
        line.addView(Glyph(this, kind, tone), dp(30), dp(30))
        val words = column()
        words.label(getString(item.title), 15, ink, 0, true)
        if (item.good != true) words.label(getString(item.detail), 13, muted, 2)
        line.weight(words, 10)
        if (item.good != true)
            line.addView(
                button(getString(R.string.health_fix)) { item.fix() },
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) },
            )
        line.contentDescription =
            getString(item.title) +
                ", " +
                getString(
                    when (item.good) {
                        true -> R.string.health_good
                        false -> R.string.health_bad
                        null -> R.string.health_unknown
                    }
                )
        box.add(line, 7)
    }
}

/** A quiet line on Home, only when something that the owner turned on cannot work. */
internal fun MainActivity.healthNotice(into: LinearLayout) {
    if (manualMode() || !enabled()) return
    // The monitor starts together with this page, so it may look stopped for a moment.
    val missing = healthItems().count { it.good == false && it.title != R.string.health_service }
    if (missing == 0) return
    noticeLine(
        into,
        "alert",
        resources.getQuantityString(R.plurals.health_missing, missing, missing),
        errorTone,
    ) {
        switchPage(2)
        settingsSection = HEALTH_SECTION
        switchPage(2, true)
    }
}

internal fun MainActivity.noticeLine(
    into: LinearLayout,
    kind: String,
    message: String,
    tone: Int,
    action: () -> Unit,
) {
    val line = row()
    line.gravity = Gravity.CENTER_VERTICAL
    line.minimumHeight = dp(48)
    line.setPadding(dp(12), dp(4), dp(8), dp(4))
    line.background = surface(tint(tone, 26), 14)
    line.addView(Glyph(this, kind, tone), dp(26), dp(26))
    line.weight(text(message, 14, tone, true), 8)
    line.addView(Glyph(this, "right", tone), dp(24), dp(24))
    line.setOnClickListener { action() }
    into.add(line, 12)
}
