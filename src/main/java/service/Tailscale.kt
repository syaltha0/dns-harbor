package app.dnsnobeti

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

const val TAILSCALE = "com.tailscale.ipn"

/** Uses the two public broadcasts that the Tailscale app offers. */
object Tailscale {
    /** Negative when Tailscale is not installed. */
    fun uid(c: Context) =
        try {
            c.packageManager.getApplicationInfo(TAILSCALE, 0).uid
        } catch (_: PackageManager.NameNotFoundException) {
            -2
        }

    fun connect(c: Context) = send(c, "CONNECT_VPN")

    fun disconnect(c: Context) = send(c, "DISCONNECT_VPN")

    private fun send(c: Context, action: String) =
        c.sendBroadcast(
            Intent("$TAILSCALE.$action").setClassName(TAILSCALE, "$TAILSCALE.IPNReceiver")
        )
}
