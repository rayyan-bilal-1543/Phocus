package com.focusnet.app.data

/**
 * Network domains that belong to popular apps. When an app is set to "Blocked", its domains are
 * added to the filter automatically, so the app loses network access as well as being locked.
 */
object AppProfiles {
    private val PROFILES: Map<String, List<String>> = mapOf(
        "com.instagram.android" to listOf("instagram.com", "cdninstagram.com", "instagr.am"),
        "com.facebook.katana" to listOf("facebook.com", "fbcdn.net", "facebook.net", "fb.com", "fbsbx.com"),
        "com.zhiliaoapp.musically" to listOf(
            "tiktok.com", "tiktokv.com", "tiktokcdn.com", "tiktokcdn-us.com",
            "byteoversea.com", "ibytedtos.com", "musical.ly"
        ),
        "com.ss.android.ugc.trill" to listOf(
            "tiktok.com", "tiktokv.com", "tiktokcdn.com", "tiktokcdn-us.com",
            "byteoversea.com", "ibytedtos.com", "musical.ly"
        ),
        "com.snapchat.android" to listOf("snapchat.com", "sc-cdn.net"),
        "com.twitter.android" to listOf("twitter.com", "x.com", "twimg.com"),
        "com.reddit.frontpage" to listOf("reddit.com", "redd.it", "redditmedia.com", "redditstatic.com"),
        "com.google.android.youtube" to listOf(
            "youtube.com", "youtu.be", "ytimg.com", "googlevideo.com", "youtubei.googleapis.com"
        )
    )

    private val SUGGESTED: Set<String> = PROFILES.keys + setOf("com.netflix.mediaclient", "com.pinterest")

    fun domainsFor(pkg: String): List<String> = PROFILES[pkg] ?: emptyList()

    /** Popular apps people usually want to limit; shown first on the Apps tab. */
    fun isSuggested(pkg: String): Boolean = SUGGESTED.contains(pkg)
}

/**
 * Hosting providers and Google front-ends whose IP addresses are shared with many other sites.
 * Domains under these names are blocked by DNS only; their IPs are never learned for IP blocking,
 * because dropping a shared address would also break unrelated sites.
 */
object SharedInfra {
    private val NO_IP_BLOCK = setOf(
        "youtube.com", "youtu.be", "ytimg.com", "googlevideo.com", "google.com", "gstatic.com",
        "googleapis.com", "reddit.com", "redd.it", "redditmedia.com", "redditstatic.com",
        "cloudflare.com", "fastly.net", "cloudfront.net", "amazonaws.com", "akamaihd.net", "akamaized.net"
    )

    fun canIpBlock(host: String): Boolean {
        var d = host.lowercase().trimEnd('.')
        while (true) {
            if (NO_IP_BLOCK.contains(d)) return false
            val dot = d.indexOf('.')
            if (dot < 0) return true
            d = d.substring(dot + 1)
        }
    }
}
