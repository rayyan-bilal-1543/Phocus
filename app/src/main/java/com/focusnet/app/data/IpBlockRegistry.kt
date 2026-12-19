package com.focusnet.app.data

import java.util.concurrent.ConcurrentHashMap

/**
 * IMPROVEMENT (FULL mode): real IPv4 addresses learned for blocked domains.
 * The VPN routes every learned address into the tunnel, where its packets are dropped.
 * This stops apps that use cached addresses, long-lived connections or fallback IPs,
 * which a DNS-only filter cannot see.
 */
object IpBlockRegistry {
    private val map = ConcurrentHashMap<Int, String>()   // IPv4 (as Int) -> domain it was learned for

    /** True when new addresses were learned since the tunnel routes were last built. */
    @Volatile
    var dirty = false

    fun add(ip: Int, domain: String): Boolean {
        if (!isRoutable(ip)) return false
        val previous = map.putIfAbsent(ip, domain)
        if (previous == null) {
            dirty = true
            return true
        }
        return false
    }

    fun domainFor(ip: Int): String? = map[ip]

    fun ips(): List<Int> = map.keys.toList()

    fun size(): Int = map.size

    fun clear() {
        map.clear()
        dirty = false
    }

    /** Never route private, loopback, link-local, carrier-grade NAT or multicast ranges. */
    private fun isRoutable(ip: Int): Boolean {
        val a = (ip ushr 24) and 0xFF
        val b = (ip ushr 16) and 0xFF
        if (a == 0 || a == 10 || a == 127 || a >= 224) return false
        if (a == 169 && b == 254) return false
        if (a == 172 && b in 16..31) return false
        if (a == 192 && b == 168) return false
        if (a == 100 && b in 64..127) return false
        return true
    }
}
