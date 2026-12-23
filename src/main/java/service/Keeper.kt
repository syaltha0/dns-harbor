package app.dnsnobeti

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings

/** Restarts the monitor when the system stopped it, and says so when it cannot. */
object Keeper {
    private const val JOB = 71
    private const val NOTICE = 7
    private const val INTERVAL = 15 * 60_000L

    fun schedule(c: Context) {
        val jobs = c.getSystemService(JobScheduler::class.java) ?: return
        if (jobs.getPendingJob(JOB) != null) return
        jobs.schedule(
            JobInfo.Builder(JOB, ComponentName(c, KeeperJob::class.java))
                .setPeriodic(INTERVAL)
                .setPersisted(true)
                .build()
        )
    }

    fun cancel(c: Context) {
        c.getSystemService(JobScheduler::class.java)?.cancel(JOB)
        clearNotice(c)
    }

    fun clearNotice(c: Context) =
        c.getSystemService(NotificationManager::class.java)!!.cancel(NOTICE)

    fun check(c: Context) {
        if (!c.prefs.getBoolean("enabled", false)) {
            cancel(c)
            return
        }
        if (WatchService.alive) return
        runCatching { c.startWatch() }
            .onSuccess { Journal.add(c, Kind.APP, "Monitor revived") }
            .onFailure {
                Journal.add(c, Kind.ERROR, "Monitor stopped · ${it.javaClass.simpleName}")
                announce(c)
            }
    }

    private fun announce(context: Context) {
        val c = Tongue.wrap(context)
        val manager = c.getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(
            NotificationChannel(
                "alerts",
                c.getString(R.string.alert_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        )
        // Opening the app is always allowed to start the monitor again.
        val open =
            PendingIntent.getActivity(
                c,
                8,
                Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val body = c.getString(R.string.keeper_body)
        manager.notify(
            NOTICE,
            Notification.Builder(c, "alerts")
                .setSmallIcon(R.drawable.notice)
                .setContentTitle(c.getString(R.string.keeper_title))
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build(),
        )
    }

    fun bootCount(c: Context) =
        Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** Remembers which restart came first, so later ones can be judged. */
    fun noteFirstBoot(c: Context) {
        if (!c.prefs.contains("bootFirst")) c.prefs.edit().putInt("bootFirst", bootCount(c)).apply()
    }

    fun startsAlone(c: Context): Boolean? =
        startsAlone(
            bootCount(c),
            c.prefs.getInt("bootFirst", bootCount(c)),
            c.prefs.getInt("bootSeen", -1),
            SystemClock.elapsedRealtime(),
        )
}

/**
 * Android does not reveal vendor autostart settings. The boot broadcast is the evidence: true when
 * it arrived after the latest restart, false when it is overdue, null before any restart.
 */
fun startsAlone(boot: Int, first: Int, seen: Int, uptime: Long): Boolean? =
    when {
        seen == boot -> true
        boot == first -> null
        uptime < 5 * 60_000L -> null
        else -> false
    }

class KeeperJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Keeper.check(this)
        if (!Updates.due(this)) return false
        Updates.check(this) { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}
