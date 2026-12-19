package com.focusnet.app.dns

import com.focusnet.app.vpn.PacketUtils

/** The first question of a DNS query. [questionEnd] is the byte offset just after it. */
data class DnsQuestion(val name: String, val type: Int, val questionEnd: Int)

/** Minimal DNS wire-format helpers (RFC 1035). */
object DnsMessage {
    const val TYPE_A = 1
    const val TYPE_AAAA = 28

    private val random = java.util.Random()

    /** Parses the first question of a query. Returns null if the message is malformed. */
    fun parseQuestion(data: ByteArray): DnsQuestion? {
        if (data.size < 12) return null
        val qdCount = PacketUtils.u16(data, 4)
        if (qdCount < 1) return null
        var off = 12
        val name = StringBuilder()
        while (true) {
            if (off >= data.size) return null
            val len = PacketUtils.u8(data[off])
            if (len == 0) {
                off++
                break
            }
            // Compression pointers do not appear in the question of a normal query.
            if ((len and 0xC0) != 0) return null
            if (off + 1 + len > data.size) return null
            if (name.isNotEmpty()) name.append('.')
            for (i in 1..len) name.append(PacketUtils.u8(data[off + i]).toChar())
            off += len + 1
        }
        if (off + 4 > data.size) return null
        val type = PacketUtils.u16(data, off)
        return DnsQuestion(name.toString().lowercase(), type, off + 4)
    }

    /**
     * Builds the sinkhole reply for a blocked name.
     *  - A query    -> 0.0.0.0
     *  - AAAA query -> ::
     *  - other types (e.g. HTTPS/65) -> NOERROR with no answers, so the client falls back to A/AAAA.
     */
    fun buildBlockedResponse(query: ByteArray, q: DnsQuestion): ByteArray {
        val questionLen = q.questionEnd - 12
        val isA = q.type == TYPE_A
        val isAaaa = q.type == TYPE_AAAA
        val answerCount = if (isA || isAaaa) 1 else 0
        val rdLen = if (isA) 4 else 16
        val size = 12 + questionLen + (if (answerCount == 1) 12 + rdLen else 0)
        val out = ByteArray(size)

        out[0] = query[0]                                   // transaction ID
        out[1] = query[1]
        val rd = PacketUtils.u8(query[2]) and 0x01          // copy "recursion desired"
        out[2] = (0x80 or rd).toByte()                      // QR=1, opcode=0
        out[3] = 0x80.toByte()                              // RA=1, RCODE=0 (NOERROR)
        out[5] = 1                                          // QDCOUNT = 1
        out[7] = answerCount.toByte()                       // ANCOUNT
        System.arraycopy(query, 12, out, 12, questionLen)   // echo the question

        if (answerCount == 1) {
            var o = 12 + questionLen
            out[o++] = 0xC0.toByte()                        // name pointer -> offset 12
            out[o++] = 0x0C
            PacketUtils.putU16(out, o, q.type); o += 2      // TYPE
            PacketUtils.putU16(out, o, 1); o += 2           // CLASS IN
            PacketUtils.putU16(out, o, 0); o += 2           // TTL high
            PacketUtils.putU16(out, o, 60); o += 2          // TTL low = 60 s
            PacketUtils.putU16(out, o, rdLen)               // RDLENGTH; RDATA stays all zeros
        }
        return out
    }

    /** Builds a standard recursive query for [name]. */
    fun buildQuery(name: String, type: Int): ByteArray {
        val labels = name.trimEnd('.').split('.')
        var size = 12 + 1 + 4
        for (l in labels) size += 1 + l.length
        val out = ByteArray(size)
        PacketUtils.putU16(out, 0, random.nextInt(0x10000))   // transaction ID
        out[2] = 0x01                                          // RD = 1
        PacketUtils.putU16(out, 4, 1)                          // QDCOUNT = 1
        var o = 12
        for (l in labels) {
            out[o++] = l.length.toByte()
            for (ch in l) out[o++] = ch.code.toByte()
        }
        out[o++] = 0
        PacketUtils.putU16(out, o, type); o += 2
        PacketUtils.putU16(out, o, 1)                          // CLASS IN
        return out
    }

    /** Returns every IPv4 address (as Int) found in A records of the answer section. */
    fun extractARecords(resp: ByteArray): List<Int> {
        val result = ArrayList<Int>()
        if (resp.size < 12) return result
        val qd = PacketUtils.u16(resp, 4)
        val an = PacketUtils.u16(resp, 6)
        var off = 12
        for (i in 0 until qd) {
            off = skipName(resp, off)
            if (off < 0 || off + 4 > resp.size) return result
            off += 4
        }
        for (i in 0 until an) {
            off = skipName(resp, off)
            if (off < 0 || off + 10 > resp.size) return result
            val type = PacketUtils.u16(resp, off)
            val rdLen = PacketUtils.u16(resp, off + 8)
            off += 10
            if (off + rdLen > resp.size) return result
            if (type == TYPE_A && rdLen == 4) result.add(PacketUtils.ipToInt(resp, off))
            off += rdLen
        }
        return result
    }

    /** Returns the offset just after a (possibly compressed) name, or -1 if malformed. */
    private fun skipName(d: ByteArray, start: Int): Int {
        var off = start
        while (true) {
            if (off >= d.size) return -1
            val len = PacketUtils.u8(d[off])
            if (len == 0) return off + 1
            if ((len and 0xC0) == 0xC0) return if (off + 2 <= d.size) off + 2 else -1
            off += 1 + len
        }
    }
}
