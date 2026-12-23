package app.dnsnobeti

import android.content.Context
import android.content.SharedPreferences

val Context.prefs: SharedPreferences
    get() = getSharedPreferences("watch", Context.MODE_PRIVATE)

/** State that is only meaningful until the next restart, because its timers count from boot. */
private val sessionKeys =
    listOf("due", "path", "routeSince", "appBreak", "wifiBreak", "once", "bounce", "visitEnd")

fun SharedPreferences.Editor.forgetSession() = apply { sessionKeys.forEach(::remove) }
