package app.dnsnobeti

enum class Route {
    TAIL,
    OTHER,
    HOME,
    PRIVATE,
    OFFLINE,
}

fun delayMs(minutes: Int) = minutes.coerceIn(1, 120) * 60_000L

fun postpone(due: Long, now: Long) = maxOf(due, now) + delayMs(5)

fun normalizeHost(input: String): String? {
    val host = input.trim().lowercase().removePrefix("tls://").removeSuffix(".")
    if (host.length !in 3..253 || '.' !in host || host.substringAfterLast('.').all { it.isDigit() })
        return null
    val label = Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?")
    return host.takeIf { it.split('.').all(label::matches) }
}

fun trustedDns(value: String): Boolean =
    value.split('.').let { octets ->
        octets.size == 4 && octets.all { it.toIntOrNull() in 0..255 && it.toInt().toString() == it }
    }

fun isTail(dns: List<String?>, ownerIsTail: Boolean) =
    ownerIsTail || "100.100.100.100" in dns || "fd7a:115c:a1e0:0:0:0:0:53" in dns

fun matchesHome(wifi: Boolean, server: String, dns: List<String?>) =
    wifi && server.isNotBlank() && server in dns

fun route(vpn: Boolean, tail: Boolean, online: Boolean, home: Boolean) =
    when {
        vpn && tail -> Route.TAIL
        vpn -> Route.OTHER
        !online -> Route.OFFLINE
        home -> Route.HOME
        else -> Route.PRIVATE
    }

fun deadline(path: Route, enabled: Boolean, previous: Long, now: Long, minutes: Int = 5): Long =
    when {
        !enabled || path == Route.TAIL || path == Route.OTHER -> 0L
        previous > 0 -> previous
        else -> now + delayMs(minutes)
    }

/** A missing override always inherits the main profile. */
fun profileHost(defaultHost: String, wifiHost: String?, wifi: Boolean): String =
    if (wifi) wifiHost?.let(::normalizeHost) ?: defaultHost else defaultHost

fun remainingSeconds(deadline: Long, now: Long): Long =
    ((deadline - now).coerceAtLeast(0L) + 999L) / 1000L

fun canPause(
    route: String,
    enabled: Boolean,
    auto: Boolean,
    writable: Boolean,
    installed: Boolean,
) = route == Route.TAIL.name && enabled && auto && writable && installed

fun quickDurations(index: Int) =
    when (index) {
        1 -> listOf(5, 10, 20, 30)
        2 -> listOf(15, 30, 60, 120)
        else -> listOf(1, 5, 15, 30)
    }

/**
 * Keep the pause through network loss, process restarts, stale alarms and delay edits. Clear it
 * only on a fresh Tailscale connection, not on a queued pre-disconnect callback.
 */
fun keepDisconnected(held: Boolean, previous: String?, path: Route, command: String): Boolean =
    when {
        command == "disconnect" && path != Route.OTHER -> true
        path == Route.TAIL && previous != Route.TAIL.name -> false
        path == Route.TAIL && command == "break" -> false
        else -> held
    }

enum class Health {
    OK,
    WAITING,
    FAILED,
}

/**
 * Double the pause after every failed return, so a dead tunnel is not retried every few minutes.
 */
fun pauseMinutes(base: Int, strikes: Int): Int {
    val doubled = base.coerceIn(1, 120) shl (strikes - 1).coerceIn(0, 6)
    return minOf(doubled, maxOf(base, 60)).coerceIn(1, 120)
}

/** The name inside the quotes Android adds, or null when the name is withheld. */
fun wifiName(raw: String?): String? =
    raw?.removeSurrounding("\"")?.takeIf {
        it.isNotBlank() && it != "<unknown ssid>" && it.length <= 64
    }

/** Whether a break belongs to a selected app or Wi-Fi. A fresh Tailscale connection ends it. */
fun appBreak(
    active: Boolean,
    held: Boolean,
    previous: String?,
    path: Route,
    command: String,
    start: String = "appbreak",
    end: String = "appgone",
): Boolean =
    when {
        held -> false
        path == Route.TAIL && previous != null && previous != Route.TAIL.name -> false
        command == start && path in listOf(Route.TAIL, Route.PRIVATE, Route.HOME) -> true
        command == end && path == Route.TAIL -> false
        else -> active
    }

const val APP_RETURN_MS = 15_000L

/** What one look through the tunnel found. */
enum class Reach {
    OK,
    /** The resolver behind the tunnel did not answer. Tailscale calls this "DNS unavailable". */
    DNS,
    /** Names resolve, but no connection opens. */
    ROUTE,
    /** The phone could not run the check. */
    LOCAL,
}

private const val REPAIR_WINDOW = 10 * 60_000L

/** Restart the tunnel first. After two restarts in ten minutes only a break can help. */
fun shouldRestart(restarts: List<Long>, now: Long) =
    restarts.count { now - it in 0..REPAIR_WINDOW } < 2

/** Time between turning the tunnel off and on again. */
const val RESTART_GAP = 1_500L
const val RESTART_RETRY = 20_000L

/** Commands that replace a timed connection with something else. */
private val visitEnders = setOf("break", "connect", "disconnect")

/** End of a timed connection in milliseconds since boot, or 0 without one. */
fun visitEnd(current: Long, command: String, minutes: Int, now: Long): Long =
    when (command) {
        "visit" -> now + delayMs(minutes)
        in visitEnders -> 0L
        else -> current
    }

/**
 * Whether private DNS stays off during this break as well. A fresh Tailscale connection ends it, so
 * the next break is protected again.
 */
fun plainDns(active: Boolean, previous: String?, path: Route, command: String): Boolean =
    when {
        command == "dnson" -> false
        path == Route.TAIL && previous != Route.TAIL.name -> false
        command == "dnsoff" && path == Route.PRIVATE -> true
        else -> active
    }
