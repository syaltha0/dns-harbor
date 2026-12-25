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
     * Puts the owner's setting back for Tailscale, with one exception. A fixed private DNS server
     * cannot be reached from a tunnel without a default route, and then no name resolves at all.
     * Such a setting is paused until the next break and restored when switching is turned off.
     */
    fun restoreForTunnel(full: Boolean) {
        val p = c.prefs
        val own = if (p.contains("original")) p.getString("original", null) else read(MODE)
        if (own != "hostname" || full) {
            restore()
            return
        }
        turnOff()
    }

    /** Turns private DNS off. The owner's own setting is kept for [restore]. */
    fun turnOff() {
        val p = c.prefs
        if (!p.contains("original")) {
            val server = read(SERVER)
            check(
                p.edit()
                    .putString("original", read(MODE) ?: "off")
                    .putString("oldHost", server)
                    .putString("applied", server.orEmpty())
                    .commit()
            )
        }
        write(MODE, "off")
    }

    /**
     * Reports the unchanged setting as changed, so that Android reads it again. This helps twice:
     * - Android resolves the server name of a new network in the background. When that finishes
     *   after the setting was turned off, the old server is applied to the VPN and no name
     *   resolves.
     * - After failed attempts Android waits longer and longer before it tries a server again.
     */
    fun remind() {
        runCatching { c.contentResolver.notifyChange(Global.getUriFor(MODE), null) }
    }

    /** Leaves the setting alone when somebody changed the server in the meantime. */
    fun restore() {
        val p = c.prefs
        if (!p.contains("original")) return
        if (read(SERVER).orEmpty() == p.getString("applied", p.getString("host", ""))) {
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
