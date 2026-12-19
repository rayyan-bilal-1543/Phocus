package com.focusnet.app.dns

import com.focusnet.app.vpn.PacketUtils

/**
 * Well-known public resolvers. Apps that send DNS straight to one of these, or use
 * DNS-over-HTTPS / DNS-over-TLS with them, bypass a filter that only serves the system DNS.
 * In RESOLVER and FULL modes these addresses are routed into the tunnel:
 *   - plain DNS (UDP/53) to them is answered by our filter,
 *   - every other packet to them (DoH 443, DoT 853, DoQ) is dropped, so clients fall back
 *     to the filtered system DNS.
 */
object ResolverList {
    val IPS = listOf(
        "8.8.8.8", "8.8.4.4",            // Google
        "1.1.1.1", "1.0.0.1",            // Cloudflare
        "9.9.9.9", "149.112.112.112",    // Quad9
        "208.67.222.222", "208.67.220.220" // OpenDNS
    )

    val DOH_HOSTS = listOf(
        "dns.google", "dns64.dns.google",
        "cloudflare-dns.com", "mozilla.cloudflare-dns.com", "chrome.cloudflare-dns.com",
        "one.one.one.one", "dns.quad9.net", "doh.opendns.com",
        "dns.nextdns.io", "dns.adguard-dns.com", "doh.cleanbrowsing.org"
    )

    val IP_INTS: Set<Int> by lazy { IPS.map { PacketUtils.parseIp(it) }.toHashSet() }
}
