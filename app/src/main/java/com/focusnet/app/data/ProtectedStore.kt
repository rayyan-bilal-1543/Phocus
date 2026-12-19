package com.focusnet.app.data

import android.content.Context
import android.content.Intent
import java.util.concurrent.ConcurrentHashMap

/**
 * Apps that Phocus must never touch: banking, payment and wallet apps.
 *  - They are never locked or covered by the focus screen.
 *  - They are excluded from the VPN completely (addDisallowedApplication), so they see a normal
 *    network and no VPN.
 * Apps are detected automatically from their package name or label; the user can switch any app on or off.
 */
object ProtectedStore {
    private const val PREFS = "focusnet_prefs"
    private const val KEY_ON = "protected_on"
    private const val KEY_OFF = "protected_off"

    private val KEYWORDS = listOf(
        "bank", "wallet", "easypaisa", "jazzcash", "sadapay", "nayapay", "upaisa", "alfalah", "alfa",
        "hbl", "meezan", "ubl", "mcb", "askari", "faysal", "habib", "zindigi", "finja", "raast",
        "1link", "paypal", "payoneer", "payment", "finance", "pay"
    )

    @Volatile
    private var detected: Set<String> = emptySet()

    @Volatile
    var ready = false
        private set

    private val forcedOn: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val forcedOff: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun load(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        forcedOn.clear()
        forcedOn.addAll(sp.getStringSet(KEY_ON, emptySet()) ?: emptySet())
        forcedOff.clear()
        forcedOff.addAll(sp.getStringSet(KEY_OFF, emptySet()) ?: emptySet())
    }

    /** Scans the installed apps (a few hundred milliseconds). Call from a background thread. */
    fun refreshDetected(ctx: Context) {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val found = HashSet<String>()
        for (ri in pm.queryIntentActivities(intent, 0)) {
            val pkg = ri.activityInfo.packageName
            if (pkg == ctx.packageName) continue
            if (matches(pkg.lowercase(), ri.loadLabel(pm).toString().lowercase())) found.add(pkg)
        }
        detected = found
        ready = true
    }

    fun matches(pkgLower: String, labelLower: String): Boolean =
        KEYWORDS.any { pkgLower.contains(it) || labelLower.contains(it) }

    fun isAutoDetected(pkg: String): Boolean = detected.contains(pkg)

    fun isUserAdded(pkg: String): Boolean = forcedOn.contains(pkg)

    fun isProtected(pkg: String): Boolean = when {
        forcedOff.contains(pkg) -> false
        forcedOn.contains(pkg) -> true
        else -> detected.contains(pkg)
    }

    fun setProtected(ctx: Context, pkg: String, value: Boolean) {
        if (value) {
            forcedOn.add(pkg); forcedOff.remove(pkg)
        } else {
            forcedOff.add(pkg); forcedOn.remove(pkg)
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY_ON, HashSet(forcedOn))
            .putStringSet(KEY_OFF, HashSet(forcedOff))
            .apply()
    }

    /** All protected packages: detected or user-added, minus the ones the user switched off. */
    fun packages(): Set<String> {
        val out = HashSet<String>(detected)
        out.addAll(forcedOn)
        out.removeAll(forcedOff)
        return out
    }

    fun count(): Int = packages().size
}
