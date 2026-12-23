package app.dnsnobeti

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ThreadLocalRandom
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Asks the DNS server of the current connection without the system resolver. A difference between
 * both answers means that the device takes its answers from somewhere else. Blocking calls.
 */
internal class DirectDns(c: Context) {
    private val cm = c.getSystemService(ConnectivityManager::class.java)!!
    private val network: Network? = cm.activeNetwork
    private val link = cm.getLinkProperties(network)
    private val secure = link?.takeIf { it.isPrivateDnsActive }?.privateDnsServerName
    private val server: InetAddress? =
        link?.dnsServers.orEmpty().let { all ->
            all.firstOrNull { it is java.net.Inet4Address } ?: all.firstOrNull()
        }

    fun ask(host: String): Verdict {
        val net = network ?: return Verdict.UNKNOWN
        val id = ThreadLocalRandom.current().nextInt(1, 0xffff)
        val answer =
            runCatching {
                    val question = dnsQuestion(host, id)
                    if (secure != null) overTls(net, secure, question, id)
                    else server?.let { overUdp(net, it, question, id) }
                }
                .getOrNull()
        return answer?.let { verdict(it.rcode, it.addresses) } ?: Verdict.UNKNOWN
    }

    private fun overUdp(net: Network, to: InetAddress, question: ByteArray, id: Int): DnsAnswer? =
        java.net.DatagramSocket().use { socket ->
            net.bindSocket(socket)
            socket.connect(InetSocketAddress(to, 53))
            socket.soTimeout = 2_500
            val reply = DatagramPacket(ByteArray(1_500), 1_500)
            repeat(2) {
                socket.send(DatagramPacket(question, question.size))
                try {
                    socket.receive(reply)
                    return dnsAnswer(reply.data, reply.length, id)
                } catch (_: java.net.SocketTimeoutException) {
                    // UDP may lose a packet. Ask once more.
                }
            }
            null
        }

    private fun overTls(net: Network, name: String, question: ByteArray, id: Int): DnsAnswer? =
        net.socketFactory.createSocket().use { plain ->
            plain.connect(InetSocketAddress(net.getByName(name), 853), 4_000)
            plain.soTimeout = 4_000
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            (factory.createSocket(plain, name, 853, true) as SSLSocket).use { socket ->
                socket.sslParameters =
                    socket.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                socket.outputStream.apply {
                    write(byteArrayOf((question.size shr 8).toByte(), question.size.toByte()))
                    write(question)
                    flush()
                }
                val input = DataInputStream(socket.inputStream)
                val size = input.readUnsignedShort()
                val data = ByteArray(size).also(input::readFully)
                dnsAnswer(data, size, id)
            }
        }
}
