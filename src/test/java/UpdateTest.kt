package app.dnsnobeti

import org.junit.Assert.*
import org.junit.Test

class UpdateTest {
    private val sum = "ab".repeat(32)

    private fun release(
        tag: String = "v1.0.0",
        link: String = "https://github.com/syaltha0/dns-harbor/releases/download/v1.0.0/app.apk",
        digest: String = "sha256:$sum",
        extra: String = "",
    ) =
        """{"tag_name":"$tag","body":"## New\r\n- **Fast** [docs](https://x.example)"$extra,
            "assets":[{"name":"sum.txt","browser_download_url":"https://x.example/a"},
            {"name":"app.apk","browser_download_url":"$link","digest":"$digest"}]}"""

    @Test
    fun versions() {
        for ((a, b) in
            listOf("1.0.0" to "0.9.4", "0.10.0" to "0.9.9", "v1.0.1" to "1.0", "2" to "1.9.9")) {
            assertTrue("$a $b", isNewer(a, b))
            assertFalse("$b $a", isNewer(b, a))
        }
        for (bad in listOf("", "1.0-beta", "latest", "1..0", "-1.0")) assertFalse(
            bad,
            isNewer(bad, "0.0.1"),
        )
        assertFalse(isNewer("1.0", "1.0.0"))
    }

    @Test
    fun readsRelease() {
        val r = parseRelease(release())!!
        assertEquals("1.0.0", r.version)
        assertEquals("New\n• Fast docs", r.notes)
        assertEquals(sum, r.sha256)
        assertTrue(r.apk!!.endsWith("app.apk"))
    }

    @Test
    fun installsOnlyVerifiedFiles() {
        for (link in
            listOf(
                "http://github.com/syaltha0/dns-harbor/releases/download/v1.0.0/app.apk",
                "https://github.com/other/dns-harbor/releases/download/v1.0.0/app.apk",
                "https://github.com.example.org/app.apk",
            )) assertNull(link, parseRelease(release(link = link))!!.apk)
        val unsummed = parseRelease(release(digest = ""))!!
        assertNull(unsummed.apk)
        assertNull(unsummed.sha256)
        assertNull(parseRelease(release(extra = ",\"prerelease\":true")))
        assertNull(parseRelease(release(extra = ",\"draft\":true")))
        assertNull(parseRelease(release(tag = "nightly")))
    }

    @Test
    fun repairBeforeBreak() {
        assertTrue(shouldRestart(emptyList(), 0))
        assertTrue(shouldRestart(listOf(1_000), 2_000))
        assertFalse(shouldRestart(listOf(1_000, 60_000), 90_000))
        assertTrue(shouldRestart(listOf(1_000, 60_000), 640_000))
    }
}
