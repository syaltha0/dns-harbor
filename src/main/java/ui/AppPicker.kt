package app.dnsnobeti

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.widget.*

internal fun MainActivity.openUsageAccess() {
    val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    runCatching {
            startActivity(Intent(intent).setData(Uri.fromParts("package", packageName, null)))
        }
        .recoverCatching { startActivity(intent) }
        .onFailure { alert(getString(R.string.failed_open)) }
}

private class Launchable(val id: String, val name: String)

internal fun MainActivity.chooseApps() {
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
                    .filter { it.id != app.packageName && it.id != TAILSCALE }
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
internal fun MainActivity.loadIcons(rows: List<Pair<String, TextView>>, open: () -> Boolean) {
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
