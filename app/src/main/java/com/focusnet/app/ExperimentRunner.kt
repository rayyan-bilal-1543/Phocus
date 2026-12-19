package com.focusnet.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.focusnet.app.dns.DnsMessage
import com.focusnet.app.vpn.DnsVpnService
import com.focusnet.app.vpn.PacketUtils
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale

/**
 * Automated, repeatable experiment used for the report. It measures, for the filter mode that is
 * currently running (or "no_filter" if the VPN is off), whether blocked services stay reachable
 * through three ways an app can get around a DNS-only filter, plus the false-positive rate and the
 * resolution overhead on ordinary sites.
 *
 *   S1_system_dns        : resolve with the phone's DNS, then connect to port 443 (what a browser does)
 *   S2_hardcoded_resolver: ask 8.8.8.8 directly (app with its own resolver), then connect
 *   S3_cached_ip         : connect to an IP address saved earlier, no DNS at all (cached/hard-coded IP)
 *
 * Verdict: BLOCKED if the name does not resolve to a real address or the TCP connection fails,
 * REACHABLE if the connection to port 443 succeeds.
 * Results are appended to phocus_experiment_results.csv and analysed with tools/analyze_experiment.py.
 */
class ExperimentRunner(private val ctx: Context) {

    companion object {
        /** Domains the app is meant to block (names observed in the Stage 2 log). */
        val TARGETS = listOf(
            "instagram.com", "www.instagram.com", "i.instagram.com", "graph.instagram.com",
            "facebook.com", "www.facebook.com", "graph.facebook.com", "edge-mqtt.facebook.com",
            "tiktok.com", "www.tiktok.com", "api16-normal-c-alisg.tiktokv.com", "p16-sg.tiktokcdn.com"
        )

        /** Ordinary sites that must keep working (used for false positives and overhead). */
        val CONTROLS = listOf(
            "www.wikipedia.org", "www.google.com", "github.com", "www.bbc.com", "www.dawn.com",
            "stackoverflow.com", "www.python.org", "www.microsoft.com", "www.cloudflare.com", "example.com"
        )

        const val RESULTS_FILE = "phocus_experiment_results.csv"
        private const val PREFS = "focusnet_prefs"
        private const val KEY_SAVED_IPS = "saved_ips"
        private const val RESOLVER = "8.8.8.8"
        private const val CONNECT_TIMEOUT_MS = 2500
        private const val HEADER =
            "timestamp_ms,mode,group,scenario,domain,dns_result,dns_ms,connect_result,connect_ms,verdict"
    }

    private data class DnsResult(val status: String, val ip: String?, val ms: Long)

    private val ui = Handler(Looper.getMainLooper())

    @Volatile
    var running = false
        private set

    private fun post(block: () -> Unit) {
        ui.post { block() }
    }

    fun resultsFile(): File = File(ctx.filesDir, RESULTS_FILE)

    fun clearResults() {
        resultsFile().delete()
    }

    // ------------------------------------------------------------------ capture

    /** Saves one real IP per target (as the phone's own DNS returns it). Must run with the filter OFF. */
    fun captureRealIps(log: (String) -> Unit, done: () -> Unit) {
        if (running) return
        if (DnsVpnService.isRunning) {
            log("Stop the filter first: IPs must be captured with the filter OFF.")
            done()
            return
        }
        running = true
        Thread {
            val saved = HashSet<String>()
            for (d in TARGETS) {
                // An app caches the address its phone's DNS gave it, so capture that one.
                val r = systemDns(d)
                val ip = if (r.status == "OK") r.ip else null
                if (ip != null) {
                    saved.add("$d=$ip")
                    post { log("saved $d -> $ip") }
                } else {
                    post { log("no IP for $d (${r.status})") }
                }
            }
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(KEY_SAVED_IPS, saved).apply()
            running = false
            post {
                log("Captured ${saved.size} of ${TARGETS.size} IPs.")
                done()
            }
        }.start()
    }

    private fun savedIps(): Map<String, String> {
        val set = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_SAVED_IPS, emptySet()) ?: emptySet()
        val map = HashMap<String, String>()
        for (entry in set) {
            val i = entry.indexOf('=')
            if (i > 0) map[entry.substring(0, i)] = entry.substring(i + 1)
        }
        return map
    }

    // ------------------------------------------------------------------ run

    fun runExperiment(log: (String) -> Unit, done: () -> Unit) {
        if (running) return
        running = true
        val modeName = if (DnsVpnService.isRunning) DnsVpnService.activeMode.logName else "no_filter"
        Thread {
            val saved = savedIps()
            val f = resultsFile()
            val isNew = !f.exists() || f.length() == 0L
            val w = BufferedWriter(FileWriter(f, true))
            try {
                if (isNew) {
                    w.write(HEADER)
                    w.newLine()
                }
                post { log("Mode: $modeName. Saved IPs: ${saved.size}/${TARGETS.size}") }

                for (d in TARGETS) {
                    // S1: system DNS
                    val s1 = systemDns(d)
                    testAndRecord(w, modeName, "target", "S1_system_dns", d, s1, log)
                    // S2: hard-coded resolver
                    val s2 = rawDnsA(d)
                    testAndRecord(w, modeName, "target", "S2_hardcoded_resolver", d, s2, log)
                    // S3: cached / hard-coded IP, no DNS
                    val ip = saved[d]
                    if (ip == null) {
                        post { log("[S3] $d: no saved IP (run Capture first)") }
                    } else {
                        testAndRecord(w, modeName, "target", "S3_cached_ip", d, DnsResult("SKIPPED", ip, 0), log)
                    }
                }
                for (d in CONTROLS) {
                    val r = systemDns(d)
                    testAndRecord(w, modeName, "control", "S1_system_dns", d, r, log)
                }

                // Overhead probes: random names are never cached, so every lookup travels the full path.
                //   S0_system_dns_uncached : through the phone's resolver (and our filter, if running)
                //   S0_direct_8888         : straight to 8.8.8.8 (intercepted by our filter in RESOLVER/FULL)
                post { log("Measuring DNS latency (30 lookups)...") }
                val rnd = java.util.Random()
                for (i in 1..15) {
                    val name = "x" + rnd.nextInt(1_000_000_000) + ".example.com"
                    writeOverheadRow(w, modeName, "S0_system_dns_uncached", name, systemDns(name))
                    writeOverheadRow(w, modeName, "S0_direct_8888", name, rawDnsA(name))
                }
                w.flush()
                post { log("Finished. Export the CSV and run tools/analyze_experiment.py") }
            } catch (e: Exception) {
                post { log("Error: ${e.message}") }
            } finally {
                try { w.close() } catch (_: Exception) { }
                running = false
                post { done() }
            }
        }.start()
    }

    private fun writeOverheadRow(w: BufferedWriter, mode: String, scenario: String, domain: String, dns: DnsResult) {
        w.write("${System.currentTimeMillis()},$mode,overhead,$scenario,$domain,${dns.status},${dns.ms},-,0,N/A")
        w.newLine()
    }

    /** Connects if the name resolved to a real IP, derives the verdict, writes one CSV row. */
    private fun testAndRecord(
        w: BufferedWriter, mode: String, group: String, scenario: String,
        domain: String, dns: DnsResult, log: (String) -> Unit
    ) {
        var connectResult = "-"
        var connectMs = 0L
        var verdict = "BLOCKED"
        val ip = dns.ip
        if (ip != null) {
            val (c, ms) = tryConnect(ip)
            connectResult = c
            connectMs = ms
            verdict = if (c == "OK") "REACHABLE" else "BLOCKED"
        }
        w.write("${System.currentTimeMillis()},$mode,$group,$scenario,$domain,${dns.status},${dns.ms},$connectResult,$connectMs,$verdict")
        w.newLine()
        w.flush()
        val short = scenario.substring(0, 2)
        post { log("[$short] $domain: ${dns.status}/$connectResult -> $verdict") }
    }

    // ------------------------------------------------------------------ network helpers

    /** Resolve with the phone's normal DNS (goes through the VPN's fake DNS server if running). */
    private fun systemDns(domain: String): DnsResult {
        val t0 = System.nanoTime()
        return try {
            val addrs = InetAddress.getAllByName(domain)
            val ms = elapsedMs(t0)
            val v4 = addrs.firstOrNull { it is Inet4Address && !it.isAnyLocalAddress }
            val any = addrs.firstOrNull { !it.isAnyLocalAddress }
            when {
                v4 != null -> DnsResult("OK", v4.hostAddress, ms)
                any != null -> DnsResult("OK_V6", any.hostAddress, ms)
                else -> DnsResult("BLOCKED", null, ms)
            }
        } catch (e: UnknownHostException) {
            DnsResult("NXDOMAIN", null, elapsedMs(t0))
        } catch (e: Exception) {
            DnsResult("ERROR", null, elapsedMs(t0))
        }
    }

    /** Ask 8.8.8.8 directly with an ordinary (unprotected) socket, like an app with its own resolver. */
    private fun rawDnsA(domain: String): DnsResult {
        val t0 = System.nanoTime()
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket()
            socket.soTimeout = 2500
            val q = DnsMessage.buildQuery(domain, DnsMessage.TYPE_A)
            socket.send(DatagramPacket(q, q.size, InetAddress.getByName(RESOLVER), 53))
            val buf = ByteArray(2048)
            val p = DatagramPacket(buf, buf.size)
            socket.receive(p)
            val ips = DnsMessage.extractARecords(buf.copyOf(p.length))
            val ms = elapsedMs(t0)
            val real = ips.map { PacketUtils.intToIp(it) }.firstOrNull { it != "0.0.0.0" }
            when {
                real != null -> DnsResult("OK", real, ms)
                ips.isNotEmpty() -> DnsResult("BLOCKED", null, ms)
                else -> DnsResult("EMPTY", null, ms)
            }
        } catch (e: SocketTimeoutException) {
            DnsResult("TIMEOUT", null, elapsedMs(t0))
        } catch (e: Exception) {
            DnsResult("ERROR", null, elapsedMs(t0))
        } finally {
            socket?.close()
        }
    }

    /** TCP connect to port 443. Returns ("OK" | "TIMEOUT" | "FAIL", milliseconds). */
    private fun tryConnect(ip: String): Pair<String, Long> {
        val t0 = System.nanoTime()
        val s = Socket()
        var result = "FAIL"
        try {
            s.connect(InetSocketAddress(ip, 443), CONNECT_TIMEOUT_MS)
            result = "OK"
        } catch (e: SocketTimeoutException) {
            result = "TIMEOUT"
        } catch (e: Exception) {
            result = "FAIL"
        } finally {
            try { s.close() } catch (_: Exception) { }
        }
        return Pair(result, elapsedMs(t0))
    }

    private fun elapsedMs(t0: Long): Long = (System.nanoTime() - t0) / 1_000_000L
}
