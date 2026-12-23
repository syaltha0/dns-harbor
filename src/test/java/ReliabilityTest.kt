package app.dnsnobeti

import org.junit.Assert.*
import org.junit.Test

class ReliabilityTest {
    @Test
    fun backupServerTakesOverOnce() {
        assertEquals(Spare.MAIN, nextSpare(Spare.MAIN, false, 24_999, true))
        assertEquals(Spare.BACKUP, nextSpare(Spare.MAIN, false, 25_000, true))
        assertEquals(Spare.BACKUP, nextSpare(Spare.BACKUP, true, 0, true))
        assertEquals(Spare.NEITHER, nextSpare(Spare.BACKUP, false, 25_000, true))
        assertEquals(Spare.NEITHER, nextSpare(Spare.NEITHER, false, 60_000, true))
        assertEquals(Spare.BACKUP, nextSpare(Spare.NEITHER, false, SPARE_RETRY, true))
        assertEquals(Spare.MAIN, nextSpare(Spare.NEITHER, true, 0, true))
        for (state in Spare.entries) assertEquals(
            Spare.MAIN,
            nextSpare(state, false, 1L shl 40, false),
        )
        assertEquals(5_000L, spareDelay(Spare.MAIN, 20_000))
        assertEquals(500L, spareDelay(Spare.MAIN, 90_000))
    }

    @Test
    fun autostartNeedsEvidence() {
        val hour = 3_600_000L
        assertNull(startsAlone(7, 7, -1, hour))
        assertNull(startsAlone(8, 7, -1, 60_000))
        assertEquals(false, startsAlone(8, 7, -1, hour))
        assertEquals(false, startsAlone(9, 7, 8, hour))
        assertEquals(true, startsAlone(8, 7, 8, 1_000))
    }

    @Test
    fun automationNeedsTheKey() {
        val key = newAutomationKey()
        assertTrue(key.length >= 24)
        assertNotEquals(key, newAutomationKey())
        assertTrue(sameKey(key, key))
        for (bad in
            listOf(null, "", key.dropLast(1), key + "a", key.lowercase() + "x")) assertFalse(
            sameKey(key, bad)
        )
        assertFalse(sameKey(null, null))
        assertFalse(sameKey("", ""))
        assertEquals("break", automationCommand("app.dnsnobeti.action.BREAK"))
        for (bad in
            listOf(
                null,
                "",
                "BREAK",
                "app.dnsnobeti.action.stuck",
                "app.dnsnobeti.action.",
            )) assertNull(automationCommand(bad))
    }

    @Test
    fun wifiRules() {
        assertEquals("Home", wifiName("\"Home\""))
        assertEquals("a\"b", wifiName("\"a\"b\""))
        for (hidden in listOf(null, "", "\"\"", "<unknown ssid>")) assertNull(wifiName(hidden))
        fun step(on: Boolean, previous: String, path: Route, command: String) =
            appBreak(on, false, previous, path, command, "wifibreak", "wifigone")
        assertTrue(step(false, "TAIL", Route.TAIL, "wifibreak"))
        assertFalse(step(false, "TAIL", Route.TAIL, "appbreak"))
        assertTrue(step(true, "PRIVATE", Route.PRIVATE, "wifigone"))
        assertFalse(step(true, "PRIVATE", Route.TAIL, ""))
    }

    @Test
    fun cloudRows() {
        val rows =
            parseCloud(
                """{"items":[
                {"time_millis":1645451419441,"domain":"Ads.Example.","dns_request_type":"TypeAAAA",
                 "device_id":"d1","dns_server_id":"a9f29be1",
                 "filtering_info":{"filtering_status":"REQUEST_BLOCKED","filter_rule":"||ads.example^"}},
                {"time_millis":1645451419440,"domain":"ok.example","dns_request_type":"TypeA","device_id":"d2",
                 "filtering_info":{"filtering_status":"NONE"}},
                {"domain":"no-time.example"}],"pages":[]}""",
                mapOf("d1" to "Phone"),
            )
        assertEquals(2, rows.size)
        assertEquals("ads.example", rows[0].host)
        assertEquals("AAAA", rows[0].type)
        assertEquals("Phone", rows[0].client)
        assertEquals("a9f29be1", rows[0].server)
        assertTrue(rows[0].blocked)
        assertFalse(rows[1].blocked)
        assertEquals("d2", rows[1].client)
    }

    @Test
    fun newSettingsSurviveBackup() {
        val saved =
            mapOf(
                "spareHost" to "dns.example.net",
                "wifiRules" to true,
                "wifiOff" to setOf("Home", "Café 5G"),
            )
        val text = encodeBackup(saved + mapOf("automationKey" to "secret", "automation" to true))
        assertEquals(saved, decodeBackup(text))
        assertFalse("secret" in text || "automation" in text)
    }
}
