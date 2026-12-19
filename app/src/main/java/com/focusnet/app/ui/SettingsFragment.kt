package com.focusnet.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.focusnet.app.ExperimentActivity
import com.focusnet.app.R
import com.focusnet.app.WebsitesActivity
import com.focusnet.app.data.FilterMode
import com.focusnet.app.data.Prefs
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial

/** Permissions, focus behaviour, network engine, and shortcuts to websites and experiments. */
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private lateinit var tvAcc: TextView
    private lateinit var tvNotif: TextView
    private lateinit var btnAcc: MaterialButton
    private lateinit var btnNotif: MaterialButton

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()

        tvAcc = view.findViewById(R.id.tvAccStatus)
        tvNotif = view.findViewById(R.id.tvNotifStatus)
        btnAcc = view.findViewById(R.id.btnAcc)
        btnNotif = view.findViewById(R.id.btnNotif)
        btnAcc.setOnClickListener {
            if (Permissions.isAccessibilityEnabled(ctx)) {
                Permissions.openAccessibilitySettings(ctx)
            } else {
                Permissions.showAccessibilityDisclosure(ctx, null)
            }
        }
        btnNotif.setOnClickListener { Permissions.openNotificationSettings(ctx) }

        // Cooldown length
        val tvCooldown = view.findViewById<TextView>(R.id.tvCooldown)
        val skCooldown = view.findViewById<SeekBar>(R.id.skCooldown)
        skCooldown.progress = Prefs.getCooldownSeconds(ctx)
        tvCooldown.text = "Cooldown length: ${skCooldown.progress} seconds"
        skCooldown.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvCooldown.text = "Cooldown length: $progress seconds"
                Prefs.setCooldownSeconds(ctx, progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Grace period after "Continue anyway"
        val tvGrace = view.findViewById<TextView>(R.id.tvGrace)
        val skGrace = view.findViewById<SeekBar>(R.id.skGrace)
        skGrace.progress = Prefs.getGraceMinutes(ctx)
        tvGrace.text = "Leave me alone after continuing: ${skGrace.progress} min"
        skGrace.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvGrace.text = "Leave me alone after continuing: $progress min"
                Prefs.setGraceMinutes(ctx, progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        val swMute = view.findViewById<SwitchMaterial>(R.id.swMute)
        swMute.isChecked = Prefs.getMuteNotifications(ctx)
        swMute.setOnCheckedChangeListener { _, checked -> Prefs.setMuteNotifications(ctx, checked) }

        // Network engine
        val rg = view.findViewById<RadioGroup>(R.id.rgEngine)
        rg.check(
            when (Prefs.getMode(ctx)) {
                FilterMode.BASELINE -> R.id.rbBaseline
                FilterMode.RESOLVER -> R.id.rbResolver
                FilterMode.FULL -> R.id.rbFull
            }
        )
        rg.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbBaseline -> FilterMode.BASELINE
                R.id.rbResolver -> FilterMode.RESOLVER
                else -> FilterMode.FULL
            }
            Prefs.setMode(ctx, mode)
        }

        view.findViewById<MaterialButton>(R.id.btnWebsites).setOnClickListener {
            startActivity(Intent(ctx, WebsitesActivity::class.java))
        }
        view.findViewById<MaterialButton>(R.id.btnExperiments).setOnClickListener {
            startActivity(Intent(ctx, ExperimentActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        val ctx = requireContext()
        val accOk = Permissions.isAccessibilityEnabled(ctx)
        val notifOk = Permissions.isNotificationAccessEnabled(ctx)
        tvAcc.text = if (accOk) "Accessibility: enabled (apps can be locked)" else "Accessibility: not enabled (apps cannot be locked)"
        tvNotif.text = if (notifOk) "Notification access: enabled" else "Notification access: not enabled"
    }
}
