package app.dnsnobeti

import org.junit.Assert.*
import org.junit.Test

class LookupTest {
    private fun bytes(hex: String) =
        hex.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val question = "03616473 07657861 6d706c65 00 0001 0001"

    @Test
    fun questionFormat() {
        assertArrayEquals(
            bytes("1234 0100 0001 0000 0000 0000 $question"),
            dnsQuestion("ads.example", 0x1234),
        )
        assertTrue(runCatching { dnsQuestion("a..b", 1) }.isFailure)
    }

    @Test
    fun readsAddresses() {
        val alias = "c00c 0005 0001 00000010 0002 c010"
        val data =
            bytes(
                "1234 8180 0001 0002 0000 0000 $question $alias c00c 0001 0001 00000384 0004 00000000"
            )
        val answer = dnsAnswer(data, data.size, 0x1234)!!
        assertEquals(0, answer.rcode)
        assertEquals(listOf("0.0.0.0"), answer.addresses.map { it.hostAddress })
        assertEquals(Verdict.BLOCKED, verdict(answer.rcode, answer.addresses))
        assertNull(dnsAnswer(data, data.size, 0x1235))
        // Every shortened packet is rejected without an exception.
        for (size in 0 until data.size) assertNull(dnsAnswer(data, size, 0x1234))
    }

    @Test
    fun readsErrors() {
        val data = bytes("0007 8183 0001 0000 0000 0000 $question")
        assertEquals(3, dnsAnswer(data, data.size, 7)!!.rcode)
        val query = dnsQuestion("ads.example", 7)
        assertNull(dnsAnswer(query, query.size, 7))
    }

    @Test
    fun leakCauses() {
        assertEquals(LeakCause.DEVICE, leakCause(listOf(Verdict.BLOCKED, Verdict.UNKNOWN)))
        assertEquals(LeakCause.SERVER, leakCause(listOf(Verdict.BLOCKED, Verdict.LEAK)))
        assertEquals(LeakCause.UNCLEAR, leakCause(listOf(Verdict.UNKNOWN)))
        assertEquals(LeakCause.UNCLEAR, leakCause(emptyList()))
    }

    @Test
    fun hostsFollowTheMaker() {
        assertTrue(telemetryHosts("HUAWEI").any { it.endsWith("hicloud.com") })
        assertTrue(telemetryHosts("HUAWEI").none { "xiaomi" in it || "miui" in it })
        assertTrue("tracking.miui.com" in telemetryHosts("Xiaomi"))
        assertEquals(telemetryHosts("Google"), telemetryHosts(""))
        for (maker in listOf("Xiaomi", "HONOR", "samsung", "OPPO", "OnePlus", "other")) {
            val hosts = telemetryHosts(maker)
            assertEquals(hosts, hosts.distinct())
            assertTrue(hosts.all { normalizeHost(it) == it })
        }
    }

    @Test
    fun leakIsToldOnce() {
        val day = 86_400_000L
        val told = setOf("a", "b")
        assertFalse(shouldTellLeak(emptySet(), emptySet(), 0, day))
        assertTrue(shouldTellLeak(setOf("a"), emptySet(), 0, day))
        assertFalse(shouldTellLeak(setOf("a"), told, day, 3 * day))
        assertTrue(shouldTellLeak(setOf("a", "c"), told, day, 3 * day))
        assertTrue(shouldTellLeak(setOf("a"), told, day, 9 * day))
        // A clock that moved back must not silence alerts for good.
        assertTrue(shouldTellLeak(setOf("a"), told, 5 * day, day))
    }

    @Test
    fun plainDnsEndsWithTailscale() {
        assertTrue(plainDns(false, "PRIVATE", Route.PRIVATE, "dnsoff"))
        assertFalse(plainDns(false, "TAIL", Route.TAIL, "dnsoff"))
        assertTrue(plainDns(true, "PRIVATE", Route.OFFLINE, ""))
        assertTrue(plainDns(true, "PRIVATE", Route.PRIVATE, "connect"))
        assertFalse(plainDns(true, "PRIVATE", Route.PRIVATE, "dnson"))
        assertFalse(plainDns(true, "PRIVATE", Route.TAIL, ""))
    }

    @Test
    fun timedConnection() {
        assertEquals(60_100L, visitEnd(0, "visit", 1, 100))
        assertEquals(60_100L, visitEnd(60_100, "", 0, 5_000))
        assertEquals(60_100L, visitEnd(60_100, "restart", 0, 5_000))
        for (end in listOf("break", "connect", "disconnect")) assertEquals(
            0L,
            visitEnd(60_100, end, 0, 5_000),
        )
    }
}
