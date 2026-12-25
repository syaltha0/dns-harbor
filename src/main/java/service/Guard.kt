package app.dnsnobeti

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.*
import android.net.*
import android.os.*

private const val TUNNEL_INTERVAL = 30_000L
private const val TUNNEL_RETRY = 3_000L

/** A fresh tunnel needs a moment before its resolver answers. */
private const val TUNNEL_SETTLE = 8_000L
private const val APP_INTERVAL = 2_500L
private const val DNS_GRACE = 45_000L
private const val CHECK_INTERVAL = 600_000L

/**
 * A relayed tunnel can take this long before its first answer. Restarting it earlier only starts
 * over.
 */
private const val TUNNEL_PATIENCE = 30_000L

fun Context.usageAllowed(): Boolean =
    getSystemService(AppOpsManager::class.java)!!.unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        Process.myUid(),
        packageName,
    ) == AppOpsManager.MODE_ALLOWED

/** Wi-Fi networks where Tailscale should stay off. */
fun Context.wifiOff(): Set<String> = prefs.getStringSet("wifiOff", emptySet()).orEmpty()

/** The current name stays in memory and never reaches the log. */
object WifiNow {
    @Volatile var name: String? = null
}

fun Context.breakApps(): Set<String> = prefs.getStringSet("breakApps", emptySet()).orEmpty()

/**
 * Watches for a stalled tunnel, missing protection and selected foreground apps. All methods run on
 * the main thread. Periodic work stops while the screen is off.
 */
internal class Guard(
    private val c: Context,
    private val handler: Handler,
    private val remind: () -> Unit,
    private val command: (String) -> Unit,
) {
    private val cm = c.getSystemService(ConnectivityManager::class.java)!!
    private val power = c.getSystemService(PowerManager::class.java)!!
    private val usage = c.getSystemService(UsageStatsManager::class.java)!!
    private val notify = c.getSystemService(NotificationManager::class.java)!!

    /** Physical networks and whether Android has validated them. */
    private val links = mutableMapOf<Network, Boolean>()
    private var route: Route? = null
    private var health = Health.OK
    private var epoch = 0
    private var dnsFailures = 0
    private var routeFailures = 0
    private var looks = 0
    private var tunnelSince = 0L
    private var answered = false
    private val restarts = mutableListOf<Long>()
    /** Last completed check for each route and DNS server. */
    private val checked = mutableMapOf<String, Long>()
    private var server = ""
    private var lastEvents = 0L
    private var top = ""

    var front = false
        private set

    /** The user reconnected while a selected app was open. Respect that until the app closes. */
    var dismissed = false

    /** On a network from [wifiOff]. */
    var calm = false
        private set

    /** The user reconnected on such a network. Respect that until it is left. */
    var calmDismissed = false
    private val names = mutableMapOf<Network, String>()
    private var naming = false

    private val tunnelTask = Runnable { probeTunnel() }
    private val appTask = Runnable { pollApps() }
    private val healthTask = Runnable { alertHealth() }
    private val checkTask = Runnable { checkProtection() }

    private lateinit var linkCallback: ConnectivityManager.NetworkCallback

    private fun links(named: Boolean) =
        object : ConnectivityManager.NetworkCallback(if (named) FLAG_INCLUDE_LOCATION_INFO else 0) {
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
                val valid = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                // Tailscale most often loses its resolver when the network below it changes.
                if (links.put(n, valid) != valid && valid) lookSoon()
                if (!named) return
                val name = wifiName((caps.transportInfo as? android.net.wifi.WifiInfo)?.ssid)
                if (name == names[n]) return
                if (name == null) names.remove(n) else names[n] = name
                judgeWifi(true)
            }

            override fun onLost(n: Network) {
                links.remove(n)
                if (names.remove(n) != null) judgeWifi(false)
            }
        }

    private val screenReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, i: Intent) {
                if (i.action == Intent.ACTION_SCREEN_OFF) {
                    handler.removeCallbacks(tunnelTask)
                    handler.removeCallbacks(appTask)
                    setFront(false)
                } else reload()
            }
        }

    fun start() {
        notify.createNotificationChannel(
            NotificationChannel(
                "alerts",
                c.getString(R.string.alert_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        )
        watchLinks()
        c.registerReceiver(
            screenReceiver,
            IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) },
        )
    }

    fun stop() {
        epoch++
        cm.unregisterNetworkCallback(linkCallback)
        c.unregisterReceiver(screenReceiver)
        listOf(tunnelTask, appTask, healthTask, checkTask).forEach(handler::removeCallbacks)
        listOf(2, 3, 4).forEach(notify::cancel)
    }

    /** Names are requested only for Wi-Fi rules, because Android counts that as location use. */
    private fun wantNames() =
        c.prefs.getBoolean("wifiRules", false) &&
            c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun watchLinks() {
        naming = wantNames()
        linkCallback = links(naming)
        // A NetworkRequest excludes VPNs by default.
        cm.registerNetworkCallback(
            NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build(),
            linkCallback,
            handler,
        )
    }

    private fun judgeWifi(joined: Boolean) {
        val name = names.values.firstOrNull()
        val moved = name != WifiNow.name
        WifiNow.name = name
        val on = c.prefs.getBoolean("wifiRules", false)
        val known = on && name != null && name in c.wifiOff()
        if (known != calm) {
            calm = known
            if (!known) calmDismissed = false
            command(if (known) "wifibreak" else "wifigone")
        } else if (on && joined && moved && name != null && !known && route != Route.TAIL)
            if (c.prefs.getBoolean("wifiOn", false)) command("wifijoin")
    }

    /** Pick up changed preferences and restart the screen-on work. */
    fun reload() {
        if (wantNames() != naming) {
            cm.unregisterNetworkCallback(linkCallback)
            links.clear()
            names.clear()
            watchLinks()
        }
        judgeWifi(false)
        if (!power.isInteractive) return
        handler.removeCallbacks(appTask)
        handler.post(appTask)
        lookSoon()
        if (!c.prefs.getBoolean("leakAlert", true)) {
            notify.cancel(2)
            notify.cancel(3)
        }
    }

    fun changed(next: Route, now: Health, host: String) {
        val used = if (next == Route.PRIVATE) host else ""
        val moved = next != route || used != server
        if (!moved && now == health) return
        route = next
        server = used
        health = now
        if (moved) {
            epoch++
            dnsFailures = 0
            routeFailures = 0
            handler.removeCallbacks(tunnelTask)
            if (next == Route.TAIL) {
                tunnelSince = SystemClock.elapsedRealtime()
                answered = false
                notify.cancel(4)
                handler.postDelayed(tunnelTask, TUNNEL_SETTLE)
                if (front && !dismissed) handler.post { command("appbreak") }
                if (calm && !calmDismissed) handler.post { command("wifibreak") }
            }
        }
        handler.removeCallbacks(healthTask)
        handler.removeCallbacks(checkTask)
        when (now) {
            Health.OK -> {
                notify.cancel(2)
                if (next != Route.OFFLINE) handler.postDelayed(checkTask, 8_000)
            }
            Health.WAITING -> handler.postDelayed(healthTask, DNS_GRACE)
            Health.FAILED -> alertHealth()
        }
    }

    private fun alert(id: Int, title: Int, body: String) {
        val open =
            PendingIntent.getActivity(
                c,
                4,
                Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        notify.notify(
            id,
            Notification.Builder(c, "alerts")
                .setSmallIcon(R.drawable.notice)
                .setContentTitle(c.getString(title))
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build(),
        )
    }

    private fun alertHealth() {
        if (health == Health.OK) return
        val failed = health == Health.FAILED
        Journal.add(
            c,
            Kind.ERROR,
            if (failed) "Protection off · write failed" else "Protection off · no answer",
        )
        if (!c.prefs.getBoolean("leakAlert", true)) return
        alert(
            2,
            if (failed) R.string.alert_off else R.string.alert_wait,
            c.getString(if (failed) R.string.alert_off_body else R.string.alert_wait_body),
        )
    }

    private fun checkProtection() {
        val current = "$route $server"
        val now = SystemClock.elapsedRealtime()
        if (!c.prefs.getBoolean("leakAlert", true)) return
        // The owner turned private DNS off, so open addresses are no news.
        if (route == Route.PRIVATE && server.isEmpty()) return
        if (now - (checked[current] ?: -CHECK_INTERVAL) < CHECK_INTERVAL) return
        val token = epoch
        Probe.protection(c) { results ->
            // A route change during the check makes the answers ambiguous.
            if (token != epoch) return@protection
            if (results.values.none { it == Verdict.UNKNOWN }) checked[current] = now
            val leaks = results.filterValues { it == Verdict.LEAK }.keys
            if (leaks.isEmpty()) {
                notify.cancel(3)
            } else {
                val p = c.prefs
                val seen = p.getStringSet("leakSeen", emptySet()).orEmpty()
                val wall = System.currentTimeMillis()
                if (shouldTellLeak(leaks, seen, p.getLong("leakToldAt", 0), wall)) {
                    p.edit()
                        .putStringSet("leakSeen", seen + leaks)
                        .putLong("leakToldAt", wall)
                        .apply()
                    val device = p.getString("guardCause", null) == LeakCause.DEVICE.name
                    alert(
                        3,
                        R.string.alert_leak,
                        if (device) c.getString(R.string.alert_leak_device)
                        else c.getString(R.string.alert_leak_body, leaks.size, results.size),
                    )
                }
            }
        }
    }

    /** Look at the tunnel within seconds instead of waiting for the next turn. */
    private fun lookSoon() {
        if (route != Route.TAIL || !power.isInteractive) return
        handler.removeCallbacks(tunnelTask)
        handler.postDelayed(tunnelTask, TUNNEL_RETRY)
    }

    private fun probeTunnel() {
        handler.removeCallbacks(tunnelTask)
        if (route != Route.TAIL || !c.prefs.getBoolean("autoBreak", true) || !power.isInteractive)
            return
        // Restarting cannot help when the phone itself has no working connection.
        if (links.values.none { it }) {
            dnsFailures = 0
            routeFailures = 0
            handler.postDelayed(tunnelTask, TUNNEL_INTERVAL)
            return
        }
        val token = epoch
        // Opening a connection costs more than a lookup, so do it every fourth time.
        val deep = looks++ % 4 == 0 || routeFailures > 0
        Probe.tunnel(c, deep) { found ->
            if (token != epoch) return@tunnel
            when (found) {
                Reach.OK -> {
                    answered = true
                    dnsFailures = 0
                    if (deep) routeFailures = 0
                    if (c.prefs.contains("strikes")) c.prefs.edit().remove("strikes").apply()
                }
                Reach.DNS -> {
                    // Rule out a stale setting in Android before blaming the tunnel.
                    if (dnsFailures++ == 0) remind()
                }
                Reach.ROUTE -> routeFailures++
                Reach.LOCAL -> {}
            }
            val early = SystemClock.elapsedRealtime() - tunnelSince < TUNNEL_PATIENCE
            val broken = (answered || !early) && (dnsFailures >= 2 || routeFailures >= 3)
            val again = !broken && (found == Reach.DNS || found == Reach.ROUTE)
            handler.removeCallbacks(tunnelTask)
            handler.postDelayed(tunnelTask, if (again) TUNNEL_RETRY else TUNNEL_INTERVAL)
            if (broken) {
                dnsFailures = 0
                routeFailures = 0
                if (links.values.any { it }) repair()
            }
        }
    }

    private fun repair() {
        val now = SystemClock.elapsedRealtime()
        restarts.removeAll { now - it > 600_000L }
        if (shouldRestart(restarts, now)) {
            restarts.add(now)
            command("restart")
        } else if (c.prefs.getBoolean("auto", true)) command("stuck")
    }

    fun announceStuck(minutes: Int) =
        alert(4, R.string.stuck_title, c.getString(R.string.stuck_body, minutes))

    private fun setFront(value: Boolean) {
        if (front == value) return
        front = value
        if (!value) dismissed = false
        command(if (value) "appbreak" else "appgone")
    }

    private fun pollApps() {
        handler.removeCallbacks(appTask)
        val chosen = c.breakApps()
        if (chosen.isEmpty() || !c.usageAllowed()) {
            setFront(false)
            return
        }
        if (!power.isInteractive) return
        val now = System.currentTimeMillis()
        // Overlap the previous window because Android may publish events late.
        val from = if (lastEvents == 0L) now - 6 * 3_600_000L else lastEvents - 5_000L
        lastEvents = now
        val events = usage.queryEvents(from, now)
        val event = UsageEvents.Event()
        while (events?.getNextEvent(event) == true) {
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) top = event.packageName
        }
        setFront(top in chosen)
        handler.postDelayed(appTask, APP_INTERVAL)
    }
}
