package app.dnsnobeti

import android.Manifest
import android.animation.ValueAnimator
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.widget.*
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : Activity() {
    internal val dark
        get() =
            when (prefs.getInt("theme", 0)) {
                1 -> true
                2 ->
                    resources.configuration.uiMode and
                        android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                        android.content.res.Configuration.UI_MODE_NIGHT_YES
                else -> false
            }

    internal val ink
        get() = if (dark) 0xfff4f1e9.toInt() else 0xff172f2a.toInt()

    internal val muted
        get() = if (dark) 0xffb2b5b7.toInt() else 0xff50635d.toInt()

    internal val bg
        get() = if (dark) 0xff131e1c.toInt() else 0xfff7f4eb.toInt()

    internal val card
        get() = if (dark) 0xff1e2e2a.toInt() else 0xfffffdf7.toInt()

    internal val edge
        get() = if (dark) 0xff373a3c.toInt() else 0xffdeddd7.toInt()

    internal val colors
        get() =
            if (dark)
                intArrayOf(
                    0xff8cdabd.toInt(),
                    0xffafc6ff.toInt(),
                    0xfff8a792.toInt(),
                    0xffd8adf9.toInt(),
                    0xff86d3e6.toInt(),
                    0xfff2c26b.toInt(),
                    0xfff5a3bb.toInt(),
                    0xffc6d27f.toInt(),
                    0xffc0b6ff.toInt(),
                    0xffb9c8d4.toInt(),
                )
            else
                intArrayOf(
                    0xff16594a.toInt(),
                    0xff304e91.toInt(),
                    0xffa94329.toInt(),
                    0xff744198.toInt(),
                    0xff0f6175.toInt(),
                    0xff835500.toInt(),
                    0xffa12c52.toInt(),
                    0xff566020.toInt(),
                    0xff5748ad.toInt(),
                    0xff44525c.toInt(),
                )

    internal val accent
        get() = colors[prefs.getInt("color", 0).coerceIn(0, 9)]

    internal val motion
        get() = prefs.getBoolean("motion", true) && ValueAnimator.areAnimatorsEnabled()

    internal val ui = Handler(Looper.getMainLooper())
    internal lateinit var screen: LinearLayout
    internal lateinit var scroll: ScrollView
    internal lateinit var side: ScrollView
    private lateinit var sideScreen: LinearLayout
    internal var page = 0
    internal var step = 0
    internal var previousPage = 0
    internal lateinit var dock: LinearLayout
    private var bottomInset = 0
    internal var bottomSystem = 0
    internal val sheets = mutableSetOf<Dialog>()
    internal val errorTone
        get() = if (dark) 0xffffb093.toInt() else 0xff9e3724.toInt()

    internal var refresh: () -> Unit = {}
    internal val tick =
        object : Runnable {
            override fun run() {
                TrafficFeed.sample()
                refresh()
                ui.postDelayed(this, 500)
            }
        }

    internal fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()

    internal fun tint(c: Int, alpha: Int) = (c and 0xffffff) or (alpha shl 24)

    internal fun surface(c: Int, r: Int = 22) =
        GradientDrawable().apply {
            setColor(c)
            cornerRadius = dp(r).toFloat()
        }

    internal fun column(p: Int = 0) =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(p), dp(p), dp(p), dp(p))
        }

    internal fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

    /** Equal buttons that wrap when the window is narrow or the font is large. */
    internal fun grid() = FitGrid(this)

    internal fun LinearLayout.add(v: View, top: Int = 0, h: Int = -2) {
        addView(
            v,
            LinearLayout.LayoutParams(-1, if (h > 0) dp(h) else h).apply { topMargin = dp(top) },
        )
    }

    internal fun LinearLayout.weight(v: View, margin: Int = 0) {
        addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(margin) })
    }

    internal fun text(s: String, size: Int, c: Int = ink, bold: Boolean = false) =
        TextView(this).apply {
            text = s
            textSize = size.toFloat()
            setTextColor(c)
            typeface =
                Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
            setLineSpacing(dp(2).toFloat(), 1f)
        }

    internal fun LinearLayout.label(
        s: String,
        size: Int = 14,
        c: Int = muted,
        top: Int = 0,
        bold: Boolean = false,
    ) = text(s, size, c, bold).also { add(it, top) }

    internal fun panel() =
        column(17).also {
            it.background = surface(card, 17).apply { setStroke(dp(1), edge) }
            screen.add(it, 16)
        }

    internal fun LinearLayout.line() {
        add(View(this@MainActivity).apply { setBackgroundColor(edge) }, 12, 1)
    }

    internal fun button(s: String, primary: Boolean = false, action: () -> Unit) =
        Button(this).apply {
            text = s
            stateListAnimator = null
            elevation = 0f
            isAllCaps = false
            textSize = 14f
            minimumHeight = dp(48)
            minWidth = 0
            setPadding(dp(9), dp(6), dp(9), dp(6))
            setTextColor(if (primary) bg else accent)
            background =
                android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(tint(ink, 45)),
                    surface(if (primary) accent else tint(accent, 22), 13),
                    null,
                )
            setOnClickListener {
                if (pref("haptics", false))
                    performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                action()
            }
        }

    internal fun pref(key: String, default: Boolean = true) = prefs.getBoolean(key, default)

    internal fun enabled() = pref("enabled", false)

    internal fun canWrite() =
        checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    internal fun watch(action: String = "") {
        runCatching {
                startForegroundService(Intent(this, WatchService::class.java).setAction(action))
            }
            .onFailure {
                Journal.add(this, Kind.ERROR, "Service start: ${it.javaClass.simpleName}")
                alert(getString(R.string.label_choose_a_server_and_grant_dns))
            }
    }

    internal fun toggle(
        box: LinearLayout,
        name: String,
        description: String,
        on: Boolean,
        change: (Boolean) -> Unit,
    ) {
        val strip = row()
        val title = text(name, 16, ink, true)
        strip.weight(title)
        val sw =
            switchControl(on).apply {
                contentDescription = name
                setOnCheckedChangeListener { _, v -> change(v) }
            }
        strip.addView(sw)
        strip.setOnClickListener { sw.toggle() }
        box.add(strip)
        if (description.isNotEmpty()) box.label(description)
    }

    internal fun navigation() {
        dock.removeAllViews()
        val order = listOf(0, 3, 1, 4).takeLast(shape.tabs)
        val names =
            listOf(R.string.summary, R.string.network, R.string.rules, R.string.log)
                .takeLast(shape.tabs)
        val icons = listOf("home", "network", "dial", "log").takeLast(shape.tabs)
        val slim = shape.slimDock
        val base = if (dark) 0xff33423e.toInt() else 0xff203932.toInt()
        dock.background = surface(base, 60)
        for ((index, target) in order.withIndex()) {
            val selected = page == target
            val tone = if (selected) 0xff1c352f.toInt() else 0xfff2f4eb.toInt()
            val tab = if (slim) row() else column(0)
            tab.gravity = Gravity.CENTER
            tab.minimumHeight = dp(if (slim) 44 else 56)
            val label = getString(names[index])
            tab.addView(Glyph(this, icons[index], tone), dp(27), dp(26))
            val name = text(label, 12, tone, selected)
            name.gravity = Gravity.CENTER
            name.maxLines = 1
            // A fixed bar cannot grow with the system font, so size its labels in dp.
            name.setAutoSizeTextTypeUniformWithConfiguration(
                9,
                if (resources.configuration.fontScale > 1.15f) 15 else 13,
                1,
                android.util.TypedValue.COMPLEX_UNIT_DIP,
            )
            if (slim)
                tab.addView(
                    name,
                    LinearLayout.LayoutParams(-2, dp(20)).apply { marginStart = dp(4) },
                )
            else tab.add(name, 1, 19)
            tab.background =
                android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(tint(Color.WHITE, 55)),
                    surface(if (selected) 0xfff5dfac.toInt() else Color.TRANSPARENT, 36),
                    null,
                )
            tab.isSelected = selected
            tab.isFocusable = true
            tab.contentDescription = getString(R.string.nav_position, label, index + 1, order.size)
            name.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            tab.setOnClickListener {
                if (pref("haptics", false))
                    tab.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                if (page != target) switchPage(target) else scroll.smoothScrollTo(0, 0)
            }
            dock.weight(tab)
        }
    }

    internal fun dockSpace() =
        bottomInset + if (dock.visibility == View.VISIBLE) dock.height + dp(10) else 0

    /** Content scrolls behind the floating dock, so its end needs room to clear it. */
    private fun clearDock() {
        val full = if (scroll.width > 0) scroll.width else resources.displayMetrics.widthPixels
        val margin = maxOf(dp(18), (full - dp(if (shape.pane) 760 else Shape.READABLE)) / 2)
        screen.setPadding(margin, dp(18), margin, dp(18) + dockSpace())
        sideScreen.setPadding(dp(18), dp(18), dp(18), dp(18) + bottomInset)
    }

    internal fun goBack() {
        if (page == 2 && settingsSection >= 0) {
            settingsSection = -1
            switchPage(2)
        } else switchPage(if (page == 2) previousPage else homePage)
    }

    internal fun topBar(page: Int = this.page, gear: Boolean = page != 2) {
        val bar = row()
        bar.minimumHeight = dp(46)
        if (page == 2) bar.addView(icon("back", getString(R.string.label_back)) { goBack() })
        val head =
            text(
                getString(
                    listOf(
                        R.string.app_name,
                        R.string.rules,
                        R.string.preferences,
                        R.string.network,
                        R.string.log,
                    )[page]
                ),
                25,
                ink,
                true,
            )
        head.typeface = Typeface.create("serif", Typeface.BOLD)
        head.isAccessibilityHeading = true
        bar.weight(head)
        if (gear)
            bar.addView(icon("settings", getString(R.string.label_settings)) { switchPage(2) })
        screen.add(bar)
    }

    internal fun icon(kind: String, desc: String, act: (() -> Unit)? = null) =
        Glyph(this, kind, ink).apply {
            contentDescription = desc
            layoutParams = LinearLayout.LayoutParams(dp(if (act == null) 34 else 46), dp(46))
            if (act != null) {
                background =
                    android.graphics.drawable.RippleDrawable(
                        ColorStateList.valueOf(tint(ink, 30)),
                        null,
                        surface(ink, 23),
                    )
                setOnClickListener { act() }
            }
        }

    internal fun item(kind: String, heading: String, detail: String, action: () -> Unit): TextView {
        val strip = row()
        strip.minimumHeight = dp(if (pref("compact", false)) 55 else 65)
        strip.addView(icon(kind, heading))
        val labels = column()
        labels.label(heading, 16, ink, 0, true)
        val info =
            labels.label(detail, 13, muted, 2).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        strip.weight(labels, 8)
        strip.addView(icon("right", getString(R.string.label_open)))
        strip.setOnClickListener { action() }
        strip.background =
            android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(tint(ink, 24)),
                null,
                surface(ink, 12),
            )
        screen.add(strip)
        screen.add(View(this).apply { setBackgroundColor(edge) }, 0, 1)
        return info
    }

    /** Builds Home beside the current section and returns its refresh step. */
    private fun renderSide(): () -> Unit {
        sideScreen.removeAllViews()
        if (!shape.pane || firstRun()) return {}
        val section = screen
        screen = sideScreen
        topBar(0, true)
        dashboard()
        screen = section
        return refresh
    }

    internal fun switchPage(wanted: Int, keepPosition: Boolean = false) {
        val target = if (wanted == 0) homePage else wanted
        val y = if (keepPosition) scroll.scrollY else 0
        val direction = if (target == 0) -1 else 1
        if (target == 2 && page != 2) previousPage = page
        if (page != target && target == 2) settingsSection = -1
        page = target
        refresh = {}
        screen.removeAllViews()
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backHandler)
            if (page != homePage || firstRun() && step > 0)
                onBackInvokedDispatcher.registerOnBackInvokedCallback(0, backHandler)
        }
        placePanes()
        val home = renderSide()
        refresh = {}
        if (firstRun()) setup()
        else {
            dock.visibility = View.VISIBLE
            navigation()
            topBar(gear = page != 2 && !shape.pane)
            when (page) {
                0 -> dashboard()
                1 -> automation()
                2 -> settings()
                3 -> diagnostics()
                4 -> journal()
            }
        }
        clearDock()
        screen.animate().cancel()
        screen.alpha = 1f
        screen.translationX = 0f
        if (motion && !keepPosition) {
            screen.alpha = .35f
            screen.translationX = dp(28) * direction.toFloat()
            screen
                .animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(260)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
        scroll.post { scroll.scrollTo(0, y) }
        val section = refresh
        refresh = {
            home()
            section()
        }
        refresh()
    }

    internal val backHandler by lazy {
        android.window.OnBackInvokedCallback {
            if (firstRun() && step > 0) step--
            goBack()
        }
    }

    // Android 13+ uses onBackInvokedDispatcher in switchPage. Keep this for API 31/32.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Suppress("DEPRECATION")
    @Deprecated("For Android 12")
    override fun onBackPressed() {
        if (firstRun() && step > 0) {
            step--
            switchPage(0)
        } else if (page != homePage) goBack() else super.onBackPressed()
    }

    internal fun firstRun() = !prefs.getBoolean("onboarded", false)

    private var legacyResources: android.content.res.Resources? = null

    override fun getResources() = legacyResources ?: super.getResources()

    internal fun loadLegacyLanguage() {
        if (Build.VERSION.SDK_INT >= 33) return
        val tag = prefs.getString("locale", null) ?: return
        val cfg = android.content.res.Configuration(super.getResources().configuration)
        cfg.setLocale(Locale.forLanguageTag(tag))
        legacyResources = baseContext.createConfigurationContext(cfg).resources
    }

    override fun onConfigurationChanged(config: android.content.res.Configuration) {
        super.onConfigurationChanged(config)
        if (!::screen.isInitialized) return
        placePanes()
        redraw()
        sheets.forEach {
            it.window?.setLayout(sheetWidth(), WindowManager.LayoutParams.WRAP_CONTENT)
        }
    }

    internal fun redraw() {
        loadLegacyLanguage()
        (scroll.parent as View).setBackgroundColor(bg)
        val flags =
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (dark) 0 else flags, flags)
        logFormat = SimpleDateFormat("dd MMM HH:mm:ss", resources.configuration.locales[0])
        switchPage(page, true)
    }

    internal var logMode = -1
    internal var eventCategory: Kind? = null
    internal var eventSearch = ""
    internal var logTools = false
    internal var settingsSection = -1
    internal var queryMode = false
    internal var queries: List<Query> = emptyList()
    internal var exportData = ""
    internal var queryBusy = false
    private lateinit var logFormat: SimpleDateFormat

    internal fun shortTime(ms: Long) = logFormat.format(Date(ms))

    internal fun alert(s: String) = showMessage(s)

    override fun onRequestPermissionsResult(
        code: Int,
        permissions: Array<out String>,
        results: IntArray,
    ) {
        super.onRequestPermissionsResult(code, permissions, results)
        // Background access can only be requested after the first location answer.
        if (code == 2 && granted(android.Manifest.permission.ACCESS_FINE_LOCATION))
            requestWifiAccess()
        if (code in 2..3 && enabled()) watch()
    }

    @Deprecated("Platform activity result")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == BACKUP_SAVE || code == BACKUP_OPEN) {
            val file = data?.data
            if (result == RESULT_OK && file != null) backupFile(code, file)
            return
        }
        if (code != 51 && code != 52) return
        val uri = data?.data
        if (result != RESULT_OK || uri == null) {
            exportData = ""
            return
        }
        val report = exportData
        exportData = ""
        queryBusy = code == 51
        Thread {
                val outcome = runCatching {
                    if (code == 51)
                        requireNotNull(contentResolver.openInputStream(uri)).use(QueryReader::read)
                    else {
                        require(report.isNotEmpty())
                        requireNotNull(contentResolver.openOutputStream(uri, "wt"))
                            .bufferedWriter()
                            .use { it.write(report) }
                        emptyList()
                    }
                }
                runOnUiThread {
                    if (!isDestroyed) {
                        queryBusy = false
                        outcome
                            .onSuccess {
                                if (code == 51) {
                                    queries = it
                                    queryMode = true
                                    switchPage(4)
                                } else alert(getString(R.string.label_report_saved))
                            }
                            .onFailure {
                                alert(
                                    if (code == 51)
                                        getString(R.string.label_cannot_read_file_check_the_adguard)
                                    else getString(R.string.label_unable_to_save_report_please_try)
                                )
                            }
                    }
                }
            }
            .start()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        loadLegacyLanguage()
        logFormat = SimpleDateFormat("dd MMM HH:mm:ss", resources.configuration.locales[0])
        window.setDecorFitsSystemWindows(false)
        window.isNavigationBarContrastEnforced = false
        val root = FrameLayout(this)
        root.setBackgroundColor(bg)
        root.setOnApplyWindowInsetsListener { v, w ->
            val i = w.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, 0)
            bottomSystem = i.bottom
            placePanes()
            bottomInset = maxOf(i.bottom, w.getInsets(WindowInsets.Type.ime()).bottom)
            clearDock()
            w
        }
        scroll =
            ScrollView(this).apply {
                isFillViewport = true
                isVerticalScrollBarEnabled = false
            }
        screen = column(18)
        scroll.addView(screen)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        side = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        sideScreen = column(18)
        side.addView(sideScreen)
        root.addView(side)
        dock = row()
        dock.setPadding(dp(6), dp(6), dp(6), dp(6))
        dock.elevation = dp(4).toFloat()
        root.addView(dock)
        placePanes()
        scroll.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) scroll.post { clearDock() }
        }
        dock.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) dock.post { clearDock() }
        }
        setContentView(root)
        val flags =
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (dark) 0 else flags, flags)
        page =
            b?.getInt("page")
                ?: prefs.getInt("startPage", 0).takeIf { it in listOf(0, 1, 3, 4) }
                ?: 0
        previousPage = b?.getInt("previousPage") ?: 0
        settingsSection = b?.getInt("settingsSection") ?: -1
        step = b?.getInt("step") ?: 0
        if (!prefs.contains("onboarded") && prefs.contains("enabled") && prefs.contains("host"))
            prefs.edit().putBoolean("onboarded", true).apply()
    }

    override fun onNewIntent(next: Intent) {
        super.onNewIntent(next)
        intent = next
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putInt("page", page)
        out.putInt("settingsSection", settingsSection)
        out.putInt("previousPage", previousPage)
        out.putInt("step", step)
        super.onSaveInstanceState(out)
    }

    override fun onResume() {
        super.onResume()
        if (enabled() && canWrite()) watch()
        switchPage(page, true)
        tick.run()
        if (!firstRun() && Updates.due(this))
            Updates.check(this) {
                if (!isDestroyed && Updates.known(this) != null) switchPage(page, true)
            }
        if (intent.getBooleanExtra("update", false)) {
            intent.removeExtra("update")
            Updates.known(this)?.let(::updateSheet)
        }
    }

    internal val grantRequest by lazy { GrantRequest(this) }

    override fun onDestroy() {
        grantRequest.close()
        super.onDestroy()
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        super.onPause()
    }
}
