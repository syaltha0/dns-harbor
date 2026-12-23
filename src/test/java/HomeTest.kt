package app.dnsnobeti

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class HomeTest {
    @Test
    fun plainHttpStaysLocal() {
        assertEquals("http://192.168.1.10:3000", normalizeServer(" 192.168.1.10:3000/ "))
        assertEquals("http://100.80.1.2", normalizeServer("http://100.80.1.2"))
        assertEquals("http://dns.tail1.ts.net", normalizeServer("dns.tail1.ts.net"))
        assertEquals("https://dns.example.org/agh", normalizeServer("dns.example.org/agh/"))
        for (bad in
            listOf(
                "http://dns.example.org",
                "http://8.8.8.8",
                "http://100.128.0.1",
                "http://172.32.0.1",
                "ftp://10.0.0.1",
                "http://user:pass@10.0.0.1",
                "http://10.0.0.1/?a=b",
                "http://10.0.0.1.example.org",
                "http://192.168.1.10:99999",
                "",
                "two words",
            )) assertNull(bad, normalizeServer(bad))
    }

    @Test
    fun liveRows() {
        val rows =
            parseLive(
                """{"data":[
                {"time":"2026-01-01T10:00:00.5+03:00","client":"10.0.0.7","client_info":{"name":"Phone"},
                 "question":{"name":"Ads.Example.","type":"A"},"reason":"FilteredBlackList","status":"NOERROR",
                 "rules":[{"text":"||ads.example^","filter_list_id":1}]},
                {"time":"2026-01-01T07:00:01Z","client":"10.0.0.8","question":{"name":"ok.example","type":"AAAA"},
                 "reason":"NotFilteredNotFound"},
                {"question":{"name":"no-time.example"}},{}]}"""
            )
        assertEquals(2, rows.size)
        assertEquals("ads.example", rows[0].host)
        assertEquals("Phone", rows[0].client)
        assertEquals("10.0.0.7", rows[0].address)
        assertEquals("||ads.example^", rows[0].rule)
        assertTrue(rows[0].blocked)
        assertFalse(rows[1].blocked)
        assertEquals("10.0.0.8", rows[1].client)
    }

    @Test
    fun rulesKeepTheOwnersList() {
        val rules = listOf("! note", "||a.example^", "||b.example^", "||sub.a.example^")
        assertEquals(
            listOf("! note", "||b.example^", "||sub.a.example^", "@@||a.example^"),
            updateRules(rules, "a.example", false),
        )
        val once = updateRules(rules, "c.example", true)
        assertEquals(once, updateRules(once, "c.example", true))
        assertEquals(rules + "||c.example^", once)
    }

    @Test
    fun secretsDoNotPrint() {
        assertFalse("hunter2" in ResolverLogin("https://a.example", "me", "hunter2").toString())
    }

    @Test
    fun weekCounts() {
        val now = Instant.parse("2026-03-10T12:00:00Z").toEpochMilli()
        val day = 86_400_000L
        val week =
            weekly(
                listOf(
                    Entry(now, Kind.VPN, "Break requested · 5 min"),
                    Entry(now, Kind.VPN, "App break"),
                    Entry(now - day, Kind.VPN, "Tunnel stalled · 5 min"),
                    Entry(now - 2 * day, Kind.ERROR, "Protection off · no answer"),
                    Entry(
                        now - 2 * day,
                        Kind.DNS,
                        "Protection check · blocked=8 leaks=0 unknown=0",
                    ),
                    Entry(
                        now - 2 * day,
                        Kind.DNS,
                        "Protection check · blocked=0 leaks=0 unknown=8",
                    ),
                    Entry(now - 9 * day, Kind.VPN, "Break requested · 5 min"),
                ),
                now,
                ZoneOffset.UTC,
            )
        assertEquals(3, week.breaks)
        assertEquals(1, week.stalls)
        assertEquals(1, week.alerts)
        assertEquals(1, week.checks)
        assertEquals(listOf(0, 0, 0, 0, 0, 1, 2), week.days)
        assertEquals(LocalDate.of(2026, 3, 8), week.since)
    }

    @Test
    fun customHostsSurviveBackup() {
        val saved = mapOf("testHosts" to setOf("a.example.org", "b.example.org"))
        assertEquals(saved, decodeBackup(encodeBackup(saved)))
        val bad =
            """{"format":"dns-harbor-settings","version":1,"settings":{"testHosts":["bad host"]}}"""
        assertTrue(runCatching { decodeBackup(bad) }.isFailure)
    }
}
