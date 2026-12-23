package app.dnsnobeti

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Counts for the last seven days, taken from the local event log. */
data class Week(
    val breaks: Int,
    val stalls: Int,
    val alerts: Int,
    val checks: Int,
    /** Breaks per day, oldest first. The last value is today. */
    val days: List<Int>,
    /** First day the log covers, when that is later than seven days ago. */
    val since: LocalDate?,
)

fun weekly(entries: List<Entry>, now: Long, zone: ZoneId): Week {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val start = today.minusDays(6)
    fun day(e: Entry) = Instant.ofEpochMilli(e.time).atZone(zone).toLocalDate()
    val recent = entries.filter { day(it) in start..today }
    fun isBreak(e: Entry) =
        e.kind == Kind.VPN &&
            (e.detail.startsWith("Break requested") ||
                e.detail.startsWith("Tunnel stalled") ||
                e.detail == "App break" ||
                e.detail == "Stay disconnected")
    val breaks = recent.filter(::isBreak)
    val perDay = breaks.groupingBy(::day).eachCount()
    val oldest = recent.minOfOrNull(::day)
    return Week(
        breaks.size,
        recent.count { it.kind == Kind.VPN && it.detail.startsWith("Tunnel ") },
        recent.count {
            it.kind == Kind.ERROR &&
                (it.detail.startsWith("Protection off") || it.detail.startsWith("Protection check"))
        },
        recent.count { it.kind == Kind.DNS && checkPassed(it.detail) },
        (0L..6L).map { perDay[start.plusDays(it)] ?: 0 },
        oldest?.takeIf { it > start },
    )
}

private val checkLine = Regex("Protection check · blocked=(\\d+) leaks=(\\d+) unknown=(\\d+)")

private fun checkCounts(detail: String) =
    checkLine.matchEntire(detail)?.groupValues?.drop(1)?.map(String::toInt)

fun checkPassed(detail: String) =
    checkCounts(detail)?.let { it[0] > 0 && it[1] == 0 && it[2] == 0 } == true

fun checkUnfinished(detail: String) = checkCounts(detail)?.let { it[1] == 0 && it[2] > 0 } == true
