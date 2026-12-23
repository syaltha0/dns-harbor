package app.dnsnobeti

import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*

internal fun MainActivity.editHost(home: Boolean, wifi: Boolean = false, spare: Boolean = false) {
    val key = if (home) "home" else if (wifi) "wifiHost" else if (spare) "spareHost" else "host"
    val title =
        when {
            home -> R.string.label_wifi_dns_address
            wifi -> R.string.label_wifi_profile
            spare -> R.string.spare_title
            else -> R.string.label_private_dns_server
        }
    sheet(title) { content, dialog ->
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        content.label(getString(if (home) R.string.home_help else R.string.host_help), 14, muted, 7)
        val field =
            EditText(this).apply {
                fieldStyle(this, bg)
                inputType =
                    InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_VARIATION_PASSWORD or
                        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                imeOptions =
                    EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                transformationMethod = PasswordTransformationMethod.getInstance()
                hint = if (home) "192.0.2.1" else "dns.example.org"
                setText(prefs.getString(key, ""))
                setSelectAllOnFocus(true)
                contentDescription = getString(title)
            }
        content.add(field, 18)
        content.add(
            checkControl(getString(R.string.label_show_address), false).apply {
                setOnCheckedChangeListener { _, show ->
                    field.transformationMethod =
                        if (show) null else PasswordTransformationMethod.getInstance()
                    field.setSelection(field.length())
                }
            },
            4,
        )
        val warning =
            content.label("", 14, errorTone).apply {
                visibility = View.GONE
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
        fun commit(value: String?) {
            prefs.edit().putString(key, value).apply()
            Journal.add(this, Kind.DNS, "Profile changed: $key")
            if (enabled()) watch()
            dialog.dismiss()
            switchPage(page, true)
        }
        fun save() {
            val raw = field.text.toString().trim()
            val value = if (home) raw.takeIf(::trustedDns) else normalizeHost(raw)
            if (value == null) {
                warning.visibility = View.VISIBLE
                warning.text =
                    getString(
                        if (home) R.string.label_enter_a_valid_ipv4_address
                        else R.string.label_enter_just_the_dnsovertls_hostname
                    )
            } else commit(value)
        }
        field.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) {
                save()
                true
            } else false
        }
        val controls = grid()
        controls.weight(button(getString(R.string.label_cancel)) { dialog.dismiss() })
        controls.weight(button(getString(R.string.label_save), true) { save() }, 10)
        content.add(controls, 12)
        if ((home || wifi || spare) && prefs.contains(key))
            content.add(button(getString(R.string.label_remove)) { commit(null) }, 8)
    }
}
