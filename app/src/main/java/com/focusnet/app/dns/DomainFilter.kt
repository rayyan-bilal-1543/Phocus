package com.focusnet.app.dns

/**
 * BASELINE filtering rule: DNS sinkholing by domain-suffix match.
 *
 * A query for "i.instagram.com" is blocked if "i.instagram.com", "instagram.com"
 * (or any parent label sequence) is in the blocklist. Matching happens on label
 * boundaries, so "notinstagram.com" is NOT blocked by "instagram.com".
 *
 * Improvement: when DoH blocking is enabled (RESOLVER and FULL modes), the host names
 * of well-known DoH providers are also sinkholed, so browsers cannot discover them.
 */
object DomainFilter {
    @Volatile
    private var blocked: Set<String> = emptySet()

    @Volatile
    private var dohBlocking = false

    private val dohHosts: Set<String> = ResolverList.DOH_HOSTS.toHashSet()

    fun update(domains: Collection<String>) {
        blocked = domains.map { it.lowercase() }.toHashSet()
    }

    fun setDohBlocking(enabled: Boolean) {
        dohBlocking = enabled
    }

    fun isBlocked(queryName: String): Boolean {
        var d = queryName.lowercase().trimEnd('.')
        val set = blocked
        val doh = dohBlocking
        while (true) {
            if (set.contains(d)) return true
            if (doh && dohHosts.contains(d)) return true
            val dot = d.indexOf('.')
            if (dot < 0) return false
            d = d.substring(dot + 1)
        }
    }
}
