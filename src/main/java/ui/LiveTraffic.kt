package app.dnsnobeti

import android.content.Context
import android.graphics.*
import android.net.TrafficStats
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/**
 * One in-memory series for the whole activity, so the chart is not rebuilt on every page.
 * MainActivity samples it only while the app is on screen.
 */
internal object TrafficFeed {
    const val POINTS = 125
    val rates = RateWindow(POINTS)
    var available = true
        private set

    fun sample() {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        available = rx >= 0 && tx >= 0
        rates.record(SystemClock.elapsedRealtime(), rx, tx)
    }
}

/** The newest interval slides in behind the right edge, so the line never jumps. */
private const val DELAY = 1_150L

internal class RateChart @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {
    private val pen =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val caption = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val area = Path()
    private var downFill: Shader? = null
    private var upFill: Shader? = null
    private var scale = 0f
    private var scaledAt = 0L
    private var shown = 0f
    private val downCurve =
        RateCurve(FloatArray(TrafficFeed.POINTS), FloatArray(TrafficFeed.POINTS))
    private val upCurve = RateCurve(downCurve.x, FloatArray(TrafficFeed.POINTS))
    private val move: (Float, Float) -> Unit = path::moveTo
    private val cubic: (Float, Float, Float, Float, Float, Float) -> Unit = path::cubicTo
    private val seen = Rect()

    /** True after a frame in which nothing moves, until a new sample arrives. */
    private var still = false
    private val frame =
        object : Runnable {
            override fun run() {
                if (!isShown) return
                if (!getLocalVisibleRect(seen)) postDelayed(this, 250)
                else if (SystemClock.elapsedRealtime() - scaledAt < 14) postOnAnimation(this)
                else invalidate()
            }
        }

    /** A new sample was recorded. */
    fun wake() {
        if (!smooth || still) invalidate()
    }

    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        removeCallbacks(frame)
        if (visible) invalidate()
    }

    var seconds = 30
    var down = 0
    var up = 0
    var guide = 0
    var note = 0
    var smooth = true
    var label: (Long) -> String = { "" }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        downFill = fade(down, h, 0x52)
        upFill = fade(up, h, 0x1c)
        caption.textSize = 10.5f * resources.displayMetrics.scaledDensity
        caption.color = note
    }

    private fun fade(tone: Int, h: Int, strength: Int) =
        LinearGradient(
            0f,
            0f,
            0f,
            h.toFloat(),
            (tone and 0xffffff) or (strength shl 24),
            tone and 0xffffff,
            Shader.TileMode.CLAMP,
        )

    override fun onDraw(canvas: Canvas) {
        val unit = resources.displayMetrics.density
        val data = TrafficFeed.rates
        val now = SystemClock.elapsedRealtime()
        val dt = (now - scaledAt).coerceIn(0, 100)
        scaledAt = now
        val inset = 5 * unit
        val top = 5 * unit
        val h = height - top - 6 * unit
        val w = width - inset
        val window = seconds * 1000f
        val samples = data.samples
        val first = data.times.indexOfFirst { it >= now - DELAY - window - 2_000 }.coerceAtLeast(0)
        var peak = 0L
        for (i in first until samples.size) peak = max(peak, max(samples[i].down, samples[i].up))
        val goal = rateCeiling(peak + peak / 8).toFloat()
        val ease = if (smooth && scale > 0f) 1 - exp(-dt / 220f) else 1f
        scale += (goal - scale) * ease
        shown +=
            ((if (samples.size > 1) 1f else 0f) - shown) * if (smooth) 1 - exp(-dt / 260f) else 1f

        pen.style = Paint.Style.STROKE
        pen.color = guide
        pen.strokeWidth = unit
        for (i in 0..2) canvas.drawLine(0f, top + i * h / 2, width.toFloat(), top + i * h / 2, pen)
        if (samples.size > 1) {
            val n = samples.size - first
            for (i in 0 until n) {
                val rate = samples[first + i]
                downCurve.x[i] = w * (1 - (now - DELAY - data.times[first + i]).toFloat() / window)
                downCurve.y[i] = top + h - h * rate.down / scale
                upCurve.y[i] = top + h - h * rate.up / scale
            }
            for (pass in 0..1) {
                val upward = pass == 0
                val curve = if (upward) upCurve else downCurve
                curve.update(n)
                path.rewind()
                curve.trace(w, move, cubic)
                val end = curve.at(w)
                area.set(path)
                area.lineTo(w, top + h)
                area.lineTo(curve.x[0], top + h)
                area.close()
                canvas.save()
                canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
                fill.shader = if (upward) upFill else downFill
                fill.alpha = (255 * shown).toInt()
                canvas.drawPath(area, fill)
                pen.style = Paint.Style.STROKE
                pen.color = if (upward) up else down
                pen.alpha = (255 * shown).toInt()
                pen.strokeWidth = 2 * unit
                canvas.drawPath(path, pen)
                canvas.restore()
                pen.style = Paint.Style.FILL
                pen.alpha = (60 * shown).toInt()
                canvas.drawCircle(w, end, 5 * unit, pen)
                pen.alpha = (255 * shown).toInt()
                canvas.drawCircle(w, end, 2.6f * unit, pen)
            }
            caption.alpha = (200 * shown).toInt()
            canvas.drawText(label(goal.toLong()), 0f, top + 12 * unit, caption)
        }
        still = peak == 0L && abs(goal - scale) < 1 && (samples.size < 2 || shown > .99f)
        removeCallbacks(frame)
        if (smooth && !still) postOnAnimation(frame)
    }
}

internal fun MainActivity.traffic(home: Boolean): () -> Unit {
    val box = panel()
    val head = row()
    head.weight(text(getString(R.string.live_traffic), 16, ink, true))
    val seconds = prefs.getInt("window", 30).coerceIn(15, 120)
    head.addView(text(getString(R.string.history_rate, seconds), 12, muted))
    box.add(head)
    val bits = prefs.getInt("speedUnit", 0) == 1
    val locale = resources.configuration.locales[0]
    val transfer = row()
    // Keep both lines apart when the accent itself is warm.
    val warm = prefs.getInt("color", 0) in warmAccents
    val second =
        when {
            warm && dark -> 0xff9cc4ff.toInt()
            warm -> 0xff2f5f9e.toInt()
            dark -> 0xffffbf85.toInt()
            else -> 0xffa24c21.toInt()
        }
    fun indicator(label: Int, direction: String, tone: Int): android.widget.TextView {
        val group = column()
        group.label("$direction  " + getString(label), 13, tone, 0, true)
        transfer.weight(group, if (transfer.childCount == 0) 0 else 10)
        return group.label("—", if (home) 17 else 20, ink, 1, true).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
        }
    }
    val down = indicator(R.string.rx, "↓", accent)
    val up = indicator(R.string.tx, "↑", second)
    box.add(transfer, 12)
    val chart =
        RateChart(this).apply {
            this.down = accent
            this.up = second
            this.seconds = seconds
            guide = edge
            note = muted
            smooth = motion
            label = { formatRate(it, bits, locale) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    if (pref("chart")) {
        val chartHeight =
            if (home && shape.pane) (shape.height - 545 - shape.scene(132)).coerceIn(100, 260)
            else if (home && !pref("compact", false)) {
                (shape.height - 675).coerceIn(90, if (shape.width >= 600) 240 else 162)
            } else if (home) 48 else 90
        box.add(chart, 12, chartHeight)
    }
    if (home) {
        box.isClickable = true
        box.setOnClickListener { if (page != 3) switchPage(3) }
    } else box.label(getString(R.string.device_rates), 12, muted, 10)
    return {
        val rate = TrafficFeed.rates.samples.lastOrNull()
        down.text = rate?.let { formatRate(it.down, bits, locale) } ?: "—"
        up.text = rate?.let { formatRate(it.up, bits, locale) } ?: "—"
        if (!TrafficFeed.available) head.contentDescription = getString(R.string.rate_unavailable)
        chart.wake()
    }
}
