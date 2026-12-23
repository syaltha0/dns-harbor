package app.dnsnobeti

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

/** Layout decisions for one window size, in dp. Works for phones, foldables, tablets and splits. */
data class Shape(val width: Int, val height: Int) {
    /** Home stays on the left and the other sections open beside it. */
    val pane = width >= 740

    /** Tabs become one line when height is scarce. */
    val slimDock = pane || height < 480

    val side = if (pane) (width * 42 / 100).coerceIn(340, 460) else 0
    val tabs = if (pane) 3 else 4

    /** Width available to the lighthouse and the traffic chart. */
    val home = (if (pane) side else min(width, READABLE + 36)) - 36

    fun scene(base: Int): Int {
        val shapely = home * if (pane) 6 else 4
        return max(
            base,
            min(shapely / 10, if (pane) height * 24 / 100 else min(230, height * 36 / 100)),
        )
    }

    companion object {
        /** Longer lines are tiring to read, so lists and forms stop growing here. */
        const val READABLE = 640
    }
}

/** How many equal cells fit in one row. Prefers full rows, then half, then one per row. */
fun cellsPerRow(count: Int, width: Int, gap: Int, widest: Int): Int {
    if (count <= 1) return 1
    fun fits(n: Int) = (width - gap * (n - 1)) / n >= widest
    return listOf(count, (count + 1) / 2, 1).first { it == 1 || fits(it) }
}

/** Equal buttons in one row. They wrap to more rows when a label would not fit. */
internal class FitGrid @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    ViewGroup(context, attrs) {
    private var gap = 0
    private var columns = 1
    private var cell = 0
    private val rows = mutableListOf<Int>()

    /** Same call shape as a weighted row. */
    fun weight(v: View, margin: Int = 0) {
        gap = max(gap, (margin * resources.displayMetrics.density + .5f).toInt())
        addView(v)
    }

    /** Buttons keep one line. Text inside a group may wrap, but never inside a word. */
    private fun needed(v: View, wrap: Boolean = false): Int =
        when (v) {
            is TextView -> {
                val parts = v.text.toString().let { if (wrap) it.split(' ') else listOf(it) }
                parts.maxOf { v.paint.measureText(it) }.toInt() + v.paddingLeft + v.paddingRight + 2
            }
            is ViewGroup ->
                (0 until v.childCount).maxOfOrNull { needed(v.getChildAt(it), true) } ?: 0
            else -> 0
        }

    private fun shown() = (0 until childCount).map(::getChildAt).filter { it.visibility != GONE }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        val views = shown()
        val widest = views.maxOfOrNull(::needed) ?: 0
        columns = cellsPerRow(views.size, width, gap, widest)
        cell = (width - gap * (columns - 1)) / columns
        rows.clear()
        val exact = MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY)
        for (line in views.chunked(columns)) {
            for (v in line) v.measure(
                exact,
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            val tall = line.maxOf { it.measuredHeight }
            for (v in line) v.measure(exact, MeasureSpec.makeMeasureSpec(tall, MeasureSpec.EXACTLY))
            rows.add(tall)
        }
        setMeasuredDimension(width, rows.sum() + gap * max(0, rows.size - 1))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var top = 0
        shown().chunked(columns).forEachIndexed { i, line ->
            line.forEachIndexed { j, v ->
                val left = j * (cell + gap)
                v.layout(left, top, left + cell, top + rows[i])
            }
            top += rows[i] + gap
        }
    }
}

internal val MainActivity.shape
    get() = resources.configuration.let { Shape(it.screenWidthDp, it.screenHeightDp) }

/** The section shown when nothing else is chosen. Home is always visible in the two-pane layout. */
internal val MainActivity.homePage
    get() = if (shape.pane) 3 else 0

internal fun MainActivity.placePanes() {
    val pane = shape.pane && !firstRun()
    side.visibility = if (pane) View.VISIBLE else View.GONE
    side.layoutParams = FrameLayout.LayoutParams(dp(shape.side), -1, Gravity.START)
    scroll.layoutParams =
        FrameLayout.LayoutParams(-1, -1).apply { marginStart = if (pane) dp(shape.side) else 0 }
    val width =
        when {
            shape.pane -> dp(min(390, shape.width - shape.side - 32))
            shape.width >= 520 -> dp(460)
            else -> -1
        }
    dock.layoutParams =
        FrameLayout.LayoutParams(width, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            // FrameLayout adds the full difference between the margins to a centered child.
            setMargins(
                if (pane) dp(shape.side) / 2 else dp(16),
                0,
                if (pane) 0 else dp(16),
                bottomSystem + dp(10),
            )
        }
}
