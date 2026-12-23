package app.dnsnobeti

import java.io.ByteArrayOutputStream
import java.net.InetAddress

/** The addresses in one DNS answer. */
class DnsAnswer(val rcode: Int, val addresses: List<InetAddress>)

/** A question for the IPv4 address of [host]. */
fun dnsQuestion(host: String, id: Int): ByteArray =
    ByteArrayOutputStream()
        .apply {
            fun short(n: Int) {
                write(n shr 8)
                write(n)
            }
            short(id)
            // Recursion desired, one question.
            for (n in listOf(0x0100, 1, 0, 0, 0)) short(n)
            for (label in host.split('.')) {
                val bytes = label.toByteArray(Charsets.US_ASCII)
                require(bytes.size in 1..63)
                write(bytes.size)
                write(bytes, 0, bytes.size)
            }
            write(0)
            short(1)
            short(1)
        }
        .toByteArray()

/** Reads the answer to [id]. Null for anything malformed or unrelated. */
fun dnsAnswer(data: ByteArray, size: Int, id: Int): DnsAnswer? {
    var at = 0
    fun byte(): Int {
        if (at >= size) throw IndexOutOfBoundsException()
        return data[at++].toInt() and 0xff
    }
    fun short() = (byte() shl 8) or byte()
    fun name() {
        while (true) {
            val n = byte()
            if (n == 0) return
            // A pointer ends the name. Its target is not needed here.
            if (n >= 0xc0) {
                byte()
                return
            }
            at += n
        }
    }
    return try {
        if (short() != id) return null
        val flags = short()
        if (flags and 0x8000 == 0) return null
        val questions = short()
        val answers = short()
        at += 4
        repeat(questions) {
            name()
            at += 4
        }
        val found = mutableListOf<InetAddress>()
        repeat(answers) {
            name()
            val type = short()
            at += 6
            val length = short()
            if (at + length > size) return null
            if (type == 1 && length == 4 || type == 28 && length == 16)
                found.add(InetAddress.getByAddress(data.copyOfRange(at, at + length)))
            at += length
        }
        DnsAnswer(flags and 15, found)
    } catch (_: IndexOutOfBoundsException) {
        null
    }
}
