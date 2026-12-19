package com.focusnet.app.data

import android.content.Context

/** Simple user settings (stored in SharedPreferences). */
object Prefs {
    private const val NAME = "focusnet_prefs"
    private const val KEY_MODE = "filter_mode"
    private const val KEY_COOLDOWN = "cooldown_seconds"
    private const val KEY_GRACE = "grace_minutes"
    private const val KEY_MUTE = "mute_notifications"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** Network engine used the next time Focus starts. Default: the full (strongest) mode. */
    fun getMode(ctx: Context): FilterMode {
        val name = sp(ctx).getString(KEY_MODE, FilterMode.FULL.name)
        return try {
            FilterMode.valueOf(name ?: FilterMode.FULL.name)
        } catch (e: IllegalArgumentException) {
            FilterMode.FULL
        }
    }

    fun setMode(ctx: Context, mode: FilterMode) {
        sp(ctx).edit().putString(KEY_MODE, mode.name).apply()
    }

    fun getCooldownSeconds(ctx: Context): Int = sp(ctx).getInt(KEY_COOLDOWN, 15)

    fun setCooldownSeconds(ctx: Context, v: Int) {
        sp(ctx).edit().putInt(KEY_COOLDOWN, v).apply()
    }

    /** After "Continue anyway", the app is not interrupted again for this many minutes. */
    fun getGraceMinutes(ctx: Context): Int = sp(ctx).getInt(KEY_GRACE, 5)

    fun setGraceMinutes(ctx: Context, v: Int) {
        sp(ctx).edit().putInt(KEY_GRACE, v).apply()
    }

    fun getMuteNotifications(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_MUTE, false)

    fun setMuteNotifications(ctx: Context, v: Boolean) {
        sp(ctx).edit().putBoolean(KEY_MUTE, v).apply()
    }
}
