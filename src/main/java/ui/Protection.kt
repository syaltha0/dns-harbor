package app.dnsnobeti

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateUtils
import android.view.*
import android.widget.*

internal fun MainActivity.protectionPanel() {
    val box = panel()
    box.label(getString(R.string.check_title), 18, ink, 0, true)
    val summary = box.label("", 14, muted, 6)
    val rows = column()
    box.add(rows, 6)
    fun show() {
        val results = decodeResult(prefs.getString("guardResult", "").orEmpty())
        rows.removeAllViews()
        if (results.isEmpty()) {
            summary.text = getString(R.string.check_help)
            summary.setTextColor(muted)
            return
        }
        val leaks = results.values.count { it == Verdict.LEAK }
        val unknown = results.values.count { it == Verdict.UNKNOWN }
        val at = prefs.getLong("guardAt", 0)
        val time =
            if (System.currentTimeMillis() - at < DateUtils.MINUTE_IN_MILLIS)
                getString(R.string.check_now)
            else
                DateUtils.getRelativeTimeSpanString(
                    at,
                    System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS,
                )
        val message =
            when {
                leaks > 0 -> getString(R.string.check_leak, leaks, results.size)
                unknown > 0 -> getString(R.string.check_unknown)
                else -> getString(R.string.check_ok, results.size)
            }
        summary.text = getString(R.string.check_when, message, time)
        summary.setTextColor(if (leaks > 0) errorTone else if (unknown > 0) muted else accent)
        if (leaks > 0) {
            val cause =
                when (prefs.getString("guardCause", null)) {
                    LeakCause.DEVICE.name -> R.string.cause_device
                    LeakCause.SERVER.name -> R.string.cause_server
                    else -> null
                }
            if (cause != null) {
                rows.label(getString(cause), 14, ink, 4)
                rows.line()
            }
        }
        val used = decodePairs(prefs.getString("guardUsed", "").orEmpty())
        for ((host, verdict) in results) {
            val line = row()
            line.minimumHeight = dp(38)
            val names = column()
            names.add(
                text(host, 13, ink).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                }
            )
            used[host]?.let { names.add(text(it, 12, muted)) }
            line.weight(names)
            val label =
                when (verdict) {
                    Verdict.BLOCKED -> R.string.label_blocked
                    Verdict.LEAK -> R.string.check_open
                    Verdict.UNKNOWN -> R.string.label_unknown
                }
            val tone =
                when (verdict) {
                    Verdict.BLOCKED -> accent
                    Verdict.LEAK -> errorTone
                    Verdict.UNKNOWN -> muted
                }
            line.addView(
                text(getString(label), 13, tone, true),
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) },
            )
            rows.add(line)
        }
    }
    lateinit var run: Button
    run =
        button(getString(R.string.check_run)) {
            run.isEnabled = false
            run.text = getString(R.string.check_running)
            Probe.protection(this) {
                run.isEnabled = true
                run.text = getString(R.string.check_run)
                show()
            }
        }
    box.add(run, 8)
    val pair = grid()
    pair.weight(button(getString(R.string.lookup_title)) { lookupSheet() })
    pair.weight(
        button(getString(R.string.hosts_title)) {
            testHostSheet {
                // Results for the previous list would be misleading.
                prefs.edit().remove("guardResult").apply()
                show()
            }
        },
        8,
    )
    box.add(pair, 8)
    show()
}

/** Stays on Home until a check passes, so the notification does not have to repeat. */
internal fun MainActivity.leakNotice(into: LinearLayout): () -> Unit {
    val place = column()
    into.add(place)
    var shown = ""
    return {
        val results = decodeResult(prefs.getString("guardResult", "").orEmpty())
        val leaks = results.values.count { it == Verdict.LEAK }
        val age = System.currentTimeMillis() - prefs.getLong("guardAt", 0)
        // A result says nothing about a different connection.
        val current = prefs.getString("guardPath", "") == prefs.getString("path", null)
        val wanted = enabled() && pref("leakAlert") && current && age in 0..DateUtils.DAY_IN_MILLIS
        val message =
            if (wanted && leaks > 0) getString(R.string.check_leak, leaks, results.size) else ""
        if (message != shown) {
            shown = message
            place.removeAllViews()
            if (message.isNotEmpty())
                noticeLine(place, "alert", message, errorTone) { switchPage(3) }
        }
    }
}

internal fun MainActivity.backgroundAllowed() =
    getSystemService(PowerManager::class.java)!!.isIgnoringBatteryOptimizations(packageName)

/** Vendor freezers can suspend even a foreground service, which delays every DNS switch. */
internal fun MainActivity.backgroundRequest(box: LinearLayout) {
    if (backgroundAllowed()) return
    box.label(getString(R.string.battery_help), 14, errorTone, 10)
    box.add(button(getString(R.string.battery_allow), true) { requestBackground() }, 10)
}

@SuppressLint("BatteryLife")
internal fun MainActivity.requestBackground() {
    runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.fromParts("package", packageName, null),
                )
            )
        }
        .recoverCatching {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        .onFailure { alert(getString(R.string.failed_open)) }
}

internal fun MainActivity.smartPanel() {
    val box = panel()
    box.label(getString(R.string.smart_title), 18, ink, 0, true)
    backgroundRequest(box)
    toggle(
        box,
        getString(R.string.stuck_toggle),
        getString(R.string.stuck_help),
        pref("autoBreak"),
    ) {
        prefs.edit().putBoolean("autoBreak", it).apply()
        if (enabled()) watch()
    }
    if (!pref("auto")) box.label(getString(R.string.stuck_needs_auto), 13, errorTone, 4)
    box.line()
    toggle(
        box,
        getString(R.string.alert_channel),
        getString(R.string.leak_help),
        pref("leakAlert"),
    ) {
        prefs.edit().putBoolean("leakAlert", it).apply()
        if (enabled()) watch()
    }
    val apps = panel()
    val chosen = breakApps()
    apps.label(getString(R.string.apps_title), 18, ink, 0, true)
    apps.label(getString(R.string.apps_help), 14, muted, 6)
    if (chosen.isNotEmpty()) {
        val list =
            chosen
                .map { id ->
                    id to
                        runCatching {
                                packageManager
                                    .getApplicationInfo(id, 0)
                                    .loadLabel(packageManager)
                                    .toString()
                            }
                            .getOrDefault(id)
                }
                .sortedBy { it.second.lowercase() }
        val rows =
            list.map { (id, name) ->
                id to
                    apps.label(name, 15, ink, 10, true).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        minHeight = dp(38)
                        compoundDrawablePadding = dp(14)
                        val space =
                            surface(tint(muted, 28), 10).apply { setBounds(0, 0, dp(34), dp(34)) }
                        setCompoundDrawablesRelative(space, null, null, null)
                    }
            }
        loadIcons(rows) { !isDestroyed }
    }
    if (chosen.isNotEmpty() && !usageAllowed()) {
        apps.label(getString(R.string.usage_missing), 14, errorTone, 8)
        apps.add(button(getString(R.string.usage_grant), true) { openUsageAccess() }, 10)
    }
    apps.add(button(getString(R.string.apps_choose)) { chooseApps() }, 10)
}
