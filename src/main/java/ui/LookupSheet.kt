package app.dnsnobeti

import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText

/** Shows whether one address is blocked right now, and who decided that. */
internal fun MainActivity.lookupSheet() {
    sheet(R.string.lookup_title) { box, dialog ->
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        box.label(getString(R.string.lookup_help), 14, muted, 7)
        val field =
            EditText(this).apply {
                fieldStyle(this, bg)
                hint = "example.com"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                imeOptions = EditorInfo.IME_ACTION_SEARCH
                isSingleLine = true
            }
        box.add(field, 12)
        val answer = box.label("", 18, ink, 14, true)
        answer.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val detail = box.label("", 14, muted, 4).apply { setTextIsSelectable(true) }
        answer.visibility = View.GONE
        detail.visibility = View.GONE
        fun say(message: String, tone: Int, more: String = "") {
            answer.text = message
            answer.setTextColor(tone)
            answer.visibility = View.VISIBLE
            detail.text = more
            detail.visibility = if (more.isEmpty()) View.GONE else View.VISIBLE
        }
        lateinit var go: Button
        go =
            button(getString(R.string.lookup_run), true) {
                val typed = field.text.toString().trim()
                // Accept a pasted link too.
                val host = normalizeHost(typed.substringAfter("://").substringBefore('/'))
                if (host == null) {
                    say(getString(R.string.hosts_invalid), errorTone)
                    return@button
                }
                go.isEnabled = false
                Probe.address(this, host) { found ->
                    if (isDestroyed || !dialog.isShowing) return@address
                    go.isEnabled = true
                    val lines = mutableListOf<String>()
                    if (found.verdict != Verdict.UNKNOWN)
                        lines += getString(R.string.lookup_time, found.time)
                    if (found.addresses.isNotEmpty()) lines += found.addresses.joinToString("\n")
                    if (found.verdict == Verdict.LEAK && found.direct == Verdict.BLOCKED)
                        lines += getString(R.string.cause_device)
                    when (found.verdict) {
                        Verdict.BLOCKED ->
                            say(
                                getString(R.string.lookup_blocked, host),
                                accent,
                                lines.joinToString("\n"),
                            )
                        Verdict.LEAK ->
                            say(
                                getString(R.string.lookup_open, host),
                                ink,
                                lines.joinToString("\n"),
                            )
                        Verdict.UNKNOWN -> say(getString(R.string.lookup_failed), errorTone)
                    }
                }
            }
        field.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) go.performClick()
            action == EditorInfo.IME_ACTION_SEARCH
        }
        box.add(go, 14, 52)
    }
}
