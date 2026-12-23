package app.dnsnobeti

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.widget.*

/**
 * The sheet uses the current app palette, including when Android and the app use different themes.
 */
internal fun MainActivity.sheet(title: Int, content: (LinearLayout, Dialog) -> Unit) =
    sheet(getString(title), content)

internal fun MainActivity.sheet(title: String, content: (LinearLayout, Dialog) -> Unit) {
    val dialog = Dialog(this, android.R.style.Theme_Material_Dialog)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dialog.setCanceledOnTouchOutside(true)
    val w = dialog.window ?: return
    w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    w.setGravity(Gravity.BOTTOM)
    w.setDimAmount(.40f)
    w.setWindowAnimations(0)
    val container = column()
    container.setPadding(dp(10), 0, dp(10), dp(12))
    val box = column(20)
    box.background = surface(card, 28).apply { setStroke(dp(1), edge) }
    val header = row()
    header.weight(
        text(title, if (title.length > 28) 18 else 23, ink, true).apply {
            typeface = Typeface.create("serif", Typeface.BOLD)
            isAccessibilityHeading = true
        }
    )
    header.addView(
        icon("close", getString(R.string.label_close)) { dialog.dismiss() }
            .apply { background = surface(tint(muted, 20), 24) }
    )
    box.add(header)
    content(box, dialog)
    container.add(box)
    val frame =
        ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(container)
        }
    dialog.setContentView(frame)
    sheets.add(dialog)
    dialog.setOnDismissListener { sheets.remove(dialog) }
    dialog.show()
    w.setLayout(sheetWidth(), WindowManager.LayoutParams.WRAP_CONTENT)
    if (motion) {
        container.translationY = dp(34).toFloat()
        container.alpha = 0f
        container
            .animate()
            .translationY(0f)
            .alpha(1f)
            .setInterpolator(DecelerateInterpolator())
            .setDuration(210)
            .start()
    }
}

internal fun MainActivity.sheetWidth() = minOf(resources.displayMetrics.widthPixels, dp(540))

internal fun MainActivity.durationSheet(
    current: Int,
    title: Int = R.string.break_duration,
    help: Int = R.string.duration_help,
    action: Int = R.string.label_save,
    onSave: (Int) -> Unit,
) {
    sheet(title) { box, dialog ->
        var value = current.coerceIn(1, 120)
        val picker = column(14)
        picker.background = surface(tint(accent, 16), 19)
        val counter = row()
        val number =
            text("", 26, accent, true).apply {
                gravity = Gravity.CENTER
                fontFeatureSettings = "tnum"
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
        val slider =
            SeekBar(this).apply {
                min = 1
                max = 120
                progress = value
                contentDescription = getString(title)
                sliderStyle(this)
            }
        val minus = button("−") { slider.progress = value - 1 }
        val plus = button("+") { slider.progress = value + 1 }
        listOf(minus, plus).forEachIndexed { i, b ->
            b.contentDescription = getString(if (i == 0) R.string.shorter else R.string.longer)
            b.textSize = 22f
            b.background = surface(card, 24)
            b.layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        }
        counter.addView(minus)
        counter.weight(number)
        counter.addView(plus)
        picker.add(counter)
        picker.add(slider, 6, 48)
        box.add(picker, 15)
        val chips = grid()
        val presets = quickDurations(prefs.getInt("preset", 0))
        presets.forEachIndexed { i, n ->
            chips.weight(
                button(getString(R.string.minutes_short, n)) { slider.progress = n },
                if (i == 0) 0 else 6,
            )
        }
        box.add(chips, 12)
        fun select(n: Int) {
            value = n
            number.text = getString(R.string.minutes, n)
            minus.isEnabled = n > 1
            plus.isEnabled = n < 120
            minus.alpha = if (n > 1) 1f else .4f
            plus.alpha = if (n < 120) 1f else .4f
            presets.forEachIndexed { i, d ->
                val chip = chips.getChildAt(i) as Button
                chip.isSelected = n == d
                chip.background =
                    surface(if (chip.isSelected) tint(accent, 30) else bg, 14).apply {
                        setStroke(dp(1), if (chip.isSelected) accent else edge)
                    }
                chip.setTextColor(if (chip.isSelected) accent else ink)
            }
        }
        slider.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(v: SeekBar) {}

                override fun onStopTrackingTouch(v: SeekBar) {}

                override fun onProgressChanged(v: SeekBar, n: Int, user: Boolean) {
                    select(n)
                }
            }
        )
        select(value)
        box.label(getString(help), 13, muted, 14)
        box.add(
            button(getString(action), true) {
                dialog.dismiss()
                onSave(value)
            },
            16,
            52,
        )
    }
}

internal fun MainActivity.sheetRow(
    box: LinearLayout,
    kind: String,
    label: Int,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val strip = row()
    val tone = if (destructive) errorTone else ink
    strip.minimumHeight = dp(55)
    strip.addView(Glyph(this, kind, if (destructive) errorTone else accent), dp(32), dp(32))
    strip.weight(text(getString(label), 16, tone, true), 10)
    if (!destructive) strip.addView(Glyph(this, "right", muted), dp(24), dp(24))
    strip.background =
        android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf(tint(tone, 30)),
            null,
            surface(card, 12),
        )
    strip.setOnClickListener { onClick() }
    box.add(strip)
}

internal fun MainActivity.confirmAction(
    title: Int,
    body: Int?,
    positive: Int,
    destructive: Boolean = false,
    action: () -> Unit,
) {
    sheet(title) { box, dialog ->
        if (body != null) box.label(getString(body), 15, muted, 13)
        val pair = grid()
        pair.weight(button(getString(R.string.label_cancel)) { dialog.dismiss() })
        val ok =
            button(getString(positive), true) {
                dialog.dismiss()
                action()
            }
        if (destructive) ok.background = surface(errorTone, 13)
        pair.weight(ok, 10)
        box.add(pair, 20)
    }
}
