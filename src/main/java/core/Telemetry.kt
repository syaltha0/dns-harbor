package app.dnsnobeti

/** Hosts that common filter lists block, so a miss points at the connection and not at the list. */
private val everywhere = listOf("app-measurement.com", "ssl.google-analytics.com")

private val xiaomi =
    listOf("tracking.miui.com", "data.mistat.xiaomi.com", "sdkconfig.ad.xiaomi.com")
private val huawei =
    listOf(
        "metrics.data.hicloud.com",
        "metrics2.data.hicloud.com",
        "logservice.hicloud.com",
        "logbak.hicloud.com",
    )
private val samsung =
    listOf("nmetrics.samsung.com", "smetrics.samsung.com", "config.samsungads.com")
private val oppo =
    listOf("adsfs.oppomobile.com", "data.ads.oppomobile.com", "bdapi-ads.realmemobile.com")
private val oneplus = listOf("click.oneplus.cn", "open.oneplus.net")

/** Public telemetry hosts for a device. The check resolves them and never connects to them. */
fun telemetryHosts(maker: String): List<String> =
    everywhere +
        when (maker.trim().lowercase()) {
            "xiaomi",
            "redmi",
            "poco" -> xiaomi
            "huawei",
            "honor" -> huawei
            "samsung" -> samsung
            "oppo",
            "realme" -> oppo
            "oneplus" -> oneplus + oppo.take(2)
            else -> emptyList()
        }

/** Part of the fixed list before 0.9.6. Several filter lists let them through on purpose. */
val formerHosts = listOf("firebaselogging.googleapis.com", "firebaselogging-pa.googleapis.com")

/** Why a test address resolved although the owner expects a block. */
enum class LeakCause {
    /** The DNS server itself returned the address. */
    SERVER,
    /** The DNS server blocked it, and the device used an answer from somewhere else. */
    DEVICE,
    UNCLEAR,
}

/** Compares what the device used with what the DNS server says when it is asked directly. */
fun leakCause(direct: Collection<Verdict>): LeakCause =
    when {
        Verdict.BLOCKED in direct && Verdict.LEAK !in direct -> LeakCause.DEVICE
        Verdict.LEAK in direct -> LeakCause.SERVER
        else -> LeakCause.UNCLEAR
    }

const val LEAK_REMINDER = 7 * 86_400_000L

/** One notification for a set of addresses. Repeat it only for new ones or after a week. */
fun shouldTellLeak(leaks: Set<String>, told: Set<String>, toldAt: Long, now: Long) =
    leaks.isNotEmpty() && (!told.containsAll(leaks) || now - toldAt !in 0..LEAK_REMINDER)
