package com.focusnet.app.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.focusnet.app.R
import com.focusnet.app.data.IpBlockRegistry
import com.focusnet.app.data.QueryLog
import com.focusnet.app.data.QueryRecord
import com.focusnet.app.vpn.DnsVpnService
import com.google.android.material.button.MaterialButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Activity tab: what the network filter is doing right now, and CSV export of the log. */
class ActivityFragment : Fragment(R.layout.fragment_activity) {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var tvEngine: TextView
    private lateinit var tvLookups: TextView
    private lateinit var tvDrops: TextView
    private lateinit var tvDetails: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var adapter: EventsAdapter

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        tvEngine = view.findViewById(R.id.tvEngine)
        tvLookups = view.findViewById(R.id.tvLookups)
        tvDrops = view.findViewById(R.id.tvDrops)
        tvDetails = view.findViewById(R.id.tvDetails)
        tvEmpty = view.findViewById(R.id.tvEventsEmpty)
        val rv = view.findViewById<RecyclerView>(R.id.rvEvents)
        rv.layoutManager = LinearLayoutManager(requireContext())
        adapter = EventsAdapter(requireContext())
        rv.adapter = adapter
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
        tvEngine.text = if (DnsVpnService.isRunning) {
            "Network engine: ${DnsVpnService.activeMode.label}"
        } else {
            "The network filter is off. Start a focus session to see activity."
        }
        tvLookups.text = s.blocked.toString()
        tvDrops.text = (s.ipDrops + s.dohDrops).toString()
        tvDetails.text = String.format(
            Locale.US,
            "%d lookups (%d allowed, %d timeouts)  ·  %d learned IPs  ·  %d tunnel rebuilds\nAverage lookup time: %.0f ms blocked, %.0f ms allowed",
            s.total, s.allowed, s.timeouts, IpBlockRegistry.size(), s.rebuilds, s.avgBlockedMs, s.avgAllowedMs
        )
        val items = QueryLog.recentSnapshot().asReversed().take(100)
        adapter.submit(items)
        tvEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun exportLog() {
        val ctx = requireContext()
        val file = QueryLog.logFile()
        if (file == null || !file.exists() || file.length() == 0L) {
            Toast.makeText(ctx, "No log to export yet", Toast.LENGTH_SHORT).show()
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

class EventsAdapter(private val ctx: android.content.Context) : RecyclerView.Adapter<EventsAdapter.VH>() {

    private var items: List<QueryRecord> = emptyList()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun submit(list: List<QueryRecord>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val action: TextView = v.findViewById(R.id.evAction)
        val domain: TextView = v.findViewById(R.id.evDomain)
        val meta: TextView = v.findViewById(R.id.evMeta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_event, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val r = items[position]
        holder.domain.text = r.domain
        val time = timeFormat.format(Date(r.timeMs))
        holder.meta.text = String.format(Locale.US, "%s  ·  %.1f ms", time, r.latencyMs) +
            (if (r.detail.isNotEmpty()) "  ·  ${r.detail}" else "")
        when (r.action) {
            "BLOCKED" -> style(holder, "Blocked", R.drawable.bg_chip_block, R.color.primary)
            "IP_DROP" -> style(holder, "IP dropped", R.drawable.bg_chip_block, R.color.primary)
            "DOH_DROP" -> style(holder, "DoH blocked", R.drawable.bg_chip_block, R.color.primary)
            "TIMEOUT" -> style(holder, "Timeout", R.drawable.bg_chip_cooldown, R.color.amber_text)
            else -> style(holder, "Allowed", R.drawable.bg_chip_none, R.color.text_secondary)
        }
    }

    private fun style(h: VH, label: String, bg: Int, color: Int) {
        h.action.text = label
        h.action.setBackgroundResource(bg)
        h.action.setTextColor(ContextCompat.getColor(ctx, color))
    }
}
