package com.focusnet.app.data

import android.content.Context
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.util.Locale

data class QueryRecord(
    val timeMs: Long,
    val domain: String,
    val qtype: Int,
    val action: String,      // BLOCKED, ALLOWED, TIMEOUT, IP_DROP or DOH_DROP
    val latencyMs: Double,   // time from receiving the query to having the answer ready
    val detail: String       // e.g. "via_8.8.8.8" or "157.240.1.1:443 proto=6 app=com.instagram.android"
)

data class QueryStats(
    val total: Long,
    val blocked: Long,
    val allowed: Long,
    val timeouts: Long,
    val ipDrops: Long,
    val dohDrops: Long,
    val rebuilds: Long,
    val avgBlockedMs: Double,
    val avgAllowedMs: Double
)

/**
 * Collects every filtering decision for the experiments: counters for the UI, a short
 * in-memory list of recent events, and a CSV file (filesDir/phocus_dns_log.csv) that can be
 * exported and analysed with tools/analyze_log.py.
 */
object QueryLog {
    private const val MAX_RECENT = 300
    private const val HEADER = "timestamp_ms,filter_mode,domain,qtype,action,latency_ms,detail"

    private val recent = ArrayDeque<QueryRecord>()
    private var file: File? = null
    private var writer: BufferedWriter? = null

    @Volatile
    private var modeName = "baseline_dns"

    private var total = 0L
    private var blocked = 0L
    private var allowed = 0L
    private var timeouts = 0L
    private var ipDrops = 0L
    private var dohDrops = 0L
    private var rebuilds = 0L
    private var blockedLatencySum = 0.0
    private var allowedLatencySum = 0.0

    fun setMode(name: String) {
        modeName = name
    }

    @Synchronized
    fun init(ctx: Context) {
        if (writer != null) return
        val f = File(ctx.filesDir, "phocus_dns_log.csv")
        file = f
        val isNew = !f.exists() || f.length() == 0L
        val w = BufferedWriter(FileWriter(f, true))
        if (isNew) {
            w.write(HEADER)
            w.newLine()
            w.flush()
        }
        writer = w
    }

    /** Logs one event. DNS decisions also update the DNS counters. */
    @Synchronized
    fun record(domain: String, qtype: Int, action: String, latencyMs: Double, detail: String = "") {
        val r = QueryRecord(System.currentTimeMillis(), domain, qtype, action, latencyMs, detail)
        recent.addLast(r)
        if (recent.size > MAX_RECENT) recent.removeFirst()
        when (action) {
            "BLOCKED" -> { total++; blocked++; blockedLatencySum += latencyMs }
            "ALLOWED" -> { total++; allowed++; allowedLatencySum += latencyMs }
            "TIMEOUT" -> { total++; timeouts++ }
            else -> { }  // IP_DROP / DOH_DROP lines are log-only; packet counts come from countDrop()
        }
        val lat = String.format(Locale.US, "%.3f", latencyMs)
        writer?.let {
            it.write("${r.timeMs},$modeName,$domain,$qtype,$action,$lat,$detail")
            it.newLine()
            it.flush()
        }
    }

    /** Counts one dropped packet (every packet is counted, only some are logged). */
    @Synchronized
    fun countDrop(doh: Boolean) {
        if (doh) dohDrops++ else ipDrops++
    }

    @Synchronized
    fun noteRebuild() {
        rebuilds++
    }

    @Synchronized
    fun stats() = QueryStats(
        total, blocked, allowed, timeouts, ipDrops, dohDrops, rebuilds,
        if (blocked > 0) blockedLatencySum / blocked else 0.0,
        if (allowed > 0) allowedLatencySum / allowed else 0.0
    )

    @Synchronized
    fun recentSnapshot(): List<QueryRecord> = recent.toList()

    @Synchronized
    fun logFile(): File? = file

    @Synchronized
    fun clear(ctx: Context) {
        try { writer?.close() } catch (_: Exception) { }
        writer = null
        file?.delete()
        recent.clear()
        total = 0; blocked = 0; allowed = 0; timeouts = 0
        ipDrops = 0; dohDrops = 0; rebuilds = 0
        blockedLatencySum = 0.0; allowedLatencySum = 0.0
        init(ctx)
    }
}
