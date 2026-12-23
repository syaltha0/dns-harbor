package app.dnsnobeti

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews

/** Shows the current route and starts or ends a break with one tap. */
class HarborWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) =
        manager.updateAppWidget(ids, views(c))

    companion object {
        fun refresh(c: Context) {
            val manager = AppWidgetManager.getInstance(c) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(c, HarborWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(c))
        }

        private fun views(context: Context): RemoteViews {
            val c = Tongue.wrap(context)
            val p = c.prefs
            val path = p.getString("path", "").orEmpty()
            val ready = p.getBoolean("enabled", false) && canChangeDns(c)
            val away = path == Route.PRIVATE.name || path == Route.HOME.name
            val until = p.getLong(if (away) "due" else "visitEnd", 0)
            val left = until - SystemClock.elapsedRealtime()
            val action =
                when {
                    !ready -> null
                    path == Route.TAIL.name ->
                        if (p.getBoolean("auto", true)) "break" else "disconnect"
                    away -> "connect"
                    else -> null
                }
            val open =
                PendingIntent.getActivity(
                    c,
                    5,
                    Intent(c, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                )
            return RemoteViews(c.packageName, R.layout.widget).apply {
                setOnClickPendingIntent(R.id.widget_root, open)
                setTextViewText(
                    R.id.widget_state,
                    if (ready)
                        c.getString(
                            Status.of(p.getString("state", null))?.text ?: R.string.app_name
                        )
                    else c.getString(R.string.label_switching_off),
                )
                setTextViewText(
                    R.id.widget_button,
                    c.getString(
                        when (action) {
                            "break" -> R.string.widget_break
                            "disconnect" -> R.string.widget_off
                            "connect" -> R.string.home_connect
                            else -> R.string.label_open
                        }
                    ),
                )
                setOnClickPendingIntent(
                    R.id.widget_button,
                    if (action == null) open
                    else
                        PendingIntent.getForegroundService(
                            c,
                            6,
                            Intent(c, WatchService::class.java).setAction(action),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ),
                )
                val counting = ready && (away || path == Route.TAIL.name) && left > 0
                setViewVisibility(R.id.widget_timer, if (counting) View.VISIBLE else View.GONE)
                if (counting) {
                    setChronometerCountDown(R.id.widget_timer, true)
                    setChronometer(R.id.widget_timer, until, null, true)
                }
            }
        }
    }
}
