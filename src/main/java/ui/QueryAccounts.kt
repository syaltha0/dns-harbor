package app.dnsnobeti

import android.os.SystemClock
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.*
import android.widget.*

internal fun MainActivity.cloudIntro() {
    val box = panel()
    box.label(getString(R.string.cloud_title), 18, ink, 0, true)
    box.label(getString(R.string.cloud_intro), 14, muted, 6)
    box.add(button(getString(R.string.home_connect), true) { cloudSheet() }, 14)
}

internal fun MainActivity.cloudSheet() {
    val old = cloudKey.exists(this)
    sheet(R.string.cloud_title) { box, dialog ->
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        box.label(getString(R.string.cloud_help), 14, muted, 7)
        val field =
            EditText(this).apply {
                fieldStyle(this, bg)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                transformationMethod = PasswordTransformationMethod.getInstance()
                hint = getString(R.string.cloud_key)
            }
        box.add(field, 12)
        val warning = box.label("", 14, errorTone, 8).apply { visibility = View.GONE }
        lateinit var save: Button
        save =
            button(getString(R.string.home_connect), true) {
                val key = field.text.toString().trim().removePrefix("ApiKey ").trim()
                if (!Regex("[A-Za-z0-9._~+/=-]{8,256}").matches(key)) {
                    warning.text = getString(R.string.cloud_error_key)
                    warning.visibility = View.VISIBLE
                    return@button
                }
                save.isEnabled = false
                save.text = getString(R.string.home_connecting)
                LiveFeed.io.execute {
                    val outcome = runCatching { CloudDns(key).queries() }
                    runOnUiThread {
                        if (isDestroyed || !dialog.isShowing) return@runOnUiThread
                        outcome
                            .onSuccess {
                                cloudKey.save(this, key)
                                LiveFeed.reset()
                                LiveFeed.rows = it
                                LiveFeed.fetched = SystemClock.elapsedRealtime()
                                dialog.dismiss()
                                switchPage(4)
                                alert(getString(R.string.cloud_connected))
                            }
                            .onFailure {
                                save.isEnabled = true
                                save.text = getString(R.string.home_connect)
                                warning.text =
                                    explain((it as? HomeException)?.reason ?: HomeError.NETWORK)
                                warning.visibility = View.VISIBLE
                            }
                    }
                }
            }
        box.add(save, 14, 52)
        if (old)
            box.add(
                button(getString(R.string.home_forget)) {
                    dialog.dismiss()
                    cloudKey.clear(this)
                    LiveFeed.reset()
                    switchPage(4, true)
                    alert(getString(R.string.home_forgotten))
                },
                8,
            )
    }
}

/** Offers the live connection next to the existing file import. */
internal fun MainActivity.homeIntro() {
    val box = panel()
    box.label(getString(R.string.home_title), 18, ink, 0, true)
    box.label(getString(R.string.home_intro), 14, muted, 6)
    box.add(button(getString(R.string.home_connect), true) { homeSheet() }, 14)
}

internal fun MainActivity.homeSheet() {
    val old = HomeStore.load(this)
    sheet(R.string.home_title) { box, dialog ->
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        box.label(getString(R.string.home_help_login), 14, muted, 7)
        fun field(hint: Int, value: String, kind: Int) =
            EditText(this).apply {
                fieldStyle(this, bg)
                inputType = InputType.TYPE_CLASS_TEXT or kind
                this.hint = getString(hint)
                setText(value)
                box.add(this, 10)
            }
        val address =
            field(R.string.home_address, old?.url.orEmpty(), InputType.TYPE_TEXT_VARIATION_URI)
        val user =
            field(
                R.string.home_user,
                old?.user.orEmpty(),
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            )
        val password =
            field(R.string.home_password, "", InputType.TYPE_TEXT_VARIATION_PASSWORD).apply {
                transformationMethod = PasswordTransformationMethod.getInstance()
                if (old != null) hint = getString(R.string.home_password_keep)
            }
        val warning =
            box.label("", 14, errorTone, 8).apply {
                visibility = View.GONE
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
        fun warn(message: String) {
            warning.text = message
            warning.visibility = View.VISIBLE
        }
        lateinit var save: Button
        save =
            button(getString(R.string.home_connect), true) {
                val url = normalizeServer(address.text.toString())
                val secret = password.text.toString().ifEmpty { old?.password.orEmpty() }
                if (url == null) {
                    warn(getString(R.string.home_error_address))
                    return@button
                }
                // Never reuse the saved password for a different address.
                if (password.text.isEmpty() && old != null && old.url != url) {
                    warn(getString(R.string.home_error_password))
                    return@button
                }
                val server = ResolverLogin(url, user.text.toString().trim(), secret)
                if (!HomeStore.reachable(this, server)) {
                    warn(explain(HomeError.ROUTE))
                    return@button
                }
                save.isEnabled = false
                save.text = getString(R.string.home_connecting)
                LiveFeed.io.execute {
                    val outcome = runCatching { AdGuardHome(server).queries() }
                    runOnUiThread {
                        if (isDestroyed || !dialog.isShowing) return@runOnUiThread
                        outcome
                            .onSuccess {
                                HomeStore.save(this, server)
                                LiveFeed.reset()
                                LiveFeed.rows = it
                                LiveFeed.fetched = SystemClock.elapsedRealtime()
                                dialog.dismiss()
                                queries = emptyList()
                                queryMode = true
                                switchPage(4)
                                alert(getString(R.string.home_connected))
                            }
                            .onFailure {
                                save.isEnabled = true
                                save.text = getString(R.string.home_connect)
                                warn(explain((it as? HomeException)?.reason ?: HomeError.NETWORK))
                            }
                    }
                }
            }
        box.add(save, 14, 52)
        if (old != null)
            box.add(
                button(getString(R.string.home_forget)) {
                    dialog.dismiss()
                    HomeStore.clear(this)
                    LiveFeed.reset()
                    switchPage(4, true)
                    alert(getString(R.string.home_forgotten))
                },
                8,
            )
    }
}
