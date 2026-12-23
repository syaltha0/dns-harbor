package app.dnsnobeti

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private const val PREFIX = "app.dnsnobeti.action."

fun newAutomationKey(): String =
    ByteArray(18)
        .also(SecureRandom()::nextBytes)
        .let(Base64.getUrlEncoder().withoutPadding()::encodeToString)

/** Constant time, so a wrong key does not reveal how much of it was right. */
fun sameKey(expected: String?, given: String?): Boolean =
    !expected.isNullOrEmpty() &&
        given != null &&
        MessageDigest.isEqual(expected.toByteArray(), given.toByteArray())

/** Maps a public action to a service command. */
fun automationCommand(action: String?): String? =
    when (action?.removePrefix(PREFIX)) {
        action -> null
        "BREAK" -> "break"
        "DISCONNECT" -> "disconnect"
        "CONNECT" -> "connect"
        else -> null
    }

/**
 * Lets Tasker, MacroDroid and similar apps start or end a break. Off by default. Every request
 * needs the key from Rules because any installed app can send a broadcast.
 */
class AutomationReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val p = c.prefs
        if (!p.getBoolean("automation", false) || !p.getBoolean("enabled", false)) return
        if (!sameKey(p.getString("automationKey", null), i.getStringExtra("key"))) return
        val asked = automationCommand(i.action) ?: return
        // Automation apps often send numbers as text.
        @Suppress("DEPRECATION")
        val minutes = i.extras?.get("minutes")?.toString()?.trim()?.toIntOrNull() ?: 0
        val command = if (asked == "connect" && minutes in 1..120) "visit" else asked
        val request =
            Intent(c, WatchService::class.java).setAction(command).putExtra("minutes", minutes)
        Journal.add(c, Kind.APP, "Automation · $command")
        runCatching {
                if (WatchService.alive) c.startService(request)
                else c.startForegroundService(request)
            }
            .onFailure {
                Journal.add(c, Kind.ERROR, "Automation failed · ${it.javaClass.simpleName}")
            }
    }
}
