package com.focusnet.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import com.focusnet.app.ExperimentActivity
import com.focusnet.app.R
import com.focusnet.app.WebsitesActivity
import com.focusnet.app.data.BlocklistStore
import com.focusnet.app.data.FilterMode
import com.focusnet.app.data.Prefs
import com.focusnet.app.data.ProtectedStore
import com.google.android.material.button.MaterialButton
import com.google.android.material.switchmaterial.SwitchMaterial

/** Settings: permissions, protected apps, websites, cooldown timing, network engine, optional notification muting. */
class SettingsFragment : Fragment(R.layout.fragment_settings) {

    private lateinit var tvPermSub: TextView
    private lateinit var tvProtectedSub: TextView
    private lateinit var tvWebsitesSub: TextView
    private lateinit var swMute: SwitchMaterial

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        tvPermSub = view.findViewById(R.id.tvPermSub)
        tvProtectedSub = view.findViewById(R.id.tvProtectedSub)
        tvWebsitesSub = view.findViewById(R.id.tvWebsitesSub)
        swMute = view.findViewById(R.id.swMute)

        view.findViewById<View>(R.id.rowPerms).setOnClickListener {
            startActivity(Intent(ctx, SetupActivity::class.java))
        }
        view.findViewById<View>(R.id.rowProtected).setOnClickListener {
            startActivity(Intent(ctx, ProtectedAppsActivity::class.java))
        }
        view.findViewById<View>(R.id.rowWebsites).setOnClickListener {
            startActivity(Intent(ctx, WebsitesActivity::class.java))
        }
        view.findViewById<MaterialButton>(R.id.btnExperiments).setOnClickListener {
            startActivity(Intent(ctx, ExperimentActivity::class.java))
        }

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

        // Grace period after "Continue"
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

        // Optional notification muting (the listener component stays disabled until the user opts in)
        swMute.isChecked = Prefs.getMuteNotifications(ctx)
        swMute.setOnClickListener {
            if (swMute.isChecked) {
                AlertDialog.Builder(ctx)
                    .setTitle("Silence notifications?")
                    .setMessage(
                        "This needs notification access. Some banking apps treat that access as a security risk " +
                            "and may refuse to run. If you use mobile banking, keep this off."
                    )
                    .setPositiveButton("Turn on") { _, _ ->
                        Prefs.setMuteNotifications(ctx, true)
                        Permissions.setNotificationListenerComponent(ctx, true)
                        Permissions.openNotificationAccess(ctx)
                    }
                    .setNegativeButton("Cancel") { _, _ -> swMute.isChecked = false }
                    .setOnCancelListener { swMute.isChecked = false }
                    .show()
            } else {
                Prefs.setMuteNotifications(ctx, false)
                Permissions.setNotificationListenerComponent(ctx, false)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val ctx = requireContext()
        tvPermSub.text = "${Permissions.setupDoneCount(ctx)} of 4 steps ready"
        tvProtectedSub.text = "${ProtectedStore.count()} banking and payment apps bypass Phocus"
        tvWebsitesSub.text = "${BlocklistStore.all().size} websites on your list"
    }
}
