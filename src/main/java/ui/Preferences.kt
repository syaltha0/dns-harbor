package app.dnsnobeti

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import java.util.*

internal fun MainActivity.settings() {
    val categories =
        listOf(
            Triple("swap", R.string.profile_section, R.string.label_wifi_profile),
            Triple("settings", R.string.label_appearance, R.string.label_accent_color),
            Triple("home", R.string.home_options, R.string.quick_show),
            Triple("network", R.string.traffic_title, R.string.traffic_unit),
            Triple("log", R.string.log_options, R.string.label_keep_events_for),
            Triple("dial", R.string.label_permissions, R.string.label_dns_switching),
            Triple("clock", R.string.label_language, R.string.preferences),
            Triple("export", R.string.backup_title, R.string.backup_save),
            Triple("info", R.string.about_title, R.string.about_detail),
            Triple("check", R.string.health_title, R.string.health_detail),
        )
    if (settingsSection !in categories.indices) {
        // Setup health comes first because it explains why something may not work.
        for (i in listOf(HEALTH_SECTION) + categories.indices.minus(HEALTH_SECTION)) {
            val (icon, title, detail) = categories[i]
            val subtitle =
                when (i) {
                    0 ->
                        getString(
                            if (prefs.contains("wifiHost"))
                                R.string.label_a_separate_wifi_server_is_saved
                            else R.string.label_wifi_and_mobile_data_use_the
                        )
                    1 ->
                        getString(
                            listOf(
                                R.string.label_light,
                                R.string.label_dark,
                                R.string.label_system,
                            )[prefs.getInt("theme", 0).coerceIn(0, 2)]
                        )
                    4 ->
                        getString(
                            if (pref("logging")) R.string.label_diagnostics
                            else R.string.label_logging_off
                        )
                    5 ->
                        getString(
                            when {
                                manualMode() -> R.string.manual
                                canWrite() -> R.string.granted
                                else -> R.string.log_permission
                            }
                        )
                    6 ->
                        if (resources.configuration.locales[0].language == "tr") "Türkçe"
                        else "English"
                    else -> getString(detail)
                }
            item(icon, getString(title), subtitle) {
                settingsSection = i
                switchPage(2)
            }
        }
        screen
            .label(
                getString(
                    R.string.version_label,
                    packageManager.getPackageInfo(packageName, 0).versionName,
                ),
                13,
                muted,
                18,
            )
            .gravity = Gravity.CENTER
        return
    }
    when (settingsSection) {
        0 -> profiles()
        1 -> appearance()
        2 -> homeOptions()
        3 -> networkOptions()
        4 -> logOptions()
        5 -> permissions()
        6 -> languages(panel())
        7 -> backupPanel()
        8 -> about()
        HEALTH_SECTION -> healthPanel()
    }
}

private fun MainActivity.profiles() {
    val profile = panel()
    profile.label(getString(R.string.label_dns_provider), 18, ink, 0, true)
    profile.label(
        if (prefs.contains("host")) getString(R.string.label_server_saved_your_queries_go_to)
        else getString(R.string.label_add_a_dnsovertls_server_you_trust),
        14,
        muted,
        6,
    )
    profile.add(
        button(
            if (prefs.contains("host")) getString(R.string.label_change_server)
            else getString(R.string.label_add_server),
            true,
        ) {
            editHost(false)
        },
        12,
    )
    profile.line()
    profile.label(getString(R.string.label_wifi_profile), 16, ink, 10, true)
    profile.label(
        if (prefs.contains("wifiHost")) getString(R.string.label_a_separate_wifi_server_is_saved)
        else getString(R.string.label_wifi_and_mobile_data_use_the),
        14,
        muted,
        6,
    )
    profile.add(button(getString(R.string.label_set_wifi_server)) { editHost(false, true) }, 8)
    profile.line()
    profile.label(getString(R.string.spare_title), 16, ink, 10, true)
    profile.label(
        getString(if (prefs.contains("spareHost")) R.string.spare_saved else R.string.spare_help),
        14,
        muted,
        6,
    )
    profile.add(
        button(
            getString(if (prefs.contains("spareHost")) R.string.spare_edit else R.string.spare_add)
        ) {
            editHost(false, false, true)
        },
        8,
    )
}

private fun MainActivity.appearance() {
    val look = panel()
    look.label(getString(R.string.label_appearance), 17, ink, 0, true)
    val themes = grid()
    listOf(
            getString(R.string.label_light),
            getString(R.string.label_dark),
            getString(R.string.label_system),
        )
        .forEachIndexed { i, label ->
            themes.weight(
                button(label, prefs.getInt("theme", 0) == i) {
                    prefs.edit().putInt("theme", i).apply()
                    redraw()
                },
                if (i == 0) 0 else 6,
            )
        }
    look.add(themes, 12)
    look.label(getString(R.string.label_accent_color), 16, ink, 18, true)
    val names =
        listOf(
            R.string.label_pine,
            R.string.label_cobalt,
            R.string.label_clay,
            R.string.label_plum,
            R.string.color_ocean,
            R.string.color_amber,
            R.string.color_rose,
            R.string.color_olive,
            R.string.color_iris,
            R.string.color_slate,
        )
    lateinit var palette: LinearLayout
    colors.forEachIndexed { i, c ->
        if (i % 5 == 0) {
            palette = row()
            look.add(palette, if (i == 0) 14 else 10)
        }
        val name = getString(names[i])
        val b =
            button(if (c == accent) "✓" else "") {
                prefs.edit().putInt("color", i).apply()
                switchPage(2, true)
            }
        b.contentDescription = name
        b.background = surface(c, 22)
        b.setTextColor(bg)
        b.textSize = 21f
        b.isSelected = c == accent
        palette.weight(b, if (i % 5 == 0) 0 else 10)
    }
    look.label(getString(names[prefs.getInt("color", 0).coerceIn(names.indices)]), 13, muted, 8)
    look.line()
    toggle(
        look,
        getString(R.string.label_animations),
        getString(R.string.label_respects_system_motion_settings),
        pref("motion"),
    ) {
        prefs.edit().putBoolean("motion", it).apply()
    }

    flag(look, "haptics", R.string.tap_motion, false)
    look.add(
        button(getString(R.string.reset_view)) {
            confirmAction(R.string.reset_view, R.string.reset_desc, R.string.reset_now) {
                val edit = prefs.edit()
                listOf(
                        "theme",
                        "color",
                        "motion",
                        "haptics",
                        "compact",
                        "landscape",
                        "hints",
                        "homeTraffic",
                        "chart",
                        "expandNet",
                        "speedUnit",
                        "window",
                        "shortcuts",
                        "preset",
                        "startPage",
                    )
                    .forEach { edit.remove(it) }
                edit.apply()
                redraw()
            }
        },
        10,
    )
}

private fun MainActivity.logOptions() {
    val logging = panel()
    toggle(
        logging,
        getString(R.string.label_diagnostics),
        getString(R.string.label_keep_up_to_3000_events_on),
        pref("logging"),
    ) {
        prefs.edit().putBoolean("logging", it).apply()
    }
    logging.label(getString(R.string.label_keep_events_for), 15, ink, 14, true)
    val retention = grid()
    listOf(1, 7, 30).forEachIndexed { i, n ->
        retention.weight(
            button(getString(R.string.days, n), prefs.getInt("days", 7) == n) {
                prefs.edit().putInt("days", n).apply()
                Journal.read(this) {}
                switchPage(2, true)
            },
            if (i == 0) 0 else 6,
        )
    }
    logging.add(retention, 8)

    logging.line()
    flag(logging, "fullEvents", R.string.default_raw, false)
    flag(logging, "logSeconds", R.string.log_time, false)
    flag(logging, "ascending", R.string.log_reverse, false)
}

internal fun MainActivity.permissions() {
    val perms = panel()
    perms.label(getString(R.string.label_permissions), 18, ink, 0, true)
    val method = prefs.getString("method", if (canWrite()) "adb" else "manual")
    val methods = grid()
    listOf("manual" to R.string.manual, "shizuku" to R.string.shizuku, "adb" to R.string.adb)
        .forEachIndexed { i, (id, name) ->
            methods.weight(
                button(getString(name), method == id) {
                    val manual = id == "manual"
                    prefs.edit().putString("method", id).apply()
                    if (manual && enabled()) {
                        prefs.edit().putBoolean("enabled", false).apply()
                        watch()
                    }
                    switchPage(page, true)
                },
                if (i == 0) 0 else 6,
            )
        }
    perms.add(methods, 12)
    if (method == "manual") {
        perms.label(getString(R.string.manual_description), 14, muted, 12)
        perms.add(button(getString(R.string.manual_open)) { manualDns() }, 10)
    } else if (canWrite()) {
        perms.label(getString(R.string.label_permission_to_change_dns_is_granted), 14, muted, 12)
    } else if (method == "shizuku") {
        perms.label(getString(R.string.shizuku_description), 14, muted, 12)
        perms.add(button(getString(R.string.shizuku_grant), true) { grantRequest.request() }, 10)
        val launcher = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (launcher != null)
            perms.add(button(getString(R.string.open_shizuku)) { startActivity(launcher) }, 8)
    } else {
        perms.label(getString(R.string.label_enable_usb_debugging_and_run_this), 14, muted, 12)
        val command = "adb shell pm grant $packageName android.permission.WRITE_SECURE_SETTINGS"
        perms.label(command, 13, accent, 10).setTextIsSelectable(true)
        perms.add(
            button(getString(R.string.label_copy_command)) {
                getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(
                    ClipData.newPlainText("ADB", command)
                )
            },
            10,
        )
    }
    if (method == "manual") return
    backgroundRequest(perms)
    if (!getSystemService(AlarmManager::class.java)!!.canScheduleExactAlarms()) {
        perms.add(
            button(getString(R.string.label_allow_exact_alarms)) {
                runCatching {
                    startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:$packageName"),
                        )
                    )
                }
            },
            8,
        )
    } else perms.label(getString(R.string.label_exact_alarms_enabled), 14, muted, 5)
    if (
        Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
    ) {
        perms.add(
            button(getString(R.string.label_allow_notifications)) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            },
            8,
        )
    }
}

internal fun MainActivity.manualMode() =
    prefs.getString("method", if (canWrite()) "adb" else "manual") == "manual"

internal fun MainActivity.manualDns() {
    val host = prefs.getString("host", null)
    if (host.isNullOrBlank()) {
        editHost(false)
        return
    }
    val clip = ClipData.newPlainText("DNS", host)
    clip.description.extras =
        PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(clip)
    alert(getString(R.string.host_copied))
    // Leave time to read the message before Android settings cover it.
    ui.postDelayed(
        {
            if (!isFinishing)
                runCatching { startActivity(Intent("android.settings.PRIVATE_DNS_SETTINGS")) }
                    .recoverCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
                    .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        },
        1_100,
    )
}
