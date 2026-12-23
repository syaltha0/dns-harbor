package app.dnsnobeti

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the monitor after a restart or an app update. */
class Boot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val booted = i.action == Intent.ACTION_BOOT_COMPLETED
        // Proof that this device lets the app start on its own.
        if (booted) c.prefs.edit().putInt("bootSeen", Keeper.bootCount(c)).apply()
        Journal.add(c, Kind.APP, if (booted) "Boot completed" else "Package updated")
        if (!c.prefs.getBoolean("enabled", false)) return
        if (booted) c.prefs.edit().forgetSession().apply()
        runCatching { c.startWatch() }
            .onFailure { Journal.add(c, Kind.ERROR, "Start denied · ${it.javaClass.simpleName}") }
        Keeper.schedule(c)
    }
}
