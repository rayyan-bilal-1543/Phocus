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
    val action: String,      // BLOCKED, ALLOWED or TIMEOUT
    val latencyMs: Double    // time from receiving the query to having the answer ready
)

data class QueryStats(
    val total: Long,
    val blocked: Long,
    val allowed: Long,
    val timeouts: Long,
    val avgBlockedMs: Double,
    val avgAllowedMs: Double
)

/**
 * Collects every DNS decision for the experiments: counters for the UI, a short
 * in-memory list of recent queries, and a CSV file (filesDir/dns_log.csv) that can be
 * exported and analysed with tools/analyze_log.py.
 */
object QueryLog {
    /** Change this label when the improved filter is added (Stage 3) so runs can be compared. */
    const val FILTER_MODE = "baseline_dns"
    private const val MAX_RECENT = 300

    private val recent = ArrayDeque<QueryRecord>()
    private var file: File? = null
    private var writer: BufferedWriter? = null
    private var total = 0L
    private var blocked = 0L
    private var allowed = 0L
    private var timeouts = 0L
    private var blockedLatencySum = 0.0
    private var allowedLatencySum = 0.0

    @Synchronized
    fun init(ctx: Context) {
        if (writer != null) return
        val f = File(ctx.filesDir, "dns_log.csv")
        file = f
        val isNew = !f.exists() || f.length() == 0L
        val w = BufferedWriter(FileWriter(f, true))
        if (isNew) {
            w.write("timestamp_ms,filter_mode,domain,qtype,action,latency_ms")
            w.newLine()
            w.flush()
        }
        writer = w
    }

    @Synchronized
    fun record(domain: String, qtype: Int, action: String, latencyMs: Double) {
        val r = QueryRecord(System.currentTimeMillis(), domain, qtype, action, latencyMs)
        recent.addLast(r)
        if (recent.size > MAX_RECENT) recent.removeFirst()
        total++
        when (action) {
            "BLOCKED" -> { blocked++; blockedLatencySum += latencyMs }
            "ALLOWED" -> { allowed++; allowedLatencySum += latencyMs }
            else -> timeouts++
        }
        val lat = String.format(Locale.US, "%.3f", latencyMs)
        writer?.let {
            it.write("${r.timeMs},$FILTER_MODE,$domain,$qtype,$action,$lat")
            it.newLine()
            it.flush()
        }
    }

    @Synchronized
    fun stats() = QueryStats(
        total, blocked, allowed, timeouts,
        if (blocked > 0) blockedLatencySum / blocked else 0.0,
        if (allowed > 0) allowedLatencySum / allowed else 0.0
    )

    @Synchronized
    fun recentSnapshot(): List<QueryRecord> = recent.toList()

    @Synchronized
    fun logFile(): File? = file

    @Synchronized
    fun clear(ctx: Context) {
        try { writer?.close() } catch (_: Exception) {}
        writer = null
        file?.delete()
        recent.clear()
        total = 0; blocked = 0; allowed = 0; timeouts = 0
        blockedLatencySum = 0.0; allowedLatencySum = 0.0
        init(ctx)
    }
}
