package app.dnsnobeti

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.text.InputType
import android.view.*
import android.widget.*
import java.util.*

internal fun MainActivity.queryLabel(value: String) =
    when (value) {
        "BLOCKED" -> getString(R.string.label_blocked)
        "ALLOWED" -> getString(R.string.label_allowed)
        "UNKNOWN" -> getString(R.string.label_unknown)
        else -> value
    }

private const val SHARED_EVENTS = 400

private fun MainActivity.saveLog() {
    confirmAction(
        R.string.label_diagnostic_report,
        R.string.label_includes_times_network_type_permissions_connection,
        R.string.label_choose_file,
    ) {
        Journal.read(this) { rows ->
            if (!isFinishing && !isDestroyed) {
                exportData = Journal.report(this, rows)
                startActivityForResult(
                    Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        type = "text/plain"
                        addCategory(Intent.CATEGORY_OPENABLE)
                        putExtra(Intent.EXTRA_TITLE, "dns-nobeti-${System.currentTimeMillis()}.txt")
                    },
                    52,
                )
            }
        }
    }
}

/** Text for a message. Android limits the size, so only the newest events are included. */
private fun MainActivity.shareLog() {
    confirmAction(
        R.string.report_share,
        R.string.label_includes_times_network_type_permissions_connection,
        R.string.report_share_now,
    ) {
        Journal.read(this) { rows ->
            if (isFinishing || isDestroyed) return@read
            val send =
                Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, Journal.report(this, rows.take(SHARED_EVENTS)))
            runCatching { startActivity(Intent.createChooser(send, null)) }
                .onFailure { alert(getString(R.string.failed_open)) }
        }
    }
}

private fun MainActivity.eraseLog() {
    confirmAction(R.string.label_delete_all_events, null, R.string.label_delete, true) {
        Journal.clear(this)
        switchPage(4, true)
    }
}

private fun MainActivity.actions() {
    sheet(R.string.log_filter) { box, dialog ->
        val categories =
            listOf(null, Kind.VPN, Kind.DNS, Kind.NETWORK, Kind.TIMER, Kind.APP, Kind.ERROR)
        val grid = column()
        val buttons = mutableListOf<Button>()
        fun select(category: Kind?) {
            eventCategory = category
            for ((i, b) in buttons.withIndex()) {
                b.isSelected = categories[i] == category
                b.setTextColor(if (b.isSelected) bg else ink)
                b.background = surface(if (b.isSelected) accent else bg, 15)
            }
        }
        categories.chunked(4).forEach { group ->
            val line = grid()
            group.forEachIndexed { i, kind ->
                val b =
                    button(kind?.display(this) ?: getString(R.string.every_kind)) {
                        select(kind)
                        if (kind != null && logMode == 2 && kind != Kind.ERROR) logMode = 0
                        dialog.dismiss()
                        switchPage(4, true)
                    }
                b.textSize = 14f
                b.setPadding(dp(3), 0, dp(3), 0)
                buttons.add(b)
                line.weight(b, if (i == 0) 0 else 6)
            }
            grid.add(line, 7)
        }
        select(eventCategory)
        box.add(grid, 10)
        box.line()
        sheetRow(
            box,
            "search",
            if (logTools) R.string.hide_search else R.string.label_search_events,
        ) {
            logTools = !logTools
            if (!logTools) eventSearch = ""
            dialog.dismiss()
            switchPage(4, true)
        }
        sheetRow(box, "export", R.string.report_share) {
            dialog.dismiss()
            shareLog()
        }
        sheetRow(box, "log", R.string.label_save_report) {
            dialog.dismiss()
            saveLog()
        }
        sheetRow(box, "refresh", R.string.label_refresh) {
            dialog.dismiss()
            switchPage(4, true)
        }
        sheetRow(box, "settings", R.string.log_options) {
            dialog.dismiss()
            switchPage(2)
            settingsSection = 4
            switchPage(2, true)
        }
        box.line()
        sheetRow(box, "trash", R.string.log_clear, true) {
            dialog.dismiss()
            eraseLog()
        }
    }
}

internal fun MainActivity.journal() {
    if (logMode < 0) logMode = if (pref("fullEvents", false)) 1 else 0
    var onFilterChanged: () -> Unit = {}
    val tabs = grid()
    listOf(R.string.label_events, R.string.label_dns_queries).forEachIndexed { i, res ->
        tabs.weight(
            button(getString(res), queryMode == (i == 1)) {
                queryMode = i == 1
                switchPage(4, true)
            },
            if (i == 0) 0 else 7,
        )
    }
    screen.add(tabs, 12)
    if (queryMode && queries.isEmpty()) sourceTabs()
    if (queryMode && queries.isEmpty() && sourceReady()) {
        liveQueries()
        return
    }
    val week =
        if (!queryMode && eventCategory == null && !logTools && logMode == 0) panel() else null
    week?.visibility = View.GONE
    if (queryMode) {
        if (queries.isEmpty()) if (querySource() == 1) cloudIntro() else homeIntro()
        if (queries.isEmpty()) screen.label(getString(R.string.dns_query_info), 14, muted, 14)
        val tools = row()
        tools.weight(
            button(getString(if (queryBusy) R.string.label_reading else R.string.log_no_query)) {
                if (!queryBusy)
                    runCatching {
                            startActivityForResult(
                                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    type = "*/*"
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                },
                                51,
                            )
                        }
                        .onFailure { alert(getString(R.string.failed_open)) }
            }
        )
        if (queries.isNotEmpty())
            tools.weight(
                button(getString(R.string.label_close)) {
                    queries = emptyList()
                    switchPage(4, true)
                },
                8,
            )
        screen.add(tools, 10)
        if (queries.isEmpty()) {
            screen.label(getString(R.string.label_up_to_4_mb_and_5000), 13, muted, 9)
            return
        }
    } else {
        val filters = row()
        val rail = FrameLayout(this)
        val strip = row()
        val marker = View(this).apply { background = surface(accent, 3) }
        rail.addView(strip, FrameLayout.LayoutParams(-1, dp(48)))
        rail.addView(
            marker,
            FrameLayout.LayoutParams(dp(34), dp(3), Gravity.START or Gravity.BOTTOM),
        )
        fun highlightSelection(move: Boolean) {
            if (strip.width == 0) return
            for (index in 0 until strip.childCount) {
                val control = strip.getChildAt(index) as Button
                control.isSelected = index == logMode
                control.setTextColor(if (index == logMode) accent else muted)
            }
            val active = strip.getChildAt(logMode)
            val x = active.left + (active.width - dp(34)) / 2f
            marker.animate().cancel()
            if (move && motion)
                marker
                    .animate()
                    .translationX(x)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .setDuration(180)
                    .start()
            else marker.translationX = x
        }
        listOf(R.string.log_simple, R.string.log_raw, R.string.log_issues).forEachIndexed { i, id ->
            val choice =
                button(getString(id)) {
                    if (logMode != i) {
                        logMode = i
                        if (i == 2 && eventCategory != null && eventCategory != Kind.ERROR) {
                            eventCategory = null
                            switchPage(4, true)
                            return@button
                        }
                        highlightSelection(true)
                        onFilterChanged()
                    }
                }
            choice.background = surface(Color.TRANSPARENT)
            choice.isSelected = i == logMode
            choice.setTextColor(if (i == logMode) accent else muted)
            choice.setAutoSizeTextTypeUniformWithConfiguration(
                9,
                13,
                1,
                android.util.TypedValue.COMPLEX_UNIT_SP,
            )
            choice.maxLines = 1
            choice.setPadding(0, 0, 0, 0)
            strip.weight(choice)
        }
        strip.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> highlightSelection(false) }
        filters.weight(rail)
        filters.addView(icon("dial", getString(R.string.log_manage)) { actions() })
        screen.add(filters, 10)
        eventCategory?.let { category ->
            screen.add(
                button(getString(R.string.clear_category, category.display(this))) {
                    eventCategory = null
                    switchPage(4, true)
                },
                5,
            )
        }
        if (!pref("logging"))
            screen.label(getString(R.string.label_new_event_logging_is_off), 13, errorTone, 8)
    }
    val search =
        EditText(this).apply {
            hint =
                getString(
                    if (queryMode) R.string.label_find_domain_or_status
                    else R.string.label_search_events
                )
            fieldStyle(this, card)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
    if (queryMode || logTools) {
        screen.add(search, 10)
        if (!queryMode) search.setText(eventSearch)
    }
    val count = screen.label("", 13, muted, 13)
    val body = column()
    screen.add(body, 6)
    var limit = 30
    var data: List<List<Entry>> = emptyList()
    val clock =
        java.text.SimpleDateFormat(
            if (pref("logSeconds", false)) "HH:mm:ss" else "HH:mm",
            resources.configuration.locales[0],
        )
    val dates = java.text.SimpleDateFormat("dd MMM yyyy", resources.configuration.locales[0])
    fun render() {
        val token = search.text.toString().trim()
        var lastDate = ""
        var matches = 0
        body.removeAllViews()
        fun record(
            stamp: Long?,
            title: String,
            description: String,
            error: Boolean,
            details: () -> String,
        ) {
            matches++
            if (matches > limit) return
            val date = stamp?.let { dates.format(Date(it)) }.orEmpty()
            if (date.isNotBlank() && date != lastDate) {
                body.label(date, 13, accent, 12, true).isAccessibilityHeading = true
                lastDate = date
            }
            val cell = column()
            val main = row()
            val marker =
                View(this).apply { background = surface(if (error) errorTone else accent, 8) }
            main.addView(marker, dp(8), dp(8))
            val group = column()
            group.label(title, 15, if (error) errorTone else ink, 0, true)
            if (description.isNotBlank()) group.label(description, 12, muted, 2)
            main.weight(group, 10)
            val time = text(stamp?.let { clock.format(Date(it)) } ?: "—", 12, muted)
            time.fontFeatureSettings = "tnum"
            main.addView(time)
            main.addView(icon("right", getString(R.string.log_detail)))
            main.minimumHeight = dp(64)
            cell.add(main)
            var detail: TextView? = null
            main.setOnClickListener {
                val panel =
                    detail
                        ?: cell.label(details(), 13, muted, 3).apply {
                            background = surface(card, 14)
                            setPadding(dp(12), dp(12), dp(12), dp(12))
                            setTextIsSelectable(true)
                            visibility = View.GONE
                            detail = this
                        }
                val opening = panel.visibility != View.VISIBLE
                panel.visibility = if (opening) View.VISIBLE else View.GONE
                main.getChildAt(main.childCount - 1).rotation = if (opening) 90f else 0f
                main.isSelected = opening
            }
            cell.add(View(this).apply { setBackgroundColor(edge) }, 0, 1)
            body.add(cell)
        }
        if (queryMode) {
            for (q in if (pref("ascending", false)) queries.asReversed() else queries) {
                val result = queryLabel(q.result)
                if (
                    !q.host.contains(token, true) &&
                        !result.contains(token, true) &&
                        !q.type.contains(token, true)
                )
                    continue
                record(
                    q.at,
                    q.host,
                    q.type + " · " + result,
                    q.result in listOf("BLOCKED", "SERVFAIL", "REFUSED"),
                ) {
                    listOfNotNull(q.at?.let(::shortTime), q.host, q.type, result).joinToString("\n")
                }
            }
        } else {
            for (group in data) {
                val row = highlight(group)
                val title = eventTitle(row)
                val tag = row.kind.display(this)
                if (
                    token.isNotEmpty() &&
                        !title.contains(token, true) &&
                        !tag.contains(token, true) &&
                        group.none { it.detail.contains(token, true) }
                )
                    continue
                val sub = if (group.size > 1) getString(R.string.log_group, group.size) else tag
                record(row.time, title, sub, row.kind == Kind.ERROR) {
                    group.asReversed().joinToString("\n\n") {
                        shortTime(it.time) + " · " + it.kind.display(this) + "\n" + it.detail
                    }
                }
            }
        }
        count.text =
            when {
                queryMode -> getString(R.string.query_count, matches)
                matches > 0 -> getString(R.string.log_info)
                logMode == 2 && token.isEmpty() -> getString(R.string.log_no_errors)
                data.isEmpty() && eventCategory == null -> getString(R.string.no_events)
                else -> getString(R.string.label_no_matches)
            }
        if (matches > limit)
            body.add(
                button(getString(R.string.label_show_more)) {
                    limit += 30
                    render()
                },
                10,
            )
    }
    search.addTextChangedListener(
        object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                if (!queryMode) eventSearch = s?.toString().orEmpty()
                limit = 30
                render()
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        }
    )
    if (queryMode) render()
    else {
        var events: List<Entry> = emptyList()
        onFilterChanged = {
            val groups =
                eventGroups(
                    events.filter { eventCategory == null || it.kind == eventCategory },
                    logMode,
                )
            data = if (pref("ascending", false)) groups.asReversed() else groups
            limit = 30
            render()
        }
        Journal.read(this) { rows ->
            if (body.parent != null) {
                events = rows
                if (week != null && rows.isNotEmpty()) {
                    week.visibility = View.VISIBLE
                    weekPanel(rows, week)
                }
                onFilterChanged()
            }
        }
    }
}
