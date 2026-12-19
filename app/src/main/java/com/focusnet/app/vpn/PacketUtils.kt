package com.focusnet.app.vpn

/** Helpers for reading and building raw IPv4/UDP packets read from the VPN tunnel. */
object PacketUtils {
    fun u8(b: Byte): Int = b.toInt() and 0xFF

    fun u16(buf: ByteArray, off: Int): Int = (u8(buf[off]) shl 8) or u8(buf[off + 1])

    fun putU16(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v shr 8).toByte()
        buf[off + 1] = v.toByte()
    }

    /** Reads 4 bytes at [off] as an IPv4 address packed into an Int. */
    fun ipToInt(b: ByteArray, off: Int): Int =
        (u8(b[off]) shl 24) or (u8(b[off + 1]) shl 16) or (u8(b[off + 2]) shl 8) or u8(b[off + 3])

    fun intToIp(ip: Int): String =
        "${(ip ushr 24) and 0xFF}.${(ip ushr 16) and 0xFF}.${(ip ushr 8) and 0xFF}.${ip and 0xFF}"

    /** "8.8.8.8" -> packed Int. */
    fun parseIp(s: String): Int {
        val p = s.split('.')
        return (p[0].toInt() shl 24) or (p[1].toInt() shl 16) or (p[2].toInt() shl 8) or p[3].toInt()
    }

    /** Internet checksum (RFC 1071) over buf[off, off+len). */
    fun checksum(buf: ByteArray, off: Int, len: Int): Int {
        var sum = 0L
        var i = off
        val end = off + len
        while (i + 1 < end) {
            sum += u16(buf, i)
            i += 2
        }
        if (i < end) sum += (u8(buf[i]) shl 8)
        while ((sum shr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum shr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    /** Builds an IPv4 + UDP packet carrying [payload]. UDP checksum 0 is legal for IPv4. */
    fun buildUdpIpv4(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val total = 20 + 8 + payload.size
        val p = ByteArray(total)
        p[0] = 0x45.toByte()                 // IPv4, header length 20
        putU16(p, 2, total)                  // total length
        p[6] = 0x40.toByte()                 // flags: Don't Fragment
        p[8] = 64                            // TTL
        p[9] = 17                            // protocol = UDP
        System.arraycopy(srcIp, 0, p, 12, 4)
        System.arraycopy(dstIp, 0, p, 16, 4)
        putU16(p, 10, checksum(p, 0, 20))    // header checksum
        putU16(p, 20, srcPort)
        putU16(p, 22, dstPort)
        putU16(p, 24, 8 + payload.size)      // UDP length
        // p[26..27] = 0 -> UDP checksum not used
        System.arraycopy(payload, 0, p, 28, payload.size)
        return p
    }
}
