package com.focusnet.app.data

import android.content.Context

/** Whether a focus session is running, and when it ends. Shared by the UI and all services. */
object FocusState {
    private const val PREFS = "focusnet_prefs"
    private const val KEY_ACTIVE = "focus_active"
    private const val KEY_START = "focus_start"
    private const val KEY_END = "focus_end"

    @Volatile
    private var active = false

    @Volatile
    private var startMs = 0L

    @Volatile
    private var endMs = 0L   // 0 = until stopped by the user

    fun load(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        active = sp.getBoolean(KEY_ACTIVE, false)
        startMs = sp.getLong(KEY_START, 0L)
        endMs = sp.getLong(KEY_END, 0L)
        expireIfNeeded()
    }

    private fun save() {
        com.focusnet.app.PhocusApp.instance
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ACTIVE, active)
            .putLong(KEY_START, startMs)
            .putLong(KEY_END, endMs)
            .apply()
    }

    /** Starts a session. [minutes] = 0 means "until I stop it". */
    fun start(minutes: Int) {
        val now = System.currentTimeMillis()
        active = true
        startMs = now
        endMs = if (minutes > 0) now + minutes * 60_000L else 0L
        save()
    }

    fun stop() {
        if (active) {
            val minutes = ((System.currentTimeMillis() - startMs) / 60_000L).toInt()
            if (minutes > 0) StatsStore.add("focus_min", minutes)
        }
        active = false
        save()
    }

    fun isActive(): Boolean {
        if (!active) return false
        if (endMs > 0L && System.currentTimeMillis() >= endMs) return false
        return true
    }

    /** If a timed session has run out, ends it. Returns true if it just ended. */
    fun expireIfNeeded(): Boolean {
        if (active && endMs > 0L && System.currentTimeMillis() >= endMs) {
            stop()
            return true
        }
        return false
    }

    /** Length of a timed session in ms, or 0 for an open-ended one. */
    fun totalMs(): Long = if (endMs > 0L) endMs - startMs else 0L

    /** Milliseconds since the session started (0 when no session is running). */
    fun elapsedMs(): Long = if (isActive()) System.currentTimeMillis() - startMs else 0L

    /** Minutes of the current session so far (0 when no session is running). */
    fun elapsedMinutes(): Int {
        if (!isActive()) return 0
        return ((System.currentTimeMillis() - startMs) / 60_000L).toInt()
    }

    /** Milliseconds left, or -1 for an open-ended session. */
    fun remainingMs(): Long {
        if (endMs == 0L) return -1L
        return maxOf(0L, endMs - System.currentTimeMillis())
    }
}
