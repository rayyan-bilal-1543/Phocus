package com.focusnet.app.dns

/**
 * BASELINE filtering rule: DNS sinkholing by domain-suffix match.
 *
 * A query for "i.instagram.com" is blocked if "i.instagram.com", "instagram.com"
 * (or any parent label sequence) is in the blocklist. Matching happens on label
 * boundaries, so "notinstagram.com" is NOT blocked by "instagram.com".
 *
 * Stage 3 note: the proposed improvement (SNI inspection, DoH endpoint blocking,
 * per-app policy) will be added next to this class so both can be benchmarked.
 */
object DomainFilter {
    @Volatile
    private var blocked: Set<String> = emptySet()

    fun update(domains: Collection<String>) {
        blocked = domains.map { it.lowercase() }.toHashSet()
    }

    fun isBlocked(queryName: String): Boolean {
        var d = queryName.lowercase().trimEnd('.')
        val set = blocked
        while (true) {
            if (set.contains(d)) return true
            val dot = d.indexOf('.')
            if (dot < 0) return false
            d = d.substring(dot + 1)
        }
    }
}
