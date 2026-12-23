package app.dnsnobeti

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle

/** Seven bars, one per day. Empty days keep a short base so the week stays readable. */
internal class WeekBars @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    var days: List<Int> = emptyList()
    var names: List<String> = emptyList()
    var tone = 0
    var base = 0
    var note = 0

    override fun onDraw(c: Canvas) {
        if (days.isEmpty()) return
        val unit = resources.displayMetrics.density
        val size = minOf(12 * resources.displayMetrics.scaledDensity, 20 * unit)
        val floor = height - size - 8 * unit
        val slot = width / days.size.toFloat()
        val bar = minOf(slot * .5f, 26 * unit)
        val peak = days.max().coerceAtLeast(1)
        pen.textSize = size
        pen.textAlign = Paint.Align.CENTER
        days.forEachIndexed { i, n ->
            val x = slot * (i + .5f)
            val tall = if (n == 0) 4 * unit else 4 * unit + (floor - 4 * unit) * n / peak
            pen.color = if (n == 0) base else tone
            val round = minOf(bar / 2, 6 * unit)
            c.drawRoundRect(x - bar / 2, floor - tall, x + bar / 2, floor, round, round, pen)
            pen.color = note
            c.drawText(names[i], x, height - 3 * unit, pen)
        }
    }
}

internal fun MainActivity.weekPanel(entries: List<Entry>, box: LinearLayout) {
    val zone = ZoneId.systemDefault()
    val week = weekly(entries, System.currentTimeMillis(), zone)
    val locale = resources.configuration.locales[0]
    box.removeAllViews()
    val head = row()
    head.weight(text(getString(R.string.week_title), 16, ink, true))
    week.since?.let {
        val day = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        head.addView(text(getString(R.string.week_since, day.format(it)), 12, muted))
    }
    box.add(head)
    val cells = grid()
    listOf(
            R.string.week_breaks to week.breaks,
            R.string.week_stalls to week.stalls,
            R.string.week_alerts to week.alerts,
            R.string.week_checks to week.checks,
        )
        .forEach { (name, n) ->
            val cell = column()
            val warn = n > 0 && (name == R.string.week_alerts || name == R.string.week_stalls)
            cell.label(n.toString(), 21, if (warn) errorTone else ink, 0, true)
            cell.label(getString(name), 12, muted, 1)
            cells.weight(cell, 8)
        }
    box.add(cells, 12)
    val today = LocalDate.now(zone)
    val bars =
        WeekBars(this).apply {
            days = week.days
            names =
                (6L downTo 0L).map {
                    today.minusDays(it).dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
                }
            tone = accent
            base = edge
            note = muted
            contentDescription = getString(R.string.week_bars, week.days.joinToString(", "))
        }
    box.add(bars, 12, 84)
}

/** Extra hostnames for the protection check. */
internal fun MainActivity.testHostSheet(done: () -> Unit) {
    sheet(R.string.hosts_title) { box, dialog ->
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        box.label(getString(R.string.hosts_help, MAX_TEST_HOSTS), 14, muted, 7)
        val list = column()
        box.add(list, 6)
        val line = row()
        val field =
            EditText(this).apply {
                fieldStyle(this, bg)
                hint = "telemetry.example.com"
                inputType =
                    android.text.InputType.TYPE_CLASS_TEXT or
                        android.text.InputType.TYPE_TEXT_VARIATION_URI
            }
        val warning = box.label("", 14, errorTone, 4)
        warning.visibility = View.GONE
        fun render() {
            list.removeAllViews()
            for (host in testHosts().sorted()) {
                val r = row()
                r.minimumHeight = dp(48)
                r.weight(text(host, 15, ink, true))
                r.addView(
                    icon("trash", getString(R.string.hosts_remove, host)) {
                        prefs.edit().putStringSet("testHosts", testHosts() - host).apply()
                        render()
                        done()
                    }
                )
                list.add(r)
            }
        }
        val add =
            button(getString(R.string.hosts_add), true) {
                val host = normalizeHost(field.text.toString())
                val current = testHosts()
                val problem =
                    when {
                        host == null -> R.string.hosts_invalid
                        host in deviceTelemetry || host in current -> R.string.hosts_known
                        current.size >= MAX_TEST_HOSTS -> R.string.hosts_full
                        else -> null
                    }
                warning.visibility = if (problem == null) View.GONE else View.VISIBLE
                if (problem != null) warning.text = getString(problem)
                else {
                    prefs.edit().putStringSet("testHosts", current + host!!).apply()
                    field.setText("")
                    render()
                    done()
                }
            }
        line.weight(field)
        line.addView(
            add,
            LinearLayout.LayoutParams(-2, -2).apply {
                marginStart = dp(8)
                gravity = Gravity.CENTER_VERTICAL
            },
        )
        box.removeView(warning)
        box.add(line, 10)
        box.add(warning, 6)
        render()
    }
}
