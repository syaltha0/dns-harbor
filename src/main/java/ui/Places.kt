package app.dnsnobeti

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle

/** Different behavior on chosen Wi-Fi networks. Names are read only while this is on. */
internal fun MainActivity.wifiPanel() {
    val box = panel()
    toggle(
        box,
        getString(R.string.wifi_title),
        getString(R.string.wifi_help),
        pref("wifiRules", false),
    ) {
        prefs.edit().putBoolean("wifiRules", it).apply()
        if (enabled()) watch()
        switchPage(page, true)
        if (it && !wifiAccess())
            confirmAction(
                R.string.wifi_access,
                R.string.wifi_access_body,
                R.string.label_continue,
            ) {
                requestWifiAccess()
            }
    }
    if (!pref("wifiRules", false)) return
    if (!wifiAccess()) {
        box.label(getString(R.string.wifi_access_missing), 14, errorTone, 8)
        box.add(button(getString(R.string.wifi_access), true) { requestWifiAccess() }, 10)
        return
    }
    box.line()
    box.label(getString(R.string.wifi_off_title), 15, ink, 10, true)
    val saved = wifiOff()
    for (name in saved.sorted()) {
        val line = row()
        line.minimumHeight = dp(46)
        line.weight(text(name, 15, ink))
        line.addView(
            icon("trash", getString(R.string.hosts_remove, name)) {
                prefs.edit().putStringSet("wifiOff", wifiOff() - name).apply()
                if (enabled()) watch()
                switchPage(page, true)
            }
        )
        box.add(line)
    }
    val here = WifiNow.name
    when {
        here == null -> box.label(getString(R.string.wifi_none), 13, muted, 6)
        here !in saved ->
            box.add(
                button(getString(R.string.wifi_add, here)) {
                    prefs.edit().putStringSet("wifiOff", wifiOff() + here).apply()
                    if (enabled()) watch()
                    switchPage(page, true)
                },
                8,
            )
    }
    toggle(
        box,
        getString(R.string.wifi_on),
        getString(R.string.wifi_on_help),
        pref("wifiOn", false),
    ) {
        prefs.edit().putBoolean("wifiOn", it).apply()
        if (enabled()) watch()
    }
}

internal fun MainActivity.automationPanel() {
    val box = panel()
    toggle(
        box,
        getString(R.string.auto_title),
        getString(R.string.auto_help),
        pref("automation", false),
    ) {
        val edit = prefs.edit().putBoolean("automation", it)
        if (it && !prefs.contains("automationKey"))
            edit.putString("automationKey", newAutomationKey())
        edit.apply()
        switchPage(page, true)
    }
    if (!pref("automation", false)) return
    box.line()
    box.label(getString(R.string.auto_actions), 13, muted, 10).setTextIsSelectable(true)
    val pair = grid()
    pair.weight(
        button(getString(R.string.auto_copy)) {
            val clip = ClipData.newPlainText("key", prefs.getString("automationKey", ""))
            clip.description.extras =
                PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(clip)
            alert(getString(R.string.auto_copied))
        }
    )
    pair.weight(
        button(getString(R.string.auto_renew)) {
            confirmAction(R.string.auto_renew, R.string.auto_renew_body, R.string.auto_renew_now) {
                prefs.edit().putString("automationKey", newAutomationKey()).apply()
                alert(getString(R.string.auto_renewed))
            }
        },
        8,
    )
    box.add(pair, 12)
}
