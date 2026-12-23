package app.dnsnobeti

import android.content.Context
import android.net.ConnectivityManager
import android.net.DnsResolver
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.system.ErrnoException
import android.system.OsConstants
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

enum class Verdict {
    BLOCKED,
    LEAK,
    UNKNOWN,
}

/** Fixed public telemetry hosts. The check resolves them and never connects to them. */
val telemetryHosts =
    listOf(
        "firebaselogging.googleapis.com",
        "firebaselogging-pa.googleapis.com",
        "app-measurement.com",
        "tracking.miui.com",
        "data.mistat.xiaomi.com",
        "sdkconfig.ad.xiaomi.com",
    )

const val MAX_TEST_HOSTS = 10

/** Hostnames the owner added to the check. */
fun Context.testHosts(): Set<String> = prefs.getStringSet("testHosts", emptySet()).orEmpty()

private const val CONTROL_HOST = "example.com"
private const val NXDOMAIN = 3
private const val REFUSED = 5

/** Filters answer with an unusable address, a local block page, NXDOMAIN, REFUSED or no records. */
fun verdict(rcode: Int, answers: List<InetAddress>): Verdict =
    when {
        rcode == NXDOMAIN || rcode == REFUSED -> Verdict.BLOCKED
        rcode != 0 -> Verdict.UNKNOWN
        answers.all(::sinkhole) -> Verdict.BLOCKED
        else -> Verdict.LEAK
    }

fun sinkhole(a: InetAddress) =
    a.isAnyLocalAddress ||
        a.isLoopbackAddress ||
        a.isSiteLocalAddress ||
        (a is Inet6Address && (a.address[0].toInt() and 0xfe) == 0xfc)

/** Without a working control lookup, a failed query says nothing about filtering. */
fun checkResult(control: Verdict, results: Map<String, Verdict>): Map<String, Verdict> =
    if (control == Verdict.LEAK) results else results.mapValues { Verdict.UNKNOWN }

fun encodeResult(results: Map<String, Verdict>) =
    results.entries.joinToString(";") { "${it.key}=${it.value}" }

fun decodeResult(value: String): Map<String, Verdict> =
    value
        .split(';')
        .mapNotNull { part ->
            val verdict = Verdict.entries.firstOrNull { it.name == part.substringAfter('=', "") }
            verdict?.let { part.substringBefore('=') to it }
        }
        .toMap()

object Probe {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private class Reply(
        val verdict: Verdict,
        val answers: List<InetAddress> = emptyList(),
        /** The phone rejected the query, so it says nothing about the network. */
        val local: Boolean = false,
    )

    /** Calls [done] exactly once on the main thread. */
    private fun lookup(c: Context, host: String, limit: Long = 6_000, done: (Reply) -> Unit) {
        // DnsResolver fails with ENONET on a VPN when the network is left unspecified.
        val network = c.getSystemService(ConnectivityManager::class.java)!!.activeNetwork
        if (network == null) {
            main.post { done(Reply(Verdict.UNKNOWN, local = true)) }
            return
        }
        val cancel = CancellationSignal()
        var open = true
        fun finish(reply: Reply) {
            if (!open) return
            open = false
            done(reply)
        }
        main.postDelayed(
            {
                if (open) cancel.cancel()
                finish(Reply(Verdict.UNKNOWN))
            },
            limit,
        )
        runCatching {
                DnsResolver.getInstance()
                    .query(
                        network,
                        host,
                        DnsResolver.FLAG_NO_CACHE_LOOKUP,
                        c.mainExecutor,
                        cancel,
                        object : DnsResolver.Callback<List<InetAddress>> {
                            override fun onAnswer(answer: List<InetAddress>, rcode: Int) =
                                finish(Reply(verdict(rcode, answer), answer))

                            override fun onError(error: DnsResolver.DnsException) =
                                finish(
                                    Reply(
                                        Verdict.UNKNOWN,
                                        local =
                                            (error.cause as? ErrnoException)?.errno !=
                                                OsConstants.ETIMEDOUT,
                                    )
                                )
                        },
                    )
            }
            .onFailure { finish(Reply(Verdict.UNKNOWN, local = true)) }
    }

    fun protection(context: Context, done: (Map<String, Verdict>) -> Unit) {
        val c = context.applicationContext
        val found = mutableMapOf<String, Verdict>()
        val hosts = telemetryHosts + c.testHosts().sorted()
        val all = (hosts + CONTROL_HOST).distinct()
        for (host in all) lookup(c, host) { reply ->
            found[host] = reply.verdict
            if (found.size == all.size) {
                val control = found.getValue(CONTROL_HOST)
                val results = checkResult(control, hosts.associateWith(found::getValue))
                c.prefs
                    .edit()
                    .putString("guardResult", encodeResult(results))
                    .putLong("guardAt", System.currentTimeMillis())
                    .apply()
                val count = results.values.groupingBy { it }.eachCount()
                val leaks = count[Verdict.LEAK] ?: 0
                Journal.add(
                    c,
                    if (leaks > 0) Kind.ERROR else Kind.DNS,
                    "Protection check · blocked=${count[Verdict.BLOCKED] ?: 0} leaks=$leaks unknown=${count[Verdict.UNKNOWN] ?: 0}",
                )
                done(results)
            }
        }
    }

    /** A certificate-checked DNS-over-TLS handshake. Sends no query. */
    fun tls(host: String, done: (Boolean) -> Unit) {
        io.execute {
            val ok =
                runCatching {
                        Socket().use { plain ->
                            plain.connect(InetSocketAddress(host, 853), 5_000)
                            plain.soTimeout = 5_000
                            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                            (factory.createSocket(plain, host, 853, true) as SSLSocket).use {
                                it.sslParameters =
                                    it.sslParameters.apply {
                                        endpointIdentificationAlgorithm = "HTTPS"
                                    }
                                it.startHandshake()
                            }
                        }
                    }
                    .isSuccess
            main.post { done(ok) }
        }
    }

    /**
     * One uncached lookup through the current default network, and one TCP handshake when [deep].
     */
    fun tunnel(context: Context, deep: Boolean, done: (Reach) -> Unit) {
        lookup(context.applicationContext, CONTROL_HOST, 3_500) { reply ->
            when {
                reply.local -> done(Reach.LOCAL)
                reply.verdict != Verdict.LEAK -> done(Reach.DNS)
                !deep -> done(Reach.OK)
                else ->
                    io.execute {
                        val ok =
                            reply.answers.take(3).any { address ->
                                runCatching {
                                        Socket().use {
                                            it.connect(InetSocketAddress(address, 443), 4_000)
                                        }
                                    }
                                    .isSuccess
                            }
                        main.post { done(if (ok) Reach.OK else Reach.ROUTE) }
                    }
            }
        }
    }
}
