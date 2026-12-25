package app.dnsnobeti

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.net.ConnectivityManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock

fun Context.startWatch() = startForegroundService(Intent(this, WatchService::class.java))

/** When to repeat the DNS setting after Tailscale connects. See [PrivateDns.remind]. */
private val REMINDERS = longArrayOf(1_000, 3_000, 8_000)

/** How long to wait for private DNS before Android is asked to try again. */
private const val RETRY_AFTER = 10_000L

/** Commands that ask Tailscale to disconnect. */
private val breakCommands =
    setOf("break", "disconnect", "stuck", "appbreak", "wifibreak", "restart")

/**
 * Follows the active network, applies the matching DNS setting and ends breaks on time. Every event
 * leads to one [refresh], which reads the network again and decides from scratch.
 */
class WatchService : Service() {
    companion object {
        /** False in a fresh process, which is how [Keeper] notices that the system ended it. */
        @Volatile
        var alive = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private val cm by lazy { getSystemService(ConnectivityManager::class.java)!! }
    private val dns by lazy { PrivateDns(this) }
    private val notice by lazy { StatusNotice(this) }
    private val timer by lazy { ReturnTimer(this) }
    private val guard by lazy { Guard(this, handler, { dns.remind() }) { refresh(it) } }
    private val watch = NetworkWatch { queue() }
    private val update = Runnable { refresh() }
    private val remindTask = Runnable {
        if (prefs.getString("path", "") == Route.TAIL.name) dns.remind()
    }

    /** What the notification and the widget show, so they are only redrawn after a change. */
    private var shown = ""
    private var lastNetwork = ""
    private var lastRequest = 0L
    private var settled = false

    private var spare = Spare.MAIN
    private var spareAt = 0L
    private var badSince = 0L
    private var serverInUse = ""
    private val spareTask = Runnable { refresh() }
    private val returnTask = Runnable { tryMainServer() }
    private var retrying = false
    private val retryTask =
        object : Runnable {
            override fun run() {
                dns.remind()
                handler.postDelayed(this, 3 * RETRY_AFTER)
            }
        }

    override fun getResources(): Resources = Tongue.resources(baseContext, super.getResources())

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        shown = ""
        queue()
    }

    private fun queue() {
        handler.removeCallbacks(update)
        handler.postDelayed(update, 250)
    }

    override fun onBind(i: Intent): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Journal.add(this, Kind.APP, "Monitor started")
        forgetEarlierBoot()
        upgradeSettings(this)
        notice.createChannel()
        startForeground(StatusNotice.ID, notice.build(getString(R.string.label_checking_network)))
        cm.registerDefaultNetworkCallback(watch, handler)
        guard.start()
        alive = true
        Keeper.noteFirstBoot(this)
        Keeper.schedule(this)
        Keeper.clearNotice(this)
    }

    /** The boot broadcast may never arrive, so look for a restart here too. */
    private fun forgetEarlierBoot() {
        val boot = Keeper.bootCount(this)
        if (prefs.getInt("timerBoot", boot) != boot) prefs.edit().forgetSession().commit()
        prefs.edit().putInt("timerBoot", boot).apply()
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val command = i?.action.orEmpty()
        if (command.isNotEmpty()) Journal.add(this, Kind.APP, "Command · $command")
        if (!prefs.getBoolean("enabled", false)) {
            shutDown()
            return START_NOT_STICKY
        }
        val now = SystemClock.elapsedRealtime()
        when (command) {
            "now" -> prefs.edit().putLong("due", now).apply()
            "later" -> prefs.edit().putLong("due", postpone(prefs.getLong("due", 0), now)).apply()
            "reset" -> prefs.edit().remove("due").apply()
            "visit" -> prefs.edit().remove("strikes").remove("bounce").apply()
            "break",
            "connect",
            "disconnect" -> {
                val once = i?.getIntExtra("minutes", 0) ?: 0
                val edit = prefs.edit().remove("strikes").remove("bounce")
                if (once in 1..120) edit.putInt("once", once) else edit.remove("once")
                edit.apply()
            }
        }
        refresh(command, i?.getIntExtra("minutes", 0) ?: 0)
        guard.reload()
        return START_STICKY
    }

    private fun shutDown() {
        runCatching { dns.restore() }
            .onFailure {
                Journal.add(this, Kind.ERROR, "DNS restore failed · ${it.javaClass.simpleName}")
                prefs.edit().putBoolean("restoreFailed", true).apply()
            }
        prefs.edit().forgetSession().remove("state").remove("strikes").apply()
        HarborWidget.refresh(this)
        Keeper.cancel(this)
        stopSelf()
    }

    override fun onDestroy() {
        alive = false
        Journal.add(this, Kind.APP, "Monitor stopped")
        guard.stop()
        cm.unregisterNetworkCallback(watch)
        handler.removeCallbacksAndMessages(null)
        timer.cancel()
        super.onDestroy()
    }

    // region Main and backup server

    private fun mainHost(wifi: Boolean) =
        profileHost(prefs.getString("host", "").orEmpty(), prefs.getString("wifiHost", null), wifi)

    private fun backupHost() = normalizeHost(prefs.getString("spareHost", "").orEmpty())

    /** Checks the main server without leaving the backup, so apps keep their connection. */
    private fun tryMainServer() {
        handler.removeCallbacks(returnTask)
        if (spare != Spare.BACKUP) return
        val private = prefs.getString("path", "") == Route.PRIVATE.name
        Probe.tls(mainHost(private && readNetwork().wifi)) { ok ->
            if (spare != Spare.BACKUP) return@tls
            if (ok) {
                spare = Spare.MAIN
                Journal.add(this, Kind.DNS, "Main server restored")
                refresh()
            } else handler.postDelayed(returnTask, SPARE_RETRY)
        }
    }

    /** Decides between the main and the backup server after the health of this pass is known. */
    private fun considerSpare(health: Health, host: String, now: Long) {
        val waiting = health == Health.WAITING
        handler.removeCallbacks(spareTask)
        if (host != serverInUse) {
            serverInUse = host
            badSince = 0L
        }
        if (!waiting) badSince = 0L else if (badSince == 0L) badSince = now
        val available = backupHost() != null
        val waited = if (badSince == 0L) 0L else now - badSince
        val next = nextSpare(spare, health == Health.OK, waited, available)
        if (next != spare) {
            spare = next
            spareAt = now
            badSince = if (waiting) now else 0L
            handler.removeCallbacks(returnTask)
            when (next) {
                Spare.BACKUP -> {
                    Journal.add(this, Kind.DNS, "Backup server in use")
                    handler.postDelayed(returnTask, SPARE_RETRY)
                }
                Spare.NEITHER -> Journal.add(this, Kind.ERROR, "Both DNS servers failed")
                Spare.MAIN -> {}
            }
            handler.post(spareTask)
        } else if (waiting && available) handler.postDelayed(spareTask, spareDelay(spare, waited))
    }

    // endregion

    private fun readNetwork(): NetworkState {
        val net = cm.activeNetwork
        return NetworkState(
            net != null,
            cm.getNetworkCapabilities(net),
            cm.getLinkProperties(net),
            Tailscale.uid(this),
        )
    }

    private fun refresh(request: String = "", minutes: Int = 0) {
        if (!prefs.getBoolean("enabled", false)) return
        val now = SystemClock.elapsedRealtime()
        val visit = visitEnd(prefs.getLong("visitEnd", 0), request, minutes, now)
        val over = visit in 1..now
        prefs.edit().putLong("visitEnd", if (over) 0L else visit).apply()
        if (request == "visit") Journal.add(this, Kind.VPN, "Timed connection · $minutes min")
        // The end of a timed connection is the same as turning Tailscale off by hand.
        val command = if (over) "disconnect" else if (request == "visit") "connect" else request
        val net = readNetwork()
        val installed = net.hasTailscale
        if (spare != Spare.MAIN && now - spareAt > SPARE_MEMORY && net.vpn) spare = Spare.MAIN
        val main = mainHost(net.wifi)
        val server = backupHost()?.takeIf { spare == Spare.BACKUP } ?: main
        val home = matchesHome(net.wifi, prefs.getString("home", "").orEmpty(), net.servers)
        val path = route(net.vpn, net.tail, net.online, home)
        val previous = prefs.getString("path", null)
        noteNetwork(net, path, now)

        val wasHeld = prefs.getBoolean("stayOff", false)
        val held = keepDisconnected(wasHeld, previous, path, command)
        if ((held != wasHeld || command == "disconnect") && !saveHold(held)) return

        val plan = planBreak(command, path, previous, held, installed, now)
        val pausable =
            canPause(
                path.name,
                true,
                plan.auto || command == "disconnect" || plan.inApp || plan.onWifi || plan.bounce,
                canChangeDns(this),
                installed,
            )
        if (command in breakCommands && pausable) disconnect(command, plan.minutes)
        if (command == "appgone" && plan.app) Journal.add(this, Kind.VPN, "App closed")

        val wasPlain = prefs.getBoolean("plainDns", false)
        val plain = plainDns(wasPlain, previous, path, command)
        if (plain != wasPlain) prefs.edit().putBoolean("plainDns", plain).apply()
        val private = path == Route.PRIVATE && !plain

        val answered = net.answers(server)
        var status =
            if (path == Route.PRIVATE && plain) Status.PLAIN
            else describe(path, answered, server == main)
        var health = if (!private || answered) Health.OK else Health.WAITING
        try {
            when (path) {
                Route.PRIVATE -> if (plain) dns.turnOff() else dns.use(server)
                Route.TAIL -> dns.restoreForTunnel(net.fullTunnel)
                Route.OFFLINE -> {}
                else -> dns.restore()
            }
        } catch (e: RuntimeException) {
            health = Health.FAILED
            status = Status.DNS_FAILED
            Journal.add(this, Kind.ERROR, "DNS · ${e.javaClass.simpleName}")
        }

        var due = plan.due
        val connect = plan.connect || due > 0 && now >= due && path != Route.OFFLINE
        if (!installed && path != Route.OTHER) {
            due = 0L
            status = Status.NOT_INSTALLED
        } else if (connect) {
            status = reconnect(due, now)
            due =
                when {
                    plan.bounce -> now + RESTART_RETRY
                    plan.auto -> now + delayMs(plan.minutes)
                    else -> 0
                }
            // One quick retry, then the normal delay.
            if (plan.bounce && prefs.getBoolean("auto", true)) prefs.edit().remove("bounce").apply()
        }
        // A new process may have missed the moment when Tailscale connected.
        if (path == Route.TAIL && (previous != Route.TAIL.name || !settled)) {
            handler.removeCallbacks(remindTask)
            for (delay in REMINDERS) handler.postDelayed(remindTask, delay)
        }
        settled = true
        save(status, path, previous, due, now, net.vpn)

        val end = prefs.getLong("visitEnd", 0)
        timer.set(due, end, now, held && !wasHeld)
        handler.removeCallbacks(update)
        val next = listOf(due, end).filter { it > now }.minOrNull()
        if (next != null) handler.postDelayed(update, next - now)
        if (plan.connect && !plan.auto) handler.postDelayed(update, 4_000)
        show(status, path, due, held, plan)
        if (retrying != (health == Health.WAITING)) {
            retrying = !retrying
            handler.removeCallbacks(retryTask)
            if (retrying) handler.postDelayed(retryTask, RETRY_AFTER)
        }
        guard.changed(path, health, if (plain) "" else server)
        if (private) considerSpare(health, server, now)
        else {
            handler.removeCallbacks(spareTask)
            badSince = 0L
        }
    }

    private fun noteNetwork(net: NetworkState, path: Route, now: Long) {
        val transport =
            when {
                net.vpn -> "VPN"
                net.wifi -> "Wi-Fi"
                net.cellular -> "Cellular"
                !net.online -> "Offline"
                else -> "Other"
            }
        val summary = net.summary(transport, path)
        if (lastNetwork != summary) {
            lastNetwork = summary
            Journal.add(this, Kind.NETWORK, summary)
        }
        if (path == Route.TAIL && lastRequest > 0) {
            Journal.add(this, Kind.VPN, "Reconnected · ${now - lastRequest} ms")
            lastRequest = 0
        }
    }

    /** Persists the decision before another process is asked to disconnect. */
    private fun saveHold(held: Boolean): Boolean {
        if (!prefs.edit().putBoolean("stayOff", held).remove("due").commit()) return false
        timer.cancel()
        handler.removeCallbacks(update)
        lastRequest = 0L
        if (held) Journal.add(this, Kind.VPN, "Stay disconnected")
        return true
    }

    /** What the current break, if any, still needs. */
    private class Plan(
        /** A chosen app or Wi-Fi network caused the break. */
        val app: Boolean,
        /** That app is open, or that network is connected, right now. */
        val inApp: Boolean,
        val onWifi: Boolean,
        /** A repair turns the tunnel off and on. It returns even without timed reconnection. */
        val bounce: Boolean,
        val auto: Boolean,
        val minutes: Int,
        val due: Long,
        /** Connect now, without waiting for the timer. */
        val connect: Boolean,
    )

    private fun planBreak(
        command: String,
        path: Route,
        previous: String?,
        held: Boolean,
        installed: Boolean,
        now: Long,
    ): Plan {
        val tail = path == Route.TAIL
        val away = path == Route.PRIVATE || path == Route.HOME
        val oldApp = prefs.getBoolean("appBreak", false)
        val app = appBreak(oldApp, held, previous, path, command)
        if (oldApp && !app && tail && guard.front) guard.dismissed = true
        if (app != oldApp) prefs.edit().putBoolean("appBreak", app).apply()
        val oldWifi = prefs.getBoolean("wifiBreak", false)
        val wifi = appBreak(oldWifi, held, previous, path, command, "wifibreak", "wifigone")
        if (oldWifi && !wifi && tail && guard.calm) guard.calmDismissed = true
        if (wifi != oldWifi) prefs.edit().putBoolean("wifiBreak", wifi).apply()
        val inApp = app && guard.front
        val onWifi = wifi && guard.calm

        if (tail && previous != Route.TAIL.name)
            prefs.edit().remove("once").remove("bounce").apply()
        if (command == "restart" && tail && !held && installed && canChangeDns(this))
            prefs.edit().putBoolean("bounce", true).commit()
        val bounce = !held && prefs.getBoolean("bounce", false)
        // App and Wi-Fi breaks always end with a reconnect, like repairs.
        val auto =
            !held && !inApp && !onWifi && (prefs.getBoolean("auto", true) || app || wifi || bounce)

        if (command == "stuck" && canPause(path.name, true, auto, canChangeDns(this), installed))
            prefs.edit().putInt("strikes", prefs.getInt("strikes", 0) + 1).apply()
        val minutes =
            prefs.getInt("once", 0).takeIf { it in 1..120 }
                ?: pauseMinutes(prefs.getInt("minutes", 5), prefs.getInt("strikes", 0))
        val left = command == "appgone" && app || command == "wifigone" && wifi
        val saved = prefs.getLong("due", 0)
        val planned =
            when {
                left -> now + APP_RETURN_MS
                bounce && away && saved == 0L -> now + RESTART_GAP
                else -> saved
            }
        return Plan(
            app,
            inApp,
            onWifi,
            bounce,
            auto,
            minutes,
            deadline(path, auto, planned, now, minutes),
            away && (command == "connect" || command == "wifijoin" && !held && !app),
        )
    }

    private fun disconnect(command: String, minutes: Int) {
        try {
            Tailscale.disconnect(this)
        } catch (e: RuntimeException) {
            Journal.add(this, Kind.ERROR, "Break failed · ${e.javaClass.simpleName}")
            return
        }
        val event =
            when (command) {
                "break" -> "Break requested · $minutes min"
                "wifibreak" -> "Wi-Fi break"
                "appbreak" -> "App break"
                "restart" -> "Tunnel restarted"
                "stuck" -> "Tunnel stalled · $minutes min"
                else -> return
            }
        Journal.add(this, Kind.VPN, event)
        if (command == "stuck") guard.announceStuck(minutes)
    }

    private fun reconnect(due: Long, now: Long): Status {
        try {
            Tailscale.connect(this)
        } catch (_: SecurityException) {
            return Status.NOT_ALLOWED
        }
        lastRequest = now
        val delay = if (due > 0) (now - due).coerceAtLeast(0) else 0
        Journal.add(this, Kind.VPN, "Connect requested · delay=$delay ms")
        return Status.CONNECTING
    }

    private fun describe(path: Route, answered: Boolean, onMain: Boolean) =
        when (path) {
            Route.TAIL -> Status.TAILSCALE
            Route.OTHER -> Status.OTHER_VPN
            Route.HOME -> Status.HOME
            Route.OFFLINE -> Status.OFFLINE
            Route.PRIVATE ->
                if (!answered) Status.WAITING else if (onMain) Status.PRIVATE else Status.BACKUP
        }

    private fun save(
        status: Status,
        path: Route,
        previous: String?,
        due: Long,
        now: Long,
        vpn: Boolean,
    ) {
        if (prefs.getString("state", "") != status.name) {
            val kind = if (status.failed) Kind.ERROR else if (vpn) Kind.VPN else Kind.DNS
            Journal.add(this, kind, status.log)
        }
        val edit = prefs.edit()
        if (previous != path.name) edit.putLong("routeSince", now)
        edit
            .putString("state", status.name)
            .putString("path", path.name)
            .putLong("due", due)
            .apply()
    }

    private fun show(status: Status, path: Route, due: Long, held: Boolean, plan: Plan) {
        val auto = prefs.getBoolean("auto", true)
        val ready = canChangeDns(this)
        val look =
            "$status:$path:$due:$held:${plan.inApp}:${plan.onWifi}:$auto:$ready:${prefs.getLong("visitEnd", 0)}"
        if (look == shown) return
        shown = look
        val away = path == Route.PRIVATE || path == Route.HOME
        val state = getString(status.text)
        notice.show(
            when {
                held && away -> getString(R.string.off_notice, state)
                plan.inApp && path != Route.TAIL -> getString(R.string.app_break_hint)
                plan.onWifi && path != Route.TAIL -> getString(R.string.wifi_break_hint)
                else -> state
            }
        )
        HarborWidget.refresh(this)
    }
}
