package com.focusnet.app.vpn

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import com.focusnet.app.data.BlocklistStore
import com.focusnet.app.data.QueryLog
import com.focusnet.app.dns.DnsMessage
import com.focusnet.app.dns.DomainFilter
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors

/**
 * BASELINE: DNS-only local VPN.
 *
 * Idea: the tunnel advertises a fake DNS server (VIRTUAL_DNS) and routes ONLY that
 * address into the tunnel, so the phone's normal traffic is untouched and only DNS
 * lookups reach this service. For every DNS query we either
 *   - answer it ourselves with a sinkhole address (domain is on the blocklist), or
 *   - forward it to a real resolver (UPSTREAM_DNS) over a protected socket and relay the answer.
 * Every decision and its latency is written to QueryLog for the experiments.
 *
 * Known baseline limitations (to be documented in the report): DNS over TCP, DoH/DoT
 * and apps with their own resolvers or hard-coded IPs are not seen by this filter.
 */
class DnsVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.focusnet.app.START"
        const val ACTION_STOP = "com.focusnet.app.STOP"
        const val VPN_ADDRESS = "10.111.222.1"
        const val VIRTUAL_DNS = "10.111.222.2"
        const val UPSTREAM_DNS = "8.8.8.8"
        private const val UPSTREAM_TIMEOUT_MS = 4000

        @Volatile
        var isRunning = false
    }

    private var tunnel: ParcelFileDescriptor? = null
    private var loopThread: Thread? = null
    private val executor = Executors.newFixedThreadPool(8)
    private val upstreamAddress: InetAddress by lazy { InetAddress.getByName(UPSTREAM_DNS) }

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

        val pfd = try {
            Builder()
                .setSession("Phocus DNS Filter")
                .setMtu(1500)
                .addAddress(VPN_ADDRESS, 24)
                .addDnsServer(VIRTUAL_DNS)
                .addRoute(VIRTUAL_DNS, 32)   // only DNS goes through the tunnel
                .establish()
        } catch (e: Exception) {
            null
        }
        if (pfd == null) {
            stopSelf()
            return
        }
        tunnel = pfd
        isRunning = true
        loopThread = Thread({ runLoop(pfd) }, "dns-vpn-loop").also { it.start() }
    }

    private fun stopVpn() {
        isRunning = false
        try {
            tunnel?.close()
        } catch (_: IOException) {
        }
        tunnel = null
    }

    /** Reads packets from the tunnel and hands each one to a worker thread. */
    private fun runLoop(pfd: ParcelFileDescriptor) {
        val input = FileInputStream(pfd.fileDescriptor)
        val output = FileOutputStream(pfd.fileDescriptor)
        val buf = ByteArray(32767)
        try {
            while (isRunning) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) {
                    val packet = buf.copyOf(n)
                    executor.execute {
                        try {
                            handlePacket(packet, output)
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        } catch (_: IOException) {
            // tunnel closed
        } finally {
            isRunning = false
        }
    }

    private fun handlePacket(packet: ByteArray, out: FileOutputStream) {
        val t0 = System.nanoTime()
        if (packet.size < 28) return
        if (((packet[0].toInt() shr 4) and 0x0F) != 4) return          // IPv4 only
        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (ihl < 20 || packet.size < ihl + 8) return
        if (PacketUtils.u8(packet[9]) != 17) return                    // UDP only
        val srcPort = PacketUtils.u16(packet, ihl)
        val dstPort = PacketUtils.u16(packet, ihl + 2)
        if (dstPort != 53) return

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)
        val totalLen = minOf(PacketUtils.u16(packet, 2), packet.size)
        val dnsLen = totalLen - ihl - 8
        if (dnsLen < 12) return
        val dns = packet.copyOfRange(ihl + 8, ihl + 8 + dnsLen)
        val question = DnsMessage.parseQuestion(dns) ?: return

        val blocked = DomainFilter.isBlocked(question.name)
        val response: ByteArray? = if (blocked) {
            DnsMessage.buildBlockedResponse(dns, question)
        } else {
            forwardUpstream(dns)
        }

        if (response == null) {
            QueryLog.record(question.name, question.type, "TIMEOUT", elapsedMs(t0))
            return
        }
        val reply = PacketUtils.buildUdpIpv4(dstIp, srcIp, 53, srcPort, response)
        synchronized(out) { out.write(reply) }
        QueryLog.record(
            question.name,
            question.type,
            if (blocked) "BLOCKED" else "ALLOWED",
            elapsedMs(t0)
        )
    }

    /** Sends the query to the real resolver (socket is protected so it bypasses the VPN). */
    private fun forwardUpstream(dns: ByteArray): ByteArray? {
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket()
            protect(socket)
            socket.soTimeout = UPSTREAM_TIMEOUT_MS
            socket.send(DatagramPacket(dns, dns.size, upstreamAddress, 53))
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

    private fun elapsedMs(t0: Long): Double = (System.nanoTime() - t0) / 1_000_000.0

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        executor.shutdownNow()
        super.onDestroy()
    }
}
