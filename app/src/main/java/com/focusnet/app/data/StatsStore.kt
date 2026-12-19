package com.focusnet.app.data

import android.content.Context
import com.focusnet.app.PhocusApp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Per-day counters shown on the Home screen (blocked opens, resisted cooldowns, ...). */
object StatsStore {
    private const val PREFS = "focusnet_stats"

    private fun key(name: String): String {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        return "${day}_$name"
    }

    private fun sp() = PhocusApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun inc(name: String) = add(name, 1)

    @Synchronized
    fun add(name: String, n: Int) {
        val sp = sp()
        sp.edit().putInt(key(name), sp.getInt(key(name), 0) + n).apply()
    }

    @Synchronized
    fun today(name: String): Int = sp().getInt(key(name), 0)
}
