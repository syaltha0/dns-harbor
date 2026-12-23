package app.dnsnobeti

/** Which private DNS server is in use during a break. */
enum class Spare {
    MAIN,
    BACKUP,
    /** Neither server answered, so the network itself is the likely cause. */
    NEITHER,
}

const val SPARE_AFTER = 25_000L
const val SPARE_RETRY = 5 * 60_000L

/** Keep the backup for a while after a break ends, so the next one does not wait again. */
const val SPARE_MEMORY = 30 * 60_000L

fun nextSpare(now: Spare, healthy: Boolean, waited: Long, available: Boolean): Spare =
    when {
        !available -> Spare.MAIN
        now == Spare.MAIN && !healthy && waited >= SPARE_AFTER -> Spare.BACKUP
        now == Spare.BACKUP && !healthy && waited >= SPARE_AFTER -> Spare.NEITHER
        now == Spare.NEITHER && healthy -> Spare.MAIN
        now == Spare.NEITHER && waited >= SPARE_RETRY -> Spare.BACKUP
        else -> now
    }

/** Time until [nextSpare] could decide differently without a network event. */
fun spareDelay(now: Spare, waited: Long): Long =
    ((if (now == Spare.NEITHER) SPARE_RETRY else SPARE_AFTER) - waited).coerceAtLeast(500L)
