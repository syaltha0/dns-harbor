package app.dnsnobeti

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.URI
import java.time.Instant
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** A resolver the owner runs. The password never appears in logs, reports or backups. */
class ResolverLogin(val url: String, val user: String, val password: String) {
    val secure
        get() = url.startsWith("https://")

    override fun toString() = "ResolverLogin"
}

data class LiveQuery(
    val at: Long,
    val host: String,
    val type: String,
    val client: String,
    val address: String,
    val blocked: Boolean,
    val status: String,
    val rule: String,
    /** AdGuard DNS server that answered. Empty for AdGuard Home. */
    val server: String = "",
)

enum class HomeError {
    LOGIN,
    NETWORK,
    ANSWER,
    ROUTE,
}

class HomeException(val reason: HomeError) : IOException(reason.name)

private val localSuffixes = listOf(".ts.net", ".lan", ".local", ".home.arpa", ".internal")

/** Plain HTTP is accepted only for names and addresses that cannot belong to a public server. */
fun localHost(host: String): Boolean {
    val name = host.lowercase().removeSurrounding("[", "]")
    if (localSuffixes.any(name::endsWith)) return true
    if (':' in name) return name.startsWith("fd") || name.startsWith("fc")
    val part = name.split('.').map { it.toIntOrNull() ?: return false }
    if (part.size != 4 || part.any { it !in 0..255 }) return false
    return part[0] == 10 ||
        part[0] == 172 && part[1] in 16..31 ||
        part[0] == 192 && part[1] == 168 ||
        part[0] == 100 && part[1] in 64..127
}

/** Returns scheme, host and port only, or null when the address is unusable or unsafe. */
fun normalizeServer(input: String): String? {
    val raw = input.trim().trimEnd('/')
    if (raw.isEmpty() || raw.any { it.isWhitespace() }) return null
    val guess =
        runCatching { URI("http://$raw").host }
            .getOrNull()
            ?.let { if (localHost(it)) "http" else "https" }
    val uri =
        runCatching { URI(if ("://" in raw) raw else "${guess ?: return null}://$raw") }.getOrNull()
            ?: return null
    val host = uri.host ?: return null
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return null
    if (uri.userInfo != null || uri.query != null || uri.fragment != null) return null
    if (scheme == "http" && !localHost(host)) return null
    if (uri.port != -1 && uri.port !in 1..65535) return null
    val port = if (uri.port == -1) "" else ":${uri.port}"
    return "$scheme://${host.lowercase()}$port${uri.path.orEmpty().trimEnd('/')}"
}

fun parseLive(text: String): List<LiveQuery> {
    val rows = JSONObject(text).getJSONArray("data")
    return (0 until rows.length()).mapNotNull { i ->
        val o = rows.optJSONObject(i) ?: return@mapNotNull null
        val question = o.optJSONObject("question") ?: return@mapNotNull null
        val at = runCatching { Instant.parse(o.getString("time")).toEpochMilli() }.getOrNull()
        val host = question.optString("name").lowercase().trimEnd('.')
        if (at == null || host.isEmpty() || host.length > 253) return@mapNotNull null
        val address = o.optString("client")
        val name = o.optJSONObject("client_info")?.optString("name").orEmpty()
        val rule = o.optJSONArray("rules")?.optJSONObject(0)?.optString("text").orEmpty()
        LiveQuery(
            at,
            host,
            question.optString("type").take(12),
            name.ifBlank { address }.take(80),
            address,
            o.optString("reason").startsWith("Filtered"),
            o.optString("status").take(20),
            rule.ifEmpty { o.optString("rule") }.take(300),
        )
    }
}

/** Replaces earlier rules for the same host. Every other rule keeps its place. */
fun updateRules(rules: List<String>, host: String, block: Boolean): List<String> {
    val own = setOf("||$host^", "@@||$host^", "@@||$host^\$important")
    return rules.filter { it.trim() !in own } + if (block) "||$host^" else "@@||$host^"
}

/** The owner's own AdGuard Home. */
class AdGuardHome(private val server: ResolverLogin) : QuerySource {
    private fun call(path: String, body: String? = null): String {
        val login = "${server.user}:${server.password}".toByteArray()
        return request(
            server.url + "/control/" + path,
            "Basic " + Base64.getEncoder().encodeToString(login),
            if (body == null) "GET" else "POST",
            body,
        )
    }

    override fun queries(): List<LiveQuery> {
        val text = call("querylog?limit=200")
        return runCatching { parseLive(text) }.getOrElse { throw HomeException(HomeError.ANSWER) }
    }

    override fun setRule(q: LiveQuery, block: Boolean) {
        val current =
            runCatching { JSONObject(call("filtering/status")).optJSONArray("user_rules") }
                .getOrElse { throw it as? HomeException ?: HomeException(HomeError.ANSWER) }
                ?: JSONArray()
        val rules = (0 until current.length()).map(current::getString)
        val next = JSONArray(updateRules(rules, q.host, block))
        call("filtering/set_rules", JSONObject().put("rules", next).toString())
    }
}

/** The connection is encrypted with a key that never leaves the Android Keystore. */
object HomeStore {
    private val sealed = SealedText("adguard-home", "resolver_login")

    fun exists(c: Context) = sealed.exists(c)

    fun save(c: Context, server: ResolverLogin) =
        sealed.save(
            c,
            JSONObject()
                .put("url", server.url)
                .put("user", server.user)
                .put("password", server.password)
                .toString(),
        )

    fun load(c: Context): ResolverLogin? =
        sealed.load(c)?.let { text ->
            runCatching {
                    val o = JSONObject(text)
                    ResolverLogin(o.getString("url"), o.getString("user"), o.getString("password"))
                }
                .getOrNull()
        }

    fun clear(c: Context) = sealed.clear(c)

    /**
     * A private address means a different machine on every network. Send a login over plain HTTP
     * only through the tunnel or on the network the owner marked as trusted.
     */
    fun reachable(c: Context, server: ResolverLogin): Boolean {
        if (server.secure) return true
        if (c.prefs.getString("path", "") in listOf(Route.TAIL.name, Route.HOME.name)) return true
        val cm = c.getSystemService(ConnectivityManager::class.java)!!
        return cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }
}
