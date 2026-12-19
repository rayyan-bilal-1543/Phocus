package com.focusnet.app.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import com.focusnet.app.R
import com.focusnet.app.data.IpBlockRegistry
import com.focusnet.app.data.QueryLog
import com.focusnet.app.vpn.DnsVpnService
import com.google.android.material.button.MaterialButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Network activity: live numbers, recent events, and CSV export of the log. */
class ActivityFragment : Fragment(R.layout.fragment_activity) {

    private val ui = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    private lateinit var tvSummary: TextView
    private lateinit var logAdapter: ArrayAdapter<String>

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        tvSummary = view.findViewById(R.id.tvSummary)
        val lv = view.findViewById<ListView>(R.id.lvLog)
        logAdapter = ArrayAdapter(requireContext(), R.layout.item_row, mutableListOf<String>())
        lv.adapter = logAdapter
        view.findViewById<MaterialButton>(R.id.btnExport).setOnClickListener { exportLog() }
        view.findViewById<MaterialButton>(R.id.btnClear).setOnClickListener {
            QueryLog.clear(requireContext())
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        ui.post(tick)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(tick)
    }

    private fun refresh() {
        if (context == null) return
        val s = QueryLog.stats()
        val mode = if (DnsVpnService.isRunning) DnsVpnService.activeMode.label else "not running"
        tvSummary.text = String.format(
            Locale.US,
            "Engine: %s\nDNS lookups: %d (blocked %d, allowed %d, timeouts %d)\nDropped packets: IP %d, DoH/DoT %d\nLearned IPs: %d | tunnel rebuilds: %d\nAvg latency: blocked %.2f ms, allowed %.2f ms",
            mode, s.total, s.blocked, s.allowed, s.timeouts,
            s.ipDrops, s.dohDrops, IpBlockRegistry.size(), s.rebuilds,
            s.avgBlockedMs, s.avgAllowedMs
        )
        val lines = QueryLog.recentSnapshot().asReversed().take(100).map {
            String.format(
                Locale.US, "%s %-8s %s %.1fms %s",
                timeFormat.format(Date(it.timeMs)), it.action, it.domain, it.latencyMs, it.detail
            )
        }
        logAdapter.clear()
        logAdapter.addAll(lines)
        logAdapter.notifyDataSetChanged()
    }

    private fun exportLog() {
        val ctx = requireContext()
        val file = QueryLog.logFile()
        if (file == null || !file.exists() || file.length() == 0L) {
            Toast.makeText(ctx, "No log yet", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Export network log"))
    }
}
