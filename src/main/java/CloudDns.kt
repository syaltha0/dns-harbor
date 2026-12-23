package app.dnsnobeti

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/** Where the live list comes from. Calls block, so use them from a background thread. */
interface QuerySource {
    fun queries(): List<LiveQuery>

    fun setRule(q: LiveQuery, block: Boolean)
}

/** Shared by both sources. Never follows redirects, because one could carry the login elsewhere. */
internal fun request(address: String, login: String, method: String, body: String?): String {
    val link = URL(address).openConnection() as HttpURLConnection
    try {
        link.connectTimeout = 5_000
        link.readTimeout = 10_000
        link.instanceFollowRedirects = false
        link.useCaches = false
        link.requestMethod = method
        link.setRequestProperty("Authorization", login)
        if (body != null) {
            link.doOutput = true
            link.setRequestProperty("Content-Type", "application/json")
            link.outputStream.use { it.write(body.toByteArray()) }
        }
        when (link.responseCode) {
            200 -> {}
            401,
            403 -> throw HomeException(HomeError.LOGIN)
            else -> throw HomeException(HomeError.ANSWER)
        }
        val out = java.io.ByteArrayOutputStream()
        link.inputStream.use { input ->
            val chunk = ByteArray(16_384)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                if (out.size() + n > 6 * 1024 * 1024) throw HomeException(HomeError.ANSWER)
                out.write(chunk, 0, n)
            }
        }
        return out.toString("UTF-8")
    } catch (e: HomeException) {
        throw e
    } catch (_: IOException) {
        throw HomeException(HomeError.NETWORK)
    } finally {
        link.disconnect()
    }
}

fun parseCloud(text: String, devices: Map<String, String> = emptyMap()): List<LiveQuery> {
    val rows = JSONObject(text).getJSONArray("items")
    return (0 until rows.length()).mapNotNull { i ->
        val o = rows.optJSONObject(i) ?: return@mapNotNull null
        val at = o.optLong("time_millis")
        val host = o.optString("domain").lowercase().trimEnd('.')
        if (at <= 0 || host.isEmpty() || host.length > 253) return@mapNotNull null
        val info = o.optJSONObject("filtering_info")
        val device = o.optString("device_id")
        LiveQuery(
            at,
            host,
            o.optString("dns_request_type").removePrefix("Type").uppercase().take(12),
            (devices[device] ?: device).take(80),
            "",
            info?.optString("filtering_status").orEmpty().endsWith("_BLOCKED"),
            o.optString("dns_response_type").take(20),
            info?.optString("filter_rule").orEmpty().take(300),
            o.optString("dns_server_id"),
        )
    }
}

/** The owner's AdGuard DNS account. https://adguard-dns.io/kb/private-dns/api/overview/ */
class CloudDns(private val key: String) : QuerySource {
    private var names: Map<String, String>? = null

    private fun call(path: String, method: String = "GET", body: String? = null) =
        request("https://api.adguard-dns.io/oapi/v1/$path", "ApiKey $key", method, body)

    private fun devices(): Map<String, String> =
        names
            ?: runCatching {
                    val list = JSONArray(call("devices"))
                    (0 until list.length()).associate { i ->
                        list.getJSONObject(i).let { it.getString("id") to it.optString("name") }
                    }
                }
                .getOrDefault(emptyMap())
                .also { names = it }

    override fun queries(): List<LiveQuery> {
        val now = System.currentTimeMillis()
        val text =
            call(
                "query_log?time_from_millis=${now - 86_400_000L}&time_to_millis=${now + 60_000L}&limit=100"
            )
        return runCatching { parseCloud(text, devices()) }
            .getOrElse { throw HomeException(HomeError.ANSWER) }
    }

    override fun setRule(q: LiveQuery, block: Boolean) {
        if (!Regex("[A-Za-z0-9-]{1,64}").matches(q.server)) throw HomeException(HomeError.ANSWER)
        val current =
            runCatching {
                    JSONObject(call("dns_servers/${q.server}/settings"))
                        .getJSONObject("user_rules_settings")
                        .getJSONArray("rules")
                }
                .getOrElse { throw it as? HomeException ?: HomeException(HomeError.ANSWER) }
        val rules = (0 until current.length()).map(current::getString)
        val next = JSONObject().put("rules", JSONArray(updateRules(rules, q.host, block)))
        call(
            "dns_servers/${q.server}/settings",
            "PUT",
            JSONObject().put("user_rules_settings", next).toString(),
        )
    }
}

/** One text encrypted with a key that never leaves the Android Keystore. */
class SealedText(private val alias: String, private val file: String) {
    private fun prefs(c: Context) = c.getSharedPreferences(file, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let {
            return it
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    fun exists(c: Context) = prefs(c).contains("data")

    fun save(c: Context, text: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.iv + cipher.doFinal(text.toByteArray())
        prefs(c).edit().putString("data", Base64.getEncoder().encodeToString(sealed)).apply()
    }

    fun load(c: Context): String? {
        val data = prefs(c).getString("data", null) ?: return null
        return runCatching {
                val sealed = Base64.getDecoder().decode(data)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12))
                String(cipher.doFinal(sealed, 12, sealed.size - 12))
            }
            .getOrNull()
    }

    fun clear(c: Context) {
        prefs(c).edit().clear().apply()
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
        }
    }
}

val cloudKey = SealedText("adguard-dns", "cloud_login")
