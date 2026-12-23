package app.dnsnobeti

import org.junit.Assert.assertEquals
import org.junit.Test

class PolicyTest {
    @Test
    fun paths() {
        assertEquals(Route.TAIL, route(true, true, true, false))
        assertEquals(Route.OTHER, route(true, false, true, false))
        assertEquals(Route.HOME, route(false, false, true, true))
        assertEquals(Route.PRIVATE, route(false, false, true, false))
        assertEquals(Route.OFFLINE, route(false, false, false, false))
    }

    @Test
    fun reconnect() {
        assertEquals(301000L, deadline(Route.PRIVATE, true, 0, 1000))
        assertEquals(301000L, deadline(Route.HOME, true, 301000, 60000))
        assertEquals(0L, deadline(Route.TAIL, true, 301000, 150000))
        assertEquals(0L, deadline(Route.OTHER, true, 301000, 150000))
        assertEquals(0L, deadline(Route.PRIVATE, false, 301000, 150000))
    }

    @Test
    fun provider() {
        assertEquals("dns.example.org", normalizeHost(" tls://DNS.example.org. "))
        listOf(
                "",
                "dns",
                "bad name.test",
                "127.0.0.1",
                "-a.org",
                "https://dns.test/path",
                "dns.test:853",
                "a..b",
            )
            .forEach { assertEquals(null, normalizeHost(it)) }
    }

    @Test
    fun networks() {
        assertEquals(true, trustedDns("192.0.2.1"))
        assertEquals(false, trustedDns("192.0.2.256"))
        assertEquals(false, trustedDns("1.2.3"))
        assertEquals(false, matchesHome(false, "192.0.2.1", listOf("192.0.2.1")))
        assertEquals(false, matchesHome(true, "", listOf("")))
        assertEquals(true, matchesHome(true, "192.0.2.1", listOf("192.0.2.1")))
        assertEquals(true, isTail(listOf("100.100.100.100"), false))
        assertEquals(false, isTail(emptyList(), false))
        assertEquals(true, isTail(emptyList(), true))
    }

    @Test
    fun timing() {
        assertEquals(390_000L, postpone(90_000, 5_000))
        assertEquals(305_000L, postpone(0, 5_000))
        assertEquals(60_000L, delayMs(0))
        assertEquals(7_200_000L, delayMs(500))
        assertEquals(60_500L, deadline(Route.PRIVATE, true, 0, 500, 1))
        assertEquals(500L, deadline(Route.OFFLINE, true, 500, 1000, 15))
    }

    @Test
    fun wifiProfileOnlyAppliesToWifi() {
        val base = "dns.example.org"
        assertEquals(base, profileHost(base, "wifi.example.net", false))
        assertEquals(base, profileHost(base, null, true))
        assertEquals(base, profileHost(base, "invalid", true))
        assertEquals("wifi.example.net", profileHost(base, "tls://wifi.example.net", true))
    }

    @Test
    fun stopAndResume() {
        assertEquals(0L, remainingSeconds(0, 100))
        assertEquals(1L, remainingSeconds(101, 100))
        assertEquals(300L, remainingSeconds(300_100, 100))
        assertEquals(0L, remainingSeconds(100, 100))
        assertEquals(400_000L, deadline(Route.OFFLINE, true, 400_000, 500_000))
    }

    @Test
    fun pauseGuards() {
        assertEquals(true, canPause("TAIL", true, true, true, true))
        assertEquals(false, canPause("OTHER", true, true, true, true))
        assertEquals(false, canPause("TAIL", true, false, true, true))
        assertEquals(false, canPause("TAIL", false, true, true, true))
        assertEquals(false, canPause("TAIL", true, true, false, true))
        assertEquals(false, canPause("TAIL", true, true, true, false))
    }

    @Test
    fun historyLimit() {
        val events = (1L..25L).fold("") { log, n -> nextEventLog(log, n, "ok") }.lines()
        assertEquals(20, events.size)
        assertEquals("25|ok", events.first())
        assertEquals("6|ok", events.last())
    }
}
