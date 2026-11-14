package com.focusnet.app

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.focusnet.app.data.BlocklistStore
import com.focusnet.app.data.QueryLog
import com.focusnet.app.vpn.DnsVpnService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Single screen: start/stop the filter, edit the blocklist, watch live DNS decisions, export the log. */
class MainActivity : AppCompatActivity() {

    private lateinit var btnToggle: Button
    private lateinit var tvStatus: TextView
    private lateinit var tvStats: TextView
    private lateinit var etDomain: EditText
    private lateinit var blockedAdapter: ArrayAdapter<String>
    private lateinit var logAdapter: ArrayAdapter<String>

    private val ui = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val refreshTask = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1000)
        }
    }

    // Result of the system "Connection request" dialog.
    private val vpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                startVpnService()
            } else {
                Toast.makeText(this, "VPN permission was not granted", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Android 15+ draws edge-to-edge, so keep content clear of the system bars.
        val root = findViewById<android.view.View>(R.id.root)
        val pad = (12 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left + pad, bars.top + pad, bars.right + pad, bars.bottom + pad)
            insets
        }

        BlocklistStore.load(this)
        QueryLog.init(this)

        btnToggle = findViewById(R.id.btnToggle)
        tvStatus = findViewById(R.id.tvStatus)
        tvStats = findViewById(R.id.tvStats)
        etDomain = findViewById(R.id.etDomain)
        val lvBlocked = findViewById<ListView>(R.id.lvBlocked)
        val lvLog = findViewById<ListView>(R.id.lvLog)

        blockedAdapter = ArrayAdapter(this, R.layout.item_row, mutableListOf<String>())
        logAdapter = ArrayAdapter(this, R.layout.item_row, mutableListOf<String>())
        lvBlocked.adapter = blockedAdapter
        lvLog.adapter = logAdapter

        btnToggle.setOnClickListener { toggleVpn() }

        findViewById<Button>(R.id.btnAdd).setOnClickListener {
            val added = BlocklistStore.add(this, etDomain.text.toString())
            if (added == null) {
                Toast.makeText(this, "Enter a valid domain, e.g. instagram.com", Toast.LENGTH_SHORT).show()
            } else {
                etDomain.setText("")
                refreshBlockedList()
            }
        }

        lvBlocked.setOnItemLongClickListener { _, _, position, _ ->
            val domain = blockedAdapter.getItem(position) ?: return@setOnItemLongClickListener true
            BlocklistStore.remove(this, domain)
            refreshBlockedList()
            Toast.makeText(this, "Removed $domain", Toast.LENGTH_SHORT).show()
            true
        }

        findViewById<Button>(R.id.btnExport).setOnClickListener { exportLog() }
        findViewById<Button>(R.id.btnClear).setOnClickListener {
            QueryLog.clear(this)
            refresh()
        }

        refreshBlockedList()
    }

    override fun onResume() {
        super.onResume()
        ui.post(refreshTask)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(refreshTask)
    }

    private fun toggleVpn() {
        if (DnsVpnService.isRunning) {
            startService(Intent(this, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_STOP))
        } else {
            val intent = VpnService.prepare(this)
            if (intent != null) vpnPermission.launch(intent) else startVpnService()
        }
        ui.postDelayed({ refresh() }, 300)
    }

    private fun startVpnService() {
        startService(Intent(this, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_START))
        ui.postDelayed({ refresh() }, 300)
    }

    private fun exportLog() {
        val file = QueryLog.logFile()
        if (file == null || !file.exists() || file.length() == 0L) {
            Toast.makeText(this, "No log yet", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Export DNS log"))
    }

    private fun refreshBlockedList() {
        blockedAdapter.clear()
        blockedAdapter.addAll(BlocklistStore.all())
        blockedAdapter.notifyDataSetChanged()
    }

    private fun refresh() {
        val running = DnsVpnService.isRunning
        btnToggle.text = if (running) "Stop filter" else "Start filter"
        tvStatus.text = if (running) "Status: RUNNING (DNS filter active)" else "Status: stopped"

        val s = QueryLog.stats()
        tvStats.text = String.format(
            Locale.US,
            "Queries: %d | Blocked: %d | Allowed: %d | Timeouts: %d\nAvg latency: blocked %.2f ms, allowed %.2f ms",
            s.total, s.blocked, s.allowed, s.timeouts, s.avgBlockedMs, s.avgAllowedMs
        )

        val lines = QueryLog.recentSnapshot().asReversed().take(100).map {
            String.format(
                Locale.US, "%s %-7s %s (t%d) %.1fms",
                timeFormat.format(Date(it.timeMs)), it.action, it.domain, it.qtype, it.latencyMs
            )
        }
        logAdapter.clear()
        logAdapter.addAll(lines)
        logAdapter.notifyDataSetChanged()
    }
}
