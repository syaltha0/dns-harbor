package app.dnsnobeti

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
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
        for ((host, verdict) in results) {
            val line = row()
            line.minimumHeight = dp(38)
            line.weight(
                text(host, 13, ink).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                }
            )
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
    box.add(
        button(getString(R.string.hosts_title)) {
            testHostSheet {
                // Results for the previous list would be misleading.
                prefs.edit().remove("guardResult").apply()
                show()
            }
        },
        8,
    )
    show()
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
    toggle(box, getString(R.string.leak_toggle), getString(R.string.leak_help), pref("leakAlert")) {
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

internal fun MainActivity.openUsageAccess() {
    val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    runCatching {
            startActivity(Intent(intent).setData(Uri.fromParts("package", packageName, null)))
        }
        .recoverCatching { startActivity(intent) }
        .onFailure { alert(getString(R.string.failed_open)) }
}

private class Launchable(val id: String, val name: String)

private fun MainActivity.chooseApps() {
    val app = applicationContext
    Thread {
            val pm = app.packageManager
            @Suppress("DEPRECATION")
            val found =
                pm.queryIntentActivities(
                        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                        0,
                    )
                    .map { Launchable(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
                    .filter { it.id != app.packageName && it.id != "com.tailscale.ipn" }
                    .distinctBy { it.id }
                    .sortedBy { it.name.lowercase() }
            runOnUiThread { if (!isFinishing && !isDestroyed) appSheet(found) }
        }
        .start()
}

/** Launcher icons can be very large. Keep only the size that is shown. */
private fun MainActivity.appIcon(id: String, size: Int): Drawable? =
    runCatching {
            val icon = applicationContext.packageManager.getApplicationIcon(id)
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            icon.setBounds(0, 0, size, size)
            icon.draw(Canvas(bitmap))
            BitmapDrawable(resources, bitmap).apply { setBounds(0, 0, size, size) }
        }
        .getOrNull()

/** Labels appear at once. Icons follow in list order until the sheet closes. */
private fun MainActivity.loadIcons(rows: List<Pair<String, TextView>>, open: () -> Boolean) {
    val size = dp(34)
    Thread {
            for ((id, view) in rows) {
                if (!open()) break
                val icon = appIcon(id, size) ?: continue
                view.post { view.setCompoundDrawablesRelative(icon, null, null, null) }
            }
        }
        .start()
}

private fun MainActivity.appSheet(found: List<Launchable>) {
    val chosen = breakApps().toMutableSet()
    val sorted = found.sortedByDescending { it.id in chosen }
    var dialogShown = false
    sheet(R.string.apps_title) { box, dialog ->
        val search =
            EditText(this).apply {
                hint = getString(R.string.apps_search)
                fieldStyle(this, bg)
            }
        box.add(search, 12)
        // Leave room for Save above the keyboard.
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val list = column()
        val empty = list.label(getString(R.string.apps_none), 14, muted, 12)
        empty.visibility = View.GONE
        val boxes =
            sorted.map { item ->
                checkControl(item.name, item.id in chosen, true).apply {
                    minHeight = dp(54)
                    compoundDrawablePadding = dp(14)
                    val space =
                        surface(tint(muted, 28), 10).apply { setBounds(0, 0, dp(34), dp(34)) }
                    setCompoundDrawablesRelative(space, null, null, null)
                    setOnCheckedChangeListener { _, on ->
                        if (on) chosen.add(item.id) else chosen.remove(item.id)
                    }
                    list.add(this)
                }
            }
        search.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}

                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}

                override fun afterTextChanged(s: Editable) {
                    val term = s.toString().trim()
                    var any = false
                    boxes.forEachIndexed { i, view ->
                        val match = sorted[i].name.contains(term, ignoreCase = true)
                        view.visibility = if (match) View.VISIBLE else View.GONE
                        any = any || match
                    }
                    empty.visibility = if (any) View.GONE else View.VISIBLE
                }
            }
        )
        loadIcons(sorted.map { it.id }.zip(boxes)) { dialog.isShowing || !dialogShown }
        dialog.setOnShowListener { dialogShown = true }
        val frame =
            ScrollView(this).apply {
                addView(list)
                scrollStyle(this)
            }
        // The sheet itself scrolls, so keep drags inside the list with the list.
        frame.setOnTouchListener { v, _ ->
            v.parent.requestDisallowInterceptTouchEvent(true)
            false
        }
        // Short windows still need the search field and Save on screen.
        box.add(frame, 8, (shape.height - 330).coerceIn(110, if (shape.height > 900) 380 else 230))
        box.add(
            button(getString(R.string.label_save), true) {
                dialog.dismiss()
                prefs.edit().putStringSet("breakApps", chosen.toSet()).apply()
                if (enabled()) watch()
                switchPage(page, true)
                if (chosen.isNotEmpty() && !usageAllowed())
                    confirmAction(R.string.usage_grant, R.string.usage_body, R.string.usage_open) {
                        openUsageAccess()
                    }
            },
            14,
            52,
        )
    }
}

internal const val BACKUP_SAVE = 53
internal const val BACKUP_OPEN = 54

internal fun MainActivity.backupPanel() {
    val box = panel()
    box.label(getString(R.string.backup_title), 18, ink, 0, true)
    box.label(getString(R.string.backup_help), 14, muted, 6)
    box.label(getString(R.string.backup_private), 14, errorTone, 8)
    box.add(
        button(getString(R.string.backup_save), true) {
            runCatching {
                    startActivityForResult(
                        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            type = "application/json"
                            addCategory(Intent.CATEGORY_OPENABLE)
                            putExtra(Intent.EXTRA_TITLE, "dns-harbor-settings.json")
                        },
                        BACKUP_SAVE,
                    )
                }
                .onFailure { alert(getString(R.string.failed_open)) }
        },
        14,
    )
    box.add(button(getString(R.string.backup_restore)) { openBackup() }, 8)
}

internal fun MainActivity.openBackup() {
    runCatching {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type = "*/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                },
                BACKUP_OPEN,
            )
        }
        .onFailure { alert(getString(R.string.failed_open)) }
}

internal fun MainActivity.backupFile(code: Int, uri: Uri) {
    val content = if (code == BACKUP_SAVE) encodeBackup(prefs.all) else ""
    Thread {
            val outcome = runCatching {
                if (code == BACKUP_SAVE) {
                    requireNotNull(contentResolver.openOutputStream(uri, "wt"))
                        .bufferedWriter()
                        .use { it.write(content) }
                    null
                } else {
                    val bytes =
                        requireNotNull(contentResolver.openInputStream(uri)).use { input ->
                            val buffer = java.io.ByteArrayOutputStream()
                            val chunk = ByteArray(8_192)
                            while (buffer.size() <= 65_536) {
                                val n = input.read(chunk)
                                if (n < 0) break
                                buffer.write(chunk, 0, n)
                            }
                            buffer.toByteArray()
                        }
                    require(bytes.size <= 65_536)
                    decodeBackup(bytes.toString(Charsets.UTF_8))
                }
            }
            runOnUiThread {
                if (!isDestroyed)
                    outcome
                        .onSuccess { values ->
                            if (values == null) alert(getString(R.string.backup_saved))
                            else confirmRestore(values)
                        }
                        .onFailure {
                            alert(
                                getString(
                                    if (code == BACKUP_SAVE) R.string.backup_failed
                                    else R.string.backup_invalid
                                )
                            )
                        }
            }
        }
        .start()
}

private fun MainActivity.confirmRestore(values: Map<String, Any>) {
    val apply = {
        val edit = prefs.edit()
        backupProfiles.forEach(edit::remove)
        for ((key, value) in values) when (value) {
            is String -> edit.putString(key, value)
            is Int -> edit.putInt(key, value)
            is Boolean -> edit.putBoolean(key, value)
            is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
        // Switching cannot run without a default profile.
        val stop = enabled() && "host" !in values
        if (stop) edit.putBoolean("enabled", false)
        edit.apply()
        logMode = -1
        Journal.add(this, Kind.APP, "Settings restored")
        if (stop || enabled()) watch(if (stop) "" else "reset")
        redraw()
        alert(getString(R.string.backup_restored))
    }
    if (firstRun()) {
        apply()
        return
    }
    confirmAction(R.string.restore_title, R.string.backup_confirm, R.string.restore_now) { apply() }
}
