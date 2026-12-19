package com.focusnet.app.ui

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.focusnet.app.R
import com.focusnet.app.data.AppPolicy
import com.focusnet.app.data.AppPolicyStore
import com.focusnet.app.data.BlocklistStore
import com.focusnet.app.data.FocusState
import com.focusnet.app.data.QueryLog
import com.focusnet.app.data.StatsStore
import com.focusnet.app.vpn.DnsVpnService
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/** Dashboard: start/stop a focus session, see today's numbers and what still needs setting up. */
class HomeFragment : Fragment(R.layout.fragment_home) {

    private val ui = Handler(Looper.getMainLooper())
    private var pendingMinutes = 0

    private lateinit var cardStatus: MaterialCardView
    private lateinit var tvState: TextView
    private lateinit var tvSub: TextView
    private lateinit var btnFocus: MaterialButton
    private lateinit var tvBlocked: TextView
    private lateinit var tvResisted: TextView
    private lateinit var tvNotifs: TextView
    private lateinit var tvMinutes: TextView
    private lateinit var tvNetwork: TextView
    private lateinit var cardSetup: View
    private lateinit var tvSetup: TextView

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1000)
        }
    }

    // Result of the system "Connection request" (VPN permission) dialog.
    private val vpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            commitStart(result.resultCode == Activity.RESULT_OK)
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        cardStatus = view.findViewById(R.id.cardStatus)
        tvState = view.findViewById(R.id.tvState)
        tvSub = view.findViewById(R.id.tvSub)
        btnFocus = view.findViewById(R.id.btnFocus)
        tvBlocked = view.findViewById(R.id.tvStatBlocked)
        tvResisted = view.findViewById(R.id.tvStatResisted)
        tvNotifs = view.findViewById(R.id.tvStatNotifs)
        tvMinutes = view.findViewById(R.id.tvStatMinutes)
        tvNetwork = view.findViewById(R.id.tvNetwork)
        cardSetup = view.findViewById(R.id.cardSetup)
        tvSetup = view.findViewById(R.id.tvSetup)

        btnFocus.setOnClickListener { onFocusClicked() }
        view.findViewById<MaterialButton>(R.id.btnSetup).setOnClickListener {
            if (!Permissions.isAccessibilityEnabled(requireContext())) {
                Permissions.showAccessibilityDisclosure(requireContext(), null)
            } else {
                Permissions.openNotificationSettings(requireContext())
            }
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

    // ------------------------------------------------------------------ start / stop

    private fun onFocusClicked() {
        if (FocusState.isActive()) {
            AlertDialog.Builder(requireContext())
                .setTitle("End focus session?")
                .setMessage("Restricted apps and websites will be available again.")
                .setPositiveButton("End focus") { _, _ -> stopFocus() }
                .setNegativeButton("Keep going", null)
                .show()
        } else {
            showDurationDialog()
        }
    }

    private fun showDurationDialog() {
        val labels = arrayOf("Until I stop it", "25 minutes", "45 minutes", "1 hour", "2 hours")
        val minutes = intArrayOf(0, 25, 45, 60, 120)
        AlertDialog.Builder(requireContext())
            .setTitle("Focus for how long?")
            .setItems(labels) { _, which ->
                pendingMinutes = minutes[which]
                checkAccessibilityThenStart()
            }
            .show()
    }

    private fun checkAccessibilityThenStart() {
        val ctx = requireContext()
        if (AppPolicyStore.restrictedCount() > 0 && !Permissions.isAccessibilityEnabled(ctx)) {
            Permissions.showAccessibilityDisclosure(ctx) { beginVpn() }
        } else {
            beginVpn()
        }
    }

    private fun beginVpn() {
        val intent = VpnService.prepare(requireContext())
        if (intent != null) vpnPermission.launch(intent) else commitStart(true)
    }

    private fun commitStart(vpnGranted: Boolean) {
        val ctx = requireContext()
        FocusState.start(pendingMinutes)
        if (vpnGranted) {
            ctx.startService(Intent(ctx, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_START))
        } else {
            Toast.makeText(ctx, "Network blocking is off (VPN permission not granted)", Toast.LENGTH_LONG).show()
        }
        refresh()
    }

    private fun stopFocus() {
        val ctx = requireContext()
        FocusState.stop()
        ctx.startService(Intent(ctx, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_STOP))
        refresh()
    }

    // ------------------------------------------------------------------ display

    private fun refresh() {
        val ctx = context ?: return
        if (FocusState.expireIfNeeded()) {
            ctx.startService(Intent(ctx, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_STOP))
        }
        val active = FocusState.isActive()
        val primary = ContextCompat.getColor(ctx, R.color.primary)
        val white = ContextCompat.getColor(ctx, R.color.white)
        val surface = ContextCompat.getColor(ctx, R.color.surface)
        val textPrimary = ContextCompat.getColor(ctx, R.color.text_primary)
        val textSecondary = ContextCompat.getColor(ctx, R.color.text_secondary)

        val blockedApps = AppPolicyStore.count(AppPolicy.BLOCK)
        val cooldownApps = AppPolicyStore.count(AppPolicy.COOLDOWN)
        val sites = PolicySummary.websiteCount()

        if (active) {
            cardStatus.setCardBackgroundColor(primary)
            tvState.setTextColor(white)
            tvSub.setTextColor(0xCCFFFFFF.toInt())
            tvState.text = "Focus is on"
            val left = FocusState.remainingMs()
            val time = if (left < 0) "Until you stop it" else formatTime(left) + " left"
            tvSub.text = "$time\n$blockedApps blocked, $cooldownApps cooldown, $sites websites"
            btnFocus.text = "End focus"
            btnFocus.backgroundTintList = ColorStateList.valueOf(white)
            btnFocus.setTextColor(primary)
        } else {
            cardStatus.setCardBackgroundColor(surface)
            tvState.setTextColor(textPrimary)
            tvSub.setTextColor(textSecondary)
            tvState.text = "Ready to focus"
            tvSub.text = "$blockedApps blocked, $cooldownApps cooldown, $sites websites"
            btnFocus.text = "Start focus"
            btnFocus.backgroundTintList = ColorStateList.valueOf(primary)
            btnFocus.setTextColor(white)
        }

        tvBlocked.text = StatsStore.today("blocked").toString()
        tvResisted.text = StatsStore.today("resisted").toString()
        tvNotifs.text = StatsStore.today("notifs").toString()
        tvMinutes.text = (StatsStore.today("focus_min") + FocusState.elapsedMinutes()).toString()

        val s = QueryLog.stats()
        tvNetwork.text = if (DnsVpnService.isRunning) {
            "${DnsVpnService.activeMode.label}\n${s.blocked} lookups blocked, ${s.ipDrops} connections dropped"
        } else {
            "Not running"
        }

        val missing = ArrayList<String>()
        if (!Permissions.isAccessibilityEnabled(ctx)) missing.add("Accessibility (needed to lock apps)")
        if (!Permissions.isNotificationAccessEnabled(ctx)) missing.add("Notification access (to silence notifications)")
        cardSetup.visibility = if (missing.isEmpty()) View.GONE else View.VISIBLE
        tvSetup.text = missing.joinToString("\n")
    }

    private fun formatTime(ms: Long): String {
        val totalMin = (ms + 59_999L) / 60_000L
        val h = totalMin / 60
        val m = totalMin % 60
        return if (h > 0) "${h}h ${m}min" else "${m} min"
    }
}

/** Small helper so the Home screen can show how many websites are blocked. */
object PolicySummary {
    fun websiteCount(): Int = com.focusnet.app.data.PolicyEngine.allBlockedDomains().size
}
