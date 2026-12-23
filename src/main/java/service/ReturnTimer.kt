package app.dnsnobeti

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** Wakes [WatchService] when a break ends, also while the device sleeps. */
internal class ReturnTimer(private val c: Context) {
    private val alarm = c.getSystemService(AlarmManager::class.java)!!
    private val wake =
        PendingIntent.getForegroundService(
            c,
            1,
            Intent(c, WatchService::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
    private var scheduled = 0L

    fun cancel() = alarm.cancel(wake)

    /** [due] ends a break and [end] ends a timed connection. */
    fun set(due: Long, end: Long, now: Long, force: Boolean) {
        val at = if (due > now) due else end
        if (scheduled == at && !force) return
        scheduled = at
        cancel()
        val exact = alarm.canScheduleExactAlarms()
        Journal.add(
            c,
            Kind.TIMER,
            if (due > now) "Reconnect · ${remainingSeconds(due, now)} s · exact=$exact"
            else if (at > now) "Timed connection · ${remainingSeconds(at, now)} s · exact=$exact"
            else "Timer stopped",
        )
        if (at <= now) return
        try {
            if (exact) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, wake)
                return
            }
        } catch (_: SecurityException) {
            // The permission was withdrawn a moment ago.
        }
        alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, wake)
    }
}
