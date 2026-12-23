package app.dnsnobeti

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.SystemClock

/** The permanent notification of [WatchService], with the countdown during a break. */
internal class StatusNotice(private val c: Context) {
    private val manager = c.getSystemService(NotificationManager::class.java)!!

    fun createChannel() =
        manager.createNotificationChannel(
            NotificationChannel(
                "dns",
                c.getString(R.string.label_dns_switching),
                NotificationManager.IMPORTANCE_LOW,
            )
        )

    fun show(message: String) = manager.notify(ID, build(message))

    fun build(message: String): Notification {
        val builder =
            Notification.Builder(c, "dns")
                .setSmallIcon(R.drawable.notice)
                .setContentTitle(c.getString(R.string.app_name))
                .setContentText(message)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        c,
                        0,
                        Intent(c, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE,
                    )
                )
        val p = c.prefs
        val left = p.getLong("due", 0) - SystemClock.elapsedRealtime()
        val away = p.getString("path", "") in listOf(Route.PRIVATE.name, Route.HOME.name)
        if (left > 0 && away && p.getBoolean("auto", true))
            builder
                .setWhen(System.currentTimeMillis() + left)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .addAction(action(R.string.label_connect_now, "now"))
                .addAction(action(R.string.label_delay_5_min, "later"))
        val end = p.getLong("visitEnd", 0) - SystemClock.elapsedRealtime()
        if (end > 0 && p.getString("path", "") == Route.TAIL.name)
            builder
                .setWhen(System.currentTimeMillis() + end)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .addAction(action(R.string.visit_keep, "connect"))
        return builder.build()
    }

    private fun action(label: Int, command: String) =
        Notification.Action.Builder(
                null as Icon?,
                c.getString(label),
                PendingIntent.getForegroundService(
                    c,
                    2,
                    Intent(c, WatchService::class.java).setAction(command),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()

    companion object {
        const val ID = 1
    }
}
