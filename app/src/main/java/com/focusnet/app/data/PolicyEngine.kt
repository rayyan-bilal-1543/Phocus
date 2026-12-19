package com.focusnet.app.data

import com.focusnet.app.dns.DomainFilter

/**
 * Combines everything that must be blocked on the network:
 *   - the websites the user listed, and
 *   - the domains of every app set to "Blocked".
 */
object PolicyEngine {
    fun allBlockedDomains(): Set<String> {
        val s = HashSet<String>(BlocklistStore.all())
        for (pkg in AppPolicyStore.blockedPackages()) s.addAll(AppProfiles.domainsFor(pkg))
        return s
    }

    /** Pushes the combined list into the DNS filter. Call after any change. */
    fun rebuild() {
        DomainFilter.update(allBlockedDomains())
    }
}
