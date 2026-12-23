package app.dnsnobeti

import android.net.ConnectivityManager
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.method.PasswordTransformationMethod
import android.view.*
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.concurrent.Executors

private const val LIVE_INTERVAL = 4_000L

/** A shared service, so ask it less often. */
private const val CLOUD_INTERVAL = 10_000L

/** Rows stay in memory only and disappear with the process. */
internal object LiveFeed {
    val io = Executors.newSingleThreadExecutor()
    var rows: List<LiveQuery> = emptyList()
    var fetched = 0L
    var asked = 0L
    var busy = false
    var error: HomeError? = null
    var filter = 0
    var search = ""

    fun reset() {
        rows = emptyList()
        fetched = 0L
        asked = 0L
        error = null
    }
}

private fun MainActivity.explain(error: HomeError) =
    getString(
        when (error) {
            HomeError.LOGIN ->
                if (querySource() == 1) R.string.cloud_error_login else R.string.home_error_login
            HomeError.NETWORK ->
                if (querySource() == 1) R.string.cloud_error_network
                else R.string.home_error_network
            HomeError.ANSWER ->
                if (querySource() == 1) R.string.cloud_error_answer else R.string.home_error_answer
            HomeError.ROUTE -> R.string.home_error_route
        }
    )

/** 0 is AdGuard Home, 1 is AdGuard DNS. */
internal fun MainActivity.querySource() = prefs.getInt("querySource", 0).coerceIn(0, 1)

/** Lets the owner move between the two services. */
internal fun MainActivity.sourceTabs() {
    val tabs = grid()
    listOf(R.string.home_title, R.string.cloud_title).forEachIndexed { i, name ->
        tabs.weight(
            button(getString(name), querySource() == i) {
                if (querySource() != i) {
                    prefs.edit().putInt("querySource", i).apply()
                    LiveFeed.reset()
                    LiveFeed.filter = 0
                }
                switchPage(4, true)
            },
            if (i == 0) 0 else 7,
        )
    }
    screen.add(tabs, 8)
}

internal fun MainActivity.sourceReady() =
    if (querySource() == 1) cloudKey.exists(this) else HomeStore.exists(this)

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

private fun MainActivity.ownAddresses(): Set<String> {
    val cm = getSystemService(ConnectivityManager::class.java)!!
    @Suppress("DEPRECATION")
    return cm.allNetworks
        .flatMap { cm.getLinkProperties(it)?.linkAddresses.orEmpty() }
        .mapNotNull { it.address.hostAddress?.substringBefore('%') }
        .toSet()
}

private fun MainActivity.querySheet(q: LiveQuery) {
    sheet(q.host) { box, dialog ->
        fun line(name: Int, value: String, tone: Int = ink) {
            if (value.isBlank()) return
            val r = row()
            r.minimumHeight = dp(38)
            r.weight(text(getString(name), 14, muted))
            val v = text(value, 14, tone, true)
            v.gravity = Gravity.END
            v.setTextIsSelectable(true)
            r.addView(v, LinearLayout.LayoutParams(0, -2, 2f))
            box.add(r)
        }
        line(
            R.string.home_result,
            getString(if (q.blocked) R.string.label_blocked else R.string.label_allowed),
            if (q.blocked) errorTone else accent,
        )
        line(R.string.home_time, shortTime(q.at))
        line(R.string.home_client, q.client)
        line(R.string.home_type, q.type)
        line(R.string.home_rule, q.rule)
        box.label(
            getString(
                if (q.server.isEmpty()) R.string.home_rule_help else R.string.cloud_rule_help
            ),
            13,
            muted,
            12,
        )
        lateinit var change: Button
        change =
            button(getString(if (q.blocked) R.string.home_allow else R.string.home_block), true) {
                val login = if (q.server.isEmpty()) HomeStore.load(this) else null
                val source =
                    if (login != null) AdGuardHome(login)
                    else CloudDns(cloudKey.load(this) ?: return@button)
                if (login != null && !HomeStore.reachable(this, login)) {
                    dialog.dismiss()
                    alert(explain(HomeError.ROUTE))
                    return@button
                }
                change.isEnabled = false
                LiveFeed.io.execute {
                    val outcome = runCatching { source.setRule(q, !q.blocked) }
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        dialog.dismiss()
                        outcome
                            .onSuccess {
                                alert(
                                    getString(
                                        if (q.blocked) R.string.home_allowed
                                        else R.string.home_blocked,
                                        q.host,
                                    )
                                )
                            }
                            .onFailure {
                                alert(explain((it as? HomeException)?.reason ?: HomeError.NETWORK))
                            }
                    }
                }
            }
        box.add(change, 12, 52)
    }
}

/** Live list from the owner's AdGuard Home. Polls only while this page is on screen. */
internal fun MainActivity.liveQueries() {
    val cloud = querySource() == 1
    val login = if (cloud) null else HomeStore.load(this)
    val key = if (cloud) cloudKey.load(this) else null
    if (login == null && key == null) {
        // The key store entry is gone, for example after a restore to another phone.
        if (cloud) cloudKey.clear(this) else HomeStore.clear(this)
        if (cloud) cloudIntro() else homeIntro()
        return
    }
    val source: QuerySource = if (login != null) AdGuardHome(login) else CloudDns(key!!)
    val head = row()
    val state =
        text("", 13, muted).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_NONE }
    head.weight(state)
    head.addView(
        icon("dial", getString(if (cloud) R.string.cloud_title else R.string.home_title)) {
            if (cloud) cloudSheet() else homeSheet()
        }
    )
    screen.add(head, 8)
    val filters = grid()
    val names = listOf(R.string.every_kind, R.string.label_blocked, R.string.home_this_phone)
    // AdGuard DNS reports devices by account name, not by address.
    names.take(if (cloud) 2 else 3).forEachIndexed { i, name ->
        filters.weight(
            button(getString(name), LiveFeed.filter == i) {
                LiveFeed.filter = i
                switchPage(4, true)
            },
            if (i == 0) 0 else 6,
        )
    }
    screen.add(filters, 2)
    val search =
        EditText(this).apply {
            hint = getString(R.string.label_find_domain_or_status)
            fieldStyle(this, card)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(LiveFeed.search)
        }
    screen.add(search, 10)
    val body = column()
    screen.add(body, 8)
    val clock = SimpleDateFormat("HH:mm:ss", resources.configuration.locales[0])
    var drawn: List<LiveQuery>? = null
    fun render() {
        val own = if (LiveFeed.filter == 2) ownAddresses() else emptySet()
        val token = LiveFeed.search.trim()
        val rows =
            LiveFeed.rows
                .filter { q ->
                    when (LiveFeed.filter) {
                        1 -> q.blocked
                        2 -> q.address in own
                        else -> true
                    } &&
                        (token.isEmpty() ||
                            q.host.contains(token, true) ||
                            q.client.contains(token, true) ||
                            q.type.equals(token, true))
                }
                .take(120)
        if (rows == drawn) return
        drawn = rows
        body.removeAllViews()
        if (rows.isEmpty() && LiveFeed.fetched > 0)
            body.label(
                getString(
                    if (cloud && LiveFeed.rows.isEmpty()) R.string.cloud_empty
                    else if (LiveFeed.filter == 2 && LiveFeed.rows.isNotEmpty())
                        R.string.home_not_found
                    else R.string.label_no_matches
                ),
                14,
                muted,
                14,
            )
        for (q in rows) {
            val line = row()
            line.minimumHeight = dp(58)
            line.addView(
                View(this).apply { background = surface(if (q.blocked) errorTone else accent, 8) },
                dp(8),
                dp(8),
            )
            val group = column()
            group.label(q.host, 15, if (q.blocked) errorTone else ink, 0, true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            }
            group
                .label(
                    listOf(q.type, q.client).filter { it.isNotBlank() }.joinToString(" · "),
                    12,
                    muted,
                    2,
                )
                .apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
            line.weight(group, 10)
            line.addView(
                text(clock.format(Date(q.at)), 12, muted).apply {
                    fontFeatureSettings = "tnum"
                    setPadding(dp(8), 0, 0, 0)
                }
            )
            line.contentDescription =
                q.host +
                    ", " +
                    getString(if (q.blocked) R.string.label_blocked else R.string.label_allowed)
            line.setOnClickListener { querySheet(q) }
            body.add(line)
            body.add(View(this).apply { setBackgroundColor(edge) }, 0, 1)
        }
    }
    fun status() {
        val error = LiveFeed.error
        state.setTextColor(if (error != null) errorTone else muted)
        state.text =
            when {
                error != null -> explain(error)
                LiveFeed.fetched == 0L -> getString(R.string.home_connecting)
                else ->
                    getString(
                        R.string.home_live,
                        LiveFeed.rows.size,
                        LiveFeed.rows.count { it.blocked },
                    )
            }
    }
    search.addTextChangedListener(
        object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}

            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}

            override fun afterTextChanged(s: Editable) {
                LiveFeed.search = s.toString()
                render()
            }
        }
    )
    refresh = {
        val now = SystemClock.elapsedRealtime()
        if (
            !LiveFeed.busy && now - LiveFeed.asked >= if (cloud) CLOUD_INTERVAL else LIVE_INTERVAL
        ) {
            LiveFeed.asked = now
            if (login != null && !HomeStore.reachable(this, login)) LiveFeed.error = HomeError.ROUTE
            else {
                LiveFeed.busy = true
                LiveFeed.io.execute {
                    val outcome = runCatching { source.queries() }
                    runOnUiThread {
                        LiveFeed.busy = false
                        // The owner may have changed the source meanwhile.
                        if ((querySource() == 1) != cloud) return@runOnUiThread
                        outcome
                            .onSuccess {
                                LiveFeed.rows = it
                                LiveFeed.fetched = SystemClock.elapsedRealtime()
                                LiveFeed.error = null
                            }
                            .onFailure {
                                LiveFeed.error = (it as? HomeException)?.reason ?: HomeError.NETWORK
                            }
                        if (!isDestroyed && body.parent != null) {
                            status()
                            // Do not move the list while the reader is further down.
                            if (scroll.scrollY < dp(260)) render()
                        }
                    }
                }
            }
            status()
        }
    }
    status()
    render()
}
