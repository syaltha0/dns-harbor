package app.dnsnobeti

import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.*

fun canChangeDns(c: Context) =
    c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
        PackageManager.PERMISSION_GRANTED

class PauseTile : TileService(), SharedPreferences.OnSharedPreferenceChangeListener {
    override fun getResources(): android.content.res.Resources =
        Tongue.resources(baseContext, super.getResources())

    override fun onStartListening() {
        super.onStartListening()
        prefs.registerOnSharedPreferenceChangeListener(this)
        render()
    }

    override fun onStopListening() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        super.onStopListening()
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) = render()

    private fun operation(): String {
        if (!prefs.getBoolean("enabled", false) || !canChangeDns(this)) return ""
        return when (prefs.getString("path", "")) {
            "TAIL" -> if (prefs.getBoolean("auto", true)) "break" else ""
            "PRIVATE",
            "HOME" -> "connect"
            else -> ""
        }
    }

    private fun render() {
        val tile = qsTile ?: return
        val op = operation()
        tile.state = if (op == "connect") Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.label_tailscale_break)
        tile.subtitle =
            when (op) {
                "break" -> getString(R.string.tile_break, prefs.getInt("minutes", 5))
                "connect" -> getString(R.string.label_reconnect)
                else -> getString(R.string.label_open_dns_harbor)
            }
        tile.updateTile()
    }

    // Only API 31–33 take the legacy Intent overload. API 34+ requires a PendingIntent.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    override fun onClick() {
        super.onClick()
        val go = Runnable {
            val op = operation()
            if (
                op.isNotEmpty() &&
                    runCatching {
                            startForegroundService(
                                Intent(this, WatchService::class.java).setAction(op)
                            )
                        }
                        .isSuccess
            )
                return@Runnable
            val launch =
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34)
                startActivityAndCollapse(
                    PendingIntent.getActivity(this, 3, launch, PendingIntent.FLAG_IMMUTABLE)
                )
            else startActivityAndCollapse(launch)
        }
        if (isLocked) unlockAndRun(go) else go.run()
    }
}
