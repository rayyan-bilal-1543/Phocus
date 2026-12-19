package com.focusnet.app.data

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/** What Phocus does when an app is opened while Focus is on. */
enum class AppPolicy { NONE, COOLDOWN, BLOCK }

/** The user's per-app choices, saved as "package|POLICY" entries. */
object AppPolicyStore {
    private const val PREFS = "focusnet_prefs"
    private const val KEY = "app_policies"
    private val map = ConcurrentHashMap<String, AppPolicy>()

    fun load(ctx: Context) {
        map.clear()
        val set = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY, emptySet()) ?: emptySet()
        for (entry in set) {
            val i = entry.indexOf('|')
            if (i > 0) {
                try {
                    map[entry.substring(0, i)] = AppPolicy.valueOf(entry.substring(i + 1))
                } catch (_: IllegalArgumentException) {
                }
            }
        }
    }

    fun get(pkg: String): AppPolicy = map[pkg] ?: AppPolicy.NONE

    fun set(ctx: Context, pkg: String, policy: AppPolicy) {
        if (policy == AppPolicy.NONE) map.remove(pkg) else map[pkg] = policy
        val out = HashSet<String>()
        for ((k, v) in map) out.add("$k|${v.name}")
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, out).apply()
        PolicyEngine.rebuild()
    }

    fun restrictedCount(): Int = map.size

    fun count(policy: AppPolicy): Int = map.values.count { it == policy }

    fun blockedPackages(): List<String> =
        map.entries.filter { it.value == AppPolicy.BLOCK }.map { it.key }
}
