package app.dnsnobeti

import android.content.Context
import android.net.ConnectivityManager
import android.net.DnsResolver
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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

val deviceTelemetry by lazy { telemetryHosts(android.os.Build.MANUFACTURER.orEmpty()) }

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

fun decodePairs(value: String): Map<String, String> =
    value
        .split(';')
        .filter { '=' in it }
        .associate { it.substringBefore('=') to it.substringAfter('=') }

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
        val start = SystemClock.elapsedRealtime()
        var open = true
        fun finish(reply: Reply) {
            if (!open) return
            open = false
            if (host == CONTROL_HOST && reply.verdict == Verdict.LEAK)
                latency = SystemClock.elapsedRealtime() - start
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

    /** Milliseconds of the last answered control lookup, or null before the first one. */
    @Volatile
    var latency: Long? = null
        private set

    fun protection(context: Context, done: (Map<String, Verdict>) -> Unit) {
        val c = context.applicationContext
        val found = mutableMapOf<String, Reply>()
        val hosts = (deviceTelemetry + c.testHosts().sorted()).distinct()
        val all = (hosts + CONTROL_HOST).distinct()
        for (host in all) lookup(c, host) { reply ->
            found[host] = reply
            if (found.size < all.size) return@lookup
            val control = found.getValue(CONTROL_HOST).verdict
            val results = checkResult(control, hosts.associateWith { found.getValue(it).verdict })
            val leaks = results.filterValues { it == Verdict.LEAK }.keys
            fun finish(cause: LeakCause?) {
                val used =
                    leaks.associateWith { host ->
                        val answer = found.getValue(host).answers.first { !sinkhole(it) }
                        answer.hostAddress.orEmpty()
                    }
                save(c, results, used, cause)
                done(results)
            }
            if (leaks.isEmpty()) finish(null)
            else
                io.execute {
                    val direct = DirectDns(c)
                    val cause = leakCause(leaks.take(3).map(direct::ask))
                    main.post { finish(cause) }
                }
        }
    }

    private fun save(
        c: Context,
        results: Map<String, Verdict>,
        used: Map<String, String>,
        cause: LeakCause?,
    ) {
        c.prefs
            .edit()
            .putString("guardResult", encodeResult(results))
            .putString("guardUsed", used.entries.joinToString(";") { "${it.key}=${it.value}" })
            .putString("guardCause", cause?.name)
            .putString("guardPath", c.prefs.getString("path", null))
            .putLong("guardAt", System.currentTimeMillis())
            .apply()
        val count = results.values.groupingBy { it }.eachCount()
        val leaks = used.size
        Journal.add(
            c,
            if (leaks > 0) Kind.ERROR else Kind.DNS,
            "Protection check · blocked=${count[Verdict.BLOCKED] ?: 0} leaks=$leaks unknown=${count[Verdict.UNKNOWN] ?: 0}",
        )
        if (cause == LeakCause.DEVICE) Journal.add(c, Kind.ERROR, "Device bypassed the DNS server")
    }

    /** One address, as the device sees it and as the DNS server answers it. */
    class Lookup(
        val verdict: Verdict,
        val addresses: List<String>,
        val time: Long,
        val direct: Verdict,
    )

    fun address(context: Context, host: String, done: (Lookup) -> Unit) {
        val c = context.applicationContext
        val start = SystemClock.elapsedRealtime()
        lookup(c, host) { reply ->
            val time = SystemClock.elapsedRealtime() - start
            io.execute {
                val direct = DirectDns(c).ask(host)
                main.post {
                    done(
                        Lookup(
                            reply.verdict,
                            reply.answers.mapNotNull { it.hostAddress },
                            time,
                            direct,
                        )
                    )
                }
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
