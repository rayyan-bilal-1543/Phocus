package com.focusnet.app.data

import android.content.Context
import com.focusnet.app.dns.DomainFilter

/** Persists the user's blocked domains (SharedPreferences) and keeps DomainFilter in sync. */
object BlocklistStore {
    private const val PREFS = "focusnet_prefs"
    private const val KEY = "blocked_domains"

    private val DEFAULTS = setOf(
        "instagram.com", "cdninstagram.com", "facebook.com", "fbcdn.net",
        "tiktok.com", "tiktokv.com", "tiktokcdn.com", "snapchat.com",
        "twitter.com", "x.com", "reddit.com"
    )

    private var domains: MutableSet<String> = mutableSetOf()

    @Synchronized
    fun load(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        domains = (prefs.getStringSet(KEY, null) ?: DEFAULTS).toMutableSet()
        DomainFilter.update(domains)
    }

    @Synchronized
    fun all(): List<String> = domains.sorted()

    /** Returns the normalized domain that was added, or null if the input is not a valid domain. */
    @Synchronized
    fun add(ctx: Context, raw: String): String? {
        val d = normalize(raw) ?: return null
        domains.add(d)
        save(ctx)
        return d
    }

    @Synchronized
    fun remove(ctx: Context, domain: String) {
        domains.remove(domain)
        save(ctx)
    }

    private fun save(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY, HashSet(domains)).apply()
        DomainFilter.update(domains)
    }

    /** "https://www.Instagram.com/foo" -> "instagram.com" */
    private fun normalize(raw: String): String? {
        var d = raw.trim().lowercase()
        d = d.removePrefix("https://").removePrefix("http://")
        d = d.substringBefore('/').substringBefore(':').trim('.')
        if (d.startsWith("www.")) d = d.removePrefix("www.")
        val valid = d.isNotEmpty() && d.contains('.') &&
            d.all { it.isLetterOrDigit() || it == '-' || it == '.' }
        return if (valid) d else null
    }
}
