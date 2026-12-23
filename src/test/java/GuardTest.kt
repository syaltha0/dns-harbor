package app.dnsnobeti

import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class GuardTest {
    private fun ip(s: String) = listOf(InetAddress.getByName(s))

    @Test
    fun filteredAnswers() {
        for (a in listOf("0.0.0.0", "::", "127.0.0.1", "192.168.1.5", "fd00::1")) assertEquals(
            a,
            Verdict.BLOCKED,
            verdict(0, ip(a)),
        )
        assertEquals(Verdict.BLOCKED, verdict(0, emptyList()))
        assertEquals(Verdict.BLOCKED, verdict(3, emptyList()))
        assertEquals(Verdict.UNKNOWN, verdict(2, emptyList()))
        assertEquals(Verdict.LEAK, verdict(0, ip("8.8.8.8")))
        assertEquals(Verdict.LEAK, verdict(0, ip("0.0.0.0") + ip("8.8.8.8")))
    }

    @Test
    fun deadResolverIsNotProtection() {
        val blocked = mapOf("a.example" to Verdict.BLOCKED)
        assertEquals(blocked, checkResult(Verdict.LEAK, blocked))
        assertEquals(Verdict.UNKNOWN, checkResult(Verdict.UNKNOWN, blocked)["a.example"])
        assertEquals(blocked, decodeResult(encodeResult(blocked)))
        assertTrue(decodeResult("").isEmpty())
    }

    @Test
    fun retryBacksOff() {
        assertEquals(listOf(5, 5, 10, 20, 40, 60, 60), (0..6).map { pauseMinutes(5, it) })
        assertEquals(120, pauseMinutes(120, 4))
        assertEquals(60, pauseMinutes(1, 90))
    }

    @Test
    fun appBreakLifecycle() {
        assertTrue(appBreak(false, false, "TAIL", Route.TAIL, "appbreak"))
        assertTrue(appBreak(true, false, "TAIL", Route.TAIL, ""))
        assertTrue(appBreak(true, false, "PRIVATE", Route.PRIVATE, "appgone"))
        assertFalse(appBreak(true, false, "PRIVATE", Route.TAIL, ""))
        assertFalse(appBreak(true, true, "PRIVATE", Route.PRIVATE, ""))
        assertFalse(appBreak(true, false, "TAIL", Route.TAIL, "appgone"))
        assertFalse(appBreak(false, false, "OTHER", Route.OTHER, "appbreak"))
    }

    @Test
    fun backupRoundTrip() {
        val saved =
            mapOf(
                "host" to "dns.example.org",
                "home" to "192.0.2.1",
                "minutes" to 5,
                "auto" to true,
                "breakApps" to setOf("com.example.bank"),
            )
        val text = encodeBackup(saved + mapOf("due" to 5L, "path" to "TAIL", "enabled" to true))
        assertEquals(saved, decodeBackup(text))
        assertFalse("enabled" in text || "TAIL" in text)
    }

    @Test
    fun backupRejectsBadValues() {
        fun file(settings: String) =
            """{"format":"dns-harbor-settings","version":1,"settings":$settings}"""
        assertTrue(decodeBackup(file("""{"future":1}""")).isEmpty())
        val invalid =
            listOf(
                file("""{"host":"bad host"}"""),
                file("""{"minutes":0}"""),
                file("""{"auto":"yes"}"""),
                file("""{"home":"999.1.1.1"}"""),
                file("""{"breakApps":["no spaces allowed"]}"""),
                """{"settings":{}}""",
                "text",
            )
        for (bad in invalid) assertTrue(bad, runCatching { decodeBackup(bad) }.isFailure)
    }
}
