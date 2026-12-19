package com.focusnet.app.ui

import android.app.Activity
import android.content.Context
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
import com.focusnet.app.data.FocusState
import com.focusnet.app.data.PolicyEngine
import com.focusnet.app.data.ProtectedStore
import com.focusnet.app.data.StatsStore
import com.focusnet.app.focus.FocusMonitorService
import com.focusnet.app.vpn.DnsVpnService
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.CircularProgressIndicator
import java.util.Locale

/** Home: the focus timer ring, today's numbers, the banking-safety card and the Start/End button. */
class HomeFragment : Fragment(R.layout.fragment_home) {

    private val ui = Handler(Looper.getMainLooper())
    private var pendingMinutes = 0

    private lateinit var ring: CircularProgressIndicator
    private lateinit var tvTime: TextView
    private lateinit var tvTimeLabel: TextView
    private lateinit var tvState: TextView
    private lateinit var tvSub: TextView
    private lateinit var btnFocus: MaterialButton
    private lateinit var tvBlocked: TextView
    private lateinit var tvResisted: TextView
    private lateinit var tvMinutes: TextView
    private lateinit var tvProtectionSub: TextView
    private lateinit var cardSetup: MaterialCardView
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
        ring = view.findViewById(R.id.ringHero)
        tvTime = view.findViewById(R.id.tvTime)
        tvTimeLabel = view.findViewById(R.id.tvTimeLabel)
        tvState = view.findViewById(R.id.tvState)
        tvSub = view.findViewById(R.id.tvSub)
        btnFocus = view.findViewById(R.id.btnFocus)
        tvBlocked = view.findViewById(R.id.tvStatBlocked)
        tvResisted = view.findViewById(R.id.tvStatResisted)
        tvMinutes = view.findViewById(R.id.tvStatMinutes)
        tvProtectionSub = view.findViewById(R.id.tvProtectionSub)
        cardSetup = view.findViewById(R.id.cardSetup)
        tvSetup = view.findViewById(R.id.tvSetup)

        btnFocus.setOnClickListener { onFocusClicked() }
        view.findViewById<MaterialButton>(R.id.btnSetup).setOnClickListener {
            startActivity(Intent(requireContext(), SetupActivity::class.java))
        }
        view.findViewById<View>(R.id.cardProtection).setOnClickListener {
            startActivity(Intent(requireContext(), ProtectedAppsActivity::class.java))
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
        val ctx = requireContext()
        if (FocusState.isActive()) {
            AlertDialog.Builder(ctx)
                .setTitle("End focus now?")
                .setMessage("Restricted apps and websites open again right away.")
                .setPositiveButton("End session") { _, _ -> stopFocus() }
                .setNegativeButton("Keep focusing", null)
                .show()
        } else if (AppPolicyStore.restrictedCount() > 0 && !Permissions.appLockReady(ctx)) {
            AlertDialog.Builder(ctx)
                .setTitle("Two permissions needed")
                .setMessage(
                    "To lock the apps you picked, Phocus needs Usage access and Display over other apps. " +
                        "It takes about a minute."
                )
                .setPositiveButton("Set up now") { _, _ ->
                    startActivity(Intent(ctx, SetupActivity::class.java))
                }
                .setNegativeButton("Start without app lock") { _, _ -> showDurationDialog() }
                .show()
        } else {
            showDurationDialog()
        }
    }

    private fun showDurationDialog() {
        val labels = arrayOf("Until I stop it", "25 minutes", "45 minutes", "1 hour", "2 hours")
        val minutes = intArrayOf(0, 25, 45, 60, 120)
        AlertDialog.Builder(requireContext())
            .setTitle("How long do you want to focus?")
            .setItems(labels) { _, which ->
                pendingMinutes = minutes[which]
                val intent = VpnService.prepare(requireContext())
                if (intent != null) vpnPermission.launch(intent) else commitStart(true)
            }
            .show()
    }

    private fun commitStart(vpnGranted: Boolean) {
        val ctx = requireContext()
        FocusState.start(pendingMinutes)
        ContextCompat.startForegroundService(
            ctx, Intent(ctx, FocusMonitorService::class.java).setAction(FocusMonitorService.ACTION_START)
        )
        if (vpnGranted) {
            ctx.startService(Intent(ctx, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_START))
        } else {
            Toast.makeText(ctx, "App lock is on. Network blocking is off because the VPN request was declined.", Toast.LENGTH_LONG).show()
        }
        refresh()
    }

    private fun stopFocus() {
        val ctx = requireContext()
        val minutes = FocusState.elapsedMinutes()
        FocusState.stop()
        stopServices(ctx)
        refresh()
        val stopped = StatsStore.today("blocked")
        val resisted = StatsStore.today("resisted")
        AlertDialog.Builder(ctx)
            .setTitle("Nice work")
            .setMessage(
                (if (minutes > 0) "You focused for $minutes min." else "Short session, and every bit counts.") +
                    "\nToday: $stopped apps stopped, $resisted cooldowns resisted."
            )
            .setPositiveButton("Done", null)
            .show()
    }

    private fun stopServices(ctx: Context) {
        ctx.startService(Intent(ctx, FocusMonitorService::class.java).setAction(FocusMonitorService.ACTION_STOP))
        ctx.startService(Intent(ctx, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_STOP))
    }

    // ------------------------------------------------------------------ display

    private fun refresh() {
        val ctx = context ?: return
        if (FocusState.expireIfNeeded()) stopServices(ctx)
        val active = FocusState.isActive()

        val blockedApps = AppPolicyStore.count(AppPolicy.BLOCK)
        val cooldownApps = AppPolicyStore.count(AppPolicy.COOLDOWN)
        val sites = PolicyEngine.allBlockedDomains().size
        val summary = "$blockedApps blocked  ·  $cooldownApps cooldown  ·  $sites websites"

        if (active) {
            val left = FocusState.remainingMs()
            if (left >= 0) {
                tvTime.text = formatClock(left)
                tvTimeLabel.text = "remaining"
                val total = FocusState.totalMs()
                ring.setProgressCompat(if (total > 0) (left * 1000 / total).toInt() else 1000, true)
            } else {
                tvTime.text = formatClock(FocusState.elapsedMs())
                tvTimeLabel.text = "focused"
                ring.setProgressCompat(1000, true)
            }
            tvState.text = "Focus is on"
            tvState.setTextColor(ContextCompat.getColor(ctx, R.color.primary))
            tvSub.text = summary
            btnFocus.text = "End session"
            btnFocus.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.primary_tint))
            btnFocus.setTextColor(ContextCompat.getColor(ctx, R.color.primary))
        } else {
            tvTime.text = "Ready"
            tvTimeLabel.text = ""
            ring.setProgressCompat(0, true)
            tvState.text = "Ready when you are"
            tvState.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            tvSub.text = summary
            btnFocus.text = "Start focus session"
            btnFocus.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.primary))
            btnFocus.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary))
        }
        ring.contentDescription = "Focus session: ${tvTime.text} ${tvTimeLabel.text}"

        tvBlocked.text = StatsStore.today("blocked").toString()
        tvResisted.text = StatsStore.today("resisted").toString()
        tvMinutes.text = (StatsStore.today("focus_min") + FocusState.elapsedMinutes()).toString()

        val protectedCount = ProtectedStore.count()
        tvProtectionSub.text = if (protectedCount > 0) {
            "$protectedCount banking and payment apps are never locked and skip the filter"
        } else {
            "No banking apps found. You can add apps in Protected apps."
        }

        val lockReady = Permissions.appLockReady(ctx)
        cardSetup.visibility = if (lockReady) View.GONE else View.VISIBLE
        val missing = ArrayList<String>()
        if (!Permissions.hasUsageAccess(ctx)) missing.add("Usage access")
        if (!Permissions.hasOverlay(ctx)) missing.add("Display over other apps")
        tvSetup.text = "Needed to lock apps: " + missing.joinToString(" and ") + "."
    }

    private fun formatClock(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.US, "%02d:%02d", m, sec)
    }
}
