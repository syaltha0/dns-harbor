package app.dnsnobeti

import java.io.InputStream
import java.time.Instant
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

data class Query(val host: String, val type: String, val result: String, val at: Long?)

object QueryReader {
    const val MAX = 5000
    private const val LIMIT = 4 * 1024 * 1024

    fun read(stream: InputStream): List<Query> {
        val bytes = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            require(bytes.size() + n <= LIMIT)
            bytes.write(buf, 0, n)
        }
        return parse(bytes.toString("UTF-8").removePrefix("\uFEFF").trim())
    }

    private fun row(o: JSONObject): Query? {
        val q = o.optJSONObject("question")
        val host =
            sequenceOf(o.optString("domain"), o.optString("QH"), q?.optString("name").orEmpty())
                .firstOrNull { it.isNotBlank() }
                ?.lowercase(Locale.ROOT)
                ?.trimEnd('.') ?: return null
        if (host.length !in 1..253 || !host.matches(Regex("[a-z0-9_.-]+"))) return null
        val type =
            o.optString("dns_request_type", o.optString("QT", q?.optString("type") ?: "?"))
                .take(12)
                .filter { it.isLetterOrDigit() }
        val info = o.optJSONObject("filtering_info")
        val raw = o.optJSONObject("Result")
        val reason = o.optString("reason", raw?.optString("Reason").orEmpty())
        val status = o.optString("status", o.optString("dns_response_type")).uppercase(Locale.ROOT)
        val result =
            when {
                raw?.optBoolean("IsFiltered") == true ||
                    reason.startsWith("Filtered") ||
                    info?.optBoolean("blocked") == true ||
                    info?.optString("filtering_status") == "BLOCKED" ||
                    status == "BLOCKED" -> "BLOCKED"
                status in setOf("NXDOMAIN", "SERVFAIL", "REFUSED", "NOERROR", "TIMEOUT") -> status
                reason.startsWith("NotFiltered") ||
                    info?.optString("filtering_status") == "ALLOWED" -> "ALLOWED"
                else -> "UNKNOWN"
            }
        val time =
            o.optLong("time_millis", 0).takeIf { it > 0 }
                ?: runCatching {
                        Instant.parse(
                                o.optString("T", o.optString("time_iso", o.optString("time")))
                            )
                            .toEpochMilli()
                    }
                    .getOrNull()
        return Query(host, type, result, time)
    }

    fun parse(input: String): List<Query> {
        val out = mutableListOf<Query>()
        fun accept(o: JSONObject) {
            if (out.size < MAX) row(o)?.let(out::add)
        }
        fun array(a: JSONArray) {
            for (i in 0 until minOf(a.length(), MAX)) a.optJSONObject(i)?.let(::accept)
        }
        val s = input.trim()
        if (s.startsWith("[")) array(JSONArray(s))
        else {
            val lines = s.lineSequence().filter { it.isNotBlank() }
            if (
                lines.take(2).all { it.trim().startsWith("{") && it.trim().endsWith("}") } &&
                    lines.take(2).count() > 1
            )
                lines.take(MAX).forEach { line ->
                    runCatching { JSONObject(line) }.getOrNull()?.let(::accept)
                }
            else {
                val obj = JSONObject(s)
                val list = obj.optJSONArray("items") ?: obj.optJSONArray("data")
                if (list != null) array(list) else accept(obj)
            }
        }
        require(out.isNotEmpty())
        return out.sortedByDescending { it.at }
    }
}
