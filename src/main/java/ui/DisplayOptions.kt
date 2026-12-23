package app.dnsnobeti

import android.widget.LinearLayout

internal fun MainActivity.flag(
    box: LinearLayout,
    key: String,
    res: Int,
    default: Boolean = true,
    hint: String = "",
) {
    toggle(box, getString(res), hint, pref(key, default)) {
        prefs.edit().putBoolean(key, it).apply()
        if (key == "fullEvents") logMode = if (it) 1 else 0
    }
}

private fun MainActivity.choices(
    box: LinearLayout,
    key: String,
    title: Int,
    values: List<Int>,
    default: Int,
    name: (Int) -> String,
) {
    box.label(getString(title), 16, ink, 12, true)
    val strip = grid()
    values.forEachIndexed { i, value ->
        val selected = prefs.getInt(key, default) == value
        val option =
            button(name(value), selected) {
                prefs.edit().putInt(key, value).apply()
                switchPage(2, true)
            }
        option.isSelected = selected
        strip.weight(option, if (i == 0) 0 else 5)
    }
    box.add(strip, 8)
}

internal fun MainActivity.homeOptions() {
    val box = panel()
    box.label(getString(R.string.home_options), 18, ink, 0, true)
    flag(box, "landscape", R.string.label_landscape)
    flag(box, "compact", R.string.label_compact_layout, false)
    flag(box, "hints", R.string.show_hints)
    flag(box, "homeTraffic", R.string.home_traffic)
    flag(box, "shortcuts", R.string.quick_show, true, getString(R.string.quick_help))
    val options = panel()
    choices(options, "startPage", R.string.choose_start, listOf(0, 3, 1, 4), 0) { v ->
        getString(
            listOf(
                R.string.summary,
                R.string.rules,
                R.string.preferences,
                R.string.network,
                R.string.log,
            )[v]
        )
    }
    options.label(getString(R.string.minutes_group), 16, ink, 14, true)
    repeat(3) { i ->
        val selected = prefs.getInt("preset", 0) == i
        val pick =
            button(
                quickDurations(i).joinToString("   ·   ") { getString(R.string.minutes_short, it) },
                selected,
            ) {
                prefs.edit().putInt("preset", i).apply()
                switchPage(2, true)
            }
        pick.isSelected = selected
        options.add(pick, 8)
    }
}

internal fun MainActivity.networkOptions() {
    val box = panel()
    box.label(getString(R.string.traffic_title), 18, ink, 0, true)
    flag(box, "chart", R.string.show_graph)
    flag(box, "expandNet", R.string.show_tech_net, false)
    choices(box, "window", R.string.traffic_window, listOf(15, 30, 60, 120), 30) {
        getString(R.string.window_seconds, it)
    }
    choices(box, "speedUnit", R.string.traffic_unit, listOf(0, 1), 0) {
        getString(if (it == 0) R.string.bytes_unit else R.string.bits_unit)
    }
    box.label(getString(R.string.device_rates), 13, muted, 12)
}
