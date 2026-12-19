package com.focusnet.app.vpn

import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import com.focusnet.app.data.BlocklistStore
import com.focusnet.app.data.FilterMode
import com.focusnet.app.data.FocusState
import com.focusnet.app.data.IpBlockRegistry
import com.focusnet.app.data.PolicyEngine
import com.focusnet.app.data.Prefs
import com.focusnet.app.data.ProtectedStore
import com.focusnet.app.data.QueryLog
import com.focusnet.app.data.SharedInfra
import com.focusnet.app.dns.DnsMessage
import com.focusnet.app.dns.DomainFilter
import com.focusnet.app.dns.ResolverList
import com.focusnet.app.dns.SeedHosts
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Local VPN used by Phocus. It runs in one of three modes (see FilterMode):
 *
 * BASELINE  The tunnel advertises a fake DNS server and routes ONLY that address, so only DNS
 *           lookups reach this service. Blocked names get a sinkhole answer, other queries are
 *           forwarded to a real resolver over a protected socket.
 *
 * RESOLVER  Also routes the addresses of well-known public resolvers into the tunnel. DNS sent to
 *           them is filtered too (apps with hard-coded resolvers), and every other packet to them
 *           (DoH/DoT/DoQ) is dropped so clients fall back to the filtered system DNS.
 *
 * FULL      Also learns the real IPv4 addresses of blocked domains (from several resolvers, sampled
 *           repeatedly), routes them into the tunnel and drops their packets. This blocks apps that
 *           use cached addresses, long-lived connections or fallback IPs. Routes can only be set when
 *           the VPN is established, so the tunnel is rebuilt whenever new addresses are learned.
 *
 * Performance: allowed queries go to the phone's own network DNS server (fast, like without the VPN),
 * with 8.8.8.8 only as a fallback.
 * Safety: banking and payment apps (ProtectedStore) are excluded from the VPN completely.
 */
class DnsVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.focusnet.app.START"
        const val ACTION_STOP = "com.focusnet.app.STOP"
        const val VPN_ADDRESS = "10.111.222.1"
        const val VIRTUAL_DNS = "10.111.222.2"
        const val FALLBACK_DNS = "8.8.8.8"
        private const val LEARN_EXTRA_DNS = "1.1.1.1"
        private const val LEARN_MIN_INTERVAL_MS = 5_000L
        private const val REBUILD_MIN_INTERVAL_MS = 8_000L
        private const val DROP_LOG_INTERVAL_MS = 5_000L
        private const val UPSTREAM_CACHE_MS = 10_000L

        @Volatile
        var isRunning = false

        @Volatile
        var activeMode: FilterMode = FilterMode.BASELINE
    }

    /** One VPN interface instance and the stream used to write packets back to it. */
    private class Tunnel(val pfd: ParcelFileDescriptor) {
        val out = FileOutputStream(pfd.fileDescriptor)

        @Volatile
        var open = true
    }

    /** A DNS server to forward to. [network] is set for the phone's own servers (socket is bound to it). */
    private class Upstream(val address: InetAddress, val network: Network?)

    @Volatile
    private var tunnel: Tunnel? = null
    private val executor = Executors.newFixedThreadPool(8)
    private val learnExecutor = Executors.newFixedThreadPool(4)
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val fallbackAddress: InetAddress by lazy { InetAddress.getByName(FALLBACK_DNS) }
    private val lastLearned = ConcurrentHashMap<String, Long>()
    private val lastDropLog = ConcurrentHashMap<Int, Long>()

    @Volatile
    private var upstreamCache: List<Upstream> = emptyList()

    @Volatile
    private var upstreamAt = 0L

    @Volatile
    private var lastRebuild = 0L

    // ------------------------------------------------------------------ lifecycle

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            stopSelf()
        } else {
            startVpn()
        }
        return START_NOT_STICKY
    }

    private fun startVpn() {
        if (isRunning) return
        BlocklistStore.load(applicationContext)
        QueryLog.init(applicationContext)
        if (!ProtectedStore.ready) ProtectedStore.refreshDetected(applicationContext)

        val mode = Prefs.getMode(applicationContext)
        activeMode = mode
        QueryLog.setMode(mode.logName)
        DomainFilter.setDohBlocking(mode != FilterMode.BASELINE)
        IpBlockRegistry.clear()
        lastLearned.clear()
        lastDropLog.clear()
        upstreamAt = 0L

        val t = establishTunnel()
        if (t == null) {
            stopSelf()
            return
        }
        tunnel = t
        isRunning = true
        startReader(t)

        // End the VPN when a timed focus session runs out.
        scheduler.scheduleWithFixedDelay({
            try { checkFocusExpiry() } catch (_: Exception) { }
        }, 15, 15, TimeUnit.SECONDS)

        if (mode == FilterMode.FULL) {
            // Learn real IPs at once, again after 6 s and 14 s (DNS answers rotate), then every 45 s.
            scheduler.scheduleWithFixedDelay({
                try { learnAll() } catch (_: Exception) { }
            }, 0, 45, TimeUnit.SECONDS)
            scheduler.schedule({
                try { learnAll() } catch (_: Exception) { }
            }, 6, TimeUnit.SECONDS)
            scheduler.schedule({
                try { learnAll() } catch (_: Exception) { }
            }, 14, TimeUnit.SECONDS)
            scheduler.scheduleWithFixedDelay({
                try { maybeRebuild() } catch (_: Exception) { }
            }, 4, 4, TimeUnit.SECONDS)
        }
    }

    private fun stopVpn() {
        isRunning = false
        val t = tunnel
        tunnel = null
        if (t != null) closeTunnel(t)
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        executor.shutdownNow()
        learnExecutor.shutdownNow()
        scheduler.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ tunnel

    /** Builds the VPN interface with the routes needed by the active mode. */
    private fun establishTunnel(): Tunnel? {
        val b = Builder()
            .setSession("Phocus")
            .setMtu(1500)
            .addAddress(VPN_ADDRESS, 24)
            .addDnsServer(VIRTUAL_DNS)
            .addRoute(VIRTUAL_DNS, 32)                 // our fake DNS server
        if (activeMode != FilterMode.BASELINE) {
            for (ip in ResolverList.IPS) b.addRoute(ip, 32)
        }
        if (activeMode == FilterMode.FULL) {
            for (ip in IpBlockRegistry.ips()) b.addRoute(PacketUtils.intToIp(ip), 32)
        }
        // Banking and payment apps never go through the VPN.
        for (pkg in ProtectedStore.packages()) {
            try {
                b.addDisallowedApplication(pkg)
            } catch (_: Exception) {
            }
        }
        val pfd = try {
            b.establish()
        } catch (e: Exception) {
            null
        }
        return if (pfd == null) null else Tunnel(pfd)
    }

    private fun closeTunnel(t: Tunnel) {
        t.open = false
        try {
            t.pfd.close()
        } catch (_: IOException) {
        }
    }

    /** Replaces the tunnel with a new one that includes the newly learned routes. */
    @Synchronized
    private fun rebuildTunnel() {
        if (!isRunning) return
        val old = tunnel
        val fresh = establishTunnel() ?: return
        tunnel = fresh
        startReader(fresh)
        if (old != null) closeTunnel(old)
        lastRebuild = System.currentTimeMillis()
        IpBlockRegistry.dirty = false
        QueryLog.noteRebuild()
    }

    private fun checkFocusExpiry() {
        if (FocusState.expireIfNeeded()) {
            stopVpn()
            stopSelf()
        }
    }

    private fun maybeRebuild() {
        if (!isRunning || !IpBlockRegistry.dirty) return
        if (System.currentTimeMillis() - lastRebuild < REBUILD_MIN_INTERVAL_MS) return
        rebuildTunnel()
    }

    /** Reads packets from one tunnel instance and hands each to a worker thread. */
    private fun startReader(t: Tunnel) {
        Thread({
            val input = FileInputStream(t.pfd.fileDescriptor)
            val buf = ByteArray(32767)
            try {
                while (isRunning && t.open) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) {
                        val packet = buf.copyOf(n)
                        executor.execute {
                            try {
                                handlePacket(packet, t)
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // tunnel closed or service stopping
            }
        }, "phocus-reader").start()
    }

    // ------------------------------------------------------------------ packet handling

    private fun handlePacket(packet: ByteArray, t: Tunnel) {
        val t0 = System.nanoTime()
        if (packet.size < 24) return
        if (((packet[0].toInt() shr 4) and 0x0F) != 4) return          // IPv4 only
        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || packet.size < ihl + 4) return
        val proto = PacketUtils.u8(packet[9])

        if (proto == 17 && packet.size >= ihl + 8 && PacketUtils.u16(packet, ihl + 2) == 53) {
            handleDns(packet, ihl, t, t0)
        } else {
            handleDroppedFlow(packet, ihl, proto)
        }
    }

    /** DNS query (to our fake server or, in RESOLVER/FULL mode, to a hard-coded resolver). */
    private fun handleDns(packet: ByteArray, ihl: Int, t: Tunnel, t0: Long) {
        val srcPort = PacketUtils.u16(packet, ihl)
        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)
        val totalLen = minOf(PacketUtils.u16(packet, 2), packet.size)
        val dnsLen = totalLen - ihl - 8
        if (dnsLen < 12) return
        val dns = packet.copyOfRange(ihl + 8, ihl + 8 + dnsLen)
        val question = DnsMessage.parseQuestion(dns) ?: return

        val dstText = PacketUtils.intToIp(PacketUtils.ipToInt(dstIp, 0))
        val detail = if (dstText == VIRTUAL_DNS) "" else "via_$dstText"

        val blocked = DomainFilter.isBlocked(question.name)
        val response: ByteArray? = if (blocked) {
            DnsMessage.buildBlockedResponse(dns, question)
        } else {
            forwardUpstream(dns)
        }

        if (blocked && activeMode == FilterMode.FULL && question.type == DnsMessage.TYPE_A) {
            val name = question.name
            learnExecutor.execute {
                try { learnHost(name) } catch (_: Exception) { }
            }
        }

        if (response == null) {
            QueryLog.record(question.name, question.type, "TIMEOUT", elapsedMs(t0), detail)
            return
        }
        val reply = PacketUtils.buildUdpIpv4(dstIp, srcIp, 53, srcPort, response)
        synchronized(t.out) { t.out.write(reply) }
        QueryLog.record(
            question.name,
            question.type,
            if (blocked) "BLOCKED" else "ALLOWED",
            elapsedMs(t0),
            detail
        )
    }

    /**
     * Any non-DNS packet that reaches the tunnel is going to a routed address: a learned
     * blocked IP (FULL mode) or a public DoH/DoT resolver (RESOLVER/FULL mode). It is dropped.
     * Every packet is counted; log lines are rate-limited to one per address every 5 seconds.
     */
    private fun handleDroppedFlow(packet: ByteArray, ihl: Int, proto: Int) {
        if (activeMode == FilterMode.BASELINE) return
        val dstIp = PacketUtils.ipToInt(packet, 16)
        val isResolver = ResolverList.IP_INTS.contains(dstIp)
        QueryLog.countDrop(isResolver)

        val now = System.currentTimeMillis()
        val last = lastDropLog[dstIp]
        if (last != null && now - last < DROP_LOG_INTERVAL_MS) return
        lastDropLog[dstIp] = now

        var srcPort = 0
        var dstPort = 0
        if ((proto == 6 || proto == 17) && packet.size >= ihl + 4) {
            srcPort = PacketUtils.u16(packet, ihl)
            dstPort = PacketUtils.u16(packet, ihl + 2)
        }
        val ipText = PacketUtils.intToIp(dstIp)
        val domain = IpBlockRegistry.domainFor(dstIp) ?: ipText
        val pkg = ownerPackage(packet, proto, srcPort, dstPort)
        val detail = "$ipText:$dstPort proto=$proto" + (if (pkg != null) " app=$pkg" else "")
        QueryLog.record(domain, 0, if (isResolver) "DOH_DROP" else "IP_DROP", 0.0, detail)
    }

    /** Which app owns this connection? (Android 10+, only for connections in our tunnel.) */
    private fun ownerPackage(packet: ByteArray, proto: Int, srcPort: Int, dstPort: Int): String? {
        if (Build.VERSION.SDK_INT < 29 || (proto != 6 && proto != 17)) return null
        return try {
            val cm = getSystemService(ConnectivityManager::class.java)
            val local = InetSocketAddress(InetAddress.getByAddress(packet.copyOfRange(12, 16)), srcPort)
            val remote = InetSocketAddress(InetAddress.getByAddress(packet.copyOfRange(16, 20)), dstPort)
            val uid = cm.getConnectionOwnerUid(proto, local, remote)
            if (uid < 0) null else packageManager.getPackagesForUid(uid)?.firstOrNull()
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------ upstream resolvers

    /**
     * The phone's own DNS servers first (fast: the same ones used without the VPN), then 8.8.8.8.
     * Looked up again every 10 seconds, so switching between Wi-Fi and mobile data is handled.
     */
    private fun upstreams(): List<Upstream> {
        val now = System.currentTimeMillis()
        val cached = upstreamCache
        if (cached.isNotEmpty() && now - upstreamAt < UPSTREAM_CACHE_MS) return cached
        val list = ArrayList<Upstream>()
        try {
            val cm = getSystemService(ConnectivityManager::class.java)
            val candidates = ArrayList<Pair<Network, NetworkCapabilities>>()
            @Suppress("DEPRECATION")
            for (n in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) continue
                candidates.add(Pair(n, caps))
            }
            candidates.sortBy { if (it.second.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) 0 else 1 }
            val first = candidates.firstOrNull()
            if (first != null) {
                val lp = cm.getLinkProperties(first.first)
                if (lp != null) {
                    for (a in lp.dnsServers) {
                        if (a is Inet4Address && list.size < 2) list.add(Upstream(a, first.first))
                    }
                }
            }
        } catch (_: Exception) {
        }
        list.add(Upstream(fallbackAddress, null))
        upstreamCache = list
        upstreamAt = now
        return list
    }

    /** Sends one query to one server. The socket never goes through our own VPN. */
    private fun queryServer(dns: ByteArray, u: Upstream, timeoutMs: Int): ByteArray? {
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket()
            val net = u.network
            if (net != null) net.bindSocket(socket) else protect(socket)
            socket.soTimeout = timeoutMs
            socket.send(DatagramPacket(dns, dns.size, u.address, 53))
            val buf = ByteArray(4096)
            val resp = DatagramPacket(buf, buf.size)
            socket.receive(resp)
            buf.copyOf(resp.length)
        } catch (e: Exception) {
            null
        } finally {
            socket?.close()
        }
    }

    /** Tries the phone's DNS first; falls back to 8.8.8.8 if it does not answer in time. */
    private fun forwardUpstream(dns: ByteArray): ByteArray? {
        val list = upstreams()
        for ((i, u) in list.withIndex()) {
            val r = queryServer(dns, u, if (i == list.lastIndex) 4000 else 1500)
            if (r != null) return r
        }
        upstreamAt = 0L   // look the servers up again next time
        return null
    }

    // ------------------------------------------------------------------ IP learning (FULL mode)

    /** Resolves all seed hosts and blocked domains and records their real IPs. */
    private fun learnAll() {
        val hosts = LinkedHashSet<String>()
        hosts.addAll(SeedHosts.HOSTS)
        hosts.addAll(PolicyEngine.allBlockedDomains())
        for (h in hosts) {
            learnExecutor.execute {
                try { learnHost(h) } catch (_: Exception) { }
            }
        }
    }

    /**
     * Asks several resolvers (the phone's own, 8.8.8.8, 1.1.1.1) for the real A records of [host] and
     * registers every address. Different resolvers and repeated samples reveal more of the addresses
     * that CDNs rotate between.
     */
    private fun learnHost(host: String) {
        if (!SharedInfra.canIpBlock(host)) return      // shared hosting: DNS blocking only
        val now = System.currentTimeMillis()
        val previous = lastLearned[host]
        if (previous != null && now - previous < LEARN_MIN_INTERVAL_MS) return
        lastLearned[host] = now
        val query = DnsMessage.buildQuery(host, DnsMessage.TYPE_A)
        val servers = ArrayList<Upstream>(upstreams())
        servers.add(Upstream(InetAddress.getByName(LEARN_EXTRA_DNS), null))
        for (u in servers) {
            val resp = queryServer(query, u, 2000) ?: continue
            for (ip in DnsMessage.extractARecords(resp)) IpBlockRegistry.add(ip, host)
        }
    }

    private fun elapsedMs(t0: Long): Double = (System.nanoTime() - t0) / 1_000_000.0
}
