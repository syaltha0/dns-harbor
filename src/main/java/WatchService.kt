package app.dnsnobeti

import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.*
import android.os.*
import android.provider.Settings.Global

val Context.prefs
    get() = getSharedPreferences("watch", Context.MODE_PRIVATE)

fun Context.startWatch() = startForegroundService(Intent(this, WatchService::class.java))

class Boot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Journal.add(
            c,
            Kind.APP,
            if (i.action == Intent.ACTION_BOOT_COMPLETED) "Boot completed" else "Package updated",
        )
        if (c.prefs.getBoolean("enabled", false)) {
            if (i.action == Intent.ACTION_BOOT_COMPLETED)
                c.prefs.edit().remove("due").remove("path").remove("appBreak").apply()
            runCatching { c.startWatch() }
                .onFailure {
                    Journal.add(c, Kind.ERROR, "Start denied · ${it.javaClass.simpleName}")
                }
        }
    }
}

class WatchService : Service() {
    override fun getResources(): android.content.res.Resources =
        Tongue.resources(baseContext, super.getResources())

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        last = ""
        queue()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val cm by lazy { getSystemService(ConnectivityManager::class.java)!! }
    private val alarm by lazy { getSystemService(AlarmManager::class.java)!! }
    private val wake by lazy {
        PendingIntent.getForegroundService(
            this,
            1,
            Intent(this, WatchService::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }
    private val notify by lazy { getSystemService(NotificationManager::class.java)!! }
    private val update = Runnable { refresh() }
    private var scheduled = 0L
    private var last = ""
    private var lastNetwork = ""
    private var lastRequest = 0L
    private val tailUid by lazy {
        try {
            packageManager.getApplicationInfo("com.tailscale.ipn", 0).uid
        } catch (_: PackageManager.NameNotFoundException) {
            -2
        }
    }
    private val guard by lazy { Guard(this, handler) { refresh(it) } }
    private val callback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) = queue()

            override fun onLost(n: Network) = queue()

            override fun onLinkPropertiesChanged(n: Network, p: LinkProperties) = queue()

            override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) = queue()
        }

    private fun queue() {
        handler.removeCallbacks(update)
        handler.postDelayed(update, 250)
    }

    override fun onBind(i: Intent): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Journal.add(this, Kind.APP, getString(R.string.label_monitor_started))
        notify.createNotificationChannel(
            NotificationChannel(
                "dns",
                getString(R.string.label_dns_switching),
                NotificationManager.IMPORTANCE_LOW,
            )
        )
        startForeground(1, notice(getString(R.string.label_checking_network)))
        cm.registerDefaultNetworkCallback(callback, handler)
        guard.start()
    }

    private fun action(name: String) =
        PendingIntent.getForegroundService(
            this,
            2,
            Intent(this, WatchService::class.java).setAction(name),
            PendingIntent.FLAG_IMMUTABLE,
        )

    private fun notice(msg: String) =
        Notification.Builder(this, "dns")
            .setSmallIcon(R.drawable.notice)
            .setContentTitle(getString(R.string.label_dns_harbor))
            .setContentText(msg)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .apply {
                val due = prefs.getLong("due", 0)
                if (
                    due > SystemClock.elapsedRealtime() &&
                        prefs.getBoolean("auto", true) &&
                        prefs.getString("path", "") in listOf("PRIVATE", "HOME")
                ) {
                    setWhen(System.currentTimeMillis() + due - SystemClock.elapsedRealtime())
                    setUsesChronometer(true)
                    setChronometerCountDown(true)
                    addAction(
                        Notification.Action.Builder(
                                null as android.graphics.drawable.Icon?,
                                getString(R.string.label_connect_now),
                                action("now"),
                            )
                            .build()
                    )
                    addAction(
                        Notification.Action.Builder(
                                null as android.graphics.drawable.Icon?,
                                getString(R.string.label_delay_5_min),
                                action("later"),
                            )
                            .build()
                    )
                }
            }
            .build()

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (!i?.action.isNullOrEmpty()) Journal.add(this, Kind.APP, "Command · ${i.action}")
        if (!prefs.getBoolean("enabled", false)) {
            runCatching { restore() }
                .onFailure {
                    Journal.add(this, Kind.ERROR, "DNS restore failed · ${it.javaClass.simpleName}")
                    prefs.edit().putBoolean("restoreFailed", true).apply()
                }
            val edit = prefs.edit()
            listOf("due", "state", "path", "routeSince", "appBreak", "strikes")
                .forEach(edit::remove)
            edit.apply()
            HarborWidget.refresh(this)
            stopSelf()
            return START_NOT_STICKY
        }
        when (i?.action) {
            "now" -> prefs.edit().putLong("due", SystemClock.elapsedRealtime()).apply()
            "later" ->
                prefs
                    .edit()
                    .putLong(
                        "due",
                        postpone(prefs.getLong("due", 0), SystemClock.elapsedRealtime()),
                    )
                    .apply()
            "reset" -> prefs.edit().remove("due").apply()
            "break",
            "connect",
            "disconnect" -> prefs.edit().remove("strikes").apply()
        }
        refresh(i?.action.orEmpty())
        guard.reload()
        return START_STICKY
    }

    private fun setting(k: String) = Global.getString(contentResolver, k)

    private fun write(k: String, v: String?) {
        if (setting(k) != v) {
            check(Global.putString(contentResolver, k, v))
            val mode =
                when (v) {
                    "off" -> "off"
                    "hostname" -> "custom"
                    else -> "automatic"
                }
            Journal.add(
                this,
                Kind.DNS,
                if (k == "private_dns_mode") "DNS mode · $mode"
                else getString(R.string.label_server_setting_updated),
            )
        }
    }

    private fun restore() {
        if (!prefs.contains("original")) return
        if (
            setting("private_dns_specifier") ==
                prefs.getString("applied", prefs.getString("host", ""))
        ) {
            write("private_dns_mode", prefs.getString("original", "off"))
            write("private_dns_specifier", prefs.getString("oldHost", null))
        }
        prefs
            .edit()
            .remove("restoreFailed")
            .remove("original")
            .remove("oldHost")
            .remove("applied")
            .apply()
    }

    private fun applyDns(privateMode: Boolean, selected: String) {
        if (!privateMode) {
            restore()
            return
        }
        // Write the rollback record durably before changing either global setting.
        if (!prefs.contains("original"))
            check(
                prefs
                    .edit()
                    .putString("original", setting("private_dns_mode") ?: "off")
                    .putString("oldHost", setting("private_dns_specifier"))
                    .commit()
            )
        val host = requireNotNull(normalizeHost(selected))
        write("private_dns_specifier", host)
        if (prefs.getString("applied", null) != host)
            prefs.edit().putString("applied", host).apply()
        write("private_dns_mode", "hostname")
    }

    private fun refresh(command: String = "") {
        if (!prefs.getBoolean("enabled", false)) return
        val net = cm.activeNetwork
        val caps = cm.getNetworkCapabilities(net)
        val lp = cm.getLinkProperties(net)
        val vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val dns = lp?.dnsServers.orEmpty().map { it.hostAddress }
        val tail = isTail(dns, caps?.ownerUid == tailUid)
        val wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val selected =
            profileHost(
                prefs.getString("host", "").orEmpty(),
                prefs.getString("wifiHost", null),
                wifi,
            )
        val home = matchesHome(wifi, prefs.getString("home", "").orEmpty(), dns)
        val path = route(vpn, tail, net != null, home)
        val now = SystemClock.elapsedRealtime()
        val transport =
            when {
                vpn -> "VPN"
                wifi -> "Wi-Fi"
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Cellular"
                net == null -> getString(R.string.label_offline)
                else -> getString(R.string.label_other)
            }
        val summary =
            "$transport · ${path.name} · DNS=${dns.size} TLS=${lp?.isPrivateDnsActive==true} validated=${caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true} portal=${caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)==true} metered=${caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)==false} MTU=${lp?.mtu?:0}"
        if (lastNetwork != summary) {
            lastNetwork = summary
            Journal.add(this, Kind.NETWORK, summary)
        }
        if (path == Route.TAIL && lastRequest > 0) {
            Journal.add(this, Kind.VPN, "Reconnected · ${now-lastRequest} ms")
            lastRequest = 0
        }
        val previous = prefs.getString("path", null)
        val oldHold = prefs.getBoolean("stayOff", false)
        val hold = keepDisconnected(oldHold, previous, path, command)
        if (hold != oldHold || command == "disconnect") {
            // Persist the decision before asking another process to disconnect.
            if (!prefs.edit().putBoolean("stayOff", hold).remove("due").commit()) return
            alarm.cancel(wake)
            handler.removeCallbacks(update)
            lastRequest = 0L
            if (hold) Journal.add(this, Kind.VPN, "Stay disconnected")
        }
        val oldApp = prefs.getBoolean("appBreak", false)
        val app = appBreak(oldApp, hold, previous, path, command)
        if (oldApp && !app && path == Route.TAIL && guard.front) guard.dismissed = true
        if (app != oldApp) prefs.edit().putBoolean("appBreak", app).apply()
        val appOpen = app && guard.front
        // An app break always ends with a reconnect, even when timed reconnection is off.
        val auto = !hold && !appOpen && (prefs.getBoolean("auto", true) || app)
        val wasStuck =
            command == "stuck" && canPause(path.name, true, auto, canChangeDns(this), tailUid >= 0)
        if (wasStuck) prefs.edit().putInt("strikes", prefs.getInt("strikes", 0) + 1).apply()
        val minutes = pauseMinutes(prefs.getInt("minutes", 5), prefs.getInt("strikes", 0))
        val planned =
            if (command == "appgone" && app) now + APP_RETURN_MS else prefs.getLong("due", 0)
        var due = deadline(path, auto, planned, now, minutes)
        val manualConnect = command == "connect" && path in listOf(Route.PRIVATE, Route.HOME)
        if (
            command in listOf("break", "disconnect", "stuck", "appbreak") &&
                canPause(
                    path.name,
                    true,
                    auto || command == "disconnect" || appOpen,
                    canChangeDns(this),
                    tailUid >= 0,
                )
        ) {
            runCatching {
                    sendBroadcast(
                        Intent("com.tailscale.ipn.DISCONNECT_VPN")
                            .setClassName("com.tailscale.ipn", "com.tailscale.ipn.IPNReceiver")
                    )
                    if (command == "break")
                        Journal.add(this, Kind.VPN, "Break requested · $minutes min")
                    if (command == "appbreak") Journal.add(this, Kind.VPN, "App break")
                    if (command == "stuck") {
                        Journal.add(this, Kind.VPN, "Tunnel stalled · $minutes min")
                        guard.announceStuck(minutes)
                    }
                }
                .onFailure {
                    Journal.add(this, Kind.ERROR, "Break failed · ${it.javaClass.simpleName}")
                }
        }
        var state =
            when (path) {
                Route.TAIL -> getString(R.string.label_tailscale_connected)
                Route.OTHER -> getString(R.string.label_another_vpn_is_active_alt)
                Route.HOME -> getString(R.string.label_trusted_network)
                Route.OFFLINE -> getString(R.string.label_waiting_for_network)
                Route.PRIVATE ->
                    if (
                        lp?.privateDnsServerName == selected &&
                            lp.isPrivateDnsActive &&
                            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ==
                                true
                    )
                        getString(R.string.label_private_dns_active)
                    else getString(R.string.label_connecting_to_private_dns)
            }
        if (command == "appgone" && app) Journal.add(this, Kind.VPN, "App closed")
        var health =
            if (path != Route.PRIVATE || state == getString(R.string.label_private_dns_active))
                Health.OK
            else Health.WAITING
        try {
            if (path != Route.OFFLINE) applyDns(path == Route.PRIVATE, selected)
        } catch (e: RuntimeException) {
            health = Health.FAILED
            state = getString(R.string.label_dns_change_failed)
            Journal.add(this, Kind.ERROR, "DNS · ${e.javaClass.simpleName}")
        }
        if (tailUid < 0 && path != Route.OTHER) {
            due = 0L
            state = getString(R.string.label_tailscale_is_not_installed)
        } else if (manualConnect || (due > 0 && now >= due && path != Route.OFFLINE)) {
            val intent =
                Intent("com.tailscale.ipn.CONNECT_VPN")
                    .setClassName("com.tailscale.ipn", "com.tailscale.ipn.IPNReceiver")
            try {
                sendBroadcast(intent)
                lastRequest = now
                Journal.add(
                    this,
                    Kind.VPN,
                    "Connect requested · delay=${if(due>0) (now-due).coerceAtLeast(0) else 0} ms",
                )
                state = getString(R.string.label_connecting_to_tailscale)
            } catch (e: SecurityException) {
                state = getString(R.string.label_tailscale_permission_required)
            }
            due = if (auto) now + delayMs(minutes) else 0
        }
        if (prefs.getString("state", "") != state) {
            Journal.add(
                this,
                when {
                    state in
                        listOf(
                            getString(R.string.label_tailscale_permission_required),
                            getString(R.string.label_tailscale_is_not_installed),
                            getString(R.string.label_dns_change_failed),
                        ) -> Kind.ERROR
                    vpn -> Kind.VPN
                    else -> Kind.DNS
                },
                state,
            )
        }
        val changed = prefs.getString("path", null) != path.name
        if (changed) prefs.edit().putLong("routeSince", now).apply()
        prefs
            .edit()
            .putString("state", state)
            .putString("path", path.name)
            .putLong("due", due)
            .apply()
        if (scheduled != due || (hold && oldHold.not())) {
            alarm.cancel(wake)
            scheduled = due
            Journal.add(
                this,
                Kind.TIMER,
                if (due > now)
                    "Reconnect · ${remainingSeconds(due,now)} s · exact=${alarm.canScheduleExactAlarms()}"
                else getString(R.string.label_timer_stopped),
            )
            if (due > now) {
                try {
                    if (alarm.canScheduleExactAlarms())
                        alarm.setExactAndAllowWhileIdle(
                            AlarmManager.ELAPSED_REALTIME_WAKEUP,
                            due,
                            wake,
                        )
                    else alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, due, wake)
                } catch (_: SecurityException) {
                    alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, due, wake)
                }
            }
        }
        handler.removeCallbacks(update)
        if (due > now) handler.postDelayed(update, due - now)
        if (manualConnect && !auto) handler.postDelayed(update, 4000)
        if ("$state:$due:$hold:$appOpen" != last) {
            last = "$state:$due:$hold:$appOpen"
            val manualOff = hold && path in listOf(Route.PRIVATE, Route.HOME)
            notify.notify(
                1,
                notice(
                    when {
                        manualOff -> getString(R.string.off_notice, state)
                        appOpen && path != Route.TAIL -> getString(R.string.app_break_hint)
                        else -> state
                    }
                ),
            )
        }
        guard.changed(path, health, selected)
        HarborWidget.refresh(this)
    }

    override fun onDestroy() {
        Journal.add(this, Kind.APP, getString(R.string.label_monitor_stopped))
        guard.stop()
        cm.unregisterNetworkCallback(callback)
        handler.removeCallbacksAndMessages(null)
        alarm.cancel(wake)
        super.onDestroy()
    }
}
