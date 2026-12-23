package app.dnsnobeti

import android.content.Context
import android.provider.Settings.Global

private const val MODE = "private_dns_mode"
private const val SERVER = "private_dns_specifier"

/** Changes Android's Private DNS setting and puts the owner's own values back afterwards. */
internal class PrivateDns(private val c: Context) {
    private fun read(key: String) = Global.getString(c.contentResolver, key)

    private fun write(key: String, value: String?) {
        if (read(key) == value) return
        check(Global.putString(c.contentResolver, key, value))
        val mode =
            when (value) {
                "off" -> "off"
                "hostname" -> "custom"
                else -> "automatic"
            }
        Journal.add(c, Kind.DNS, if (key == MODE) "DNS mode · $mode" else "Server setting updated")
    }

    fun use(server: String) {
        val p = c.prefs
        // Write the rollback record durably before changing either global setting.
        if (!p.contains("original"))
            check(
                p.edit()
                    .putString("original", read(MODE) ?: "off")
                    .putString("oldHost", read(SERVER))
                    .commit()
            )
        val host = requireNotNull(normalizeHost(server))
        write(SERVER, host)
        if (p.getString("applied", null) != host) p.edit().putString("applied", host).apply()
        write(MODE, "hostname")
    }

    /**
     * Android resolves the server name of a new network in the background. When that finishes after
     * the setting was turned off, it applies the old server to the VPN again, and no name resolves
     * any more. Writing the setting once more makes Android read the current value.
     */
    fun remind() {
        val mode = read(MODE) ?: return
        if (mode == "hostname") return
        runCatching {
            Global.putString(c.contentResolver, MODE, if (mode == "off") "opportunistic" else "off")
        }
        runCatching { Global.putString(c.contentResolver, MODE, mode) }
    }

    /** Leaves the setting alone when somebody changed the server in the meantime. */
    fun restore() {
        val p = c.prefs
        if (!p.contains("original")) return
        if (read(SERVER) == p.getString("applied", p.getString("host", ""))) {
            write(MODE, p.getString("original", "off"))
            write(SERVER, p.getString("oldHost", null))
        }
        p.edit()
            .remove("restoreFailed")
            .remove("original")
            .remove("oldHost")
            .remove("applied")
            .apply()
    }
}
