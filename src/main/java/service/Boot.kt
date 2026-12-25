package app.dnsnobeti

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the monitor after a restart or an app update. */
class Boot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        // Android 15 repeats the boot broadcast when a stopped app is opened again.
        val repeated = c.prefs.getInt("bootSeen", -1) == Keeper.bootCount(c)
        val booted = i.action == Intent.ACTION_BOOT_COMPLETED && !repeated
        if (booted) {
            // Proof that this device lets the app start on its own.
            c.prefs.edit().putInt("bootSeen", Keeper.bootCount(c)).apply()
            Journal.add(c, Kind.APP, "Boot completed")
        } else if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED)
            Journal.add(c, Kind.APP, "Package updated")
        if (!c.prefs.getBoolean("enabled", false)) return
        if (booted) c.prefs.edit().forgetSession().apply()
        runCatching { c.startWatch() }
            .onFailure { Journal.add(c, Kind.ERROR, "Start denied · ${it.javaClass.simpleName}") }
        Keeper.schedule(c)
    }
}
