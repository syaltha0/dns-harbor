package app.dnsnobeti

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.AttributeSet
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.*

/**
 * A switch or a check mark drawn with the app palette. CompoundButton supplies state, keyboard and
 * accessibility behavior.
 */
internal class Mark
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    private val sliding: Boolean = true,
    private val trailing: Boolean = false,
) : CompoundButton(context, attrs) {
    private val unit = resources.displayMetrics.density
    private val pen =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    private val tick = Path()
    private var progress = 0f
    private var animator: ValueAnimator? = null

    var onTone = 0
    var offTone = 0
    var knob = 0
    var smooth = true

    init {
        buttonDrawable = null
        background = null
        isClickable = true
        isFocusable = true
        minimumHeight = (48 * unit).toInt()
        minHeight = minimumHeight
        if (sliding) {
            minWidth = (52 * unit).toInt()
            setPadding(0, 0, 0, 0)
        } else {
            gravity = Gravity.CENTER_VERTICAL
            if (trailing) setPadding(0, 0, (38 * unit).toInt(), 0)
            else setPadding((36 * unit).toInt(), 0, 0, 0)
        }
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (sliding) "android.widget.Switch" else "android.widget.CheckBox"

    override fun setChecked(checked: Boolean) {
        val moved = checked != isChecked
        super.setChecked(checked)
        // The CompoundButton constructor calls this before the fields exist.
        @Suppress("SENSELESS_COMPARISON") if (tick == null) return
        val goal = if (checked) 1f else 0f
        animator?.cancel()
        if (!moved || !smooth || !isLaidOut) {
            progress = goal
            invalidate()
            return
        }
        animator =
            ValueAnimator.ofFloat(progress, goal).apply {
                duration = 190
                interpolator = PathInterpolator(.3f, 0f, .1f, 1f)
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun part(shift: Int): Int {
            val from = a ushr shift and 255
            val to = b ushr shift and 255
            return (from + (to - from) * t).toInt() shl shift
        }
        return part(24) or part(16) or part(8) or part(0)
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val middle = height / 2f
        if (isFocused && !isInTouchMode) {
            pen.style = Paint.Style.STROKE
            pen.strokeWidth = 2 * unit
            pen.color = onTone
            c.drawRoundRect(unit, unit, width - unit, height - unit, 12 * unit, 12 * unit, pen)
        }
        pen.style = Paint.Style.FILL
        pen.color = blend(offTone, onTone, progress)
        if (sliding) {
            val w = 46 * unit
            val h = 27 * unit
            val left = width - w
            c.drawRoundRect(left, middle - h / 2, width.toFloat(), middle + h / 2, h, h, pen)
            pen.color = knob
            val r = (8.5f + 1.5f * progress) * unit
            c.drawCircle(left + h / 2 + (w - h) * progress, middle, r, pen)
        } else {
            val size = 23 * unit
            val left = if (trailing) width - size - 2 * unit else unit
            val top = middle - size / 2
            val round = size / 2
            c.drawRoundRect(left, top, left + size, top + size, round, round, pen)
            val hole = 2 * unit * (1 - progress)
            if (progress < 1f) {
                pen.color = blend(knob, onTone, progress)
                c.drawRoundRect(
                    left + hole,
                    top + hole,
                    left + size - hole,
                    top + size - hole,
                    round - hole,
                    round - hole,
                    pen,
                )
            }
            if (progress > 0f) {
                pen.style = Paint.Style.STROKE
                pen.strokeWidth = 2.3f * unit
                pen.color = knob
                pen.alpha = (255 * progress).toInt()
                tick.rewind()
                tick.moveTo(left + size * .27f, top + size * .52f)
                tick.lineTo(left + size * .44f, top + size * .69f)
                tick.lineTo(left + size * .74f, top + size * .34f)
                c.save()
                c.scale(progress, progress, left + size / 2, middle)
                c.drawPath(tick, pen)
                c.restore()
            }
        }
    }
}

internal fun MainActivity.switchControl(on: Boolean) =
    Mark(this).apply {
        onTone = accent
        offTone = tint(muted, if (dark) 110 else 120)
        knob = card
        smooth = motion
        isChecked = on
    }

internal fun MainActivity.checkControl(label: String, on: Boolean, trailing: Boolean = false) =
    Mark(this, null, false, trailing).apply {
        text = label
        textSize = 15f
        setTextColor(ink)
        onTone = accent
        offTone = tint(muted, 190)
        knob = card
        smooth = motion
        isChecked = on
    }

internal fun MainActivity.sliderStyle(bar: SeekBar) {
    fun line(tone: Int) =
        GradientDrawable().apply {
            setColor(tone)
            cornerRadius = dp(4).toFloat()
        }
    val layers =
        LayerDrawable(
            arrayOf(
                line(tint(accent, 55)),
                ClipDrawable(line(accent), Gravity.START, ClipDrawable.HORIZONTAL),
            )
        )
    layers.setId(0, android.R.id.background)
    layers.setId(1, android.R.id.progress)
    for (i in 0..1) {
        layers.setLayerHeight(i, dp(6))
        layers.setLayerGravity(i, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
    }
    bar.progressDrawable = layers
    bar.thumb =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent)
            setStroke(dp(4), card)
            setSize(dp(26), dp(26))
        }
    bar.thumbOffset = 0
    bar.splitTrack = false
    bar.background = null
    bar.setPadding(dp(4), 0, dp(4), 0)
}

internal fun MainActivity.fieldStyle(field: EditText, fillTone: Int, line: Int = edge) {
    field.setTextColor(ink)
    field.setHintTextColor(muted)
    field.textSize = 16f
    field.isSingleLine = true
    field.minHeight = dp(50)
    field.setPadding(dp(14), dp(11), dp(14), dp(11))
    field.background = surface(fillTone, 14).apply { setStroke(dp(1), line) }
    field.highlightColor = tint(accent, 80)
    field.textCursorDrawable =
        GradientDrawable().apply {
            setColor(accent)
            setSize(dp(2), 0)
        }
    field.setOnFocusChangeListener { _, on ->
        field.background =
            surface(fillTone, 14).apply {
                setStroke(dp(if (on) 2 else 1), if (on) accent else line)
            }
    }
    listOf(field.textSelectHandle, field.textSelectHandleLeft, field.textSelectHandleRight)
        .forEach { it?.setTint(accent) }
    field.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
}

/** Clay, amber and rose sit close to the usual upload tone. */
internal val warmAccents = setOf(2, 5, 6)

/** Short message above the dock. A new message replaces the current one. */
internal fun MainActivity.showMessage(message: String) {
    val root = scroll.parent as FrameLayout
    root.findViewWithTag<View>("message")?.let(root::removeView)
    val bubble =
        text(message, 14, if (dark) 0xff14211e.toInt() else 0xfff7f4eb.toInt(), true).apply {
            tag = "message"
            background = surface(if (dark) 0xffe7ece5.toInt() else 0xff203932.toInt(), 18)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            elevation = dp(8).toFloat()
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
    root.addView(
        bubble,
        FrameLayout.LayoutParams(
                if (shape.pane) dp(390) else if (shape.width >= 520) dp(460) else -1,
                -2,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            )
            .apply {
                val pane = side.visibility == View.VISIBLE
                setMargins(
                    if (pane) dp(shape.side) / 2 else dp(16),
                    0,
                    if (pane) 0 else dp(16),
                    dockSpace() + dp(12),
                )
            },
    )
    fun leave() {
        if (bubble.parent == null) return
        if (motion)
            bubble
                .animate()
                .alpha(0f)
                .translationY(dp(12).toFloat())
                .setDuration(170)
                .withEndAction { root.removeView(bubble) }
                .start()
        else root.removeView(bubble)
    }
    if (motion) {
        bubble.alpha = 0f
        bubble.translationY = dp(18).toFloat()
        bubble
            .animate()
            .alpha(1f)
            .translationY(0f)
            .setInterpolator(DecelerateInterpolator())
            .setDuration(210)
            .start()
    }
    bubble.setOnClickListener { leave() }
    val time =
        getSystemService(android.view.accessibility.AccessibilityManager::class.java)!!
            .getRecommendedTimeoutMillis(
                4_000,
                android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT,
            )
    bubble.postDelayed({ leave() }, time.toLong())
}

/** A slim bar in its own gutter, so it never touches the check marks. */
internal fun MainActivity.scrollStyle(view: ScrollView) {
    view.setPadding(0, 0, dp(16), 0)
    view.scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY
    view.scrollBarSize = dp(4)
    view.isScrollbarFadingEnabled = false
    view.verticalScrollbarThumbDrawable =
        GradientDrawable().apply {
            setColor(tint(accent, 150))
            cornerRadius = dp(2).toFloat()
        }
    view.verticalScrollbarTrackDrawable =
        GradientDrawable().apply {
            setColor(tint(muted, 34))
            cornerRadius = dp(2).toFloat()
        }
    view.isVerticalFadingEdgeEnabled = true
    view.setFadingEdgeLength(dp(20))
}
