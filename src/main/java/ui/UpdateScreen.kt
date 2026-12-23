package app.dnsnobeti

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout

private fun MainActivity.explainUpdate(problem: UpdateProblem) =
    getString(
        when (problem) {
            UpdateProblem.NETWORK -> R.string.update_error_network
            UpdateProblem.DAMAGED -> R.string.update_error_damaged
            UpdateProblem.SIGNATURE -> R.string.update_error_signature
            UpdateProblem.REFUSED -> R.string.update_error_refused
        }
    )

internal fun MainActivity.updateSheet(release: Release) {
    Updates.clearNotice(this)
    sheet(getString(R.string.update_ready, release.version)) { box, dialog ->
        box.label(getString(R.string.update_from, Updates.current(this)), 14, muted, 4)
        if (release.notes.isNotBlank()) {
            box.label(getString(R.string.update_notes), 15, ink, 14, true)
            box.label(release.notes, 14, muted, 6).setTextIsSelectable(true)
        }
        val state = box.label("", 14, muted, 12)
        state.visibility = View.GONE
        state.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        fun say(message: String, error: Boolean = false) {
            state.text = message
            state.setTextColor(if (error) errorTone else muted)
            state.visibility = View.VISIBLE
        }
        lateinit var go: Button
        fun failed(problem: UpdateProblem) {
            say(explainUpdate(problem), true)
            go.isEnabled = true
            go.alpha = 1f
        }
        go =
            button(
                getString(
                    if (release.apk != null) R.string.update_install else R.string.update_page
                ),
                true,
            ) {
                if (release.apk == null) {
                    browse(release.page)
                    return@button
                }
                if (!packageManager.canRequestPackageInstalls()) {
                    say(getString(R.string.update_permission))
                    runCatching {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.fromParts("package", packageName, null),
                                )
                            )
                        }
                        .onFailure { browse(release.page) }
                    return@button
                }
                go.isEnabled = false
                go.alpha = .5f
                say(getString(R.string.update_loading, 0))
                InstallResult.listener = { problem ->
                    if (!isDestroyed && dialog.isShowing && problem != null) failed(problem)
                }
                Updates.install(
                    this,
                    release,
                    { if (!isDestroyed) say(getString(R.string.update_loading, it)) },
                ) { problem ->
                    if (!isDestroyed && dialog.isShowing) {
                        if (problem != null) failed(problem)
                        else say(getString(R.string.update_confirm))
                    }
                }
            }
        box.add(go, 16, 52)
        val pair = grid()
        pair.weight(button(getString(R.string.update_later)) { dialog.dismiss() })
        pair.weight(
            button(getString(R.string.update_skip)) {
                prefs.edit().putString("updateSkip", release.version).apply()
                dialog.dismiss()
                switchPage(page, true)
            },
            8,
        )
        box.add(pair, 8)
    }
}

/** Shown on Home until the version is installed or skipped. */
internal fun MainActivity.updateNotice(into: LinearLayout) {
    val release = Updates.known(this) ?: return
    if (prefs.getString("updateSkip", "") == release.version) return
    noticeLine(into, "export", getString(R.string.update_ready, release.version), accent) {
        updateSheet(release)
    }
}

internal fun MainActivity.updatePanel() {
    val box = panel()
    toggle(
        box,
        getString(R.string.update_auto),
        getString(R.string.update_auto_help),
        pref("updateCheck"),
    ) {
        prefs.edit().putBoolean("updateCheck", it).apply()
    }
    lateinit var look: Button
    look =
        button(getString(R.string.update_now)) {
            look.isEnabled = false
            look.text = getString(R.string.update_checking)
            Updates.check(this) { ok ->
                if (isDestroyed) return@check
                look.isEnabled = true
                look.text = getString(R.string.update_now)
                val release = Updates.known(this)
                when {
                    !ok -> alert(getString(R.string.update_error_network))
                    release == null -> alert(getString(R.string.update_none))
                    else -> updateSheet(release)
                }
            }
        }
    box.add(look, 10)
}
