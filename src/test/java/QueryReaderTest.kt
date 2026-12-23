package app.dnsnobeti

import org.junit.Assert.*
import org.junit.Test

class QueryReaderTest {
    @Test
    fun home() {
        val rows =
            QueryReader.parse(
                """{"T":"2026-01-01T00:00:00Z","QH":"Example.org.","QT":"A","Result":{"IsFiltered":true},"IP":"192.0.2.4"}
{"QH":"second.example","QT":"AAAA"}"""
            )
        assertEquals(2, rows.size)
        assertEquals(Query("example.org", "A", "BLOCKED", 1767225600000L), rows.first())
        assertFalse(rows.toString().contains("192.0.2.4"))
    }

    @Test
    fun cloud() {
        val rows =
            QueryReader.parse(
                """{"items":[{"domain":"abc.example","dns_request_type":"HTTPS","time_millis":18,"dns_response_type":"NXDOMAIN"}]}"""
            )
        assertEquals("NXDOMAIN", rows.single().result)
    }

    @Test
    fun rejectInvalid() {
        assertTrue(
            runCatching { QueryReader.parse("""[{"domain":"http://secret.example/a"}]""") }
                .isFailure
        )
        assertTrue(runCatching { QueryReader.read(ByteArray(4194305).inputStream()) }.isFailure)
    }

    @Test
    fun apiResponse() {
        val result =
            QueryReader.parse(
                """{"data":[{"question":{"name":"example.net","type":"AAAA"},"status":"NOERROR","reason":"NotFilteredNotFound"}]}"""
            )
        assertEquals("example.net", result.first().host)
    }
}
