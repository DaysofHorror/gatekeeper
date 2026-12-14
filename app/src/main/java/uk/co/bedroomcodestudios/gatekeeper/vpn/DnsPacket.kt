package uk.co.bedroomcodestudios.gatekeeper.vpn

/** A DNS question pulled out of an IPv4/UDP packet that an app sent to Gatekeeper's DNS address. */
class DnsQuery(
    val srcIp: ByteArray,
    val dstIp: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val payload: ByteArray,
    val domain: String,
    val questionEnd: Int,
)

object DnsPacket {

    private fun u16(b: ByteArray, i: Int): Int = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)

    private fun put16(b: ByteArray, i: Int, v: Int) {
        b[i] = (v shr 8).toByte()
        b[i + 1] = v.toByte()
    }

    fun parse(packet: ByteArray, length: Int): DnsQuery? {
        if (length < 28) return null
        val version = (packet[0].toInt() shr 4) and 0x0F
        if (version != 4) return null
        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || length < ihl + 8) return null
        if ((packet[9].toInt() and 0xFF) != 17) return null // UDP only
        val totalLen = minOf(u16(packet, 2), length)

        val src = packet.copyOfRange(12, 16)
        val dst = packet.copyOfRange(16, 20)
        val srcPort = u16(packet, ihl)
        val dstPort = u16(packet, ihl + 2)
        if (dstPort != 53) return null
        val udpLen = u16(packet, ihl + 4)
        val start = ihl + 8
        val end = minOf(ihl + udpLen, totalLen)
        if (end - start < 12) return null
        val dns = packet.copyOfRange(start, end)

        if (u16(dns, 4) < 1) return null // no question
        val sb = StringBuilder()
        var pos = 12
        while (true) {
            if (pos >= dns.size) return null
            val len = dns[pos].toInt() and 0xFF
            if (len == 0) {
                pos += 1
                break
            }
            if (len and 0xC0 != 0) return null
            if (pos + 1 + len > dns.size) return null
            if (sb.isNotEmpty()) sb.append('.')
            for (i in pos + 1..pos + len) sb.append((dns[i].toInt() and 0xFF).toChar())
            pos += 1 + len
            if (sb.length > 253) return null
        }
        val questionEnd = pos + 4 // QTYPE + QCLASS
        if (questionEnd > dns.size) return null
        return DnsQuery(src, dst, srcPort, dstPort, dns, sb.toString().lowercase(), questionEnd)
    }

    /** "That domain doesn't exist" reply, used for blocked trackers. */
    fun blockedReply(q: DnsQuery): ByteArray {
        val r = q.payload.copyOf(q.questionEnd)
        val opcodeAndRd = q.payload[2].toInt() and 0x79 // keep opcode + recursion desired
        r[2] = (0x80 or opcodeAndRd).toByte() // QR = response
        r[3] = (0x80 or 0x03).toByte()        // RA + NXDOMAIN
        put16(r, 4, 1) // one question
        put16(r, 6, 0)
        put16(r, 8, 0)
        put16(r, 10, 0)
        return r
    }

    /** Wraps a DNS reply in IPv4 + UDP headers addressed back to the app that asked. */
    fun wrapReply(q: DnsQuery, dns: ByteArray): ByteArray {
        val total = 20 + 8 + dns.size
        val p = ByteArray(total)
        p[0] = 0x45
        put16(p, 2, total)
        p[6] = 0x40 // don't fragment
        p[8] = 64   // TTL
        p[9] = 17   // UDP
        System.arraycopy(q.dstIp, 0, p, 12, 4)
        System.arraycopy(q.srcIp, 0, p, 16, 4)
        put16(p, 10, checksum(p, 0, 20))
        put16(p, 20, q.dstPort)
        put16(p, 22, q.srcPort)
        put16(p, 24, 8 + dns.size)
        // UDP checksum 0 = "not used", which IPv4 allows.
        System.arraycopy(dns, 0, p, 28, dns.size)
        return p
    }

    private fun checksum(b: ByteArray, off: Int, len: Int): Int {
        var sum = 0L
        var i = off
        while (i < off + len - 1) {
            sum += u16(b, i)
            i += 2
        }
        if (len % 2 == 1) sum += (b[off + len - 1].toInt() and 0xFF) shl 8
        while (sum shr 16 != 0L) sum = (sum and 0xFFFF) + (sum shr 16)
        return sum.inv().toInt() and 0xFFFF
    }
}
