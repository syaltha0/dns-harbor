package app.dnsnobeti

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import java.util.*

internal fun MainActivity.languages(box: LinearLayout) {
    val options = grid()
    val selected = resources.configuration.locales[0].language
    listOf("en" to "English", "tr" to "Türkçe").forEachIndexed { i, (tag, title) ->
        options.weight(
            button(title, tag == selected) {
                if (Build.VERSION.SDK_INT >= 33) {
                    getSystemService(LocaleManager::class.java)!!.applicationLocales =
                        LocaleList.forLanguageTags(tag)
                } else {
                    prefs.edit().putString("locale", tag).apply()
                    // The service rewrites its status in the new language.
                    if (enabled()) watch()
                    redraw()
                }
            },
            if (i == 0) 0 else 8,
        )
    }
    box.add(options, 10)
}

internal fun MainActivity.setup() {
    dock.visibility = View.GONE
    val stage = step.coerceIn(0, 2)
    screen.label(getString(R.string.stage, stage + 1), 14, accent, 6, true)
    val progress = row()
    repeat(3) { i ->
        progress.weight(
            View(this).apply {
                minimumHeight = dp(4)
                background = surface(if (i <= stage) accent else edge, 4)
            },
            if (i == 0) 0 else 7,
        )
    }
    screen.add(progress, 12, 4)
    if (stage == 0)
        screen.add(
            Harbor(this).apply {
                night = dark
                movement = motion
            },
            22,
            shape.scene(155),
        )
    val heading =
        screen.label(
            listOf(
                getString(R.string.label_dns_harbor),
                getString(R.string.label_dns_profile),
                getString(R.string.label_check_permissions),
            )[stage],
            29,
            ink,
            18,
            true,
        )
    heading.typeface = Typeface.create("serif", Typeface.BOLD)
    heading.isAccessibilityHeading = true
    when (stage) {
        0 -> {
            screen.label(getString(R.string.label_switch_to_your_chosen_dns_server), 16, muted, 12)
            languages(screen)
            val options = panel()
            toggle(
                options,
                getString(R.string.label_auto_reconnect),
                getString(R.string.label_the_default_is_5_minutes_change),
                pref("auto"),
            ) {
                prefs.edit().putBoolean("auto", it).apply()
            }
            toggle(
                options,
                getString(R.string.label_diagnostic_log),
                getString(R.string.label_store_network_events_and_errors_on),
                pref("logging"),
            ) {
                prefs.edit().putBoolean("logging", it).apply()
                if (!it) Journal.clear(this)
            }
        }
        1 -> {
            screen.label(
                getString(R.string.label_choose_a_dnsovertls_server_this_provider),
                15,
                muted,
                12,
            )
            val box = panel()
            box.label(
                if (prefs.contains("host")) getString(R.string.label_server_saved)
                else getString(R.string.label_no_server_selected),
                17,
                ink,
                0,
                true,
            )
            box.add(button(getString(R.string.label_enter_my_own_server)) { editHost(false) }, 10)
            box.add(
                button(getString(R.string.label_public_adguard_dns)) {
                    prefs.edit().putString("host", "dns.adguard-dns.com").apply()
                    switchPage(0, true)
                },
                7,
            )
            box.label(getString(R.string.label_the_public_filter_does_not_include), 13, muted, 10)
            screen.label(
                if (hasTail()) getString(R.string.label_tailscale_is_installed_connect_once_in)
                else getString(R.string.label_install_tailscale_to_use_automatic_reconnection),
                14,
                muted,
                12,
            )
        }
        else -> {
            screen.label(getString(R.string.method_info), 15, muted, 12)
            permissions()
            screen.label(
                getString(R.string.label_notifications_and_exact_alarms_are_optional),
                14,
                muted,
                10,
            )
        }
    }
    val next =
        button(
            when (stage) {
                0 -> getString(R.string.label_get_started)
                1 -> getString(R.string.label_continue)
                else ->
                    if (manualMode()) getString(R.string.continue_manual)
                    else if (canWrite()) getString(R.string.label_start_dns_switching)
                    else getString(R.string.label_keep_off_for_now)
            },
            true,
        ) {
            if (stage < 2) {
                step++
                switchPage(0)
            } else {
                val ready = !manualMode() && canWrite() && prefs.contains("host")
                prefs.edit().putBoolean("onboarded", true).putBoolean("enabled", ready).apply()
                if (ready) watch()
                switchPage(0)
            }
        }
    next.isEnabled = stage != 1 || prefs.contains("host")
    if (!next.isEnabled) next.alpha = .45f
    screen.add(next, 22)
    if (stage > 0)
        screen.add(
            button(getString(R.string.label_back)) {
                step--
                switchPage(0)
            },
            8,
        )
    else
        screen.add(
            button(getString(R.string.label_explore_first)) {
                prefs.edit().putBoolean("onboarded", true).apply()
                switchPage(0)
            },
            8,
        )
    if (stage == 0) screen.add(button(getString(R.string.backup_restore)) { openBackup() }, 8)
}

internal fun MainActivity.hasTail() =
    packageManager.getLaunchIntentForPackage("com.tailscale.ipn") != null
